import { useEffect, useRef, useState } from 'react';
import { shiftHandoverApi, type HandoverListPprEvent, type HandoverPrescriptionListOption } from '@/api/shiftHandover';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { patientLabel } from '@/lib/handoverLabels';

export function HandoverPpr({ departmentId, onChanged }: { departmentId: string; onChanged: () => Promise<void> }) {
  const [listId, setListId] = useState('');
  const [lists, setLists] = useState<HandoverPrescriptionListOption[]>([]);
  const [loadingLists, setLoadingLists] = useState(true);
  const [listsError, setListsError] = useState<string | null>(null);
  const [loadedList, setLoadedList] = useState('');
  const [events, setEvents] = useState<HandoverListPprEvent[] | null>(null);
  const [reason, setReason] = useState('');
  const [permitted, setPermitted] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const keys = useRef(new Map<string, string>());

  useEffect(() => {
    let active = true;
    setLoadingLists(true);
    setListsError(null);
    shiftHandoverApi.departmentPrescriptionLists(departmentId)
      .then(options => { if (active) setLists(options); })
      .catch(() => { if (active) setListsError('Список активних листків відділення недоступний.'); })
      .finally(() => { if (active) setLoadingLists(false); });
    return () => { active = false; };
  }, [departmentId]);

  async function load() {
    if (!listId || busy) return;
    setBusy(true); setError(null); setEvents(null); setPermitted(false);
    try {
      const [history, permissions] = await Promise.all([
        shiftHandoverApi.listPprHistory(departmentId, listId), shiftHandoverApi.capabilities(departmentId),
      ]);
      setLoadedList(listId); setEvents(history); setPermitted(permissions.canChangePpr === true);
    } catch { setError('Історія ППР недоступна. Ознака не вважається знятою або неактивною.'); }
    finally { setBusy(false); }
  }
  async function change(active: boolean) {
    if (busy || !permitted || events === null || loadedList !== listId || !reason.trim()) return;
    const expectedSourceVersion = events.length ? events[events.length - 1].sourceVersion : 0;
    const payload = { departmentId, expectedSourceVersion, active, reason: reason.trim() };
    const fingerprint = JSON.stringify([loadedList, payload]);
    const requestKey = keys.current.get(fingerprint) ?? crypto.randomUUID();
    keys.current.set(fingerprint, requestKey);
    setBusy(true); setError(null);
    try {
      await shiftHandoverApi.changeListPpr(loadedList, { requestKey, ...payload });
      setEvents(await shiftHandoverApi.listPprHistory(departmentId, loadedList));
      setReason('');
      await onChanged();
    } catch (failure) {
      setEvents(null);
      setError((failure as { response?: { data?: { message?: string } } })?.response?.data?.message
        || 'Зміну ППР не підтверджено. Оновіть історію перед повторенням.');
    } finally {
      setBusy(false);
    }
  }
  const latest = events?.at(-1);
  return <Card className="mt-5">
    <CardHeader><CardTitle>ППР листка лікарських призначень · явне рішення лікаря</CardTitle></CardHeader>
    <CardContent className="space-y-3" aria-busy={busy}>
      <p>Ознака належить листку, не профілю пацієнта. Зняття не видаляє історію чи картки. Це локальне джерело ручного ППР, не автоматичний ризик і не запис у МІС.</p>
      <form className="space-y-2" onSubmit={event => { event.preventDefault(); void load(); }}>
        <Label htmlFor="ppr-list">Листок для ППР</Label>
        <select id="ppr-list" disabled={busy || loadingLists} value={listId} onChange={event => {
          setListId(event.target.value); setEvents(null); setPermitted(false);
        }} className="min-h-11 w-full rounded border bg-background p-2">
          <option value="">{loadingLists ? 'Завантаження листків…' : 'Оберіть листок'}</option>
          {lists.map(item => <option key={item.listId} value={item.listId}>
            {`${patientLabel(item.patientId, item.patientName)} · ${item.documentName ?? 'Листок'} · ${item.status}`}
          </option>)}
        </select>
        {listsError && <Alert variant="destructive"><AlertDescription>{listsError}</AlertDescription></Alert>}
        {!loadingLists && !listsError && lists.length === 0 && <Alert>
          <AlertDescription>Немає активних листків цього відділення.</AlertDescription>
        </Alert>}
        <Button type="submit" variant="outline" disabled={busy || !listId}>Завантажити історію ППР</Button>
      </form>
      {error && <Alert variant="destructive"><AlertDescription>{error}</AlertDescription></Alert>}
      <p role="status">Стан ППР: {latest ? latest.active ? 'активний' : 'явно знятий' : 'Невідомо — немає перевіреного рішення'}</p>
      {permitted && events !== null && <>
        <Label htmlFor="ppr-reason">Причина встановлення або зняття ППР</Label>
        <Input id="ppr-reason" disabled={busy} maxLength={500} value={reason} onChange={event => setReason(event.target.value)} />
        <div className="flex flex-wrap gap-2">
          <Button type="button" disabled={busy || !reason.trim()} onClick={() => void change(true)}>Явно встановити ППР</Button>
          <Button type="button" variant="outline" disabled={busy || !reason.trim()} onClick={() => void change(false)}>Явно зняти ППР</Button>
        </div>
      </>}
      {events && <ul className="space-y-2">{events.map(item => <li key={item.id} className="[overflow-wrap:anywhere]">
        Версія {item.sourceVersion} · {item.active ? 'Встановлено' : 'Знято'} · автор {item.actorId} · {item.recordedAt} · {item.reason}
      </li>)}</ul>}
    </CardContent>
  </Card>;
}