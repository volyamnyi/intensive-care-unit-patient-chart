import { useRef, useState } from 'react';
import { shiftHandoverApi, type HandoverResult, type HandoverSourceChange } from '@/api/shiftHandover';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import {
  NOT_AVAILABLE,
  sourceChangeStatusLabel,
  sourceChangeTypeLabel,
} from '@/lib/handoverLabels';

/** Real server evidence only; deliberately separate from synthetic prototype data. */
export function HandoverSourceChanges({ handover, canResolve, onResolved }: {
  handover: HandoverResult; canResolve: boolean; onResolved: () => Promise<void>;
}) {
  const [changes, setChanges] = useState<HandoverSourceChange[] | null>(null);
  const [reasons, setReasons] = useState<Record<string, string>>({});
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const keys = useRef(new Map<string, { key: string; payload: string }>());

  async function load() {
    setBusy(true);
    setError(null);
    try {
      setChanges(await shiftHandoverApi.sourceChanges(handover.id, handover.revision));
    } catch {
      setChanges(null);
      setError('Не вдалося завантажити зміни джерел. Їх відсутність не підтверджена.');
    } finally { setBusy(false); }
  }

  async function resolve(change: HandoverSourceChange, status: 'APPLIED' | 'DISMISSED') {
    const reason = reasons[change.id]?.trim();
    if (busy || !canResolve || !reason) return;
    const payload = JSON.stringify([change.id, status, reason, handover.version, handover.revision]);
    const previous = keys.current.get(change.id);
    const key = previous?.payload === payload ? previous.key : crypto.randomUUID();
    keys.current.set(change.id, { key, payload });
    setBusy(true);
    setError(null);
    try {
      await shiftHandoverApi.resolveSourceChange(handover.id, change.id, {
        requestKey: key, expectedVersion: handover.version, revision: handover.revision,
      }, status, reason);
      setChanges(null);
      await onResolved();
    } catch (failure) {
      const message = (failure as { response?: { data?: { message?: string } } })?.response?.data?.message;
      setError(message || 'Рішення не підтверджено. Оновіть серверний стан перед повторенням.');
    } finally { setBusy(false); }
  }

  return <Card>
    <CardHeader><CardTitle>Зміни джерел · редакція {handover.revision}</CardTitle></CardHeader>
    <CardContent className="space-y-3" aria-busy={busy}>
      <p>Застосування фіксує ваше рішення, але не переносить клінічні дані автоматично. Спочатку перевірте та оновіть картки. Відхилення потребує обґрунтування.</p>
      {!canResolve && <p>Зафіксовану редакцію не редагують. Для опрацювання потрібні відкликання або повернення та відповідні права.</p>}
      <Button type="button" variant="outline" disabled={busy} onClick={() => void load()}>Завантажити зміни джерел</Button>
      {error && <Alert variant="destructive"><AlertDescription>{error}</AlertDescription></Alert>}
      <div role="status">{busy ? 'Обробка змін джерел…' : changes?.length === 0
        ? 'Немає записаних змін у цій редакції. Це не доказ повноти зовнішнього моніторингу.'
        : changes === null ? 'Зміни ще не завантажено.' : `Записаних змін: ${changes.length}`}</div>
      {changes?.map(change => <section key={change.id} aria-label={`Зміна ${change.id}`} className="space-y-2 rounded border p-3 [overflow-wrap:anywhere]">
        <p>{sourceChangeTypeLabel(change.changeType)} · {sourceChangeStatusLabel(change.status)} · {change.createdAt}</p>
        <p>Подія джерела: {change.sourceEventId}; листок: {change.prescriptionListId ?? NOT_AVAILABLE}</p>
        {change.reason && <p>Рішення: {change.reason}; автор: {change.resolvedBy ?? NOT_AVAILABLE}</p>}
        {canResolve && change.status === 'PENDING' && <>
          <Label htmlFor={`source-reason-${change.id}`}>Причина рішення</Label>
          <Input id={`source-reason-${change.id}`} maxLength={1000} disabled={busy}
            value={reasons[change.id] ?? ''} onChange={event => setReasons(previous => ({ ...previous, [change.id]: event.target.value }))} />
          <div className="flex flex-wrap gap-2">
            <Button type="button" disabled={busy || !reasons[change.id]?.trim()} onClick={() => void resolve(change, 'APPLIED')}>Застосовано після перевірки</Button>
            <Button type="button" variant="outline" disabled={busy || !reasons[change.id]?.trim()} onClick={() => void resolve(change, 'DISMISSED')}>Відхилити з причиною</Button>
          </div>
        </>}
      </section>)}
    </CardContent>
  </Card>;
}
