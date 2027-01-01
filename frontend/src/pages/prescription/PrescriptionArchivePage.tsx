import { useEffect, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { ArrowLeft, ChevronRight, FileText, HeartPulse } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { prescriptionApi, type ArchivePage } from '../../api/medication';
import { PrescriptionDetail } from './PrescriptionDetailPage';

export default function PrescriptionArchivePage() {
  const [params] = useSearchParams();
  const patient = params.get('patientId');
  if (patient !== null && (!/^[1-9]\d*$/.test(patient) || !Number.isSafeInteger(Number(patient)))) {
    return <p role="alert">Некоректний ID пацієнта</p>;
  }
  return <Archive key={patient ?? 'all'} patientId={patient ? Number(patient) : undefined} />;
}

function Archive({ patientId }: { patientId?: number }) {
  const navigate = useNavigate();
  const [query, setQuery] = useState('');
  const [filter, setFilter] = useState(patientId);
  const [page, setPage] = useState(0);
  const [selected, setSelected] = useState<ArchivePage['sheets'][number]>();
  const [result, setResult] = useState<ArchivePage>();
  const [failed, setFailed] = useState(false);
  const [attempt, setAttempt] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    setFailed(false);
    setResult(undefined);
    prescriptionApi.archive(filter, page, signal).then(({ data }) => {
      if (signal.aborted) return;
      if (filter !== undefined && data.sheets.some(sheet => sheet.patientId !== filter)) {
        setFailed(true);
        return;
      }
      setResult(data);
    }).catch(() => { if (!signal.aborted) setFailed(true); });
    return () => controller.abort();
  }, [filter, page, attempt]);

  if (selected) return <>
    <Button variant="outline" className="mb-4" onClick={() => setSelected(undefined)}>
      <ArrowLeft /> До архіву
    </Button>
    <PrescriptionDetail key={selected.id} id={selected.id} archivePatientId={selected.patientId} />
  </>;

  return <section className="mx-auto max-w-5xl space-y-4">
    <Button variant="ghost" onClick={() => navigate(-1)}><ArrowLeft /> Назад</Button>
    <h1 className="font-brand text-2xl font-bold">Архів листків призначень</h1>
    <p className="text-sm text-muted-foreground">Імпортовані призначення та життєві показники доступні лише для перегляду.</p>
    {patientId ? <h2 className="font-semibold">Пацієнт МІС №{patientId}</h2> :
      <form className="flex flex-wrap gap-2" onSubmit={e => {
        e.preventDefault();
        setPage(0);
        setFilter(query ? Number(query) : undefined);
      }}>
        <input className="rounded-lg border bg-background px-3 py-2" aria-label="ID пацієнта в МІС"
          placeholder="ID пацієнта в МІС" inputMode="numeric" pattern="[1-9][0-9]{0,14}"
          value={query} onChange={e => setQuery(e.target.value)} />
        <Button type="submit">Знайти</Button>
        {filter && <Button type="button" variant="outline" onClick={() => {
          setQuery(''); setFilter(undefined); setPage(0);
        }}>Усі пацієнти</Button>}
      </form>}
    {failed ? <div role="alert">Не вдалося завантажити архів. <Button variant="outline"
      onClick={() => setAttempt(n => n + 1)}>Спробувати ще</Button></div> :
      !result ? <p role="status">Завантаження…</p> : <>
        {!result.sheets.length && <p>Архівних листків не знайдено.</p>}
        <div className="divide-y rounded-xl border bg-card">
          {result.sheets.map(sheet => <button type="button" key={sheet.id} onClick={() => setSelected(sheet)}
            className="flex w-full flex-wrap items-center gap-3 px-4 py-3 text-left hover:bg-muted">
            <FileText className="size-5" />
            <span className="flex-1">
              <span className="block font-semibold">{sheet.documentName || 'Листок призначень'}</span>
              <span className="text-sm text-muted-foreground">Пацієнт №{sheet.patientId} · {new Date(sheet.createdAt).toLocaleDateString('uk-UA')}</span>
            </span>
            {sheet.hasVitals && <span className="flex items-center gap-1 text-sm"><HeartPulse className="size-4" /> Життєві показники</span>}
            <span className="rounded-full bg-muted px-3 py-1 text-xs">Закрито</span><ChevronRight className="size-4" />
          </button>)}
        </div>
        {(page > 0 || result.hasMore) && <div className="flex items-center justify-center gap-3">
          <Button variant="outline" disabled={!page} onClick={() => setPage(page - 1)}>Назад</Button>
          Сторінка {page + 1}
          <Button variant="outline" disabled={!result.hasMore} onClick={() => setPage(page + 1)}>Далі</Button>
        </div>}
      </>}
  </section>;
}
