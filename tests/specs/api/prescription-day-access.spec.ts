import { test as base, expect } from '@playwright/test';
import { randomUUID } from 'node:crypto';
import { getToken, openStubMedicationList } from '../../helpers/medication';
import { ensureActualTimeItem, executeDose, planDose } from '../../helpers/actual-time';

// API contract for per-item prescription day endpoints (issue #169):
//   POST   /api/prescriptions/items/{itemId}/days         201  (PRESCRIPTION_CREATE)
//   DELETE /api/prescriptions/items/{itemId}/days/{dayId} 204  (PRESCRIPTION_CREATE)
// Nurses do NOT hold PRESCRIPTION_CREATE → 403 on both endpoints.
// DELETE on a day with completed parts → 422 BUSINESS_RULE.

const API = 'http://localhost:8085/api';

type DayPart = {
  id: string;
  dayId: string;
  dayDate: string;
  period: string;
  isPlanned: boolean;
  isPlannedFinished: boolean;
  isCompleted: boolean;
  isCompletedFinished: boolean;
};

const test = base.extend<{ item: { id: string; part: DayPart; doctor: string } }>({
  item: async ({ request }, use) => {
    const doctor = await getToken(request, 1);
    const list = await openStubMedicationList(request, doctor);
    const { itemId, dayPartId } = await ensureActualTimeItem(request, doctor, list, 'Day-' + randomUUID());
    const headers = { Authorization: 'Bearer ' + doctor };
    try {
      const response = await request.get(API + '/prescriptions/' + list + '/items', { headers });
      await expect(response).toBeOK();
      const items: { id: string; dayParts: DayPart[] }[] = await response.json();
      const part = items.find(i => i.id === itemId)?.dayParts.find(p => p.id === dayPartId);
      if (!part) throw new Error('Missing morning part for new prescription item ' + itemId);
      expect(part.isCompleted).toBe(false);
      await use({ id: itemId, part, doctor });
    } finally {
      await expect(await request.delete(API + '/prescriptions/items/' + itemId, { headers })).toBeOK();
    }
  },
});

test.describe('Prescription-day API access controls', () => {

  test('nurse is rejected (403) on POST /items/{id}/days', async ({ request, item }) => {
    const token = await getToken(request, 3);
    const res = await request.post(`${API}/prescriptions/items/${item.id}/days`, {
      headers: { Authorization: `Bearer ${token}` },
    });
    expect(res.status()).toBe(403);
    const body = await res.json();
    expect(typeof body.code).toBe('string');
    expect(typeof body.message).toBe('string');
    expect(typeof body.correlationId).toBe('string');
  });

  test('nurse is rejected (403) on DELETE /items/{id}/days/{dayId}', async ({ request, item }) => {
    const token = await getToken(request, 3);
    const res = await request.delete(
      `${API}/prescriptions/items/${item.id}/days/${item.part.dayId}`,
      { headers: { Authorization: `Bearer ${token}` } },
    );
    expect(res.status()).toBe(403);
  });

  test('doctor adds a new day (201) — new day has 4 unplanned parts', async ({ request, item }) => {
    const token = item.doctor;
    const res = await request.post(`${API}/prescriptions/items/${item.id}/days`, {
      headers: { Authorization: `Bearer ${token}` },
    });
    expect(res.status()).toBe(201);
    const body = await res.json();
    expect(body.id).toBe(item.id);
    expect(Array.isArray(body.dayParts)).toBeTruthy();
    expect(body.dayParts).toHaveLength(22 * 4);

    // The newly added day is max(dayDate).
    const parts = body.dayParts as DayPart[];
    const addedDate = parts.map(p => p.dayDate).sort().at(-1) as string;
    expect(addedDate).toMatch(/^\d{4}-\d{2}-\d{2}$/);

    const newParts = parts.filter(p => p.dayDate === addedDate);
    expect(newParts).toHaveLength(4);
    expect(new Set(newParts.map(p => p.period))).toEqual(
      new Set(['morning', 'day', 'evening', 'night']),
    );
    const dayIds = new Set(newParts.map(p => p.dayId));
    expect(dayIds.size).toBe(1);
    for (const part of newParts) {
      expect(part.id).toMatch(/^[0-9a-f-]{36}$/);
      expect(part.isPlanned).toBe(false);
      expect(part.isPlannedFinished).toBe(false);
      expect(part.isCompleted).toBe(false);
      expect(part.isCompletedFinished).toBe(false);
    }
  });

  test('doctor is rejected (422) when removing a completed day', async ({ request, item }) => {
    await planDose(request, item.doctor, item.part.id, '1 mg');
    await executeDose(request, await getToken(request, 3), item.part.id, { actualDose: '1 mg' });
    const token = item.doctor;
    const res = await request.delete(
      `${API}/prescriptions/items/${item.id}/days/${item.part.dayId}`,
      { headers: { Authorization: `Bearer ${token}` } },
    );
    expect(res.status()).toBe(422);
    const body = await res.json();
    expect(body.code).toBe('BUSINESS_RULE');
    expect(typeof body.message).toBe('string');
    expect((body.message as string).length).toBeGreaterThan(0);
    expect(typeof body.correlationId).toBe('string');
  });

  test('doctor deletes an open day (204)', async ({ request, item }) => {
    const token = item.doctor;
    const res = await request.delete(
      `${API}/prescriptions/items/${item.id}/days/${item.part.dayId}`,
      { headers: { Authorization: `Bearer ${token}` } },
    );
    expect(res.status()).toBe(204);
  });
});
