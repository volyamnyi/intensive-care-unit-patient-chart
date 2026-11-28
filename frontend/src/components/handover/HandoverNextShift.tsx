import { useEffect, useRef, useState } from 'react';
import { shiftHandoverApi, type HandoverDoctorOption, type HandoverTask, type HandoverView } from '@/api/shiftHandover';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { taskStatusLabel } from '@/lib/handoverLabels';

export function HandoverNextShift({ view, onChanged }: { view: HandoverView; onChanged: () => Promise<void> }) {
  const [date, setDate] = useState('');
  const [outgoing, setOutgoing] = useState('');
  const [incoming, setIncoming] = useState('');
  const [reason, setReason] = useState('');
  const [doctors, setDoctors] = useState<HandoverDoctorOption[]>([]);
  const [loadingDoctors, setLoadingDoctors] = useState(true);
  const [tasks, setTasks] = useState<HandoverTask[] | null>(null);
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [created, setCreated] = useState<string | null>(null);
  const keys = useRef(new Map<string, string>());

  useEffect(() => {
    let active = true;
    setLoadingDoctors(true);
    shiftHandoverApi.departmentDoctors(view.departmentId)
      .then(options => { if (active) setDoctors(options); })
      .catch(() => { if (active) setDoctors([]); })
      .finally(() => { if (active) setLoadingDoctors(false); });
    return () => { active = false; };
  }, [view.departmentId]);

  async function loadTasks() {
    setBusy(true);
    setError(null);
    try {
      const loaded = await shiftHandoverApi.tasks(view.handover.id);
      const open = loaded.filter(task => !['COMPLETED', 'CANCELLED'].includes(task.status));
      setTasks(open);
      setSelected(new Set(open.map(task => task.taskId)));
    } catch { setTasks(null); setError('Незавершені завдання недоступні. Створення заблоковане до перевірки списку.'); }
    finally { setBusy(false); }
  }
  async function create() {
    const outgoingDoctorId = Number(outgoing);
    const incomingDoctorId = Number(incoming);
    if (busy || tasks === null || created) return;
    if (!date || date <= view.incomingDate || !Number.isSafeInteger(outgoingDoctorId) || outgoingDoctorId <= 0
      || !Number.isSafeInteger(incomingDoctorId) || incomingDoctorId <= 0 || outgoingDoctorId === incomingDoctorId || !reason.trim()) {
      setError('Потрібні пізніша дата зміни, два різні лікарі відділення і причина.');
      return;
    }
    const payload = { originalRevision: view.handover.revision, assignmentEpoch: view.assignmentEpoch,
      incomingDate: date, outgoingDoctorId, incomingDoctorId, reason: reason.trim(), taskIds: [...selected].sort() };
    const fingerprint = JSON.stringify(payload);
    const requestKey = keys.current.get(fingerprint) ?? crypto.randomUUID();
    keys.current.set(fingerprint, requestKey);
    setBusy(true);
    setError(null);
    try {
      const result = await shiftHandoverApi.nextShift(view.handover.id, { requestKey, ...payload });
      setCreated(result.nextHandoverId);
      await onChanged();
    } catch (failure) {
      setError((failure as { response?: { data?: { message?: string } } })?.response?.data?.message
        || 'Наступну зміну не підтверджено. Не створюйте дубль: перевірте архів і повторіть той самий запит.');
    } finally { setBusy(false); }
  }
  return <Card>
    <CardHeader><CardTitle>Явна передача на наступну зміну</CardTitle></CardHeader>
    <CardContent className="space-y-3" aria-busy={busy}>
      <p>Оригінал залишається незмінним. Переносяться лише явно обрані незавершені завдання зі сталими номерами; підтвердження не копіюються.</p>
      <Button type="button" variant="outline" disabled={busy || !!created} onClick={() => void loadTasks()}>Перевірити завдання для наступної зміни</Button>
      {error && <Alert variant="destructive"><AlertDescription>{error}</AlertDescription></Alert>}
      {created ? <p role="status" className="[overflow-wrap:anywhere]">Створено наступну передачу: {created}</p> : <>
        {tasks?.map(task => <label key={task.taskId} className="flex min-h-11 items-center gap-2 [overflow-wrap:anywhere]">
          <input type="checkbox" checked={selected.has(task.taskId)} disabled={busy} onChange={event => setSelected(previous => {
            const next = new Set(previous); if (event.target.checked) next.add(task.taskId); else next.delete(task.taskId); return next;
          })} />{task.action} · {taskStatusLabel(task.status)} · {task.taskId} · ризики: {task.risks ?? 'Недоступно'}
        </label>)}
        <form className="grid gap-3 sm:grid-cols-2" onSubmit={event => { event.preventDefault(); void create(); }}>
          <div><Label htmlFor="next-shift-date">Дата наступної зміни</Label><Input id="next-shift-date" type="date" required disabled={busy} value={date} onChange={event => setDate(event.target.value)} /></div>
          <div><Label htmlFor="next-shift-outgoing">Здаючий наступної зміни</Label>
            <select id="next-shift-outgoing" required disabled={busy || loadingDoctors} value={outgoing}
              onChange={event => setOutgoing(event.target.value)}
              className="min-h-11 w-full rounded border bg-background p-2">
              <option value="">{loadingDoctors ? 'Завантаження…' : 'Оберіть лікаря'}</option>
              {doctors.map(doctor => <option key={doctor.userId} value={doctor.userId}>
                {doctor.fullName} ({doctor.login})
              </option>)}
            </select></div>
          <div><Label htmlFor="next-shift-incoming">Приймач наступної зміни</Label>
            <select id="next-shift-incoming" required disabled={busy || loadingDoctors} value={incoming}
              onChange={event => setIncoming(event.target.value)}
              className="min-h-11 w-full rounded border bg-background p-2">
              <option value="">{loadingDoctors ? 'Завантаження…' : 'Оберіть лікаря'}</option>
              {doctors.filter(doctor => String(doctor.userId) !== outgoing).map(doctor =>
                <option key={doctor.userId} value={doctor.userId}>
                  {doctor.fullName} ({doctor.login})
                </option>)}
            </select></div>
          <div><Label htmlFor="next-shift-reason">Причина передачі на наступну зміну</Label><Input id="next-shift-reason" required maxLength={500} disabled={busy} value={reason} onChange={event => setReason(event.target.value)} /></div>
          <Button type="submit" disabled={busy || tasks === null}>Створити наступну зміну з обраними завданнями</Button>
        </form>
      </>}
    </CardContent>
  </Card>;
}
