import { addDaysIso, kyivToday } from '@/lib/handoverCalendar';
import type { PrescriptionList, AntibioticPlanCell as PlanCell } from '@/types/medication';

export interface Range { from: string; to: string }
export interface ReportRow {
  itemId: string;
  listId: string;
  medicine: string;
  start: string | null;
  end: string | null;
  dose: string;
  schedule: string;
  method: string;
  days: number;
  given: number | null;
  actual: string;
  sourceStart: string;
  sourceEnd: string | null;
}

export const periods: Record<string, string> = {
  morning: 'ранок', day: 'день', evening: 'вечір', night: 'ніч',
};
export const dateLabel = (iso: string) => iso.slice(0, 10).split('-').reverse().join('.');
export const rangeLabel = (range?: Range, linked = true) => range
  ? dateLabel(range.from) + ' – ' + dateLabel(range.to)
  : linked ? 'Вся госпіталізація' : 'Весь листок';

export type ReportList = Pick<PrescriptionList, 'id' | 'patientId' | 'hospitalizationId' | 'imported' | 'status' | 'documentName' | 'createdAt'>;

export function patientKey(id: unknown): string {
  if (typeof id === 'number' && Number.isSafeInteger(id) && id > 0) return String(id);
  if (typeof id === 'string' && /^[1-9][0-9]*$/.test(id) && Number.isSafeInteger(Number(id))) return id;
  throw new Error('Invalid patient ID');
}

export function admissions(lists: ReportList[], patientId: number) {
  const groups = new Map<string, ReportList[]>();
  const patient = patientKey(patientId);
  for (const list of lists) {
    if (patientKey(list.patientId) !== patient) continue;
    const key = list.hospitalizationId ? 'stay:' + list.hospitalizationId : 'list:' + list.id;
    const group = groups.get(key) ?? [];
    group.push(list);
    groups.set(key, group);
  }
  return Array.from(groups.values()).map(group => {
    const first = group[0];
    const label = first.hospitalizationId
      ? 'Госпіталізація ' + first.hospitalizationId + ' · листків ' + group.length
      : 'Листок ' + first.id;
    const imported = group.some(list => list.imported);
    const source = imported ? (first.hospitalizationId ? 'Є імпортовані листки' :
      first.status === 'Finished' ? 'Імпортований · Архів' : 'Імпортований · Відкритий') : '';
    return { id: first.id, stay: first.hospitalizationId ?? null, imported,
      label: [dateLabel(first.createdAt), source, imported && !first.hospitalizationId && first.documentName, label]
        .filter(Boolean).join(' · ') };
  });
}

function byKey<T>(rows: T[], key: (row: T) => string) {
  const groups = new Map<string, T[]>();
  for (const row of rows) {
    const k = key(row);
    const group = groups.get(k) ?? [];
    group.push(row);
    groups.set(k, group);
  }
  return groups;
}

const within = (day: string, range?: Range) => !range || (day >= range.from && day <= range.to);
const periodOrder = Object.keys(periods);
const dose = (cell: PlanCell) => cell.dose?.trim() || '—';

// Segment the full timeline before clipping. A change to any slot changes the entire day's regimen.
export function buildReport(cells: PlanCell[], range?: Range, today = kyivToday()) {
  const rows: ReportRow[] = [];
  const seen = new Set<string>();
  const undated = new Set<string>();
  const unique = Array.from(new Map(cells.map(c => [c.partId, c])).values());
  const items = byKey(unique, c => JSON.stringify([c.listId, c.itemId, c.method, c.regime, c.medicine]));
  for (const item of items.values()) {
    const dates = byKey(item, c => c.day);
    const timeline = [...dates.keys()].sort();
    const runs: { signature: string; dates: string[]; cells: PlanCell[] }[] = [];
    for (const day of timeline) {
      const planned = dates.get(day)!.filter(c => !c.cancelled)
        .sort((a, b) => periodOrder.indexOf(a.period) - periodOrder.indexOf(b.period));
      if (!planned.length) continue;
      const signature = JSON.stringify(planned.map(c => [c.period, dose(c)]));
      const last = runs.at(-1);
      if (last && last.signature === signature && addDaysIso(last.dates.at(-1)!, 1) === day) {
        last.dates.push(day);
        last.cells.push(...planned);
      } else {
        runs.push({ signature, dates: [day], cells: [...planned] });
      }
    }
    for (const run of runs) {
      const datesInRange = run.dates.filter(d => within(d, range));
      const last = run.dates.at(-1)!;
      const open = !run.cells[0].closed && last === timeline.at(-1) && last === today;
      for (const [amount, slots] of byKey(run.cells, dose)) {
        const first = slots[0];
        const administrations = slots.filter(c => {
          if (!c.executionId || seen.has(c.executionId)) return false;
          if (!c.administeredDay) {
            undated.add(c.executionId);
            if (range) return false;
          } else if (!within(c.administeredDay, range)) return false;
          seen.add(c.executionId);
          return true;
        });
        // A night dose may be administered after midnight outside the scheduled day.
        if (!datesInRange.length && !administrations.length) continue;
        const actual = [...byKey(administrations, c => c.actualDose?.trim() || 'доза не вказана')]
          .map(([value, group]) => value + ' × ' + group.length).join(', ');
        const schedule = slots.filter(c => c.day === first.day).map(c => periods[c.period] ?? c.period).join(', ');
        rows.push({
          itemId: first.itemId, listId: first.listId, medicine: first.medicine,
          start: datesInRange[0] ?? null, end: open && datesInRange.at(-1) === last ? null : datesInRange.at(-1) ?? null,
          sourceStart: first.day, sourceEnd: open ? null : last,
          dose: amount, schedule: [schedule, first.regime].filter(Boolean).join(' · '),
          method: first.method?.trim() || '—', days: datesInRange.length,
          given: administrations.length || null, actual,
        });
      }
    }
  }
  rows.sort((a, b) => (a.start ?? a.sourceStart).localeCompare(b.start ?? b.sourceStart)
    || a.medicine.localeCompare(b.medicine, 'uk'));
  const totals = [...byKey(rows, r => r.medicine)].map(([name, group]) => ({
    name,
    orders: new Set(group.filter(r => r.days).map(r => r.itemId)).size,
    regimens: group.filter(r => r.days).length,
    days: group.reduce((sum, r) => sum + r.days, 0),
    given: group.reduce((sum, r) => sum + (r.given ?? 0), 0),
  }));
  return { rows, totals, undated: undated.size };
}

export type Report = ReturnType<typeof buildReport>;
export const headers = ['Антибактеріальний препарат', 'Дата початку', 'Дата завершення', 'Разова доза',
  'Шлях введення', 'Тривалість, днів', 'Фактично введені дози'];
export const metrics = {
  orders: 'Призначення за препаратами',
  regimens: 'Режими за препаратами',
  days: 'Дні за режимами',
  given: 'Підтверджені введення',
};
