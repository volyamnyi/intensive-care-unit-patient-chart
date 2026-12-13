import { describe, expect, it } from 'vitest';
import {
  EquipmentSheetError,
  groupJournal,
  parseCorrectionHistory,
  parseHistoryResponse,
  parseSheetItems,
  selectedSheet,
  type EquipmentSheet,
} from './checkSheet';

const ID = '52800000-0000-4000-8000-000000000001';

function sheet(overrides: Partial<EquipmentSheet> = {}): EquipmentSheet {
  return {
    id: ID,
    location: '813 кабінет',
    inspector: 'Інспектор',
    kind: 'weekly',
    time: '10.12.2026 09:00',
    revision: 0,
    items: [{ id: 101, name: 'Апарат', ok: true, note: null }],
    ...overrides,
  };
}

describe('parseSheetItems', () => {
  it('parses the archived JSON string and sorts items by id', () => {
    const items = parseSheetItems(
      '[{"id":102,"name":"Друга","ok":false,"note":"Не працює"},' +
        '{"id":101,"name":"Перша","ok":true,"note":null}]',
    );
    expect(items.map((item) => item.id)).toEqual([101, 102]);
    expect(items[1]).toEqual({ id: 102, name: 'Друга', ok: false, note: 'Не працює' });
  });

  it('accepts an already parsed array for future print/correction reuse', () => {
    expect(parseSheetItems([{ id: 1, name: 'Позиція', ok: true }])).toEqual([
      { id: 1, name: 'Позиція', ok: true, note: null },
    ]);
  });

  it.each([
    ['invalid JSON', '[{"id":'],
    ['not an array', '{"id":1}'],
    ['duplicate id', '[{"id":1,"name":"A","ok":true},{"id":1,"name":"B","ok":true}]'],
    ['missing answer', '[{"id":1,"name":"A"}]'],
    ['blank name', '[{"id":1,"name":" ","ok":true}]'],
    ['text note of wrong type', '[{"id":1,"name":"A","ok":true,"note":5}]'],
  ])('rejects %s', (_label, raw) => {
    expect(() => parseSheetItems(raw)).toThrow(EquipmentSheetError);
  });
});

describe('parseHistoryResponse', () => {
  it('parses a valid journal row and keeps the wire time', () => {
    const [row] = parseHistoryResponse([sheet()]);
    expect(row.time).toBe('10.12.2026 09:00');
    expect(row.items).toHaveLength(1);
  });

  it.each([
    ['not an array', { rows: [] }],
    ['bad UUID', [sheet({ id: 'not-a-uuid' })]],
    ['bad kind', [sheet({ kind: 'monthly' as never })]],
    ['bad time', [sheet({ time: '2026-12-10 09:00' })]],
    ['negative revision', [sheet({ revision: -1 })]],
    ['blank location', [sheet({ location: ' ' })]],
    ['malformed items', [{ ...sheet(), items: '[{"id":' }]],
  ])('rejects %s as a whole', (_label, raw) => {
    expect(() => parseHistoryResponse(raw)).toThrow(EquipmentSheetError);
  });
});

describe('groupJournal', () => {
  it('groups by the historical location and sorts rooms numerically in Ukrainian', () => {
    const groups = groupJournal([
      sheet({ id: '52800000-0000-4000-8000-000000000003', location: 'Кабінет 10' }),
      sheet({ id: '52800000-0000-4000-8000-000000000002', location: '713 кабінет' }),
      sheet({ id: '52800000-0000-4000-8000-000000000001', location: 'Кабінет 2' }),
      sheet({ id: '52800000-0000-4000-8000-000000000004', location: '713 кабінет' }),
    ]);
    expect(groups.map((group) => group.location)).toEqual([
      '713 кабінет',
      'Кабінет 2',
      'Кабінет 10',
    ]);
    expect(groups[0].sheets).toHaveLength(2);
  });
});

describe('parseCorrectionHistory', () => {
  const entry = {
    revision: 2,
    name: 'Апарат',
    item: 101,
    wasOk: true,
    wasNote: null,
    ok: false,
    note: 'Не тримає',
    reason: 'Після ремонту',
    actor: 'Адміністратор',
    time: '10.12.2026 09:00',
  };

  it('parses a valid descending history', () => {
    const rows = parseCorrectionHistory([
      entry,
      { ...entry, revision: 1, ok: true, note: null, reason: 'Перша' },
    ]);
    expect(rows.map((row) => row.revision)).toEqual([2, 1]);
    expect(rows[0].note).toBe('Не тримає');
    expect(rows[1].note).toBeNull();
  });

  it.each([
    ['not an array', {}],
    ['zero revision', [{ ...entry, revision: 0 }]],
    ['duplicate revision', [entry, { ...entry }]],
    ['bad time', [{ ...entry, time: '2026-12-10' }]],
    ['missing actor', [{ ...entry, actor: ' ' }]],
    ['bad answer', [{ ...entry, ok: 'yes' }]],
    ['bad note', [{ ...entry, note: 5 }]],
  ])('rejects %s', (_label, raw) => {
    expect(() => parseCorrectionHistory(raw)).toThrow(EquipmentSheetError);
  });
});

describe('selectedSheet', () => {
  it('keeps the selection by UUID across refreshes and falls back to the newest', () => {
    const newest = sheet({ id: '52800000-0000-4000-8000-00000000000a' });
    const older = sheet({ id: '52800000-0000-4000-8000-00000000000b' });
    expect(selectedSheet([newest, older], older.id)?.id).toBe(older.id);
    expect(selectedSheet([newest, older], 'missing')?.id).toBe(newest.id);
    expect(selectedSheet([], older.id)).toBeNull();
  });
});