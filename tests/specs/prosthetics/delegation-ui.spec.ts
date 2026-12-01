import { expect, test, type APIRequestContext, type Browser, type Page } from '@playwright/test';
import { createInstanceForTemplate } from '../../helpers/prosthetics-flow';
import { login, terminateInstance } from '../../helpers/tp-ll-02-flow';
import { testUser } from '../../helpers/test-users';

const API = 'http://localhost:8085/api';
const BASE = `${API}/prosthesis-manufacturing`;
const WEB = 'http://localhost:5173';
const auth = (token: string) => ({ Authorization: `Bearer ${token}` });

async function setPermission(
  request: APIRequestContext,
  adminToken: string,
  role: string,
  permissionCode: string,
  granted: boolean,
) {
  const res = await request.put(`${API}/admin/permissions`, {
    headers: auth(adminToken),
    data: { role, permissionCode, granted },
  });
  expect(res.ok(), `permission ${permissionCode} -> ${granted}: ${res.status()}`).toBeTruthy();
}

async function currentUserId(request: APIRequestContext, token: string): Promise<number> {
  const res = await request.get(`${API}/users/me`, { headers: auth(token) });
  expect(res.ok()).toBeTruthy();
  return (await res.json()).id as number;
}

async function eligibleVersion(
  request: APIRequestContext,
  token: string,
  instanceId: string,
): Promise<number> {
  const res = await request.get(`${BASE}/delegations/eligible-instances`, {
    headers: auth(token),
    params: { scope: 'own', page: 0, size: 100 },
  });
  const body = await res.json();
  const found = (body.content as Array<{ id: string; expectedVersion: number }>)
    .find((item) => item.id === instanceId);
  expect(found, 'created instance must be eligible').toBeTruthy();
  return found!.expectedVersion;
}

async function loginUi(page: Page, loginName: string, password: string) {
  await page.goto(`${WEB}/login`);
  await page.locator('#login').fill(loginName);
  await page.locator('#password').fill(password);
  await page.locator('button[type="submit"]').click();
  await page.waitForURL(/\/select/, { timeout: 20_000 });
  await page.getByRole('link', { name: 'Виробництво протезів' }).click();
  await page.waitForURL(/\/prosthetics$/, { timeout: 20_000 });
}

test.describe.configure({ mode: 'serial' });

test.describe('delegation UI', () => {
  test.setTimeout(120_000);
  let adminToken: string;
  let token7: string;
  let token8: string;
  let id8: number;

  test.beforeAll(async ({ request }) => {
    adminToken = await login(request, testUser(6).login, testUser(6).password);
    token7 = await login(request, testUser(7).login, testUser(7).password);
    token8 = await login(request, testUser(8).login, testUser(8).password);
    id8 = await currentUserId(request, token8);
    await setPermission(request, adminToken, 'PROSTHETIST', 'PROSTHETICS_INSTANCE_DELEGATE', true);
    await setPermission(request, adminToken, 'PROSTHETIST', 'PROSTHETICS_INSTANCE_RECEIVE', true);
  });

  test.afterAll(async ({ request }) => {
    await setPermission(request, adminToken, 'PROSTHETIST', 'PROSTHETICS_INSTANCE_DELEGATE', false)
      .catch(() => undefined);
    await setPermission(request, adminToken, 'PROSTHETIST', 'PROSTHETICS_INSTANCE_RECEIVE', false)
      .catch(() => undefined);
  });

  test('A offers in the dialog, B accepts in the incoming tab', async ({ request, browser }) => {
    const instanceId = await createInstanceForTemplate(request, 'TP-UL-01');
    const shortId = `#${instanceId.slice(0, 8)}`;
    const version = await eligibleVersion(request, token7, instanceId);
    expect(version).toBeGreaterThanOrEqual(0);

    let contextA;
    let contextB;
    try {
      contextA = await browser.newContext();
      const pageA = await contextA.newPage();
      await loginUi(pageA, testUser(7).login, testUser(7).password);
      await expect(pageA.getByRole('heading', { name: 'Виробництво протезів' })).toBeVisible();

      await pageA.getByRole('button', { name: 'Делегувати процеси' }).click();
      const dialog = pageA.getByRole('dialog');
      await expect(dialog).toBeVisible();
      const row = dialog.locator('tr', { hasText: shortId }).first();
      await expect(row).toBeVisible({ timeout: 15_000 });
      await row.getByRole('checkbox').click();

      const recipient = dialog.locator('#delegation-recipient');
      await expect(recipient.locator(`option[value="${id8}"]`)).toHaveCount(1, { timeout: 15_000 });
      await recipient.selectOption(String(id8));
      await dialog.getByRole('button', { name: 'Надіслати заявку' }).click();
      await expect(pageA.getByText('Заявку надіслано, очікує приймання')).toBeVisible();

      contextB = await browser.newContext();
      const pageB = await contextB.newPage();
      await loginUi(pageB, testUser(8).login, testUser(8).password);
      await pageB.getByRole('button', { name: 'Делегувати процеси' }).click();
      const dialogB = pageB.getByRole('dialog');
      await dialogB.getByRole('tab', { name: 'Вхідні' }).click();
      await dialogB.getByRole('button', { name: 'Прийняти' }).first().click();
      await expect(pageB.getByText('Заявку прийнято')).toBeVisible();
      await pageB.keyboard.press('Escape');
      await expect(dialogB).toHaveCount(0);
      await expect(pageB.getByText(shortId)).toBeVisible({ timeout: 15_000 });
      await pageB.locator('tbody tr', { hasText: shortId }).first().click();
      await pageB.waitForURL(new RegExp(`/prosthetics/process/${instanceId}/(wizard|overview)`), {
        timeout: 20_000,
      });

      await pageA.reload();
      await expect(pageA.getByText(shortId)).toHaveCount(0, { timeout: 15_000 });
    } finally {
      await contextA?.close().catch(() => undefined);
      await contextB?.close().catch(() => undefined);
      const asRecipient = await request.get(`${BASE}/instances/${instanceId}`, { headers: auth(token8) });
      if (asRecipient.status() === 200) {
        await terminateInstance(request, auth(token8), instanceId);
      } else {
        await terminateInstance(request, auth(token7), instanceId);
      }
    }
  });
});