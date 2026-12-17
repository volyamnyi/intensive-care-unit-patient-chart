import { describe, expect, it } from 'vitest';
import {
  InventoryParseError,
  filterMovements,
  filterRetirements,
  inventoryItems,
  inventoryRooms,
  parseInventory,
  parseMovements,
  parseRetirements,
  type InventoryMovement,
  type InventoryRetirement,
} from './inventory';

const ID = '53100000-0000-4000-8000-000000000001';

function movement(overrides: Partial<InventoryMovement> = {}): InventoryMovement {
  return {
    id: ID,
    item: 101,
    name: 'Апарат',
    source: 'Кабінет A',
    destination: 'Кабінет B',
    sourceId: 997,
    destinationId: 998,
    canReturn: true,
    actor: 'Керівник',
    reason: 'Переміщення',
    time: '10.12.2026 09:00',
    ...overrides,
  };
}

describe('parseInventory', () => {
  it('keeps an empty room with null item fields and active rows', () => {
    const rows = parseInventory([
      { room: 1, location: 'Кабінет 1', id: null, name: null },
      { room: 2, location: 'Кабінет 2', id: 101, name: 'Апарат' },
    ]);
    expect(rows[0]).toEqual({ room: 1, location: 'Кабінет 1', id: null, name: null });
    expect(rows[1].id).toBe(101);
  });

  it.each([
    ['not an array', {}],
    ['bad room', [{ room: -1, location: 'A', id: null, name: null }]],
    ['blank location', [{ room: 1, location: ' ', id: null, name: null }]],
    ['id without name', [{ room: 1, location: 'A', id: 101, name: null }]],
    ['name without id', [{ room: 1, location: 'A', id: null, name: 'Апарат' }]],
    ['negative id', [{ room: 1, location: 'A', id: -1, name: 'Апарат' }]],
  ])('rejects %s', (_label, raw) => {
    expect(() => parseInventory(raw)).toThrow(InventoryParseError);
  });
});

describe('parseMovements', () => {
  it('parses a valid movement row', () => {
    const [row] = parseMovements([movement()]);
    expect(row).toEqual(movement());
  });

  it.each([
    ['not an array', {}],
    ['bad UUID', [{ ...movement(), id: 'not-a-uuid' }]],
    ['duplicate UUID', [movement(), movement()]],
    ['bad time', [{ ...movement(), time: '2026-12-10' }]],
    ['bad canReturn', [{ ...movement(), canReturn: 'yes' }]],
    ['bad source id', [{ ...movement(), sourceId: -1 }]],
    ['blank actor', [{ ...movement(), actor: ' ' }]],
  ])('rejects %s', (_label, raw) => {
    expect(() => parseMovements(raw)).toThrow(InventoryParseError);
  });
});

describe('parseRetirements', () => {
  const retirement: InventoryRetirement = {
    id: ID,
    item: 101,
    name: 'Старий апарат',
    source: 'Кабінет A',
    replacementId: 202,
    replacementName: 'Новий апарат',
    actor: 'Керівник',
    reason: 'Замінено',
    time: '10.12.2026 09:00',
  };

  it('parses replacement and retirement-without-replacement rows', () => {
    const rows = parseRetirements([
      retirement,
      { ...retirement, id: '53100000-0000-4000-8000-000000000002',
        replacementId: null, replacementName: null },
    ]);
    expect(rows[0].replacementId).toBe(202);
    expect(rows[1].replacementId).toBeNull();
  });

  it.each([
    ['not an array', {}],
    ['bad UUID', [{ ...retirement, id: 'not-a-uuid' }]],
    ['duplicate UUID', [retirement, retirement]],
    ['id without name', [{ ...retirement, replacementName: null }]],
    ['name without id', [{ ...retirement, replacementId: null }]],
    ['blank actor', [{ ...retirement, actor: ' ' }]],
    ['bad time', [{ ...retirement, time: '2026-12-10' }]],
  ])('rejects %s', (_label, raw) => {
    expect(() => parseRetirements(raw)).toThrow(InventoryParseError);
  });

  it('filters by old/new name, both ids and the room', () => {
    const rows = parseRetirements([
      retirement,
      { ...retirement, id: '53100000-0000-4000-8000-000000000002',
        item: 303, name: 'Інший', replacementId: null, replacementName: null,
        source: 'Кабінет B' },
    ]);
    expect(filterRetirements(rows, 'старий')).toEqual([rows[0]]);
    expect(filterRetirements(rows, 'новий')).toEqual([rows[0]]);
    expect(filterRetirements(rows, '101')).toEqual([rows[0]]);
    expect(filterRetirements(rows, '202')).toEqual([rows[0]]);
    expect(filterRetirements(rows, 'кабінет b')).toEqual([rows[1]]);
    expect(filterRetirements(rows, '')).toEqual(rows);
    expect(filterRetirements(rows, 'невідомо')).toEqual([]);
  });
});

describe('inventory views', () => {
  it('deduplicates rooms and returns only active items of one room', () => {
    const rows = parseInventory([
      { room: 1, location: 'Кабінет 1', id: 101, name: 'Апарат 1' },
      { room: 1, location: 'Кабінет 1', id: 102, name: 'Апарат 2' },
      { room: 2, location: 'Кабінет 2', id: null, name: null },
    ]);
    expect(inventoryRooms(rows)).toEqual([
      { room: 1, location: 'Кабінет 1' },
      { room: 2, location: 'Кабінет 2' },
    ]);
    expect(inventoryItems(rows, 1).map((row) => row.id)).toEqual([101, 102]);
    expect(inventoryItems(rows, 2)).toEqual([]);
  });
});

describe('filterMovements', () => {
  const rows = [
    movement(),
    movement({
      id: '53100000-0000-4000-8000-000000000002',
      item: 202,
      name: 'Кушетка',
      source: 'Кабінет C',
      destination: 'Кабінет D',
      sourceId: 996,
      destinationId: 999,
    }),
  ];

  it('searches by name, number and both rooms, case-insensitively', () => {
    expect(filterMovements(rows, 'апарат')).toEqual([rows[0]]);
    expect(filterMovements(rows, '202')).toEqual([rows[1]]);
    expect(filterMovements(rows, 'кабінет a')).toEqual([rows[0]]);
    expect(filterMovements(rows, 'кабінет d')).toEqual([rows[1]]);
    expect(filterMovements(rows, '')).toEqual(rows);
    expect(filterMovements(rows, 'невідомо')).toEqual([]);
  });
});