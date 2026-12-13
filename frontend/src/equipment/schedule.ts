/**
 * Typed boundary and Kyiv formatting for the #533 schedule. The server sends
 * ISO dates and an ISO offset reminder; the browser timezone must not change
 * what "за Києвом" means.
 */
export interface EquipmentSchedule {
  reminderTime: string;
  revision: number;
  checkDay: number;
  reminderDay: number;
  nextCheck: string;
  reminderFor: string;
  nextReminder: string;
}

export class ScheduleParseError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'ScheduleParseError';
  }
}

const TIME = /^(?:[01]\d|2[0-3]):[0-5]\d$/;
const DATE = /^\d{4}-\d{2}-\d{2}$/;
const OFFSET_DATE_TIME = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2})?(?:[+-]\d{2}:\d{2}|Z)$/;

function validIsoDate(value: string, field: string): string {
  if (!DATE.test(value)) {
    throw new ScheduleParseError(`Поле «${field}» має бути ISO-датою`);
  }
  const [year, month, dayOfMonth] = value.split('-').map(Number);
  const parsed = new Date(Date.UTC(year, month - 1, dayOfMonth));
  if (parsed.getUTCFullYear() !== year
      || parsed.getUTCMonth() !== month - 1
      || parsed.getUTCDate() !== dayOfMonth) {
    throw new ScheduleParseError(`Поле «${field}» має коректну ISO-дату`);
  }
  return value;
}

function text(value: unknown, field: string): string {
  if (typeof value !== 'string' || value.trim() === '') {
    throw new ScheduleParseError(`Некоректне поле «${field}»`);
  }
  return value;
}

function day(value: unknown): number {
  if (!Number.isInteger(value) || (value as number) < 1 || (value as number) > 7) {
    throw new ScheduleParseError('День тижня має бути 1–7');
  }
  return value as number;
}

export function parseSchedule(data: unknown): EquipmentSchedule {
  if (!data || typeof data !== 'object') {
    throw new ScheduleParseError('Графік не є об’єктом');
  }
  const row = data as Record<string, unknown>;
  const reminderTime = text(row.reminderTime, 'reminderTime');
  if (!TIME.test(reminderTime)) {
    throw new ScheduleParseError('Час має бути у форматі HH:mm');
  }
  if (!Number.isInteger(row.revision) || (row.revision as number) < 0) {
    throw new ScheduleParseError('Ревізія графіка некоректна');
  }
  const nextCheck = validIsoDate(text(row.nextCheck, 'nextCheck'), 'nextCheck');
  const reminderFor = validIsoDate(text(row.reminderFor, 'reminderFor'), 'reminderFor');
  const nextReminder = text(row.nextReminder, 'nextReminder');
  if (!OFFSET_DATE_TIME.test(nextReminder)
      || Number.isNaN(new Date(nextReminder).getTime())) {
    throw new ScheduleParseError('Нагадування має ISO-дату зі зсувом');
  }
  return {
    reminderTime,
    revision: row.revision as number,
    checkDay: day(row.checkDay),
    reminderDay: day(row.reminderDay),
    nextCheck,
    reminderFor,
    nextReminder,
  };
}

export function formatScheduleDate(iso: string): string {
  validIsoDate(iso, 'date');
  const [year, month, dayOfMonth] = iso.split('-');
  return `${dayOfMonth}.${month}.${year}`;
}

export function formatKyivReminder(iso: string): string {
  if (!OFFSET_DATE_TIME.test(iso) || Number.isNaN(new Date(iso).getTime())) {
    throw new ScheduleParseError('Нагадування має ISO-дату зі зсувом');
  }
  return new Intl.DateTimeFormat('uk-UA', {
    timeZone: 'Europe/Kyiv',
    weekday: 'long',
    day: '2-digit',
    month: 'long',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  }).format(new Date(iso));
}

export const WEEKDAYS = [
  'Понеділок',
  'Вівторок',
  'Середа',
  'Четвер',
  'П’ятниця',
  'Субота',
  'Неділя',
] as const;

export function weekdayName(day: number): string {
  return WEEKDAYS[day - 1] ?? '';
}