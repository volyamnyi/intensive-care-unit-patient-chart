import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react';
import {
  shiftHandoverApi,
  type HandoverAmendment,
  type HandoverDepartmentOption,
  type HandoverDoctorOption,
  type HandoverMutation,
  type HandoverPage,
  type HandoverReport,
  type HandoverResult,
} from '@/api/shiftHandover';
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { PageContainer } from '@/layouts/PageContainer';
import { HandoverSourceChanges } from '@/components/handover/HandoverSourceChanges';
import { HandoverTasks } from '@/components/handover/HandoverTasks';
import { HandoverArchive } from '@/components/handover/HandoverArchive';
import { HandoverActions } from '@/components/handover/HandoverActions';
import { HandoverPatients } from '@/components/handover/HandoverPatients';
import { HandoverSourcePanel } from '@/components/handover/HandoverSourcePanel';
import { HandoverNextShift } from '@/components/handover/HandoverNextShift';
import { HandoverAmendments } from '@/components/handover/HandoverAmendments';
import { HandoverOperations } from '@/components/handover/HandoverOperations';
import { HandoverMeetingSummary } from '@/components/handover/HandoverMeetingSummary';
import { printPdfBlob } from '@/lib/printPdf';
import { handoverStatusLabel } from '@/lib/handoverStatus';
import { HandoverRevisionHistory } from '@/components/handover/HandoverRevisionHistory';
import { HandoverCreate } from '@/components/handover/HandoverCreate';
import { HandoverPpr } from '@/components/handover/HandoverPpr';
import { HandoverNotifications } from '@/components/handover/HandoverNotifications';

