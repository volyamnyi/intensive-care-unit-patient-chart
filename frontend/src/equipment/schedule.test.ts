import { describe, expect, it } from 'vitest';
import {
  ScheduleParseError,
  formatKyivReminder,
  formatScheduleDate,
  parseSchedule,
  weekdayName,
} from './schedule';

const schedule = {
  reminderTime: '09:00',
  revision: 3,
  checkDay: 1,
  reminderDay: 2,
  nextCheck: '2026-12-14',
  reminderFor: '2026-12-14',
  nextReminder: '2026-12-15T09:00+02:00',
};

describe('parseSchedule', () => {
  it('parses a valid schedule', () => {
    expect(parseSchedule(schedule)).toEqual(schedule);
  });

  it.each([
    ['not an object', 'x'],
    ['bad time', { ...schedule, reminderTime: '24:00' }],
    ['short time', { ...schedule, reminderTime: '9:00' }],
    ['negative revision', { ...schedule, revision: -1 }],
    ['day zero', { ...schedule, checkDay: 0 }],
    ['day eight', { ...schedule, reminderDay: 8 }],
    ['bad nextCheck', { ...schedule, nextCheck: '14.12.2026' }],
    ['bad reminderFor', { ...schedule, reminderFor: '2026-13-01' }],
    ['reminder without offset', { ...schedule, nextReminder: '2026-12-15T09:00' }],
  ])('rejects %s', (_label, raw) => {
    expect(() => parseSchedule(raw)).toThrow(ScheduleParseError);
  });
});

describe('formatting', () => {
  it('formats ISO dates as DD.MM.YYYY and rejects non-ISO input', () => {
    expect(formatScheduleDate('2026-12-14')).toBe('14.12.2026');
    expect(() => formatScheduleDate('14.12.2026')).toThrow(ScheduleParseError);
  });

  it('formats the reminder in Kyiv regardless of the encoded offset', () => {
    const winter = formatKyivReminder('2026-12-15T07:00:00Z');
    expect(winter).toContain('15 грудня 2026');
    expect(winter).toContain('09:00');
    const summer = formatKyivReminder('2026-07-14T06:00:00Z');
    expect(summer).toContain('14 липня 2026');
    expect(summer).toContain('09:00');
  });

  it('names weekdays 1–7', () => {
    expect(weekdayName(1)).toBe('Понеділок');
    expect(weekdayName(7)).toBe('Неділя');
    expect(weekdayName(0)).toBe('');
  });
});