import { useRef, useState } from 'react';
import { shiftHandoverApi, type HandoverView } from '@/api/shiftHandover';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Label } from '@/components/ui/label';
import { Input } from '@/components/ui/input';
import { Textarea } from '@/components/ui/textarea';

type Action = 'EDIT' | 'READY' | 'SUBMIT' | 'ACCEPT' | 'RETURN' | 'WITHDRAW';
const labels: Record<Action, string> = {
  EDIT: 'Зберегти підсумок', READY: 'Позначити готовність', SUBMIT: 'Зміну здав',
  ACCEPT: 'Зміну прийняв', RETURN: 'Повернути з причиною', WITHDRAW: 'Відкликати з причиною',
};

/** Aggregate confirmation, never per-patient acceptance. Server remains authoritative. */
export function HandoverActions({ view, allowed, onChanged }: {
  view: HandoverView; allowed: string[]; onChanged: () => Promise<void>;
}) {
  const [summary, setSummary] = useState(view.summary);
  const [noIssues, setNoIssues] = useState(view.noIssues);
  const [checklist, setChecklist] = useState(false);
  const [reason, setReason] = useState('');
  const [administrative, setAdministrative] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const attempts = useRef(new Map<string, string>());
  const errorRef = useRef<HTMLDivElement>(null);
  const dirty = summary !== view.summary || noIssues !== view.noIssues;
  const visible = (Object.keys(labels) as Action[]).filter(action => allowed.includes(action));

  async function execute(action: Action) {
    if (busy || !allowed.includes(action)) return;
    setBusy(true);
    setError(null);
    const input = { summary, noIssues, checklist, administrative, reason: reason.trim() };
    const fingerprint = JSON.stringify([view.handover, action, input]);
    const key = attempts.current.get(fingerprint) ?? crypto.randomUUID();
    attempts.current.set(fingerprint, key);
    try {
      await shiftHandoverApi.command(view.handover.id, {
        requestKey: key, expectedVersion: view.handover.version, revision: view.handover.revision,
      }, action, input);
      await onChanged();
    } catch (failure) {
      const response = (failure as { response?: { data?: { message?: string } } })?.response?.data;
      setError(response?.message || 'Дію не підтверджено. Оновіть дані; автоматичного повтору підтвердження немає.');
      queueMicrotask(() => errorRef.current?.focus());
    } finally { setBusy(false); }
  }

  return <Card>
    <CardHeader><CardTitle>Дії з передачею зміни</CardTitle></CardHeader>
    <CardContent className="space-y-3" aria-busy={busy}>
      <p>Здача та прийняття стосуються всієї редакції {view.handover.revision}, а не окремого пацієнта. Час і фактичного автора визначає сервер.</p>
      {allowed.includes('EDIT') && <>
        <Label htmlFor="handover-summary">Підсумок зміни / наради</Label>
        <Textarea id="handover-summary" value={summary} maxLength={20000} disabled={busy} onChange={event => setSummary(event.target.value)} />
        <label className="flex min-h-11 items-center gap-2"><input type="checkbox" checked={noIssues} disabled={busy}
          onChange={event => setNoIssues(event.target.checked)} />Явно підтверджую відсутність питань передачі</label>
        {dirty && <p role="status">Є незбережені зміни. Спочатку збережіть підсумок.</p>}
      </>}
      {allowed.includes('ACCEPT') && <label className="flex min-h-11 items-center gap-2">
        <input type="checkbox" checked={checklist} disabled={busy} onChange={event => setChecklist(event.target.checked)} />
        Підтверджую контрольний перелік і особисте ознайомлення з усією передачею
      </label>}
      {(allowed.includes('SUBMIT') || allowed.includes('ACCEPT')) && <label className="flex min-h-11 items-center gap-2">
        <input type="checkbox" checked={administrative} disabled={busy} onChange={event => setAdministrative(event.target.checked)} />
        Адміністративне підтвердження замість призначеного лікаря (лише за чинним персональним повноваженням)
      </label>}
      <Label htmlFor="handover-action-reason">Причина повернення / відкликання / адміністративного підтвердження</Label>
      <Input id="handover-action-reason" value={reason} maxLength={500} disabled={busy} onChange={event => setReason(event.target.value)} />
      {error && <div ref={errorRef} tabIndex={-1}><Alert variant="destructive"><AlertDescription>{error}</AlertDescription></Alert></div>}
      <div className="flex flex-wrap gap-2">{visible.map(action => <Button key={action} type="button"
        disabled={busy || (action !== 'EDIT' && dirty) || (action === 'ACCEPT' && !checklist)
          || ((['RETURN', 'WITHDRAW'].includes(action) || administrative) && !reason.trim())}
        onClick={() => void execute(action)}>{labels[action]}</Button>)}</div>
      {visible.length === 0 && <p>Немає доступних серверних дій. Причини блокування наведено вище.</p>}
    </CardContent>
  </Card>;
}
