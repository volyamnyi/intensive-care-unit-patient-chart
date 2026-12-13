/**
 * Typed manager-report boundary (#534). The report has three independent slices
 * (current state, period faults, weekly plan); parsing keeps them separate and
 * rejects malformed rows instead of rendering half a report.
 */
export interface ReportItem {
  id: number;
  name: string;
  active: boolean;
  room: string;
  ok: boolean | null;
  note: string | null;
  checked: string | null;
  since: string | null;
  faults: number;
}

export interface ReportPlan {
  day: string;
  room: string;
  done: boolean;
  late: boolean | null;
  checked: string | null;
  today: boolean;
}

export interface ReportData {
  items: ReportItem[];
  mondays: ReportPlan[];
}

export interface ReportObservation {
  ok: boolean | null;
  note: string | null;
  room: string;
  inspector: string;
  time: string;
}

export type ReportFilter = 'broken' | 'unknown' | 'all' | 'faults';

export interface ReportTotals {
  broken: number;
  faults: number;
  late: number;
  missed: number;
}

export class ReportParseError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'ReportParseError';
  }
}

const TIME = /^\d{2}\.\d{2}\.\d{4} \d{2}:\d{2}$/;
const DAY = /^\d{2}\.\d{2}\.\d{4}$/;

function object(value: unknown): Record<string, unknown> {
  if (!value || typeof value !== 'object') {
    throw new ReportParseError('Запис звіту не є об’єктом');
  }
  return value as Record<string, unknown>;
}

function text(value: unknown, field: string): string {
  if (typeof value !== 'string' || value.trim() === '') {
    throw new ReportParseError(`Некоректне поле «${field}»`);
  }
  return value;
}

function nullableTime(value: unknown, field: string): string | null {
  if (value === null || value === undefined) {
    return null;
  }
  if (typeof value !== 'string' || !TIME.test(value)) {
    throw new ReportParseError(`Некоректний час «${field}»`);
  }
  return value;
}

function nullableBoolean(value: unknown, field: string): boolean | null {
  if (value === null || value === undefined) {
    return null;
  }
  if (typeof value !== 'boolean') {
    throw new ReportParseError(`Некоректне поле «${field}»`);
  }
  return value;
}

export function parseReport(data: unknown): ReportData {
  if (!data || typeof data !== 'object') {
    throw new ReportParseError('Звіт не є об’єктом');
  }
  const row = data as Record<string, unknown>;
  if (!Array.isArray(row.items) || !Array.isArray(row.mondays)) {
    throw new ReportParseError('Звіт не містить items/mondays');
  }
  const items = row.items.map((entry) => {
    const item = object(entry);
    if (!Number.isInteger(item.id) || (item.id as number) < 0) {
      throw new ReportParseError('Обладнання без коректного ID');
    }
    if (typeof item.active !== 'boolean') {
      throw new ReportParseError('Обладнання без active');
    }
    if (!Number.isInteger(item.faults) || (item.faults as number) < 0) {
      throw new ReportParseError('Обладнання без коректної кількості поломок');
    }
    const note = item.note;
    if (note !== null && note !== undefined && typeof note !== 'string') {
      throw new ReportParseError('Опис поломки не є текстом');
    }
    return {
      id: item.id as number,
      name: text(item.name, 'name'),
      active: item.active,
      room: text(item.room, 'room'),
      ok: nullableBoolean(item.ok, 'ok'),
      note: typeof note === 'string' ? note : null,
      checked: nullableTime(item.checked, 'checked'),
      since: nullableTime(item.since, 'since'),
      faults: item.faults as number,
    };
  });
  const mondays = row.mondays.map((entry) => {
    const plan = object(entry);
    const day = text(plan.day, 'day');
    if (!DAY.test(day)) {
      throw new ReportParseError('Планова дата має бути DD.MM.YYYY');
    }
    if (typeof plan.done !== 'boolean' || typeof plan.today !== 'boolean') {
      throw new ReportParseError('План без коректних done/today');
    }
    return {
      day,
      room: text(plan.room, 'room'),
      done: plan.done,
      late: nullableBoolean(plan.late, 'late'),
      checked: nullableTime(plan.checked, 'checked'),
      today: plan.today,
    };
  });
  return { items, mondays };
}

export function parseTimeline(data: unknown): ReportObservation[] {
  if (!Array.isArray(data)) {
    throw new ReportParseError('Історія стану не є масивом');
  }
  return data.map((entry) => {
    const row = object(entry);
    const note = row.note;
    if (note !== null && note !== undefined && typeof note !== 'string') {
      throw new ReportParseError('Опис історії не є текстом');
    }
    const time = text(row.time, 'time');
    if (!TIME.test(time)) {
      throw new ReportParseError('Історія без коректного часу');
    }
    return {
      ok: nullableBoolean(row.ok, 'ok'),
      note: typeof note === 'string' ? note : null,
      room: text(row.room, 'room'),
      inspector: text(row.inspector, 'inspector'),
      time,
    };
  });
}

export function filterReportItems(
  items: ReportItem[],
  filter: ReportFilter,
  query: string,
): ReportItem[] {
  const term = query.trim().toLocaleLowerCase('uk');
  return items.filter((item) => {
    const matchesFilter =
      filter === 'faults'
        ? item.faults > 0
        : item.active
          && (filter === 'all'
            || (filter === 'broken' ? item.ok === false : item.ok === null));
    return matchesFilter
      && [item.name, item.room, String(item.id)]
        .some((value) => value.toLocaleLowerCase('uk').includes(term));
  });
}

export function reportTotals(items: ReportItem[], mondays: ReportPlan[]): ReportTotals {
  return {
    broken: items.filter((item) => item.active && item.ok === false).length,
    faults: items.reduce((total, item) => total + item.faults, 0),
    late: mondays.filter((plan) => plan.late === true).length,
    missed: mondays.filter((plan) => !plan.done && !plan.today).length,
  };
}

export function groupReportPlan(
  mondays: ReportPlan[],
): Array<{ day: string; rooms: ReportPlan[] }> {
  const groups = new Map<string, ReportPlan[]>();
  for (const plan of mondays) {
    const group = groups.get(plan.day);
    if (group) {
      group.push(plan);
    } else {
      groups.set(plan.day, [plan]);
    }
  }
  return [...groups.entries()].map(([day, rooms]) => ({ day, rooms }));
}

export function reportStatus(item: Pick<ReportItem, 'active' | 'ok'>): string {
  if (!item.active) {
    return 'Виведено з експлуатації';
  }
  if (item.ok === null) {
    return 'Ще не перевірено';
  }
  return item.ok ? 'Справне' : 'Несправне';
}