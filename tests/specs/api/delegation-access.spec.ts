import { expect, test, type APIRequestContext } from '@playwright/test';
import { randomUUID } from 'node:crypto';
import { createInstanceForTemplate } from '../../helpers/prosthetics-flow';
import { login, terminateInstance } from '../../helpers/tp-ll-02-flow';
import { testUser } from '../../helpers/test-users';

const API = 'http://localhost:8085/api';
const BASE = `${API}/prosthesis-manufacturing`;
const auth = (token: string) => ({ Authorization: `Bearer ${token}` });

const GRANTS = {
  delegate: { role: 'PROSTHETIST', permissionCode: 'PROSTHETICS_INSTANCE_DELEGATE' },
  receive: { role: 'PROSTHETIST', permissionCode: 'PROSTHETICS_INSTANCE_RECEIVE' },
  force: { role: 'PROSTHETICS_ADMINISTRATOR', permissionCode: 'PROSTHETICS_INSTANCE_FORCE_DELEGATE' },
};

async function setPermission(
  request: APIRequestContext,
  adminToken: string,
  grant: { role: string; permissionCode: string },
  granted: boolean,
) {
  const res = await request.put(`${API}/admin/permissions`, {
    headers: auth(adminToken),
    data: { ...grant, granted },
  });
  expect(res.ok(), `permission ${grant.permissionCode} -> ${granted}: ${res.status()}`).toBeTruthy();
}

async function currentUserId(request: APIRequestContext, token: string): Promise<number> {
  const res = await request.get(`${API}/users/me`, { headers: auth(token) });
  expect(res.ok(), `users/me: ${res.status()}`).toBeTruthy();
  return (await res.json()).id as number;
}

async function eligibleVersion(
  request: APIRequestContext,
  token: string,
  instanceId: string,
  scope: 'own' | 'all' = 'own',
): Promise<number> {
  const res = await request.get(`${BASE}/delegations/eligible-instances`, {
    headers: auth(token),
    params: { scope, page: 0, size: 100 },
  });
  expect(res.ok(), `eligible ${scope}: ${res.status()}`).toBeTruthy();
  const body = await res.json();
  const found = (body.content as Array<{ id: string; expectedVersion: number }>)
    .find((item) => item.id === instanceId);
  expect(found, `instance ${instanceId} not eligible`).toBeTruthy();
  return found!.expectedVersion;
}

async function offer(
  request: APIRequestContext,
  token: string,
  instanceId: string,
  recipientUserId: number,
  expectedVersion: number,
  options: { reason?: string; force?: boolean; requestKey?: string } = {},
) {
  return request.post(`${BASE}/delegations`, {
    headers: auth(token),
    data: {
      requestKey: options.requestKey ?? randomUUID(),
      recipientUserId,
      items: [{ instanceId, expectedVersion }],
      reason: options.reason,
      force: options.force ?? false,
    },
  });
}

test.describe.configure({ mode: 'serial' });

