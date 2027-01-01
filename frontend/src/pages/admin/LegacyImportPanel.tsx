import { useEffect, useState } from 'react';
import { ArrowRight, CheckCircle2, ClipboardList, History, Loader2, RefreshCw, Search, Upload } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Dialog, DialogContent, DialogHeader, DialogTitle, DialogDescription, DialogFooter } from '@/components/ui/dialog';
import client from '../../api/client';
import { getErrorMessage } from '../../utils/errorMessage';

const endpoint = '/admin/legacy-prescriptions';
const options = { sheet: 'Один листок', patient: 'За пацієнтом', all: 'Усі листки' };
type Mode = keyof typeof options;
type Report = { sheets: number; skipped: number; rows: Record<string, number>; token: string | null };
const activeApply = 'legacy-import-active-job';
type Progress = { stage: 'SCANNING' | 'IMPORTING' | 'COMMITTING'; processed: number; total: number };
type Job = { jobId: string; progress?: Progress };
type Run = { time: string; actor: string; sheets: number };
const rowNames = {
  prescription_items: 'Призначення', prescription_item_days: 'Дні призначень',
  prescription_day_parts: 'Періоди прийому', vital_sign_lists: 'Листки показників',
  vital_sign_days: 'Дні спостережень', vital_sign_entries: 'Записи показників',
};
const panel = 'rounded-xl border bg-card p-4 shadow-panel sm:p-5';
const date = new Intl.DateTimeFormat('uk-UA', { dateStyle: 'short', timeStyle: 'medium' });

function ProgressMeter({ progress, complete = false }: { progress: Progress; complete?: boolean }) {
  const { stage, processed, total } = progress;
  const scanning = stage === 'SCANNING';
  const label = scanning ? 'Звірено листків' : complete ? 'Імпортовано листків' : 'Оброблено листків';
  const percent = complete ? 100 : Math.min(scanning ? 100 : 99, Math.floor(100 * processed / total));
  return <div className="my-4 space-y-2 tabular-nums">
    <div className="flex flex-wrap items-baseline justify-between gap-2">
      <span>{label} <strong>{processed} із {total}</strong></span>
      <strong className="text-xl">{percent}%</strong>
    </div>
    <div role="progressbar" aria-label={label} aria-valuemin={0} aria-valuemax={100}
      aria-valuenow={percent} aria-valuetext={processed + ' із ' + total + ', ' + percent + '%'}
      className="h-2.5 overflow-hidden rounded-full bg-muted">
      <div className={'h-full rounded-full motion-safe:transition-[width] ' + (complete ? 'bg-emerald-600' : 'bg-primary')}
        style={{ width: percent + '%' }} />
    </div>
    {!complete && !scanning && <p className="text-xs text-muted-foreground">
      {stage === 'COMMITTING' ? 'Зберігаємо зміни в базі даних…' : 'Остаточну кількість імпортованих листків буде підтверджено після збереження.'}
    </p>}
  </div>;
}

function ImportHistory({ revision }: { revision: number }) {
  const [runs, setRuns] = useState<Run[] | null>(null);
  const [failure, setFailure] = useState('');
  const [refresh, setRefresh] = useState(0);
  useEffect(() => {
    let active = true;
    setFailure('');
    setRuns(null);
    client.get<Run[]>(endpoint + '/history').then(({ data }) => {
      if (active) setRuns(data);
    }).catch(error => {
      if (active) setFailure(getErrorMessage(error, 'Журнал недоступний. Перевірте встановлення таблиці імпорту та права доступу.'));
    });
    return () => { active = false; };
  }, [refresh, revision]);
  return <section className={panel}>
    <div className="mb-3 flex items-center justify-between gap-2">
      <h3 className="flex items-center gap-2 font-rubik font-medium"><History className="size-4" />Останні імпорти</h3>
      <Button variant="ghost" size="sm" onClick={() => setRefresh(n => n + 1)}><RefreshCw className="size-4" />Оновити</Button>
    </div>
    {failure ? <p role="alert">{failure}</p>
      : !runs ? <p role="status">Завантаження журналу…</p>
      : !runs.length ? <p className="text-sm text-muted-foreground">У журналі ще немає перенесених листків.</p>
      : <div className="overflow-x-auto"><table className="w-full text-left text-sm tabular-nums">
        <thead className="text-muted-foreground"><tr><th className="py-2 font-medium">Дата й час</th><th className="font-medium">Ініціатор</th><th className="text-right font-medium">Листків</th></tr></thead>
        <tbody>{runs.map((run, i) => <tr key={run.time + i} className="border-t">
          <td className="py-2 pr-4">{date.format(new Date(run.time))}</td><td>{run.actor}</td><td className="text-right">{run.sheets}</td>
        </tr>)}</tbody>
      </table></div>}
  </section>;
}

