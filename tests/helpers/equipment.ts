import { execFileSync } from 'node:child_process';
import { randomUUID } from 'node:crypto';
import {
  expect,
  type APIRequestContext,
  type Browser,
  type BrowserContext,
  type Page,
} from '@playwright/test';
import { testUser, type TestUser } from './test-users';

export const EQUIPMENT_API = '/api/equipment-checks';
export const BUILD_SHA = execFileSync('git', ['rev-parse', 'HEAD'], {
  cwd: process.cwd(),
  encoding: 'utf8',
}).trim();

export const ADMIN: TestUser = testUser(6);
export const DOCTOR1: TestUser = testUser(1);
export const DOCTOR2: TestUser = testUser(2);
export const NURSE: TestUser = testUser(3);

export interface Login {
  token: string;
  role: string;
  userId?: number;
  fullName?: string;
}

export interface CatalogItem {
  room: number;
  location: string;
  id: number;
  name: string;
}

export interface Member {
  id: number;
  name: string;
  login: string;
  level: 'NONE' | 'WORKER' | 'MANAGER';
  revision: number;
}

export interface HistoryRow {
  id: string;
  location: string;
  inspector: string;
  kind: string;
  time: string;
  revision: number;
  items: string;
}

export function todayKyiv(): string {
  return new Date().toLocaleDateString('sv-SE', { timeZone: 'Europe/Kyiv' });
}

export function equipmentHeaders(token: string): Record<string, string> {
  return {
    Authorization: `Bearer ${token}`,
    'X-Equipment-Build-Sha': BUILD_SHA,
    'Content-Type': 'application/json',
  };
}

export async function apiLogin(
  request: APIRequestContext,
  user: TestUser,
): Promise<Login> {
  const response = await request.post('/api/auth/login', { data: user });
  expect(response.status(), `login for ${user.login}`).toBe(200);
  return (await response.json()) as Login;
}

export async function equipmentEnabled(
  request: APIRequestContext,
  adminToken: string,
): Promise<boolean> {
  const response = await request.get(`${EQUIPMENT_API}/catalog`, {
    headers: equipmentHeaders(adminToken),
  });
  return response.status() === 200;
}

export async function openAs(
  browser: Browser,
  token: string,
  options: Parameters<Browser['newContext']>[0] = {},
): Promise<{ context: BrowserContext; page: Page }> {
  const context = await browser.newContext({ locale: 'uk', ...options });
  await context.addCookies([{ name: 'jwt', value: token, domain: 'localhost', path: '/' }]);
  await context.addInitScript(() => {
    window.localStorage.setItem('auth:session', '1');
  });
  const page = await context.newPage();
  await page.goto('/select');
  await expect(page).toHaveURL(/\/select/);
  return { context, page };
}

export async function uiLogin(
  browser: Browser,
  user: TestUser,
  options: Parameters<Browser['newContext']>[0] = {},
): Promise<{ context: BrowserContext; page: Page }> {
  const context = await browser.newContext({ locale: 'uk', ...options });
  const page = await context.newPage();
  await page.goto('/login');
  await page.getByLabel('Логін').fill(user.login);
  await page.getByLabel('Пароль').fill(user.password);
  await page.getByRole('button', { name: 'Увійти' }).click();
  await page.waitForURL(
    /\/(select|doctor|nurse|admin|prescriptions|prosthetics)/,
    { timeout: 60000 },
  );
  return { context, page };
}

export async function catalog(
  request: APIRequestContext,
  token: string,
): Promise<CatalogItem[]> {
  const response = await request.get(`${EQUIPMENT_API}/catalog`, {
    headers: equipmentHeaders(token),
  });
  expect(response.status()).toBe(200);
  return (await response.json()) as CatalogItem[];
}

export function roomsOf(items: CatalogItem[]): { room: number; location: string; items: CatalogItem[] }[] {
  const rooms = new Map<number, { room: number; location: string; items: CatalogItem[] }>();
  for (const item of items) {
    const room = rooms.get(item.room) ?? { room: item.room, location: item.location, items: [] };
    room.items.push(item);
    rooms.set(item.room, room);
  }
  return [...rooms.values()].sort((a, b) => a.items.length - b.items.length || a.room - b.room);
}