export default function ShiftHandoverPage() {
  const [department, setDepartment] = useState('');
  const [departments, setDepartments] = useState<HandoverDepartmentOption[]>([]);
  const [doctors, setDoctors] = useState<HandoverDoctorOption[]>([]);
  const [loadingDoctors, setLoadingDoctors] = useState(false);
  const [loadingDepartments, setLoadingDepartments] = useState(true);
  const [departmentsError, setDepartmentsError] = useState<string | null>(null);
  const [current, setCurrent] = useState<Awaited<ReturnType<typeof shiftHandoverApi.current>>>(null);
  const [archive, setArchive] = useState<HandoverPage<HandoverResult> | null>(null);
  const [loadedDepartment, setLoadedDepartment] = useState('');
  const [archiveSelection, setArchiveSelection] = useState<string | null>(null);
  const [amendments, setAmendments] = useState<HandoverAmendment[]>([]);
  const [reports, setReports] = useState<HandoverReport[]>([]);
  const [includedAmendments, setIncludedAmendments] = useState<Set<string>>(new Set());
  const [noShowReason, setNoShowReason] = useState('');
  const [recipientDoctor, setRecipientDoctor] = useState('');
  const [recipientReason, setRecipientReason] = useState('');
  const [loading, setLoading] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const requestKeys = useRef(new Map<string, string>());
  const loadSequence = useRef(0);

  const loadDepartments = useCallback(async () => {
    setLoadingDepartments(true);
    setDepartmentsError(null);
    try {
      const options = await shiftHandoverApi.departments();
      setDepartments(options);
      setDepartment(previous => previous || (options.length === 1 ? options[0].id : ''));
    } catch {
      setDepartments([]);
      setDepartmentsError('Список відділень недоступний. Введення UUID вручну вимкнено; зверніться до адміністратора.');
    } finally {
      setLoadingDepartments(false);
    }
  }, []);
  useEffect(() => { void loadDepartments(); }, [loadDepartments]);
  useEffect(() => {
    if (!loadedDepartment) {
      setDoctors([]);
      return undefined;
    }
    let active = true;
    setLoadingDoctors(true);
    shiftHandoverApi.departmentDoctors(loadedDepartment)
      .then(options => { if (active) setDoctors(options); })
      .catch(() => { if (active) setDoctors([]); })
      .finally(() => { if (active) setLoadingDoctors(false); });
    return () => { active = false; };
  }, [loadedDepartment]);

  const load = useCallback(async (departmentId: string) => {
    const id = departmentId.trim();
    if (!id) return;
    const request = ++loadSequence.current;
    setLoading(true);
    setError(null);
    try {
      const [nextCurrent, nextArchive] = await Promise.all([
        shiftHandoverApi.current(id),
        shiftHandoverApi.list(id, 0, 20),
      ]);
      if (request !== loadSequence.current) return;
      setCurrent(nextCurrent);
      setArchiveSelection(null);
      setArchive(nextArchive);
      setLoadedDepartment(id);
      setIncludedAmendments(new Set());
      if (nextCurrent) {
        const handoverId = nextCurrent.handover.handover.id;
        const [nextAmendments, nextReports] = await Promise.all([
          shiftHandoverApi.amendments(handoverId, 0, 100),
          shiftHandoverApi.reports(handoverId, 0, 20),
        ]);
        if (request !== loadSequence.current) return;
        setAmendments(nextAmendments.items);
        setReports(nextReports.items);
      } else {
        setAmendments([]);
        setReports([]);
      }
    } catch (reason) {
      if (request !== loadSequence.current) return;
      setCurrent(null);
      setArchive(null);
      setError(message(reason, 'Не вдалося завантажити передачу. Дані не вигадуються.'));
    } finally {
      if (request === loadSequence.current) setLoading(false);
    }
  }, []);

   async function refresh() {
    if (archiveSelection) await openArchive(archiveSelection);
    else await load(loadedDepartment);
  }

  async function openArchive(id: string) {
    const request = ++loadSequence.current;
    setLoading(true);
    setError(null);
    try {
      const [view, nextProgress, nextAmendments, nextReports] = await Promise.all([
        shiftHandoverApi.get(id), shiftHandoverApi.progress(id),
        shiftHandoverApi.amendments(id, 0, 100), shiftHandoverApi.reports(id, 0, 20),
      ]);
      if (request !== loadSequence.current) return;
      setCurrent({ handover: view, role: current?.role ?? 'UNKNOWN', progress: nextProgress,
        shift: { date: view.incomingDate }, noImplicitCreation: true });
      setArchiveSelection(id);
      setAmendments(nextAmendments.items);
      setReports(nextReports.items);
      setIncludedAmendments(new Set());
    } catch {
      if (request === loadSequence.current) {
        setCurrent(null);
        setError('Архівну передачу не вдалося відкрити. Перевірте доступ та оновіть архів.');
      }
    } finally { if (request === loadSequence.current) setLoading(false); }
  }

  const handover = current?.handover;
  const result = handover?.handover;
  const progress = current?.progress;
  const mutation = (operation: string): HandoverMutation | null => result ? {
    requestKey: requestKeys.current.get(operation) ?? newRequestKey(operation, requestKeys.current),
    expectedVersion: result.version,
    revision: result.revision,
  } : null;

  async function noShow(event: FormEvent) {
    event.preventDefault();
    const input = mutation('no-show');
    if (!result || !input || !noShowReason.trim()) return;
    setBusy(true);
    setError(null);
    try {
      await shiftHandoverApi.noShow(result.id, input, noShowReason.trim());
      requestKeys.current.delete('no-show');
      setNoShowReason('');
      setNotice('Неприбуття записано. Прийняття заблоковано до явного призначення приймача.');
      await refresh();
    } catch (reason) {
      setError(message(reason, 'Не вдалося записати неприбуття.'));
    } finally {
      setBusy(false);
    }
  }

  async function reassign(event: FormEvent) {
    event.preventDefault();
    const input = mutation('recipient-assign');
    const doctorId = Number(recipientDoctor);
    if (!result || !input || !Number.isSafeInteger(doctorId) || doctorId <= 0 || !recipientReason.trim()) return;
    setBusy(true);
    setError(null);
    try {
      await shiftHandoverApi.reassignRecipient(result.id, input, doctorId, recipientReason.trim());
      requestKeys.current.delete('recipient-assign');
      setRecipientReason('');
      setRecipientDoctor('');
      setNotice('Приймача перепризначено. Новому лікарю потрібні власні перегляди та ознайомлення.');
      await refresh();
    } catch (reason) {
      setError(message(reason, 'Не вдалося перепризначити приймача.'));
    } finally {
      setBusy(false);
    }
  }

  async function printPdf() {
    if (!result || !current) return;
    setBusy(true);
    setError(null);
    try {
      const operation = `report:${result.id}:${result.revision}:${[...includedAmendments].sort().join(',')}`;
      const report = await shiftHandoverApi.createReport(
        result.id,
        result.revision,
        [...includedAmendments],
        requestKeys.current.get(operation) ?? newRequestKey(operation, requestKeys.current),
      );
      const pdf = await shiftHandoverApi.reportPdf(result.id, report.id);
      const url = URL.createObjectURL(pdf);
      const link = document.createElement('a');
      link.href = url;
      link.download = report.fileName;
      document.body.appendChild(link);
      link.click();
      link.remove();
      URL.revokeObjectURL(url);
      requestKeys.current.delete(operation);
      setNotice(`Створено незмінний PDF ${report.fileName}; SHA-256 ${report.pdfSha256}.`);
      await refresh();
    } catch (reason) {
      setError(message(reason, 'Не вдалося створити PDF. Непідтверджені дані не додаються.'));
    } finally {
      setBusy(false);
    }
  }

  async function draftPrint() {
    if (!result || busy) return;
    setBusy(true);
    setError(null);
    try {
      const pdf = await shiftHandoverApi.draftReportPdf(result.id, result.revision);
      await printPdfBlob(pdf);
      setNotice('Чернетку передано діалогу друку. Вона позначена як НЕ ПРИЙНЯТО і не є підтвердженим звітом.');
    } catch (reason) {
      setError(message(reason, 'Не вдалося підготувати чернетку. Підтверджений звіт не створено.'));
    } finally {
      setBusy(false);
    }
  }

  async function existingReport(report: HandoverReport, print: boolean) {
    if (busy) return;
    setBusy(true);
    setError(null);
    try {
      const pdf = await shiftHandoverApi.reportPdf(report.handoverId, report.id);
      if (print) {
        await printPdfBlob(pdf);
        setNotice('PDF передано діалогу друку. Фізичний друк застосунок не підтверджує.');
      } else {
        const url = URL.createObjectURL(pdf);
        const link = document.createElement('a');
        link.href = url; link.download = report.fileName;
        document.body.appendChild(link); link.click(); link.remove();
        URL.revokeObjectURL(url);
      }
    } catch (failure) { setError(message(failure, 'Не вдалося відкрити збережений PDF. Новий артефакт не створено.')); }
    finally { setBusy(false); }
  }

  return (
    <PageContainer className="py-4 sm:py-6">
      <div className="mb-5">
        <h1 className="text-2xl font-semibold">Передача зміни</h1>
        <p className="mt-1 text-sm text-muted-foreground">
          Робоча сторінка поточної зміни 08:00–08:00 · Europe/Kyiv. Без автоматичного створення чи підтвердження.
        </p>
      </div>

      <Card className="mb-5">
        <CardHeader><CardTitle>Відділення</CardTitle></CardHeader>
        <CardContent>
          <form className="flex flex-col gap-3 sm:flex-row sm:items-end" onSubmit={event => {
            event.preventDefault();
            void load(department);
          }}>
            <div className="flex-1">
              <Label htmlFor="handover-department">Відділення</Label>
              <select id="handover-department" value={department} disabled={loadingDepartments}
                onChange={event => setDepartment(event.target.value)}
                className="min-h-11 w-full rounded border bg-background p-2">
                <option value="">{loadingDepartments ? 'Завантаження відділень…' : 'Оберіть відділення'}</option>
                {departments.map(option => <option key={option.id} value={option.id}>
                  {`Відділення ${option.id.slice(0, 8)}…`}
                  {option.activeEpisodes != null ? ` · активних епізодів: ${option.activeEpisodes}` : ''}
                  {option.member ? ' · ви член' : ''}
                </option>)}
              </select>
            </div>
            <Button type="submit" disabled={!department.trim() || loading || loadingDepartments}>Завантажити</Button>
          </form>
          {departmentsError && <Alert variant="destructive" className="mt-3"><AlertDescription>{departmentsError}</AlertDescription></Alert>}
          {!loadingDepartments && !departmentsError && departments.length === 0 && <Alert className="mt-3">
            <AlertDescription>Немає відділень, доступних цьому користувачу. Зверніться до адміністратора, щоб він призначив лікарів у відділенні.</AlertDescription>
          </Alert>}
          <a className="mt-3 inline-block text-sm underline" href="/handover/algorithm.png" target="_blank" rel="noreferrer"
            aria-label="Відкрити оригінальну пам’ятку окремо, лише для читання">Оригінальна пам’ятка окремо</a>
        </CardContent>
      </Card>

      {error && <Alert variant="destructive" className="mb-5"><AlertTitle>Помилка</AlertTitle><AlertDescription>{error}</AlertDescription></Alert>}
      {notice && <Alert className="mb-5" role="status"><AlertTitle>Збережено</AlertTitle><AlertDescription>{notice}</AlertDescription></Alert>}
      {archiveSelection && <Alert className="mb-5"><AlertTitle>Відкрита архівна передача</AlertTitle>
        <AlertDescription>Це вибраний запис архіву, а не автоматично визначена поточна зміна.
          <Button type="button" variant="outline" disabled={loading || busy} onClick={() => void load(loadedDepartment)}>Повернутися до поточної зміни</Button>
        </AlertDescription></Alert>}
      <p className="sr-only" role="status" aria-live="polite">{loading ? 'Завантаження передачі' : 'Готово'}</p>

      {loading ? <p role="status">Завантаження…</p> : !current ? (
        <Alert>
          <AlertTitle>{error ? 'Стан передачі недоступний' : !loadedDepartment ? 'Оберіть відділення та завантажте передачу' : 'Немає поточної передачі'}</AlertTitle>
          <AlertDescription>{error ? 'Відсутність передачі не підтверджено. ' : ''}Поточна зміна не створюється автоматично. Архів не підміняє поточний стан. Немає даних ≠ нуль клінічних подій.</AlertDescription>
        </Alert>
      ) : handover && result && progress ? (
        <div className="space-y-5">
          <Card>
            <CardHeader>
              <div className="flex flex-wrap items-center gap-2">
                <CardTitle>Редакція {result.revision}</CardTitle>
                <Badge variant="outline">{handoverStatusLabel(result.status)}</Badge>
                <Badge variant="outline">version {result.version}</Badge>
                {handover.noShow && <Badge variant="destructive">NO_SHOW</Badge>}
              </div>
            </CardHeader>
            <CardContent className="space-y-3">
              <p><span className="font-medium">ID:</span> {result.id}</p>
              <p><span className="font-medium">Дата вхідної зміни:</span> {handover.incomingDate}</p>
              <p><span className="font-medium">Відділення:</span> {handover.departmentId}</p>
              <p><span className="font-medium">Здається:</span> {handover.outgoingDoctorId}; <span className="font-medium">початковий приймач:</span> {handover.originalIncomingDoctorId}; <span className="font-medium">поточний:</span> {handover.incomingDoctorId}</p>
              <p><span className="font-medium">assignmentEpoch:</span> {handover.assignmentEpoch}; <span className="font-medium">роль:</span> {current.role}</p>
              <p className="whitespace-pre-wrap break-words"><span className="font-medium">Підсумок:</span> {handover.summary || 'UNAVAILABLE'}</p>
              <p><span className="font-medium">Явне «без питань»:</span> {handover.noIssues ? 'так' : 'ні'}</p>
            </CardContent>
          </Card>

          <Card>
            <CardHeader><CardTitle>Прогрес і блокування</CardTitle></CardHeader>
            <CardContent className="space-y-3">
              <p>Дії: {progress.allowedActions.length ? progress.allowedActions.join(', ') : 'немає доступних серверних дій'}</p>
              <p>Картки: переглянуто {progress.reviewProgress.reviewedCards} з {progress.reviewProgress.totalCards}; не переглянуто {progress.reviewProgress.unreviewedCards}. Ознайомлення з джерелом: {progress.reviewProgress.sourceAcknowledged ? 'так' : 'ні'}.</p>
              <p>Джерело: {progress.dataFreshness.sourceType}; стан {progress.dataFreshness.status}; автоматичне джерело: {progress.dataFreshness.manual ? 'ручний резерв' : 'UNAVAILABLE'}; contentVersion {progress.dataFreshness.contentVersion}.</p>
              <p className="text-muted-foreground">{progress.dataFreshness.note}</p>
              {progress.blockingReasons.length === 0 ? <p>Немає повідомлених сервером блокерів. Окремі параметри дії та нова версія все одно перевіряються.</p> : (
                <ul className="list-disc space-y-1 pl-5">
                  {progress.blockingReasons.map(reason => <li key={`${reason.code}:${reason.message}`}><strong>{reason.code}</strong>: {reason.message}</li>)}
                </ul>
              )}
              <Button type="button" variant="outline" onClick={() => void refresh()} disabled={busy}>Оновити серверний стан</Button>
            </CardContent>
          </Card>

          <HandoverSourceChanges key={`${result.id}:${result.revision}:${result.version}`} handover={result}
            canResolve={progress.allowedActions.includes('SOURCE_CHANGE_RESOLVE')} onResolved={refresh} />
          <HandoverActions key={`actions:${result.id}:${result.version}`} view={handover}
            allowed={progress.allowedActions} onChanged={refresh} />
          <HandoverPatients key={`patients:${result.id}:${result.version}`} handover={result} departmentId={loadedDepartment}
            canReview={progress.allowedActions.includes('REVIEW')} canEdit={progress.allowedActions.includes('EDIT')} onChanged={refresh} />
          <HandoverSourcePanel key={`source:${result.id}:${result.version}`} handover={result}
            allowed={progress.allowedActions} onChanged={refresh} />
          {progress.allowedActions.includes('NEXT_SHIFT') && <HandoverNextShift key={`next:${result.id}`}
            view={handover} onChanged={refresh} />}
          <HandoverAmendments key={`amendments:${result.id}:${result.version}`} handover={result}
            amendments={amendments} allowed={progress.allowedActions} onChanged={refresh} />
          <HandoverRevisionHistory key={`history:${result.id}:${result.revision}`} id={result.id} latest={result.revision} />
          <HandoverTasks key={`tasks:${result.id}:${result.revision}:${result.version}`} id={result.id}
            revision={result.revision} departmentId={loadedDepartment}
            canEdit={progress.allowedActions.includes('EDIT')} onChanged={refresh} />
          <HandoverNotifications key={`notifications:${result.id}:${result.version}`} handoverId={result.id}
            onChanged={refresh} />

          {progress.allowedActions.includes('NO_SHOW') && (
            <Card>
              <CardHeader><CardTitle>Неприбуття очікуваного лікаря</CardTitle></CardHeader>
              <CardContent>
                <form className="space-y-3" onSubmit={noShow}>
                  <Label htmlFor="no-show-reason">Причина неприбуття</Label>
                  <Input id="no-show-reason" value={noShowReason} onChange={event => setNoShowReason(event.target.value)} maxLength={500} />
                  <Button type="submit" disabled={busy || !noShowReason.trim()}>Зафіксувати NO_SHOW</Button>
                </form>
              </CardContent>
            </Card>
          )}

          {progress.allowedActions.includes('RECIPIENT_ASSIGN') && (
            <Card>
              <CardHeader><CardTitle>Тимчасовий приймач</CardTitle></CardHeader>
              <CardContent>
                <form className="grid gap-3 sm:grid-cols-2" onSubmit={reassign}>
                  <div><Label htmlFor="recipient-id">Новий приймач</Label>
                    <select id="recipient-id" value={recipientDoctor} disabled={loadingDoctors}
                      onChange={event => setRecipientDoctor(event.target.value)}
                      className="min-h-11 w-full rounded border bg-background p-2">
                      <option value="">{loadingDoctors ? 'Завантаження лікарів…' : 'Оберіть лікаря'}</option>
                      {doctors.filter(doctor => doctor.userId !== handover.outgoingDoctorId
                        && doctor.userId !== handover.incomingDoctorId).map(doctor => <option key={doctor.userId}
                          value={doctor.userId}>{doctor.fullName} ({doctor.login})</option>)}
                    </select></div>
                  <div><Label htmlFor="recipient-reason">Причина перепризначення</Label><Input id="recipient-reason" value={recipientReason} onChange={event => setRecipientReason(event.target.value)} maxLength={500} /></div>
                  <Button className="sm:col-span-2" type="submit" disabled={busy || !recipientDoctor.trim() || !recipientReason.trim()}>Перепризначити</Button>
                </form>
              </CardContent>
            </Card>
          )}

          <Card>
            <CardHeader><CardTitle>Підтверджені доповнення</CardTitle></CardHeader>
            <CardContent className="space-y-3">
              <p className="text-muted-foreground">Включайте лише явно обрані ACKNOWLEDGED. Чернетки й SUBMITTED не додаються.</p>
              {amendments.filter(item => item.status === 'ACKNOWLEDGED').length === 0 ? <p>Немає підтверджених доповнень.</p> : amendments.filter(item => item.status === 'ACKNOWLEDGED').map(item => (
                <label key={item.id} className="flex min-h-11 items-start gap-2 rounded border p-2">
                  <input type="checkbox" checked={includedAmendments.has(item.id)} onChange={event => {
                    setIncludedAmendments(previous => {
                      const next = new Set(previous);
                      if (event.target.checked) next.add(item.id); else next.delete(item.id);
                      return next;
                    });
                  }} />
                  <span className="break-words"><strong>{item.id}</strong><br />{item.content}<br />{item.reason}</span>
                </label>
              ))}
            </CardContent>
          </Card>

          <Card>
            <CardHeader><CardTitle>PDF та історія друку</CardTitle></CardHeader>
            <CardContent className="space-y-3">
              <Button type="button" onClick={() => void printPdf()} disabled={busy || result.status !== 'COMPLETED'}>Створити незмінний PDF</Button>
              <Button type="button" variant="outline" onClick={() => void draftPrint()} disabled={busy || result.status === 'COMPLETED'}>Друкувати чернетку (не прийнято)</Button>
              <p className="text-sm text-muted-foreground">PDF доступний лише за підтвердженою revision; непідтверджені дані не додаються.</p>
              <p className="text-sm text-muted-foreground">Чернетка до прийняття має явне маркування «НЕ ПРИЙНЯТО» і не створює артефакт звіту.</p>
              {reports.length === 0 ? <p>Немає створених PDF.</p> : <ul className="space-y-3">{reports.map(report => <li key={report.id} className="break-words">
                {report.fileName}; revision {report.revision}; {report.printedAt}; SHA-256 {report.pdfSha256}
                <div className="flex flex-wrap gap-2">
                  <Button type="button" variant="outline" disabled={busy} onClick={() => void existingReport(report, false)}>Завантажити PDF {report.id}</Button>
                  <Button type="button" variant="outline" disabled={busy} onClick={() => void existingReport(report, true)}>Друкувати PDF {report.id}</Button>
                </div>
              </li>)}</ul>}
            </CardContent>
          </Card>
        </div>
      ) : null}

      {archive && <HandoverArchive key={`${loadedDepartment}:${archive.total}:${result?.version ?? ''}`}
        departmentId={loadedDepartment} initial={archive} onOpen={openArchive} />}
      {loadedDepartment && <HandoverOperations key={loadedDepartment} departmentId={loadedDepartment} />}
      {handover && <HandoverMeetingSummary key={`summary:${handover.handover.id}`} handoverId={handover.handover.id}
        canAttest={current?.role === 'DOCTOR' || current?.role === 'HEAD_OF_DEPARTMENT'} />}
      {loadedDepartment && <HandoverCreate key={`create:${loadedDepartment}`} departmentId={loadedDepartment} onCreated={openArchive} />}
      {loadedDepartment && <HandoverPpr key={`ppr:${loadedDepartment}`} departmentId={loadedDepartment} onChanged={refresh} />}
    </PageContainer>
  );
}

function newRequestKey(operation: string, keys: Map<string, string>): string {
  const key = crypto.randomUUID();
  keys.set(operation, key);
  return key;
}

function message(error: unknown, fallback: string): string {
  if (typeof error === 'object' && error !== null && 'response' in error) {
    const response = (error as { response?: { data?: { message?: unknown } } }).response;
    if (typeof response?.data?.message === 'string') return response.data.message;
  }
  return error instanceof Error ? error.message : fallback;
}
