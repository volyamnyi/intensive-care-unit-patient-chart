/**
 * Single typed boundary for equipment checklist sheets returned by
 * `GET /equipment-checks`. The wire `items` field is a JSON string in the
 * archive contract; the journal, the print sheet (#529) and the correction
 * flow (#530) must all consume the same parsed shape, so the conversion lives
 * here and nowhere else. A malformed response is rejected as a whole instead
 * of silently dropping rows: an incomplete journal is worse than an honest
 * error.
 */
export type EquipmentCheckKind = 'weekly' | 'extra';

export interface EquipmentSheetItem {
  id: number;
  name: string;
  ok: boolean;
  note: string | null;
}

export interface EquipmentSheet {
  id: string;
  location: string;
  inspector: string;
  kind: EquipmentCheckKind;
  /** Display time from the server, already `DD.MM.YYYY HH:mm` in Europe/Kyiv. */
  time: string;
  revision: number;
  items: EquipmentSheetItem[];
}

export interface EquipmentJournalGroup {
  location: string;
  sheets: EquipmentSheet[];
}

export class EquipmentSheetError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'EquipmentSheetError';
  }
}

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const TIME = /^\d{2}\.\d{2}\.\d{4} \d{2}:\d{2}$/;

function requiredText(value: unknown, field: string): string {
  if (typeof value !== 'string' || value.trim() === '') {
    throw new EquipmentSheetError(`Некоректне поле «${field}»`);
  }
  return value;
}

export function parseSheetItems(raw: unknown): EquipmentSheetItem[] {
  let parsed: unknown = raw;
  if (typeof raw === 'string') {
    try {
      parsed = JSON.parse(raw);
    } catch {
      throw new EquipmentSheetError('Перелік позицій не є JSON');
    }
  }
  if (!Array.isArray(parsed)) {
    throw new EquipmentSheetError('Перелік позицій не є масивом');
  }
  const seen = new Set<number>();
  const items = parsed.map((entry) => {
    if (!entry || typeof entry !== 'object') {
      throw new EquipmentSheetError('Позиція переліку не є об’єктом');
    }
    const item = entry as Record<string, unknown>;
    if (!Number.isInteger(item.id) || (item.id as number) < 0) {
      throw new EquipmentSheetError('Позиція переліку без коректного ID');
    }
    const id = item.id as number;
    if (seen.has(id)) {
      throw new EquipmentSheetError('Повторний ID позиції у листі');
    }
    seen.add(id);
    if (typeof item.ok !== 'boolean') {
      throw new EquipmentSheetError('Позиція переліку без відповіді «так/ні»');
    }
    const note = item.note;
    if (note !== null && note !== undefined && typeof note !== 'string') {
      throw new EquipmentSheetError('Опис несправності не є текстом');
    }
    return {
      id,
      name: requiredText(item.name, 'name'),
      ok: item.ok,
      note: typeof note === 'string' ? note : null,
    };
  });
  return items.sort((left, right) => left.id - right.id);
}

function parseSheet(entry: unknown): EquipmentSheet {
  if (!entry || typeof entry !== 'object') {
    throw new EquipmentSheetError('Перевірка не є об’єктом');
  }
  const row = entry as Record<string, unknown>;
  const id = requiredText(row.id, 'id');
  if (!UUID.test(id)) {
    throw new EquipmentSheetError('Перевірка без коректного UUID');
  }
  if (row.kind !== 'weekly' && row.kind !== 'extra') {
    throw new EquipmentSheetError('Перевірка без коректного виду');
  }
  const time = requiredText(row.time, 'time');
  if (!TIME.test(time)) {
    throw new EquipmentSheetError('Перевірка без коректного часу');
  }
  if (!Number.isInteger(row.revision) || (row.revision as number) < 0) {
    throw new EquipmentSheetError('Перевірка без коректної редакції');
  }
  return {
    id,
    location: requiredText(row.location, 'location'),
    inspector: requiredText(row.inspector, 'inspector'),
    kind: row.kind,
    time,
    revision: row.revision as number,
    items: parseSheetItems(row.items),
  };
}

export function parseHistoryResponse(data: unknown): EquipmentSheet[] {
  if (!Array.isArray(data)) {
    throw new EquipmentSheetError('Журнал не є масивом перевірок');
  }
  return data.map(parseSheet);
}

/** Groups by the historical room name and sorts rooms in Ukrainian order. */
export function groupJournal(sheets: EquipmentSheet[]): EquipmentJournalGroup[] {
  const grouped = new Map<string, EquipmentSheet[]>();
  for (const sheet of sheets) {
    const group = grouped.get(sheet.location);
    if (group) {
      group.push(sheet);
    } else {
      grouped.set(sheet.location, [sheet]);
    }
  }
  return [...grouped.entries()]
    .sort(([left], [right]) => left.localeCompare(right, 'uk', { numeric: true }))
    .map(([location, group]) => ({ location, sheets: group }));
}

/**
 * Keeps the selection by UUID across refreshes; a deleted or filtered-out
 * sheet falls back to the newest remaining one (the server orders newest
 * first).
 */
export function selectedSheet(
  sheets: EquipmentSheet[],
  selectedId: string | null,
): EquipmentSheet | null {
  return sheets.find((sheet) => sheet.id === selectedId) ?? sheets[0] ?? null;
}
