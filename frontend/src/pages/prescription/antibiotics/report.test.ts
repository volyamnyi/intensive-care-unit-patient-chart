import { describe, expect, it } from 'vitest';
import { unzipSync, strFromU8 } from 'fflate';
import type { PrescriptionList, AntibioticPlanCell as PlanCell } from '@/types/medication';
import { admissions, buildReport } from './report';
import { workbook } from './excel';

function cell(day: number, fields: Partial<PlanCell> = {}): PlanCell {
  const iso = '2026-12-' + String(day).padStart(2, '0');
  return {
    day: iso, listId: 'list', itemId: 'a', partId: [fields.itemId ?? 'a', day, fields.period ?? 'morning'].join('-'),
    medicine: 'A', dose: '1 g', method: 'Пероральний', period: 'morning', closed: true,
    executionId: null, administeredDay: null, actualDose: null, cancelled: false, regime: null,
    ...fields,
  };
}
const range = { from: '2026-12-02', to: '2026-12-03' };
const rows = (...cells: PlanCell[]) => buildReport(cells).rows;

describe('Датовані режими антибіотикотерапії', () => {
  it('counts consecutive calendar days once per stable regimen, ignoring input order', () => {
    expect(rows(cell(2), cell(1), cell(1))).toMatchObject([{ days: 2, given: null }]);
  });
  it('splits dose changes including a return to the original dose', () => {
    expect(rows(cell(1), cell(2, { dose: '2 g' }), cell(3)).map(r => r.dose)).toEqual(['1 g', '2 g', '1 g']);
  });
  it('distinguishes a changed frequency from a shift with the same frequency', () => {
    expect(rows(cell(1), cell(2), cell(2, { period: 'night' }), cell(3, { period: 'evening' }), cell(4)))
      .toMatchObject([{ schedule: 'ранок' }, { schedule: 'ранок, ніч' }, { schedule: 'вечір' }, { schedule: 'ранок' }]);
  });
  it('keeps distinct doses within one day and attributes the execution only to its own dose', () => {
    expect(rows(cell(1), cell(1, { period: 'day', dose: '2 g', executionId: 'x', actualDose: '1.9 g' })))
      .toMatchObject([{ given: null }, { given: 1, actual: '1.9 g × 1' }]);
  });
  it('splits gaps, cancelled days and repeated orders', () => {
    expect(rows(cell(1), cell(2, { cancelled: true, executionId: 'x' }), cell(3), cell(5), cell(6, { itemId: 'b' })))
      .toMatchObject(Array.from({ length: 4 }, () => ({ days: 1, given: null })));
  });
  it('separates route and regime changes', () => {
    expect(rows(cell(1), cell(2, { method: 'Підшкірний' }), cell(3, { regime: 'інший' }))).toHaveLength(3);
  });
  it('counts orders, not rows, by drug', () => {
    expect(buildReport([cell(1), cell(2, { dose: '2 g' }), cell(1, { itemId: 'b', medicine: 'B' })]).totals)
      .toMatchObject([{ name: 'A', orders: 1, regimens: 2 }, { name: 'B', orders: 1 }]);
  });
  it('does not infer an end for a regimen active today, or extrapolate empty days', () => {
    expect(buildReport([cell(1, { closed: false })], undefined, '2026-12-01').rows[0]).toMatchObject({ days: 1, end: null });
    expect(buildReport([cell(1)], undefined, '2026-12-01').rows[0].end).toBe('2026-12-01');
  });
  it('clips both ends, recounts executions by actual dates and keeps the full source', () => {
    const data = [1, 2, 3, 4].map(i => cell(i, { executionId: String(i), administeredDay: cell(i).day }));
    const clipped = buildReport(data, range);
    expect(clipped.rows).toMatchObject([{ start: range.from, end: range.to, days: 2, given: 2,
      sourceStart: cell(1).day, sourceEnd: cell(4).day }]);
    expect(buildReport(data).rows[0].given).toBe(4);
  });
  it('keeps D+1 administration without inflating prescribed days and never counts the same execution twice', () => {
    const night = cell(1, { period: 'night', executionId: 'x', administeredDay: range.from });
    expect(buildReport([night], range).rows).toMatchObject([{ start: null, days: 0, given: 1 }]);
    expect(buildReport([night, cell(2, { executionId: 'x', administeredDay: range.from })]).totals[0].given).toBe(1);
  });
  it('does not assign an undated execution to a date or an empty selection', () => {
    expect(buildReport([cell(2, { executionId: 'x' })], range)).toMatchObject({ undated: 1, rows: [{ given: null }] });
    expect(buildReport([cell(1)], range)).toEqual({ rows: [], totals: [], undated: 0 });
    expect(buildReport([]).rows).toEqual([]);
  });
  it('isolates patients, unlinked lists and hospitalizations', () => {
    const list = (id: string, stay: string | null, patientId = 1) =>
      ({ id, hospitalizationId: stay, patientId, createdAt: cell(1).day } as PrescriptionList);
    expect(admissions([list('a','x'), list('b','x'), list('c','y'), list('d',null), list('e',null), list('f','x',2)], 1)
      .map(g => g.id)).toEqual(['a','c','d','e']);
  });
  it('offers archived and reopened imports independently without mixing patients', () => {
    const archived = { id: 'a', patientId: 1, hospitalizationId: null, imported: true,
      status: 'Finished', documentName: 'Листок А', createdAt: cell(1).day } as PrescriptionList;
    const groups = admissions([archived, { ...archived, id: 'b', status: 'Saved' },
      { ...archived, id: 'c', patientId: 2 }], 1);
    expect(groups.map(g => g.id)).toEqual(['a', 'b']);
    expect(groups[0].label).toContain('Імпортований · Архів · Листок А');
    expect(groups[1].label).toContain('Імпортований · Відкритий');
  });
  it('uses leap dates without a timezone offset', () => {
    expect(rows(cell(1, { day: '2024-02-29' }), cell(2, { day: '2024-03-01' }))[0].days).toBe(2);
  });
  it('processes 200 orders × 21 days × four slots with one row per order', () => {
    const cells = Array.from({ length: 200 }, (_, i) =>
      Array.from({ length: 21 }, (_, day) =>
        ['morning', 'day', 'evening', 'night'].map(period =>
          cell(day + 1, { itemId: String(i), period, executionId: [i, day, period].join('-'),
            administeredDay: cell(day + 1).day })))).flat(2);
    const result = buildReport(cells);
    expect(result.rows).toHaveLength(200);
    expect(result.totals[0]).toMatchObject({ orders: 200, days: 4200, given: 16800 });
  });
  it('writes two real XLSX sheets, typed dates, filtered details, safe text and totals', async () => {
    const data = buildReport([cell(1), cell(2, { executionId: 'x', administeredDay: range.from }),
      cell(3, { dose: '2 g' }), cell(4, { medicine: 'Excluded' })], range);
    const output = await workbook(data, {
      patient: '=1+1', admission: 'stay-1', period: '02–03', unclassified: 1,
    }).toArrayBuffer();
    const zip = unzipSync(new Uint8Array(output));
    const sheet = strFromU8(zip['xl/worksheets/sheet1.xml']);
    const summary = strFromU8(zip['xl/worksheets/sheet2.xml']);
    const strings = strFromU8(zip['xl/sharedStrings.xml']);
    expect(strings).toContain('stay-1');
    expect(strings).toContain('2 g');
    expect(strings).not.toContain('Excluded');
    expect(sheet).not.toContain('<f>');
    expect(sheet).toContain('r="G8"');
    expect(sheet).toContain('r="D9"');
    expect(sheet).toContain(String(Date.parse(range.from) / 86400000 + 25569));
    expect(summary).toContain('r="E3"');
  });
});
