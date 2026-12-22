import writeXlsxFile, { type Row } from 'write-excel-file/browser';
import { headers, metrics, type Report } from './report';

export interface ExportContext {
  patient: string;
  admission: string;
  period: string;
  unclassified: number;
}

const heading = (labels: string[]): Row => labels.map(value => ({
  type: String, value, fontWeight: 'bold', backgroundColor: '#CCEAE7', wrap: true,
}));
const text = (value: string) => ({ type: String, value, wrap: true });
// Excel's 1900 date system. Calendar dates never pass through the local timezone.
const date = (day: string | null) => day
  ? { type: Number, value: Date.parse(day + 'T00:00:00Z') / 86400000 + 25569, format: 'dd.mm.yyyy' }
  : null;

export function workbook(report: Report, context: ExportContext) {
  const data: Row[] = [
    heading(['Антибактеріальні препарати']),
    ['Пацієнт', text(context.patient)],
    ['Джерело', text(context.admission)],
    ['Період', text(context.period)],
    ['Без підтвердженої категорії за весь період', context.unclassified],
    ['Введення без дати за весь період', report.undated],
    heading([...headers, 'Розклад і режим', 'Фактичні дози', 'Листок', 'ID призначення',
      'Початок до фільтра', 'Кінець до фільтра']),
    ...report.rows.map(r => [
      text(r.medicine), date(r.start), date(r.end), text(r.dose), text(r.method), r.days || null,
      r.given, text(r.schedule), text(r.actual), r.listId, r.itemId, date(r.sourceStart), date(r.sourceEnd),
    ]),
  ];
  const summary: Row[] = [
    heading(['Препарат', ...Object.values(metrics)]),
    ...report.totals.map(t => [text(t.name), t.orders, t.regimens, t.days, t.given || null]),
    ['Разом', ...Object.keys(metrics).map(key => report.totals.reduce((sum, t) =>
      sum + t[key as keyof typeof metrics], 0) || null)],
    [],
    ['Дні', text('Календарні дні призначення за кожним режимом, включно з обома межами.')],
    ['Введення', text('Підтверджені виконання ЛЛП. Порожньо, якщо немає підтверджених даних.')],
    ['Без початку', text('Фактичне введення в межах фільтра за призначенням поза ним.')],
    ['Без завершення', text('Відкритий режим або лише фактичне введення.')],
  ];
  return writeXlsxFile([
    { sheet: 'Призначення', data, orientation: 'landscape',
      columns: [40, 29, 19, 20, 34, 18, 23, 35, 28, 39, 39, 21, 21].map(width => ({ width })) },
    { sheet: 'Підсумки', data: summary, columns: [42, 39, 30, 24, 29].map(width => ({ width })) },
  ], { worker: false });
}
