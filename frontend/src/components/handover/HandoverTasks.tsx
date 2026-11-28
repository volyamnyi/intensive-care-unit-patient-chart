import { useEffect, useState } from 'react';
import { shiftHandoverApi, type HandoverPrescriptionListOption, type HandoverTask, type HandoverTaskSnapshot } from '@/api/shiftHandover';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { NOT_AVAILABLE, NOT_KNOWN, patientLabel, taskSourceLabel, taskStatusLabel } from '@/lib/handoverLabels';

export function HandoverTasks({ id, revision, departmentId, canEdit, onChanged }: {
  id: string; revision: number; departmentId: string; canEdit: boolean; onChanged: () => Promise<void>;
}) {
  const [tasks, setTasks] = useState<HandoverTask[] | null>(null);
  const [lists, setLists] = useState<HandoverPrescriptionListOption[]>([]);
  const [snapshots, setSnapshots] = useState<HandoverTaskSnapshot[] | null>(null);
  const [reasons, setReasons] = useState<Record<string, string>>({});
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [action, setAction] = useState('');
  const [responsible, setResponsible] = useState('');
  const [condition, setCondition] = useState('');
  const [risks, setRisks] = useState('');
  const [createReason, setCreateReason] = useState('');
  const [taskId, setTaskId] = useState<string | null>(null);
  const [prescriptionListId, setPrescriptionListId] = useState('');

  useEffect(() => {
    let active = true;
    shiftHandoverApi.departmentPrescriptionLists(departmentId)
      .then(options => { if (active) setLists(options); })
      .catch(() => { if (active) setLists([]); });
    return () => { active = false; };
  }, [departmentId]);

  async function load() {
    setBusy(true);
    setError(null);
    setTasks(null);
    setSnapshots(null);
    try {
      const [live, frozen] = await Promise.all([
        shiftHandoverApi.tasks(id), shiftHandoverApi.taskSnapshots(id, revision),
      ]);
      setTasks(live);
      setSnapshots(frozen);
    } catch { setError('Завдання недоступні. Відсутність завдань не підтверджена.'); }
    finally { setBusy(false); }
  }

  async function update(task: HandoverTask, status: string) {
    const reason = reasons[task.taskId]?.trim();
    if (busy || !canEdit || !reason) return;
    setBusy(true);
    setError(null);
    try {
      await shiftHandoverApi.updateTask(task, status, reason);
      setTasks(null);
      setSnapshots(null);
      await onChanged();
    } catch {
      setError('Зміну не підтверджено. Оновіть завдання: сервер перевіряє права й версію. Автоматичного повтору немає.');
    } finally { setBusy(false); }
  }
  async function create() {
    if (busy || !canEdit || !action.trim() || !responsible.trim() || !condition.trim() || !createReason.trim()
      || !risks.trim()) return;
    const identity = taskId ?? crypto.randomUUID();
    setTaskId(identity);
    setBusy(true);
    setError(null);
    try {
      await shiftHandoverApi.createTask(id, revision, identity, action.trim(), responsible.trim(), condition.trim(),
        createReason.trim(), undefined, risks.trim(), prescriptionListId.trim());
      await onChanged();
    } catch {
      setError('Створення не підтверджено. Перезавантажте список і перевірте завдання перед повторенням; дубль автоматично не створюється.');
    } finally { setBusy(false); }
  }

  return <Card>
    <CardHeader><CardTitle>Завдання та знімок здачі</CardTitle></CardHeader>
    <CardContent className="space-y-3" aria-busy={busy}>
      <p>Поточний стан завдань не підміняє знімок редакції {revision}. Прийняття зміни не завершує завдання автоматично.</p>
      <Button type="button" variant="outline" onClick={() => void load()} disabled={busy}>Завантажити завдання</Button>
      {canEdit && <details className="rounded border p-3">
        <summary className="min-h-11 cursor-pointer">Додати ручне завдання</summary>
        <form className="space-y-3" onSubmit={event => { event.preventDefault(); void create(); }}>
          <Label htmlFor="handover-new-task-list">Листок лікарських призначень (необов’язково)</Label>
          <select id="handover-new-task-list" value={prescriptionListId} disabled={busy || taskId !== null}
            onChange={event => setPrescriptionListId(event.target.value)}
            className="min-h-11 w-full rounded border bg-background p-2">
            <option value="">Без листка</option>
            {lists.map(item => <option key={item.listId} value={item.listId}>
              {`${patientLabel(item.patientId, item.patientName)} · ${item.documentName ?? 'Листок'} · ${item.status}`}
            </option>)}
          </select>
          <p>Завдання з чинним епізодом додає пацієнта до «Інших питань передачі» з причиною TASK. Це не встановлює ППР.</p>
          <Label htmlFor="handover-new-task-action">Дія завдання</Label>
          <Input id="handover-new-task-action" value={action} maxLength={2000} disabled={busy || taskId !== null} onChange={event => setAction(event.target.value)} />
          <Label htmlFor="handover-new-task-responsible">Відповідальний за завдання</Label>
          <Input id="handover-new-task-responsible" value={responsible} maxLength={500} disabled={busy || taskId !== null} onChange={event => setResponsible(event.target.value)} />
          <Label htmlFor="handover-new-task-condition">Строк або умова виконання</Label>
          <Input id="handover-new-task-condition" value={condition} maxLength={500} disabled={busy || taskId !== null} onChange={event => setCondition(event.target.value)} />
          <Label htmlFor="handover-new-task-risks">Особливості та ризики</Label>
          <Input id="handover-new-task-risks" value={risks} maxLength={2000} disabled={busy || taskId !== null}
            onChange={event => setRisks(event.target.value)} />
          <Label htmlFor="handover-new-task-reason">Підстава ручного завдання</Label>
          <Input id="handover-new-task-reason" value={createReason} maxLength={500} disabled={busy || taskId !== null} onChange={event => setCreateReason(event.target.value)} />
          <p>Це завдання передачі зміни, не нове лікарське призначення. Клінічне лікування не змінюється.</p>
          {taskId && <p className="[overflow-wrap:anywhere]">Номер спроби: {taskId}. Поля зафіксовано до перевірки результату.</p>}
          <Button type="submit" disabled={busy || taskId !== null || !action.trim() || !responsible.trim() || !condition.trim() || !createReason.trim() || !risks.trim()}>Створити ручне завдання</Button>
        </form>
      </details>}
      {error && <Alert variant="destructive"><AlertDescription>{error}</AlertDescription></Alert>}
      <div role="status">{busy ? 'Обробка завдань…' : tasks === null ? 'Дані не завантажено.'
        : tasks.length === 0 ? 'Немає записаних поточних завдань. Повнота зовнішніх джерел не підтверджена.' : `Поточних завдань: ${tasks.length}`}</div>
      {tasks?.map(task => <section key={task.taskId} aria-label={`Завдання ${task.taskId}`} className="space-y-2 rounded border p-3 [overflow-wrap:anywhere]">
        <p className="whitespace-pre-wrap">{task.action}</p>
        <p>{taskStatusLabel(task.status)}{task.overdue ? ' · ПРОСТРОЧЕНО' : ''}; відповідальний: {task.responsible ?? NOT_KNOWN}</p>
        <p>Строк: {task.dueAt ?? NOT_KNOWN}; умова: {task.dueCondition ?? NOT_AVAILABLE}; джерело: {taskSourceLabel(task.source)}; версія: {task.version}</p>
        <p>Особливості та ризики: {task.risks ?? NOT_AVAILABLE}</p>
        {canEdit && !['COMPLETED', 'CANCELLED'].includes(task.status) && <>
          <Label htmlFor={`task-reason-${task.taskId}`}>Підстава зміни завдання</Label>
          <Input id={`task-reason-${task.taskId}`} maxLength={500} disabled={busy}
            value={reasons[task.taskId] ?? ''} onChange={event => setReasons(previous => ({ ...previous, [task.taskId]: event.target.value }))} />
          <div className="flex flex-wrap gap-2">
            {(['IN_PROGRESS', 'COMPLETED', 'CANCELLED'] as const).map(status => <Button key={status} type="button"
              variant="outline" disabled={busy || !reasons[task.taskId]?.trim() || task.status === status}
              onClick={() => void update(task, status)}>{status === 'IN_PROGRESS' ? 'В роботі' : status === 'COMPLETED' ? 'Підтвердити виконання' : 'Скасувати з причиною'}</Button>)}
          </div>
        </>}
      </section>)}
      <h3 className="font-semibold">Незмінний знімок редакції {revision}</h3>
      {snapshots === null ? <p>Знімок не завантажено.</p> : snapshots.length === 0
        ? <p>Немає зафіксованих завдань цієї редакції. Це не підтвердження відсутності клінічних завдань.</p>
        : <ul className="space-y-2">{snapshots.map(task => <li key={task.taskId} className="whitespace-pre-wrap [overflow-wrap:anywhere]">
          {task.action} · {taskStatusLabel(task.status)} · {task.responsible ?? NOT_KNOWN} · версія завдання {task.taskVersion} · ризики: {task.risks ?? NOT_AVAILABLE}
        </li>)}</ul>}
    </CardContent>
  </Card>;
}
