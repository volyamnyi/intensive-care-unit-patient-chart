import { expect, test, type APIRequestContext } from '@playwright/test';
import {
  completeCurrentStepViaApi,
  createInstanceForTemplate,
} from '../../helpers/prosthetics-flow';
import { testUser } from '../../helpers/test-users';

/**
 * #466 ([6/6]) — end-to-end acceptance pass for TP-UL-02.
 *
 * Drives a fresh prosthetist-owned instance through all 24 steps of the
 * TP-UL-02 route (template activated by prosth/040-activate-ul02.sql) and
 * asserts the instance reaches COMPLETED with no active execution.
 *
 * Runs under the serial `prosthetics-chromium` project.
 */
const BASE = 'http://localhost:8085/api/prosthesis-manufacturing';
const AUTH = 'http://localhost:8085/api/auth/login';

async function login(request: APIRequestContext): Promise<string> {
  const res = await request.post(AUTH, { data: { login: testUser(7).login, password: testUser(7).password } });
  if (!res.ok()) throw new Error(`Login failed: HTTP ${res.status()}`);
  return (await res.json()).token;
}

test.describe('TP-UL-02 full acceptance pass', () => {
  test('drives all 24 steps to COMPLETED', async ({ request }) => {
    const instanceId = await createInstanceForTemplate(request, 'TP-UL-02');
    const token = await login(request);
    const headers = { Authorization: `Bearer ${token}` };

    for (let i = 0; i < 40; i++) {
      const inst = await (await request.get(`${BASE}/instances/${instanceId}`, { headers })).json();
      if (inst.status === 'COMPLETED') break;
      if (!inst.currentExecutionId) throw new Error('No active execution at step ' + (i + 1));
      await completeCurrentStepViaApi(request, instanceId);
    }

    const final = await (await request.get(`${BASE}/instances/${instanceId}`, { headers })).json();
    expect(final.status).toBe('COMPLETED');
    expect(final.currentExecutionId ?? null).toBeNull();
  });
});