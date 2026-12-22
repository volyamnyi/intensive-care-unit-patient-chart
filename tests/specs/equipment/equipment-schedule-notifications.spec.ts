import { randomUUID } from 'node:crypto';
import { expect, test, type APIRequestContext } from '@playwright/test';
import {
  ADMIN,
  DOCTOR2,
  EQUIPMENT_API,
  apiLogin,
  catalog,
  createCheck,
  equipmentEnabled,
  equipmentHeaders,
  inventory,
  mailpitAvailable,
  mailpitMessages,
  openEquipmentPage,
  roomsOf,
  sendTestLetter,
  setPersonalAccess,
  todayKyiv,
} from '../../helpers/equipment';

test.use({ locale: 'uk', viewport: { width: 1280, height: 900 } });

const RUN = Date.now();
const RECIPIENT = 'eq538-test@example.org';
const UI_RECIPIENT = 'eq538-ui@example.org';

test.describe('equipment schedule, recipients and notifications', () => {
  let enabled = false;
  let adminToken = '';
  let managerToken = '';
  let room: { room: number; location: string; items: unknown[] };

  test.beforeAll(async ({ request }) => {
    const admin = await apiLogin(request, ADMIN);
    adminToken = admin.token;
    enabled = await equipmentEnabled(request, adminToken);
    if (!enabled) return;
    managerToken = (await apiLogin(request, DOCTOR2)).token;
    await setPersonalAccess(request, adminToken, DOCTOR2.login, 'MANAGER');
    const rooms = roomsOf(await catalog(request, adminToken));
    room = rooms[0];
  });

  let initialMail: Set<string> | undefined;
  test.beforeEach(async () => {
    if (!enabled) return;
    initialMail = await mailpitAvailable()
      ? new Set((await mailpitMessages()).messages.map(message => message.ID))
      : undefined;
    if (!initialMail) test.info().annotations.push({ type: 'Mailpit unavailable' });
  });

  // The prosthetics outbox can still deliver its two unrelated notifications
  // after its tests finish. Preserve every other new message, including misdirected mail.
  async function newMessages() {
    const inbox = await mailpitMessages();
    return inbox.messages.filter(message => !initialMail?.has(message.ID)
      && !/^(Підтверджено брак тренувального протеза — замовлення |Брак №\d+ у замовленні )/.test(message.Subject));
  }

  test.afterAll(async ({ request }) => {
    if (!enabled) return;
    await setPersonalAccess(request, adminToken, DOCTOR2.login, 'NONE');
  });

  test('saves the schedule and recipients separately and never sends mail on save', async ({ page, request }) => {
    test.skip(!enabled, 'equipment feature is OFF outside the target branch');

    const beforeSchedule = await request.get(`${EQUIPMENT_API}/schedule`, {
      headers: equipmentHeaders(managerToken),
    });
    const before = (await beforeSchedule.json()) as {
      revision: number;
      reminderTime: string;
      reminderDay: number;
    };
    const newDay = before.reminderDay === 3 ? 4 : 3;
    const newTime = before.reminderTime === '11:15' ? '11:20' : '11:15';
    await openEquipmentPage(page, managerToken);
    await page.getByText('Перевірка обладнання').click();
    await page.getByRole('button', { name: 'Графік перевірок' }).click();
    await page.getByLabel('День нагадування').selectOption(String(newDay));
    await page.getByLabel('Час нагадування (Київ)').fill(newTime);
    await page.getByRole('button', { name: 'Зберегти графік' }).click();
    await expect(page.getByText('Графік збережено.')).toBeVisible();

    const savedSchedule = await request.get(`${EQUIPMENT_API}/schedule`, {
      headers: equipmentHeaders(managerToken),
    });
    const schedule = (await savedSchedule.json()) as {
      revision: number;
      reminderTime: string;
      reminderDay: number;
    };
    expect(schedule.revision).toBeGreaterThan(before.revision);
    expect(schedule.reminderTime).toBe(newTime);
    expect(schedule.reminderDay).toBe(newDay);

    const beforeRecipients = await request.get(`${EQUIPMENT_API}/schedule/recipients`, {
      headers: equipmentHeaders(managerToken),
    });
    const recipientsBefore = (await beforeRecipients.json()) as { revision: number };
    await page.getByLabel('Несправності обладнання', { exact: true })
      .fill(`fault-${RUN}@example.org; fault2-${RUN}@example.org`);
    await page.getByLabel('Пропущені планові перевірки', { exact: true })
      .fill(`missed-${RUN}@example.org`);
    await page.getByRole('button', { name: 'Зберегти отримувачів' }).click();
    await expect(page.getByText('Списки отримувачів збережено.')).toBeVisible();

    const savedRecipients = await request.get(`${EQUIPMENT_API}/schedule/recipients`, {
      headers: equipmentHeaders(managerToken),
    });
    const recipients = (await savedRecipients.json()) as {
      revision: number;
      faults: string;
      missed: string;
    };
    expect(recipients.revision).toBe(recipientsBefore.revision + 1);
    expect(recipients.faults).toBe(`fault-${RUN}@example.org; fault2-${RUN}@example.org`);
    expect(recipients.missed).toBe(`missed-${RUN}@example.org`);

    const afterSchedule = await request.get(`${EQUIPMENT_API}/schedule`, {
      headers: equipmentHeaders(managerToken),
    });
    const after = (await afterSchedule.json()) as { revision: number };
    expect(after.revision).toBe(schedule.revision);
    if (initialMail) expect(await newMessages()).toHaveLength(0);
  });

  async function createFault(request: APIRequestContext) {
    const notifyItem = `EQ-538 сповіщення ${randomUUID()}`;
    const add = await request.post(`${EQUIPMENT_API}/inventory`, {
      headers: equipmentHeaders(adminToken),
      data: {
        requestId: randomUUID(),
        toRoom: room.room,
        name: notifyItem,
        reason: `Синтетичне сповіщення EQ-538 ${RUN}`,
      },
    });
    expect(add.status()).toBe(204);
    const item = (await inventory(request, managerToken)).find((row) => row.name === notifyItem);
    expect(item?.id).toBeTruthy();
    const roomItems = (await catalog(request, adminToken))
      .filter((entry) => entry.room === room.room);
    await createCheck(
      request, adminToken, room.room, roomItems, 'extra', item!.id!,
      `Синтетична нотатка сповіщення EQ-538 ${RUN}`,
    );

    return notifyItem;
  }

  test('previews a fault and one missed reminder without a send', async ({ request }) => {
    test.skip(!enabled, 'equipment feature is OFF outside the target branch');

    const notifyItem = await createFault(request);

    const response = await request.get(`${EQUIPMENT_API}/schedule/notifications`, {
      headers: equipmentHeaders(managerToken),
      params: { day: todayKyiv() },
    });
    expect(response.status()).toBe(200);
    const preview = (await response.json()) as {
      faults: { subject: string; body: string }[];
      missed: { subject: string; body: string } | null;
      applicable: boolean;
    };
    expect(preview.faults.some((letter) => letter.subject.includes(notifyItem))).toBe(true);
    expect(preview.missed).not.toBeNull();
    expect(preview.missed!.body.length).toBeGreaterThan(0);
    if (initialMail) expect(await newMessages()).toHaveLength(0);
  });

  test('sends one fault and one missed test letter to exactly one recipient each', async ({ page, request }) => {
    test.skip(!enabled, 'equipment feature is OFF outside the target branch');
    // Three SMTP round trips can span multiple transport timeouts.
    test.setTimeout(60000);
    // A real SMTP receiver (local Mailpit) is an operator-run dependency, not
    // part of the generic CI environment. Without it the send path cannot be
    // observed, so the delivery assertions are skipped rather than faked.
    test.skip(!initialMail, 'local mail receiver is not running');

    const notifyItem = await createFault(request);
    const previewResponse = await request.get(`${EQUIPMENT_API}/schedule/notifications`, {
      headers: equipmentHeaders(managerToken),
      params: { day: todayKyiv() },
    });
    const preview = (await previewResponse.json()) as {
      faults: { subject: string; body: string }[];
      missed: { subject: string; body: string } | null;
    };
    const fault = preview.faults.find((letter) => letter.subject.includes(notifyItem));
    expect(fault).toBeTruthy();
    expect(preview.missed).not.toBeNull();
    async function newMail(expected: number) {
      await expect.poll(newMessages).toHaveLength(expected);
      const messages = await newMessages();
      expect(messages).toHaveLength(expected);
      return messages;
    }

    expect(await sendTestLetter(request, managerToken, todayKyiv(), RECIPIENT, fault!)).toBe(204);
    expect(await sendTestLetter(request, managerToken, todayKyiv(), RECIPIENT, preview.missed!))
      .toBe(204);
    const sent = await newMail(2);
    for (const message of sent) {
      expect(message.To).toHaveLength(1);
      expect(message.To[0].Address).toBe(RECIPIENT);
      expect(message.Cc ?? []).toHaveLength(0);
      expect(message.Bcc ?? []).toHaveLength(0);
      expect(message.Subject.startsWith('[Тест] ')).toBe(true);
    }
    expect(sent.some((message) => message.Subject.includes(fault!.subject))).toBe(true);
    expect(sent.some((message) => message.Subject.includes(preview.missed!.subject)))
      .toBe(true);

    await openEquipmentPage(page, managerToken);
    await page.getByText('Перевірка обладнання').click();
    await page.getByRole('button', { name: 'Графік перевірок' }).click();
    await page.getByRole('button', { name: 'Переглянути сповіщення' }).click();
    const faultArticle = page.locator('article').filter({ hasText: notifyItem });
    await expect(faultArticle).toBeVisible();
    await faultArticle.getByRole('button', { name: 'Надіслати тестовий лист' }).click();
    await page.getByLabel('Тестова електронна адреса')
      .fill(UI_RECIPIENT);
    const [response] = await Promise.all([
      page.waitForResponse(r => r.request().method() === 'POST'
        && new URL(r.url()).pathname.endsWith('/schedule/notifications/test')),
      page.getByRole('button', { name: 'Підтвердити надсилання' }).click(),
    ]);
    expect(response.status()).toBe(204);
    await expect(page.getByText(/Поштовий сервер прийняв тестовий лист/))
      .toBeVisible();

    const afterUi = await newMail(3);
    const uiMessage = afterUi.find((message) =>
      message.To.some((to) => to.Address === UI_RECIPIENT));
    expect(uiMessage).toBeTruthy();
    expect(uiMessage!.To).toHaveLength(1);
    expect(uiMessage!.Cc ?? []).toHaveLength(0);
    expect(uiMessage!.Bcc ?? []).toHaveLength(0);
    expect(uiMessage!.Subject.startsWith('[Тест] ')).toBe(true);
  });
});