test.describe('delegation access and lifecycle', () => {
  let adminToken: string;
  let token7: string;
  let token8: string;
  let token9: string;
  let id7: number;
  let id8: number;
  let id9: number;

  test.beforeAll(async ({ request }) => {
    adminToken = await login(request, testUser(6).login, testUser(6).password);
    token7 = await login(request, testUser(7).login, testUser(7).password);
    token8 = await login(request, testUser(8).login, testUser(8).password);
    token9 = await login(request, testUser(9).login, testUser(9).password);
    id7 = await currentUserId(request, token7);
    id8 = await currentUserId(request, token8);
    id9 = await currentUserId(request, token9);
    await setPermission(request, adminToken, GRANTS.delegate, true);
    await setPermission(request, adminToken, GRANTS.receive, true);
    await setPermission(request, adminToken, GRANTS.force, true);
    await setPermission(request, adminToken,
      { role: 'PROSTHETICS_ADMINISTRATOR', permissionCode: 'PROSTHETICS_INSTANCE_RECEIVE' }, true);
  });

  test.afterAll(async ({ request }) => {
    await setPermission(request, adminToken, GRANTS.delegate, false).catch(() => undefined);
    await setPermission(request, adminToken, GRANTS.receive, false).catch(() => undefined);
    await setPermission(request, adminToken, GRANTS.force, false).catch(() => undefined);
    await setPermission(request, adminToken,
      { role: 'PROSTHETICS_ADMINISTRATOR', permissionCode: 'PROSTHETICS_INSTANCE_RECEIVE' }, false)
      .catch(() => undefined);
  });

  test('offer does not transfer; recipient accepts and sees scoped history', async ({ request }) => {
    const instanceId = await createInstanceForTemplate(request, 'TP-UL-01');
    try {
      const version = await eligibleVersion(request, token7, instanceId);
      const offerRes = await offer(request, token7, instanceId, id8, version, {});
      expect(offerRes.status()).toBe(201);
      const pending = await offerRes.json();
      expect(pending.status).toBe('PENDING');

      expect((await request.get(`${BASE}/instances/${instanceId}`, { headers: auth(token7) })).status()).toBe(200);
      expect((await request.get(`${BASE}/instances/${instanceId}`, { headers: auth(token8) })).status()).toBe(404);

      const acceptRes = await request.post(`${BASE}/delegations/${pending.requestId}/accept`, {
        headers: auth(token8),
      });
      expect(acceptRes.status()).toBe(200);
      expect((await acceptRes.json()).status).toBe('ACCEPTED');

      const asRecipient = await request.get(`${BASE}/instances/${instanceId}`, { headers: auth(token8) });
      expect(asRecipient.status()).toBe(200);
      expect((await asRecipient.json()).assignedUserId).toBe(id8);
      expect((await request.get(`${BASE}/instances/${instanceId}`, { headers: auth(token7) })).status()).toBe(404);

      const history = await request.get(`${BASE}/instances/${instanceId}/transfers`, {
        headers: auth(token8),
      });
      expect(history.status()).toBe(200);
      const historyBody = await history.json();
      expect(historyBody.content.some((event: { action: string }) =>
        event.action === 'prosthetics.delegation.accept')).toBeTruthy();
      expect(historyBody.currentUserId).toBe(id8);
    } finally {
      const status = await request.get(`${BASE}/instances/${instanceId}`, { headers: auth(token8) });
      if (status.status() === 200) {
        await terminateInstance(request, auth(token8), instanceId);
      } else {
        await terminateInstance(request, auth(token7), instanceId);
      }
    }
  });

  test('sender without DELEGATE gets 403', async ({ request }) => {
    const instanceId = await createInstanceForTemplate(request, 'TP-UL-01');
    try {
      const version = await eligibleVersion(request, token7, instanceId);
      await setPermission(request, adminToken, GRANTS.delegate, false);
      const denied = await offer(request, token7, instanceId, id8, version, {});
      expect(denied.status()).toBe(403);
    } finally {
      await setPermission(request, adminToken, GRANTS.delegate, true);
      await terminateInstance(request, auth(token7), instanceId);
    }
  });

  test('foreign instance is not disclosed', async ({ request }) => {
    const instanceId = await createInstanceForTemplate(request, 'TP-UL-01');
    try {
      const version = await eligibleVersion(request, token7, instanceId);
      const foreign = await offer(request, token8, instanceId, id7, version, {});
      expect(foreign.status()).toBe(404);
    } finally {
      await terminateInstance(request, auth(token7), instanceId);
    }
  });

  test('terminal instance cannot be delegated', async ({ request }) => {
    const instanceId = await createInstanceForTemplate(request, 'TP-UL-01');
    const version = await eligibleVersion(request, token7, instanceId);
    await terminateInstance(request, auth(token7), instanceId);

    const eligible = await request.get(`${BASE}/delegations/eligible-instances`, {
      headers: auth(token7),
      params: { scope: 'own', page: 0, size: 100 },
    });
    expect(eligible.status()).toBe(200);
    const eligibleBody = await eligible.json();
    expect(eligibleBody.content.some((item: { id: string }) => item.id === instanceId)).toBeFalsy();

    const rejected = await offer(request, token7, instanceId, id8, version, {});
    expect(rejected.status()).toBe(422);
  });

  test('forced transfer requires FORCE_DELEGATE and a reason; recipient accepts', async ({ request }) => {
    const instanceId = await createInstanceForTemplate(request, 'TP-UL-01');
    let pendingId: string | null = null;
    try {
      const version = await eligibleVersion(request, token9, instanceId, 'all');
      const withoutReason = await offer(request, token9, instanceId, id8, version, { force: true });
      expect(withoutReason.status()).toBe(400);

      await setPermission(request, adminToken, GRANTS.force, false);
      const denied = await offer(request, token9, instanceId, id8, version, {
        force: true,
        reason: 'Заміна відповідального',
      });
      expect(denied.status()).toBe(403);
      await setPermission(request, adminToken, GRANTS.force, true);

      const forced = await offer(request, token9, instanceId, id8, version, {
        force: true,
        reason: 'Заміна відповідального',
      });
      expect(forced.status()).toBe(201);
      const pending = await forced.json();
      pendingId = pending.requestId;
      expect(pending.force).toBe(true);

      const outgoing = await request.get(`${BASE}/delegations/outgoing`, {
        headers: auth(token9),
        params: { size: 50 },
      });
      const outgoingBody = await outgoing.json();
      const visible = outgoingBody.content.find((item: { requestId: string }) =>
        item.requestId === pending.requestId);
      expect(visible?.status).toBe('PENDING');

      const ownerVeto = await request.post(`${BASE}/delegations/${pending.requestId}/cancel`, {
        headers: auth(token7),
      });
      expect(ownerVeto.status()).toBe(404);

      const accept = await request.post(`${BASE}/delegations/${pending.requestId}/accept`, {
        headers: auth(token8),
      });
      expect(accept.status()).toBe(200);
      expect((await accept.json()).status).toBe('ACCEPTED');
      const after = await request.get(`${BASE}/instances/${instanceId}`, { headers: auth(token8) });
      expect((await after.json()).assignedUserId).toBe(id8);

      const history = await request.get(`${BASE}/instances/${instanceId}/transfers`, {
        headers: auth(token8),
      });
      const accepted = (await history.json()).content.find(
        (event: { action: string }) => event.action === 'prosthetics.delegation.accept');
      expect(accepted?.actorUserId).toBe(id8);

      await expect.poll(async () => {
        const audit = await request.get(`${API}/audit/events`, {
          headers: auth(adminToken),
          params: {
            action: 'prosthetics.delegation.force',
            targetId: pending.requestId,
            size: 5,
          },
        });
        if (!audit.ok()) return `status ${audit.status()}`;
        const page = await audit.json();
        return page.content?.[0]?.actorLogin ?? '';
      }, { timeout: 15_000 }).toBe(testUser(9).login);
    } finally {
      if (pendingId) {
        await request.post(`${BASE}/delegations/${pendingId}/cancel`, {
          headers: auth(token9),
        }).catch(() => undefined);
      }
      const asRecipient = await request.get(`${BASE}/instances/${instanceId}`, { headers: auth(token8) });
      if (asRecipient.status() === 200) {
        await terminateInstance(request, auth(token8), instanceId);
      } else {
        await terminateInstance(request, auth(token7), instanceId);
      }
    }
  });

  test('after acceptance the old owner cannot write and a team reader sees the new assignee', async ({ request }) => {
    const instanceId = await createInstanceForTemplate(request, 'TP-UL-01');
    try {
      const version = await eligibleVersion(request, token7, instanceId);
      const offerRes = await offer(request, token7, instanceId, id8, version, {});
      expect(offerRes.status()).toBe(201);
      const pending = await offerRes.json();
      const accept = await request.post(`${BASE}/delegations/${pending.requestId}/accept`, {
        headers: auth(token8),
      });
      expect(accept.status()).toBe(200);

      const oldOwnerWrite = await request.post(`${BASE}/instances/${instanceId}/pause`, {
        headers: auth(token7),
        data: { category: 'FAMILY_CIRCUMSTANCES' },
      });
      expect(oldOwnerWrite.status()).toBe(404);

      const teamView = await request.get(`${BASE}/instances/${instanceId}`, { headers: auth(token9) });
      expect(teamView.status()).toBe(200);
      expect((await teamView.json()).assignedUserId).toBe(id8);

      const versionAsAdmin = await eligibleVersion(request, token9, instanceId, 'all');
      await setPermission(request, adminToken, GRANTS.force, false);
      const withoutForce = await offer(request, token9, instanceId, id7, versionAsAdmin, {
        force: true,
        reason: 'Немає права примусової передачі',
      });
      expect(withoutForce.status()).toBe(403);
    } finally {
      await setPermission(request, adminToken, GRANTS.force, true);
      const asRecipient = await request.get(`${BASE}/instances/${instanceId}`, { headers: auth(token8) });
      if (asRecipient.status() === 200) {
        await terminateInstance(request, auth(token8), instanceId);
      } else {
        await terminateInstance(request, auth(token7), instanceId);
      }
    }
  });

  test('accept fails atomically when a batched instance becomes terminal after the offer', async ({ request }) => {
    const first = await createInstanceForTemplate(request, 'TP-UL-01');
    const second = await createInstanceForTemplate(request, 'TP-UL-01');
    try {
      const firstVersion = await eligibleVersion(request, token7, first);
      const secondVersion = await eligibleVersion(request, token7, second);
      const batch = await request.post(`${BASE}/delegations`, {
        headers: auth(token7),
        data: {
          requestKey: randomUUID(),
          recipientUserId: id8,
          items: [
            { instanceId: first, expectedVersion: firstVersion },
            { instanceId: second, expectedVersion: secondVersion },
          ],
        },
      });
      expect(batch.status()).toBe(201);
      const pending = await batch.json();

      await terminateInstance(request, auth(token7), second);

      const accept = await request.post(`${BASE}/delegations/${pending.requestId}/accept`, {
        headers: auth(token8),
      });
      expect(accept.status()).toBe(422);

      const firstAfter = await request.get(`${BASE}/instances/${first}`, { headers: auth(token7) });
      expect(firstAfter.status()).toBe(200);
      expect((await firstAfter.json()).assignedUserId).toBe(id7);

      const outgoing = await request.get(`${BASE}/delegations/outgoing`, {
        headers: auth(token7),
        params: { size: 50 },
      });
      const rejected = (await outgoing.json()).content.find(
        (item: { requestId: string }) => item.requestId === pending.requestId);
      expect(rejected?.status).toBe('INVALID');
    } finally {
      await terminateInstance(request, auth(token7), first);
    }
  });

  test('previous owner cannot cancel a request started by the new owner', async ({ request }) => {
    const instanceId = await createInstanceForTemplate(request, 'TP-UL-01');
    try {
      const version = await eligibleVersion(request, token7, instanceId);
      const first = await offer(request, token7, instanceId, id8, version, {});
      expect(first.status()).toBe(201);
      const firstPending = await first.json();
      const acceptFirst = await request.post(`${BASE}/delegations/${firstPending.requestId}/accept`, {
        headers: auth(token8),
      });
      expect(acceptFirst.status()).toBe(200);

      const versionForSecond = await eligibleVersion(request, token8, instanceId);
      const second = await offer(request, token8, instanceId, id9, versionForSecond, {});
      expect(second.status()).toBe(201);
      const secondPending = await second.json();

      const oldOwnerCancel = await request.post(
        `${BASE}/delegations/${secondPending.requestId}/cancel`,
        { headers: auth(token7) },
      );
      expect(oldOwnerCancel.status()).toBe(404);

      const cancel = await request.post(`${BASE}/delegations/${secondPending.requestId}/cancel`, {
        headers: auth(token8),
      });
      expect(cancel.status()).toBe(200);

      const after = await request.get(`${BASE}/instances/${instanceId}`, { headers: auth(token8) });
      expect((await after.json()).assignedUserId).toBe(id8);
    } finally {
      const asRecipient = await request.get(`${BASE}/instances/${instanceId}`, { headers: auth(token8) });
      if (asRecipient.status() === 200) {
        await terminateInstance(request, auth(token8), instanceId);
      } else {
        await terminateInstance(request, auth(token7), instanceId);
      }
    }
  });

  test('recipient losing RECEIVE invalidates the pending request', async ({ request }) => {
    const instanceId = await createInstanceForTemplate(request, 'TP-UL-01');
    try {
      const version = await eligibleVersion(request, token7, instanceId);
      const offerRes = await offer(request, token7, instanceId, id8, version, {});
      expect(offerRes.status()).toBe(201);
      const pending = await offerRes.json();

      await setPermission(request, adminToken, GRANTS.receive, false);
      const accept = await request.post(`${BASE}/delegations/${pending.requestId}/accept`, {
        headers: auth(token8),
      });
      expect(accept.status(), await accept.text()).toBe(422);

      const after = await request.get(`${BASE}/instances/${instanceId}`, { headers: auth(token7) });
      expect(after.status()).toBe(200);
      expect((await after.json()).assignedUserId).toBe(id7);

      const outgoing = await request.get(`${BASE}/delegations/outgoing`, {
        headers: auth(token7),
        params: { size: 50 },
      });
      const body = await outgoing.json();
      const invalid = body.content.find((item: { requestId: string }) =>
        item.requestId === pending.requestId);
      expect(invalid?.status).toBe('INVALID');
    } finally {
      await setPermission(request, adminToken, GRANTS.receive, true);
      await terminateInstance(request, auth(token7), instanceId);
    }
  });

  test('recipient can decline without transferring ownership', async ({ request }) => {
    const instanceId = await createInstanceForTemplate(request, 'TP-UL-01');
    try {
      const version = await eligibleVersion(request, token7, instanceId);
      const offerRes = await offer(request, token7, instanceId, id8, version, {});
      expect(offerRes.status()).toBe(201);
      const pending = await offerRes.json();

      const decline = await request.post(`${BASE}/delegations/${pending.requestId}/decline`, {
        headers: auth(token8),
      });
      expect(decline.status()).toBe(200);
      expect((await decline.json()).status).toBe('DECLINED');

      const after = await request.get(`${BASE}/instances/${instanceId}`, { headers: auth(token7) });
      expect((await after.json()).assignedUserId).toBe(id7);
    } finally {
      await terminateInstance(request, auth(token7), instanceId);
    }
  });

  test('initiator can cancel a pending request', async ({ request }) => {
    const instanceId = await createInstanceForTemplate(request, 'TP-UL-01');
    try {
      const version = await eligibleVersion(request, token7, instanceId);
      const offerRes = await offer(request, token7, instanceId, id8, version, {});
      expect(offerRes.status()).toBe(201);
      const pending = await offerRes.json();

      const cancel = await request.post(`${BASE}/delegations/${pending.requestId}/cancel`, {
        headers: auth(token7),
      });
      expect(cancel.status()).toBe(200);
      expect((await cancel.json()).status).toBe('CANCELLED');

      const after = await request.get(`${BASE}/instances/${instanceId}`, { headers: auth(token7) });
      expect((await after.json()).assignedUserId).toBe(id7);
    } finally {
      await terminateInstance(request, auth(token7), instanceId);
    }
  });

  test('initial recipient without RECEIVE is rejected', async ({ request }) => {
    const instanceId = await createInstanceForTemplate(request, 'TP-UL-01');
    try {
      const version = await eligibleVersion(request, token7, instanceId);
      await setPermission(request, adminToken, GRANTS.receive, false);
      const rejected = await offer(request, token7, instanceId, id8, version, {});
      expect(rejected.status()).toBe(422);
    } finally {
      await setPermission(request, adminToken, GRANTS.receive, true);
      await terminateInstance(request, auth(token7), instanceId);
    }
  });

  test('concurrent offers leave exactly one pending request', async ({ request }) => {
    const instanceId = await createInstanceForTemplate(request, 'TP-UL-01');
    try {
      const version = await eligibleVersion(request, token7, instanceId);
      const [first, second] = await Promise.all([
        offer(request, token7, instanceId, id8, version, { reason: 'first' }),
        offer(request, token7, instanceId, id8, version, { reason: 'second' }),
      ]);
      const statuses = [first.status(), second.status()].sort((a, b) => a - b);
      expect(statuses).toEqual([201, 409]);
      const winner = first.status() === 201 ? first : second;
      const pending = await winner.json();
      const cancel = await request.post(`${BASE}/delegations/${pending.requestId}/cancel`, {
        headers: auth(token7),
      });
      expect(cancel.status()).toBe(200);
    } finally {
      await terminateInstance(request, auth(token7), instanceId);
    }
  });

  test('recipient without STEP_COMPLETE is neither offered nor accepted', async ({ request }) => {
    const instanceId = await createInstanceForTemplate(request, 'TP-UL-01');
    const stepGrant = { role: 'PROSTHETIST', permissionCode: 'PROSTHETICS_STEP_COMPLETE' };
    try {
      const version = await eligibleVersion(request, token7, instanceId);
      await setPermission(request, adminToken, stepGrant, false);

      const recipients = await request.get(`${BASE}/delegations/recipients`, {
        headers: auth(token7),
        params: { page: 0, size: 50 },
      });
      expect(recipients.status()).toBe(200);
      const recipientIds = (await recipients.json()).content.map((item: { id: number }) => item.id);
      expect(recipientIds).not.toContain(id8);

      const rejected = await offer(request, token7, instanceId, id8, version, {});
      expect(rejected.status()).toBe(422);
    } finally {
      await setPermission(request, adminToken, stepGrant, true);
      await terminateInstance(request, auth(token7), instanceId);
    }
  });

  test('concurrent offers with the same request key return one pending request', async ({ request }) => {
    const instanceId = await createInstanceForTemplate(request, 'TP-UL-01');
    try {
      const version = await eligibleVersion(request, token7, instanceId);
      const requestKey = randomUUID();
      const [first, retry] = await Promise.all([
        offer(request, token7, instanceId, id8, version, { requestKey }),
        offer(request, token7, instanceId, id8, version, { requestKey }),
      ]);
      expect(first.status()).toBe(201);
      expect(retry.status()).toBe(201);
      const firstBody = await first.json();
      const retryBody = await retry.json();
      expect(retryBody.requestId).toBe(firstBody.requestId);

      const outgoing = await request.get(`${BASE}/delegations/outgoing`, {
        headers: auth(token7),
        params: { size: 50 },
      });
      const matches = (await outgoing.json()).content.filter(
        (item: { requestId: string }) => item.requestId === firstBody.requestId);
      expect(matches).toHaveLength(1);

      const cancel = await request.post(`${BASE}/delegations/${firstBody.requestId}/cancel`, {
        headers: auth(token7),
      });
      expect(cancel.status()).toBe(200);
    } finally {
      await terminateInstance(request, auth(token7), instanceId);
    }
  });

  test('concurrent accepts are idempotent', async ({ request }) => {
    const instanceId = await createInstanceForTemplate(request, 'TP-UL-01');
    try {
      const version = await eligibleVersion(request, token7, instanceId);
      const offerRes = await offer(request, token7, instanceId, id8, version, {});
      expect(offerRes.status()).toBe(201);
      const pending = await offerRes.json();
      const [first, second] = await Promise.all([
        request.post(`${BASE}/delegations/${pending.requestId}/accept`, { headers: auth(token8) }),
        request.post(`${BASE}/delegations/${pending.requestId}/accept`, { headers: auth(token8) }),
      ]);
      expect(first.status()).toBe(200);
      expect(second.status()).toBe(200);
      const after = await request.get(`${BASE}/instances/${instanceId}`, { headers: auth(token8) });
      expect((await after.json()).assignedUserId).toBe(id8);
    } finally {
      const asRecipient = await request.get(`${BASE}/instances/${instanceId}`, { headers: auth(token8) });
      if (asRecipient.status() === 200) {
        await terminateInstance(request, auth(token8), instanceId);
      } else {
        await terminateInstance(request, auth(token7), instanceId);
      }
    }
  });

  test('A to B to C keeps the original owner from the chain root', async ({ request }) => {
    const instanceId = await createInstanceForTemplate(request, 'TP-UL-01');
    try {
      const version = await eligibleVersion(request, token7, instanceId);
      const first = await offer(request, token7, instanceId, id8, version, {});
      expect(first.status()).toBe(201);
      const firstPending = await first.json();
      const acceptFirst = await request.post(`${BASE}/delegations/${firstPending.requestId}/accept`, {
        headers: auth(token8),
      });
      expect(acceptFirst.status()).toBe(200);

      const versionForSecond = await eligibleVersion(request, token8, instanceId);
      const second = await offer(request, token8, instanceId, id9, versionForSecond, {});
      expect(second.status()).toBe(201);
      const secondPending = await second.json();
      const acceptSecond = await request.post(`${BASE}/delegations/${secondPending.requestId}/accept`, {
        headers: auth(token9),
      });
      expect(acceptSecond.status()).toBe(200);

      const history = await request.get(`${BASE}/instances/${instanceId}/transfers`, {
        headers: auth(token9),
      });
      expect(history.status()).toBe(200);
      const body = await history.json();
      expect(body.originalUserId).toBe(id7);
      expect(body.currentUserId).toBe(id9);
    } finally {
      const asFinal = await request.get(`${BASE}/instances/${instanceId}`, { headers: auth(token9) });
      if (asFinal.status() === 200) {
        await terminateInstance(request, auth(token9), instanceId);
      } else {
        await terminateInstance(request, auth(token7), instanceId);
      }
    }
  });

  test('batch is all-or-nothing when one instance is terminal', async ({ request }) => {
    const first = await createInstanceForTemplate(request, 'TP-UL-01');
    const second = await createInstanceForTemplate(request, 'TP-UL-01');
    try {
      const firstVersion = await eligibleVersion(request, token7, first);
      const secondVersion = await eligibleVersion(request, token7, second);
      await terminateInstance(request, auth(token7), second);

      const batch = await request.post(`${BASE}/delegations`, {
        headers: auth(token7),
        data: {
          requestKey: randomUUID(),
          recipientUserId: id8,
          items: [
            { instanceId: first, expectedVersion: firstVersion },
            { instanceId: second, expectedVersion: secondVersion },
          ],
        },
      });
      expect(batch.status()).toBe(422);

      const after = await request.get(`${BASE}/instances/${first}`, { headers: auth(token7) });
      expect((await after.json()).assignedUserId).toBe(id7);
    } finally {
      await terminateInstance(request, auth(token7), first);
    }
  });
});
