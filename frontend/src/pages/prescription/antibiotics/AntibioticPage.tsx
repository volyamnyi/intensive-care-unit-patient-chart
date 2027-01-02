import { useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import { ArrowLeft, Download, Search } from 'lucide-react';
import { toast } from 'sonner';
import { patientApi } from '@/api/platform';
import { prescriptionApi } from '@/api/medication';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table';
import type { PatientDto } from '@/types/core';
import { admissions, buildReport, dateLabel, headers, patientKey, rangeLabel, type ReportList } from './report';
import type { AntibioticSnapshot as Snapshot } from '@/types/medication';
import { ReportCharts } from './ReportCharts';

type Patient = Pick<PatientDto, 'id' | 'fullName'>;
type Admission = ReturnType<typeof admissions>[number];

function ErrorMessage({ retry }: { retry: () => void }) {
  return <div role="alert" className="flex flex-wrap items-center gap-3 text-destructive">
    Не вдалося завантажити дані.
    <Button variant="outline" onClick={retry}>Спробувати ще раз</Button>
  </div>;
}

function PatientSearch({ select }: { select: (patient: Patient) => void }) {
  const [query, setQuery] = useState('');
  const [page, setPage] = useState(0);
  const [results, setResults] = useState<{ patients: Patient[]; pages: number }>();
  const [failed, setFailed] = useState(false);
  const [retry, setRetry] = useState(0);
  useEffect(() => {
    const request = new AbortController();
    const timer = setTimeout(async () => {
      try {
        const { data } = await patientApi.getPatientPool({ query: query.trim() || undefined, page, size: 10 }, request.signal);
        if (!request.signal.aborted) setResults({ patients: data.content, pages: data.totalPages ?? 1 });
      } catch {
        if (!request.signal.aborted) setFailed(true);
      }
    }, 350);
    return () => { clearTimeout(timer); request.abort(); };
  }, [query, page, retry]);
  const reset = (next = 0) => { setFailed(false); setResults(undefined); setPage(next); };
  return <section className="max-w-2xl rounded-xl border bg-card shadow-panel p-4">
    <label htmlFor="patient-search" className="font-medium">Виберіть пацієнта</label>
    <div className="relative my-3">
      <Search className="absolute left-3 top-1/2 size-4 -translate-y-1/2 text-muted-foreground" />
      <Input id="patient-search" className="pl-9" placeholder="ПІБ або ID пацієнта" value={query}
        onChange={e => { setQuery(e.target.value); reset(); }} />
    </div>
    {failed ? <ErrorMessage retry={() => { setFailed(false); setRetry(n => n + 1); }} />
      : !results ? <p role="status">Пошук пацієнтів…</p>
      : !results.patients.length ? <p role="status">Пацієнтів не знайдено</p>
      : <>
        {results.patients.map(p => <button type="button" key={p.id} onClick={() => select({ id: p.id, fullName: p.fullName })}
          className="flex min-h-11 w-full items-center justify-between gap-3 rounded-md px-2 text-left hover:bg-muted">
          {p.fullName}<span className="text-sm text-muted-foreground">ID {p.id}</span>
        </button>)}
        {results.pages > 1 && <div className="mt-3 flex flex-wrap items-center justify-between gap-2">
          <Button variant="outline" disabled={!page} onClick={() => reset(page - 1)}>Назад</Button>
          {page + 1} / {results.pages}
          <Button variant="outline" disabled={page + 1 >= results.pages} onClick={() => reset(page + 1)}>Далі</Button>
        </div>}
      </>}
  </section>;
}

async function loadAdmissions(patientId: number, signal: AbortSignal) {
  const patient = patientKey(patientId);
  const id = Number(patient);
  const { data } = await prescriptionApi.antibioticLists(id, signal);
  const lists = new Map<string, ReportList>();
  function add(list: ReportList) {
    if (patientKey(list.patientId) !== patient) throw new Error('Patient mismatch');
    const key = list.id.toLowerCase();
    if (!lists.has(key)) lists.set(key, list);
  }
  data.forEach(add);

  // A working-list-only response does not establish that the archive is empty.
  if (!data.some(list => list.imported && list.status === 'Finished')) {
    for (let page = 0; !signal.aborted; page++) {
      const { data: archive } = await prescriptionApi.archive(id, page, signal);
      for (const sheet of archive.sheets) {
        add({ ...sheet, hospitalizationId: null, imported: true, status: 'Finished' });
      }
      if (!archive.hasMore) break;
      if (!archive.sheets.length) throw new Error('Incomplete archive page');
    }
  }
  return admissions([...lists.values()], id);
}

function PatientLists({ patient }: { patient: Patient }) {
  const [options, setOptions] = useState<Admission[]>();
  const [id, setId] = useState('');
  const [failed, setFailed] = useState(false);
  const [retry, setRetry] = useState(0);
  useEffect(() => {
    const request = new AbortController();
    loadAdmissions(patient.id, request.signal).then(groups => {
      if (request.signal.aborted) return;
      setOptions(groups);
      if (groups.length === 1) setId(groups[0].id);
    }).catch(() => { if (!request.signal.aborted) setFailed(true); });
    return () => request.abort();
  }, [patient.id, retry]);
  if (failed) return <ErrorMessage retry={() => { setFailed(false); setRetry(n => n + 1); }} />;
  if (!options) return <p role="status">Завантаження госпіталізацій…</p>;
  if (!options.length) return <p role="status">У пацієнта немає доступних листків призначень.</p>;
  const selected = options.find(option => option.id === id);
  return <>
    <label className="block text-sm font-medium">Госпіталізація або окремий листок
      <select className="mt-1 block min-h-11 w-full rounded-md border bg-background px-3" value={id}
        onChange={e => setId(e.target.value)}>
        <option value="" disabled>Виберіть госпіталізацію або листок</option>
        {options.map(o => <option key={o.id} value={o.id}>{o.label}</option>)}
      </select>
    </label>
    {selected && <>
      {!selected.stay && <p className="text-sm text-muted-foreground">
        ID госпіталізації відсутній. Показано лише вибраний листок. Дата в списку відповідає створенню листка.
      </p>}
      <ReportLoader key={id} patient={patient} admission={selected} />
    </>}
  </>;
}

interface Selection { patient: Patient; admission: Admission }

function ReportLoader({ patient, admission }: Selection) {
  const [snapshot, setSnapshot] = useState<Snapshot>();
  const [failed, setFailed] = useState(false);
  const [retry, setRetry] = useState(0);
  useEffect(() => {
    const request = new AbortController();
    prescriptionApi.antibiotics(admission.id, request.signal).then(({ data }) => {
      if (request.signal.aborted) return;
      if (patientKey(data.patientId) !== patientKey(patient.id) || (data.hospitalizationId ?? null) !== admission.stay
          || data.listId.toLowerCase() !== admission.id.toLowerCase()) {
        setFailed(true);
      } else setSnapshot(data);
    }).catch(() => { if (!request.signal.aborted) setFailed(true); });
    return () => request.abort();
  }, [patient.id, admission, retry]);
  if (failed) return <ErrorMessage retry={() => { setFailed(false); setRetry(n => n + 1); }} />;
  if (!snapshot) return <p role="status">Формування звіту…</p>;
  return <ReportView snapshot={snapshot} patient={patient} admission={admission} />;
}

const importedNote = 'Для імпортованих призначень без категорії використано довідник МІС. У фактичних дозах враховано лише підтверджені введення Supercare.';

function ReportView({ snapshot, patient, admission }: Selection & { snapshot: Snapshot }) {
  const [custom, setCustom] = useState(false);
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const [saving, setSaving] = useState(false);
  const valid = !custom || Boolean(from && to && from <= to);
  const report = useMemo(() => buildReport(snapshot.cells, custom ? { from, to } : undefined),
    [snapshot, custom, from, to]);
  const period = rangeLabel(custom ? { from, to } : undefined, !!admission.stay);
  const save = async () => {
    setSaving(true);
    try {
      const { workbook } = await import('./excel');
      const file = workbook(report, {
        patient: patient.fullName + ' · ID ' + patient.id, admission: admission.imported ? admission.label + '\n' + importedNote : admission.label,
        period, unclassified: snapshot.unclassified,
      });
      await file.toFile('Антибіотики_' + admission.id + (custom ? '_' + from + '_' + to : '') + '.xlsx');
    } catch {
      toast.error('Не вдалося створити файл Excel');
    } finally { setSaving(false); }
  };
  return <>
    <div className="flex flex-wrap items-end gap-3">
      <div className="flex flex-wrap gap-1 rounded-lg bg-muted p-1">
        {[false, true].map(value => <Button key={String(value)} variant={custom === value ? 'default' : 'ghost'}
          aria-pressed={custom === value} onClick={() => setCustom(value)}>
          {value ? 'Вибраний період' : rangeLabel(undefined, !!admission.stay)}
        </Button>)}
      </div>
      {custom && <>
        <label className="text-sm">З<Input type="date" value={from} max={to || undefined} onChange={e => setFrom(e.target.value)} /></label>
        <label className="text-sm">До<Input type="date" value={to} min={from || undefined} onChange={e => setTo(e.target.value)} /></label>
      </>}
      <Button className="sm:ml-auto" disabled={saving || !valid || !report.rows.length} onClick={save}>
        <Download className="size-4" />{saving ? 'Формування…' : 'Експорт Excel'}
      </Button>
    </div>
    {admission.imported && <p className="text-sm text-muted-foreground">{importedNote}</p>}
    {snapshot.unclassified > 0 && <p role="status" className="rounded-lg border p-3 text-sm">
      За весь період є призначення без підтвердженої категорії ({snapshot.unclassified}). Їх не включено у звіт.
    </p>}
    {report.undated > 0 && <p className="text-sm">Підтверджені введення без дати ({report.undated}) враховані лише за весь період.</p>}
    {!valid ? <p role="status">{from && to ? 'Дата початку пізніше дати завершення.' : 'Виберіть обидві дати.'}</p>
      : !report.rows.length ? <p role="status" className="rounded-xl border p-6 text-center">
        За цей період немає підтверджених призначень антибіотиків.
      </p> : <>
        <div className="rounded-xl border bg-card">
          <Table>
            <TableHeader><TableRow>{headers.map(h => <TableHead className="whitespace-normal p-3" key={h}>{h}</TableHead>)}</TableRow></TableHeader>
            <TableBody>{report.rows.map(r => <TableRow key={JSON.stringify([r.itemId, r.sourceStart, r.dose, r.method])}>
              <TableCell className="min-w-44 max-w-72 whitespace-normal font-medium [overflow-wrap:anywhere]">{r.medicine}
                <p className="text-xs font-normal text-muted-foreground">{r.schedule}</p>
                {!r.start && <p className="text-xs">Введення за призначенням від {dateLabel(r.sourceStart)}</p>}
              </TableCell>
              <TableCell>{r.start ? dateLabel(r.start) : '—'}</TableCell>
              <TableCell>{r.end ? dateLabel(r.end) : r.start ? 'Триває' : '—'}</TableCell>
              <TableCell className="max-w-44 whitespace-normal [overflow-wrap:anywhere]">{r.dose}</TableCell>
              <TableCell className="max-w-52 whitespace-normal [overflow-wrap:anywhere]">{r.method}</TableCell>
              <TableCell>{r.days || '—'}</TableCell>
              <TableCell>{r.given ?? '—'}<p className="max-w-64 whitespace-normal text-xs text-muted-foreground [overflow-wrap:anywhere]">{r.actual}</p></TableCell>
            </TableRow>)}</TableBody>
          </Table>
        </div>
        <p className="text-sm text-muted-foreground">Дні рахуються за розкладом включно з обома датами. Кількість введень враховує лише підтверджені виконання ЛЛП за датою введення. «—» означає відсутність даних.</p>
        <h2 className="text-lg font-semibold">Аналітика · {period}</h2>
        <ReportCharts totals={report.totals} />
      </>}
  </>;
}

export default function AntibioticPage() {
  const [patient, setPatient] = useState<Patient>();
  return <div className="min-w-0 space-y-4">
    <Link className="inline-flex items-center gap-1 text-sm hover:underline" to="/prescriptions/doctor">
      <ArrowLeft className="size-4" /> Листки призначень
    </Link>
    <h1 className="font-rubik text-2xl font-bold">Звіт про антибіотики</h1>
    {patient ? <>
      <div className="flex flex-wrap items-center justify-between gap-2 rounded-xl border bg-card p-3">
        <strong>{patient.fullName} · ID {patient.id}</strong>
        <Button variant="outline" onClick={() => setPatient(undefined)}>Змінити пацієнта</Button>
      </div>
      <PatientLists key={patient.id} patient={patient} />
    </> : <PatientSearch select={setPatient} />}
  </div>;
}