export default function LegacyImportPanel() {
  const [mode, setMode] = useState<Mode>('sheet');
  const [id, setId] = useState('');
  const [jobId, setJobId] = useState(() => sessionStorage.getItem(activeApply));
  const [busy, setBusy] = useState<'preview' | 'apply' | null>(jobId ? 'apply' : null);
  const [progress, setProgress] = useState<Progress>();
  const [resumed, setResumed] = useState(!!jobId);
  const [disconnected, setDisconnected] = useState(false);
  const [report, setReport] = useState<Report | null>(null);
  const [confirm, setConfirm] = useState(false);
  const [done, setDone] = useState(false);
  const [error, setError] = useState('');
  const [revision, setRevision] = useState(0);
  const valid = mode === 'all' || (/^[1-9][0-9]{0,9}$/.test(id) && Number(id) <= 2147483647);
  const scope = mode === 'all' ? 'all' : mode + '=' + id;
  const selection = mode === 'all' ? options.all : (mode === 'sheet' ? 'Листок №' : 'Пацієнт №') + id;

  useEffect(() => {
    if (!jobId || !busy) return;
    let stopped = false;
    let timer: ReturnType<typeof setTimeout>;
    async function check() {
      try {
        const { data } = await client.get<Report | Job>(endpoint + '/jobs/' + jobId, { timeout: 15000 });
        if (stopped) return;
        setDisconnected(false);
        if ('jobId' in data) {
          if (data.progress) setProgress(data.progress);
          timer = setTimeout(check, 2000);
          return;
        }
        setReport(data);
        setDone(busy === 'apply');
      } catch (e) {
        if (stopped) return;
        const status = (e as { response?: { status?: number } })?.response?.status;
        if (!status || [502, 504].includes(status)) {
          setDisconnected(true);
          timer = setTimeout(check, 10000);
          return;
        }
        setError(getErrorMessage(e, 'Статус недоступний. Перевірте журнал імпорту.'));
      }
      if (busy === 'apply') {
        if (sessionStorage.getItem(activeApply) === jobId) sessionStorage.removeItem(activeApply);
        setRevision(n => n + 1);
      }
      setJobId(null);
      setBusy(null);
    }
    void check();
    return () => { stopped = true; clearTimeout(timer); };
  }, [jobId, busy]);

  function reset() {
    setProgress(undefined);
    setResumed(false);
    setDisconnected(false);
    setReport(null);
    setError('');
    setDone(false);
    setConfirm(false);
  }
  async function submit(action: 'preview' | 'apply') {
    if (busy || !valid || (action === 'apply' && !report?.token)) return;
    setBusy(action);
    reset();
    if (action === 'apply' && report) setProgress({ stage: 'IMPORTING', processed: 0, total: report.sheets });
    try {
      const body = action === 'apply' ? { scope, token: report?.token } : { scope };
      const { data } = await client.post<Report | Job>(endpoint + '/' + action, { ...body, background: true });
      if ('jobId' in data) {
        if (action === 'apply') sessionStorage.setItem(activeApply, data.jobId);
        if (data.progress) setProgress(data.progress);
        setJobId(data.jobId);
        return;
      }
      setReport(data);
      setDone(action === 'apply');
    } catch (e) {
      setError(getErrorMessage(e, 'Операцію не завершено.') +
        (action === 'apply' ? ' Перед повторною спробою перевірте журнал і оновіть перегляд.' : ''));
    }
    if (action === 'apply') setRevision(n => n + 1);
    setBusy(null);
  }

  return <div className="space-y-4 text-sm">
    <div className="flex flex-wrap items-center justify-between gap-2">
      <h2 className="font-rubik text-lg font-medium">Імпорт листків лікарських призначень</h2>
      <span className="flex items-center gap-2 text-muted-foreground">Стара версія <ArrowRight className="size-4" /> Supercare</span>
    </div>
    <div className="grid gap-4 lg:grid-cols-2">
      <form className={panel} onSubmit={event => { event.preventDefault(); void submit('preview'); }}>
        <fieldset disabled={!!busy} className="min-w-0 space-y-4">
          <legend className="mb-3 font-rubik text-base font-medium">Що імпортувати?</legend>
          <div className="flex flex-wrap gap-2">
            {(Object.keys(options) as Mode[]).map(key => <label key={key} className="flex cursor-pointer items-center gap-2 rounded-lg border px-3 py-2 has-[:checked]:border-primary has-[:checked]:bg-primary/5">
              <input type="radio" name="legacy-scope" checked={mode === key} onChange={() => { setMode(key); setId(''); reset(); }} />
              {options[key]}
            </label>)}
          </div>
          {mode === 'all' ? <p className="rounded-lg border border-amber-500/40 bg-amber-500/10 p-3">
            Вибрано всю історію. Масовий імпорт може тривати довго й тимчасово блокувати редагування.
          </p> : <div className="space-y-1.5">
            <label htmlFor="legacy-id" className="font-medium">{mode === 'sheet' ? 'ID листка у старій версії' : 'ID пацієнта в МІС'}</label>
            <Input id="legacy-id" inputMode="numeric" autoComplete="off" value={id} placeholder="Введіть числовий ID"
              aria-invalid={!!id && !valid} onChange={event => { setId(event.target.value.trim()); reset(); }} />
            {id && !valid && <p className="text-destructive">Введіть ціле число від 1 до 2147483647.</p>}
          </div>}
          <p className="text-muted-foreground">Перегляд не змінює даних. Нові листки буде створено, змінені — оновлено зі збереженням ID, незмінені — пропущено. Усі імпортовані листки призначень і життєвих показників потраплять до архіву закритими.</p>
          <Button type="submit" disabled={!valid || !!busy} variant="outline">
            {busy === 'preview' ? <Loader2 className="size-4 animate-spin" /> : <Search className="size-4" />}Попередній перегляд
          </Button>
        </fieldset>
      </form>
      <section className={panel + ' flex flex-col'} aria-live="polite">
        <h3 className="font-rubik text-base font-medium">{done ? 'Результат імпорту' : busy === 'apply' ? 'Прогрес імпорту' : 'Попередній перегляд'}</h3>
        {busy ? <div className="my-auto py-6">
          <p className="flex items-center gap-2"><Loader2 className="size-5 animate-spin" />
            {disconnected ? 'Зв’язок перервано. Відновлюємо перевірку статусу…'
              : busy === 'apply' && progress?.stage !== 'SCANNING' ? 'Імпорт триває у фоновому режимі…' : 'Звіряємо дані…'}
          </p>
          {progress && progress.total > 0 && <ProgressMeter progress={progress} />}
        </div>
          : error ? <p role="alert" className="mt-4 rounded-lg bg-destructive/10 p-3 text-destructive">{error}</p>
          : !report ? <div className="m-auto max-w-xs py-6 text-center text-muted-foreground"><ClipboardList className="mx-auto mb-3 size-7" />Виберіть листки й виконайте перегляд, щоб побачити обсяг перенесення.</div>
          : <>
            <p className="mt-3 flex items-center gap-2 font-medium">{done && <CheckCircle2 className="size-4 text-emerald-600" />}{resumed ? 'Раніше запущений імпорт' : selection}</p>
            {done && report.sheets > 0 && <ProgressMeter complete progress={{ stage: 'COMMITTING', processed: report.sheets, total: report.sheets }} />}
            <div className="my-3 grid grid-cols-2 divide-x rounded-lg bg-muted/60 py-3">
              <div className="px-4">{done ? 'Перенесено' : 'До імпорту'}<strong className="block text-2xl">{report.sheets}</strong></div>
              <div className="px-4">Пропущено<strong className="block text-2xl">{report.skipped}</strong></div>
            </div>
            {!!report.rows.unlinked && <p role="status" className="my-2 text-amber-700">
              Пропущено через відсутній або неоднозначний зв’язок у джерелі — {report.rows.unlinked}.
            </p>}
            {!!report.rows.protected_sheets && <p role="status" className="my-2 text-amber-700">
              Пропущено через локальні зміни, підписи, виконання або недоступність листка — {report.rows.protected_sheets}. Копій не створено.
            </p>}
            {!!report.rows.changed_sheets && <p className="my-2">
              Нових листків — {report.sheets - report.rows.changed_sheets}. Оновлення зі збереженням ID — {report.rows.changed_sheets}.
            </p>}
            {!report.sheets ? <p>{report.rows.unlinked || report.rows.protected_sheets ? 'Немає інших листків до імпорту.' : 'Усі вибрані листки вже перенесено.'}</p> : <dl className="space-y-1">
              {Object.entries(rowNames).map(([key, name]) => <div key={key} className="flex justify-between"><dt>{name}</dt><dd>{report.rows[key] ?? 0}</dd></div>)}
            </dl>}
            {!!report.rows.archive_details && <p className="mt-3 rounded-lg bg-amber-500/10 p-3">
              Листків з окремими даними лише в архіві — {report.rows.archive_details}. Оригінал зберігається повністю. Несумісні поля не блокують імпорт.
            </p>}
            {!!report.rows.archived_open_sheets && <p className="mt-3 rounded-lg bg-amber-500/10 p-3">
              Відкритих листків {done ? "перенесено" : "буде перенесено"} як закриті — {report.rows.archived_open_sheets}. Початкові статуси збережуться в архіві.
            </p>}
            {!!report.rows.pending_routes && <p className="mt-3 rounded-lg bg-amber-500/10 p-3">
              Потребують уточнення способу введення — {report.rows.pending_routes}. Архівні призначення доступні лише для перегляду.
            </p>}
            {report.token && !done && <Button className="mt-4 self-start" onClick={() => setConfirm(true)}><Upload className="size-4" />Імпортувати</Button>}
          </>}
      </section>
    </div>
    <ImportHistory revision={revision} />
    <Dialog open={confirm} onOpenChange={setConfirm}>
      <DialogContent>
        <DialogHeader><DialogTitle>Підтвердити імпорт?</DialogTitle>
          <DialogDescription>{selection}. Кількість листків — {report?.sheets}. {!!report?.rows.changed_sheets && <>З них буде оновлено без зміни ID — {report.rows.changed_sheets}. </>} {!!report?.rows.archived_open_sheets && <>З них відкритих листків буде перенесено як закриті — {report.rows.archived_open_sheets}. </>}Переконайтеся, що редагування зупинено. Старі дані залишаться без змін. Позначки затвердження збережуться в архіві без створення підписів у Supercare.</DialogDescription>
        </DialogHeader>
        <DialogFooter><Button variant="outline" onClick={() => setConfirm(false)}>Скасувати</Button>
          <Button disabled={!!busy || !report?.token} onClick={() => void submit('apply')}>Підтвердити імпорт</Button></DialogFooter>
      </DialogContent>
    </Dialog>
  </div>;
}