export async function history(
  request: APIRequestContext,
  token: string,
  day = todayKyiv(),
): Promise<HistoryRow[]> {
  const response = await request.get(EQUIPMENT_API, {
    headers: equipmentHeaders(token),
    params: { from: day, to: day },
  });
  expect(response.status()).toBe(200);
  return (await response.json()) as HistoryRow[];
}

export async function members(
  request: APIRequestContext,
  adminToken: string,
): Promise<Member[]> {
  const response = await request.get(`${EQUIPMENT_API}/access`, {
    headers: equipmentHeaders(adminToken),
  });
  expect(response.status()).toBe(200);
  return (await response.json()) as Member[];
}

export async function setPersonalAccess(
  request: APIRequestContext,
  adminToken: string,
  login: string,
  level: Member['level'],
): Promise<void> {
  for (let attempt = 0; attempt < 3; attempt += 1) {
    const current = (await members(request, adminToken)).find((entry) => entry.login === login);
    if (!current) throw new Error(`equipment member not found: ${login}`);
    if (current.level === level) return;
    const response = await request.put(`${EQUIPMENT_API}/access/${current.id}`, {
      headers: equipmentHeaders(adminToken),
      data: { level, revision: current.revision },
    });
    if (response.status() === 204) return;
    if (response.status() !== 409) {
      throw new Error(`access update for ${login} failed with ${response.status()}`);
    }
  }
  throw new Error(`access update for ${login} kept conflicting`);
}

export async function setRolePermission(
  request: APIRequestContext,
  adminToken: string,
  role: string,
  permissionCode: string,
  granted: boolean,
): Promise<void> {
  const response = await request.put('/api/admin/permissions', {
    headers: { Authorization: `Bearer ${adminToken}`, 'Content-Type': 'application/json' },
    data: { role, permissionCode, granted },
  });
  expect(response.status()).toBe(200);
}

export async function createCheck(
  request: APIRequestContext,
  token: string,
  room: number,
  items: CatalogItem[],
  kind: 'weekly' | 'extra',
  faultItemId: number | null,
  note = '',
): Promise<string> {
  const answers: Record<string, boolean> = {};
  for (const item of items) {
    if (kind === 'weekly') {
      answers[item.id] = item.id !== faultItemId;
    } else if (item.id === faultItemId) {
      answers[item.id] = false;
    }
  }
  const notes = faultItemId === null || note === '' ? {} : { [faultItemId]: note };
  const id = randomUUID();
  const response = await request.post(EQUIPMENT_API, {
    headers: equipmentHeaders(token),
    data: { id, room, kind, answers, notes },
  });
  expect(response.status(), `create ${kind} check`).toBe(204);
  return id;
}

export interface InventoryRow {
  room: number;
  location: string;
  id: number | null;
  name: string | null;
}

export async function inventory(
  request: APIRequestContext,
  token: string,
): Promise<InventoryRow[]> {
  const response = await request.get(`${EQUIPMENT_API}/inventory`, {
    headers: equipmentHeaders(token),
  });
  expect(response.status()).toBe(200);
  return (await response.json()) as InventoryRow[];
}

export async function sendTestLetter(
  request: APIRequestContext,
  token: string,
  day: string,
  recipient: string,
  letter: { subject: string; body: string },
): Promise<number> {
  const response = await request.post(`${EQUIPMENT_API}/schedule/notifications/test`, {
    headers: equipmentHeaders(token),
    data: { day, recipient, letter },
  });
  return response.status();
}

export async function mailpitAvailable(): Promise<boolean> {
  try {
    const response = await fetch('http://127.0.0.1:8025/api/v1/info');
    return response.ok;
  } catch {
    return false;
  }
}

export async function clearMailpit(): Promise<void> {
  try {
    await fetch('http://127.0.0.1:8025/api/v1/messages', { method: 'DELETE' });
  } catch {
    // The local receiver is optional in generic CI; the send test is skipped.
  }
}

export async function mailpitMessages(): Promise<{
  total: number;
  messages: {
    ID: string;
    Subject: string;
    To: { Address: string }[];
    Cc?: { Address: string }[] | null;
    Bcc?: { Address: string }[] | null;
    Text: string;
  }[];
}> {
  try {
    const response = await fetch('http://127.0.0.1:8025/api/v1/messages');
    if (!response.ok) return { total: 0, messages: [] };
    return (await response.json()) as never;
  } catch {
    return { total: 0, messages: [] };
  }
}
