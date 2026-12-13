import { describe, expect, it } from 'vitest';
import {
  ReportParseError,
  filterReportItems,
  groupReportPlan,
  parseReport,
  parseTimeline,
  reportStatus,
  reportTotals,
  type ReportItem,
  type ReportPlan,
} from './report';

function item(overrides: Partial<ReportItem> = {}): ReportItem {
  return {
    id: 1,
    name: 'Апарат',
    active: true,
    room: 'Кабінет A',
    ok: true,
    note: null,
    checked: '10.12.2026 09:00',
    since: '10.12.2026 09:00',
    faults: 0,
    ...overrides,
  };
}

function plan(overrides: Partial<ReportPlan> = {}): ReportPlan {
  return {
    day: '06.12.2026',
    room: 'Кабінет A',
    done: true,
    late: false,
    checked: '06.12.2026 09:00',
    today: false,
    ...overrides,
  };
}

const controlItems = [
  item({ id: 1, ok: false, faults: 2 }),
  item({ id: 2, ok: null, checked: null, since: null }),
  item({ id: 3, active: false, ok: false, faults: 1 }),
];
const controlPlan = [
  plan({ room: 'A', late: true }),
  plan({ room: 'B', done: false, late: null, checked: null }),
  plan({ room: 'C', done: false, late: null, checked: null }),
  plan({ room: 'D', done: false, late: null, checked: null, today: true }),
];

describe('parseReport', () => {
  it('parses items and plans', () => {
    const report = parseReport({
      items: [item()],
      mondays: [plan()],
    });
    expect(report.items).toHaveLength(1);
    expect(report.mondays[0].day).toBe('06.12.2026');
  });

  it.each([
    ['not an object', 'x'],
    ['items missing', { mondays: [] }],
    ['bad item id', { items: [item({ id: -1 })], mondays: [] }],
    ['bad faults', { items: [{ ...item(), faults: -1 }], mondays: [] }],
    ['bad checked', { items: [item({ checked: '2026-12-10' })], mondays: [] }],
    ['bad plan day', { items: [], mondays: [plan({ day: '2026-12-06' })] }],
    ['bad plan late', { items: [], mondays: [{ ...plan(), late: 'yes' }] }],
  ])('rejects %s', (_label, raw) => {
    expect(() => parseReport(raw)).toThrow(ReportParseError);
  });
});

describe('parseTimeline', () => {
  it('parses observations and rejects malformed times', () => {
    expect(parseTimeline([{
      ok: false,
      note: 'Не тримає',
      room: 'Кабінет A',
      inspector: 'Керівник',
      time: '10.12.2026 09:00',
    }])).toHaveLength(1);
    expect(() => parseTimeline([{ ok: true, time: '2026-12-10' }]))
      .toThrow(ReportParseError);
  });
});

describe('reportTotals', () => {
  it('reproduces the control example 1 / 3 / 1 / 2', () => {
    expect(reportTotals(controlItems, controlPlan)).toEqual({
      broken: 1,
      faults: 3,
      late: 1,
      missed: 2,
    });
  });

  it('does not count the current day as missed and counts retired faults', () => {
    expect(reportTotals([item({ active: false, faults: 5 })], [plan({ done: false, today: true })]))
      .toEqual({ broken: 0, faults: 5, late: 0, missed: 0 });
  });
});

describe('filterReportItems', () => {
  const items = [
    item({ id: 1, name: 'Апарат', room: 'Кабінет A', ok: false, faults: 1 }),
    item({ id: 2, name: 'Кушетка', room: 'Кабінет B', ok: null, checked: null, since: null }),
    item({ id: 3, name: 'Справний', room: 'Кабінет C', ok: true }),
    item({ id: 4, name: 'Виведений', room: 'Кабінет D', active: false, ok: false, faults: 1 }),
  ];

  it('applies the four filters and the search without changing totals', () => {
    expect(filterReportItems(items, 'broken', '').map((row) => row.id)).toEqual([1]);
    expect(filterReportItems(items, 'unknown', '').map((row) => row.id)).toEqual([2]);
    expect(filterReportItems(items, 'all', '').map((row) => row.id)).toEqual([1, 2, 3]);
    expect(filterReportItems(items, 'faults', '').map((row) => row.id)).toEqual([1, 4]);
    expect(filterReportItems(items, 'all', 'кушетка').map((row) => row.id)).toEqual([2]);
    expect(filterReportItems(items, 'all', 'кабінет d')).toEqual([]);
    expect(filterReportItems(items, 'faults', '4').map((row) => row.id)).toEqual([4]);
    expect(reportTotals(items, [])).toEqual({ broken: 1, faults: 2, late: 0, missed: 0 });
  });
});

describe('groupReportPlan', () => {
  it('groups rooms by day in server order', () => {
    const groups = groupReportPlan([
      plan({ day: '06.12.2026', room: 'A' }),
      plan({ day: '06.12.2026', room: 'B' }),
      plan({ day: '13.12.2026', room: 'C' }),
    ]);
    expect(groups.map((group) => group.day)).toEqual(['06.12.2026', '13.12.2026']);
    expect(groups[0].rooms).toHaveLength(2);
  });
});

describe('reportStatus', () => {
  it('labels active, unknown and retired states', () => {
    expect(reportStatus({ active: true, ok: true })).toBe('Справне');
    expect(reportStatus({ active: true, ok: false })).toBe('Несправне');
    expect(reportStatus({ active: true, ok: null })).toBe('Ще не перевірено');
    expect(reportStatus({ active: false, ok: false })).toBe('Виведено з експлуатації');
  });
});