/**
 * Typed boundary for the room inventory and movement feed (#531). The UI and
 * future retirement/report screens share these shapes; malformed responses are
 * rejected as a whole instead of rendering half a list.
 */
export interface InventoryRow {
  room: number;
  location: string;
  id: number | null;
  name: string | null;
}

export interface InventoryItemRow extends InventoryRow {
  id: number;
  name: string;
}

export interface InventoryRetirement {
  id: string;
  item: number;
  name: string;
  source: string;
  replacementId: number | null;
  replacementName: string | null;
  actor: string;
  reason: string;
  time: string;
}

export interface InventoryMovement {
  id: string;
  item: number;
  name: string;
  source: string;
  destination: string;
  sourceId: number;
  destinationId: number;
  canReturn: boolean;
  actor: string;
  reason: string;
  time: string;
}

export class InventoryParseError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'InventoryParseError';
  }
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const TIME = /^\d{2}\.\d{2}\.\d{4} \d{2}:\d{2}$/;

function object(value: unknown): Record<string, unknown> {
  if (!value || typeof value !== 'object') {
    throw new InventoryParseError('Запис інвентаризації не є об’єктом');
  }
  return value as Record<string, unknown>;
}

function text(value: unknown, field: string): string {
  if (typeof value !== 'string' || value.trim() === '') {
    throw new InventoryParseError(`Некоректне поле «${field}»`);
  }
  return value;
}

export function parseInventory(data: unknown): InventoryRow[] {
  if (!Array.isArray(data)) {
    throw new InventoryParseError('Інвентаризація не є масивом');
  }
  return data.map((entry) => {
    const row = object(entry);
    if (!Number.isInteger(row.room) || (row.room as number) < 0) {
      throw new InventoryParseError('Приміщення без коректного ID');
    }
    const id = row.id;
    const name = row.name;
    if (id !== null && (!Number.isInteger(id) || (id as number) < 0)) {
      throw new InventoryParseError('Обладнання без коректного ID');
    }
    if (name !== null && (typeof name !== 'string' || name.trim() === '')) {
      throw new InventoryParseError('Обладнання без коректної назви');
    }
    if ((id === null) !== (name === null)) {
      throw new InventoryParseError('Порожнє приміщення має містити обидва null');
    }
    return {
      room: row.room as number,
      location: text(row.location, 'location'),
      id: id as number | null,
      name: name as string | null,
    };
  });
}

export function parseMovements(data: unknown): InventoryMovement[] {
  if (!Array.isArray(data)) {
    throw new InventoryParseError('Історія переміщень не є масивом');
  }
  const ids = new Set<string>();
  return data.map((entry) => {
    const row = object(entry);
    const id = text(row.id, 'id');
    if (!UUID.test(id)) {
      throw new InventoryParseError('Переміщення без коректного UUID');
    }
    if (ids.has(id)) {
      throw new InventoryParseError('Повторне переміщення в історії');
    }
    ids.add(id);
    if (!Number.isInteger(row.item) || (row.item as number) < 0) {
      throw new InventoryParseError('Переміщення без коректного номера');
    }
    if (!Number.isInteger(row.sourceId) || !Number.isInteger(row.destinationId)
        || (row.sourceId as number) < 0 || (row.destinationId as number) < 0) {
      throw new InventoryParseError('Переміщення без коректних кабінетів');
    }
    if (typeof row.canReturn !== 'boolean') {
      throw new InventoryParseError('Переміщення без коректного canReturn');
    }
    const time = text(row.time, 'time');
    if (!TIME.test(time)) {
      throw new InventoryParseError('Переміщення без коректного часу');
    }
    return {
      id,
      item: row.item as number,
      name: text(row.name, 'name'),
      source: text(row.source, 'source'),
      destination: text(row.destination, 'destination'),
      sourceId: row.sourceId as number,
      destinationId: row.destinationId as number,
      canReturn: row.canReturn,
      actor: text(row.actor, 'actor'),
      reason: text(row.reason, 'reason'),
      time,
    };
  });
}

export function parseRetirements(data: unknown): InventoryRetirement[] {
  if (!Array.isArray(data)) {
    throw new InventoryParseError('Історія замін не є масивом');
  }
  const ids = new Set<string>();
  return data.map((entry) => {
    const row = object(entry);
    const id = text(row.id, 'id');
    if (!UUID.test(id)) {
      throw new InventoryParseError('Виведення без коректного UUID');
    }
    if (ids.has(id)) {
      throw new InventoryParseError('Повторне виведення в історії');
    }
    ids.add(id);
    if (!Number.isInteger(row.item) || (row.item as number) < 0) {
      throw new InventoryParseError('Виведення без коректного номера');
    }
    const replacementId = row.replacementId;
    const replacementName = row.replacementName;
    if (replacementId !== null
        && (!Number.isInteger(replacementId) || (replacementId as number) < 0)) {
      throw new InventoryParseError('Заміна без коректного ID');
    }
    if (replacementName !== null
        && (typeof replacementName !== 'string' || replacementName.trim() === '')) {
      throw new InventoryParseError('Заміна без коректної назви');
    }
    if ((replacementId === null) !== (replacementName === null)) {
      throw new InventoryParseError('Заміна має містити і ID, і назву');
    }
    const time = text(row.time, 'time');
    if (!TIME.test(time)) {
      throw new InventoryParseError('Виведення без коректного часу');
    }
    return {
      id,
      item: row.item as number,
      name: text(row.name, 'name'),
      source: text(row.source, 'source'),
      replacementId: replacementId as number | null,
      replacementName: replacementName as string | null,
      actor: text(row.actor, 'actor'),
      reason: text(row.reason, 'reason'),
      time,
    };
  });
}

export function filterRetirements(
  rows: InventoryRetirement[],
  search: string,
): InventoryRetirement[] {
  const term = search.trim().toLocaleLowerCase('uk');
  if (term === '') {
    return rows;
  }
  return rows.filter((row) =>
    [row.name, String(row.item), row.source, row.replacementName ?? '',
      row.replacementId === null ? '' : String(row.replacementId)]
      .some((value) => value.toLocaleLowerCase('uk').includes(term)),
  );
}

export function inventoryRooms(
  rows: InventoryRow[],
): Array<{ room: number; location: string }> {
  const rooms = new Map<number, string>();
  for (const row of rows) {
    if (!rooms.has(row.room)) {
      rooms.set(row.room, row.location);
    }
  }
  return [...rooms.entries()].map(([room, location]) => ({ room, location }));
}

export function inventoryItems(rows: InventoryRow[], room: number): InventoryItemRow[] {
  return rows.filter(
    (row): row is InventoryItemRow =>
      row.room === room && row.id !== null && row.name !== null,
  );
}

export function filterMovements(
  rows: InventoryMovement[],
  search: string,
): InventoryMovement[] {
  const term = search.trim().toLocaleLowerCase('uk');
  if (term === '') {
    return rows;
  }
  return rows.filter((row) =>
    [row.name, String(row.item), row.source, row.destination]
      .some((value) => value.toLocaleLowerCase('uk').includes(term)),
  );
}