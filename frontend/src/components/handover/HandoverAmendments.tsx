import { useRef, useState } from 'react';
import { shiftHandoverApi, type HandoverAmendment, type HandoverResult } from '@/api/shiftHandover';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Textarea } from '@/components/ui/textarea';
import { amendmentStatusLabel } from '@/lib/handoverLabels';

export function HandoverAmendments({ handover, amendments, allowed, onChanged }: {
  handover: HandoverResult; amendments: HandoverAmendment[]; allowed: string[]; onChanged: () => Promise<void>;
}) {
  const [content, setContent] = useState('');
  const [reason, setReason] = useState('');
  const [read, setRead] = useState<Set<string>>(new Set());
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const keys = useRef(new Map<string, string>());
  function key(payload: string) {
    const value = keys.current.get(payload) ?? crypto.randomUUID();
    keys.current.set(payload, value);
    return value;
  }
  async function create() {
    if (busy || !content.trim() || !reason.trim()) return;
    setBusy(true); setError(null);
    try {
      await shiftHandoverApi.createAmendment(handover.id, {
        requestKey: key(JSON.stringify([handover, content.trim(), reason.trim()])),
        expectedHandoverVersion: handover.version, originalRevision: handover.revision, content: content.trim(), reason: reason.trim(),
      });
      setContent(''); setReason('');
      await onChanged();
    } catch (failure) { showError(failure); }
    finally { setBusy(false); }
  }
  async function action(amendment: HandoverAmendment, operation: 'submit' | 'acknowledge') {
    if (busy || operation === 'acknowledge' && !read.has(amendment.id)) return;
    setBusy(true); setError(null);
    try {
      await shiftHandoverApi.amendmentAction(handover.id, amendment, operation,
        key(JSON.stringify([operation, amendment.id, amendment.version])));
      await onChanged();
    } catch (failure) { showError(failure); }
    finally { setBusy(false); }
  }
  function showError(failure: unknown) {
    setError((failure as { response?: { data?: { message?: string } } })?.response?.data?.message
      || 'Доповнення не підтверджено. Перевірте повноваження, версію та поточний серверний стан.');
  }
  return <Card>
    <CardHeader><CardTitle>Життєвий цикл доповнень</CardTitle></CardHeader>
    <CardContent className="space-y-3" aria-busy={busy}>
      <p>Доповнення не переписує оригінальну передачу. Подання та особисте ознайомлення — різні дії. PDF включає лише явно обрані підтверджені доповнення.</p>
      {error && <Alert variant="destructive"><AlertDescription>{error}</AlertDescription></Alert>}
      {allowed.includes('AMEND') && <form className="space-y-3" onSubmit={event => { event.preventDefault(); void create(); }}>
        <Label htmlFor="handover-amendment-content">Зміст нового доповнення</Label>
        <Textarea id="handover-amendment-content" disabled={busy} maxLength={20000} value={content} onChange={event => setContent(event.target.value)} />
        <Label htmlFor="handover-amendment-reason">Причина нового доповнення</Label>
        <Input id="handover-amendment-reason" disabled={busy} maxLength={500} value={reason} onChange={event => setReason(event.target.value)} />
        <Button type="submit" disabled={busy || !content.trim() || !reason.trim()}>Створити чернетку доповнення</Button>
      </form>}
      {amendments.map(amendment => <section key={`${amendment.id}:${amendment.version}`} className="space-y-2 rounded border p-3 [overflow-wrap:anywhere]">
        <p>{amendment.id} · {amendmentStatusLabel(amendment.status)} · вихідна редакція {amendment.originalRevision} · версія {amendment.version}</p>
        <p className="whitespace-pre-wrap">{amendment.content}</p>
        <p>Причина: {amendment.reason}; автор: {amendment.authorId}; відповідальний: {amendment.responsibleDoctorId}</p>
        {allowed.includes('AMEND') && amendment.status === 'DRAFT' && <Button type="button" disabled={busy}
          onClick={() => void action(amendment, 'submit')}>Подати доповнення</Button>}
        {allowed.includes('AMEND_ACK') && amendment.status === 'SUBMITTED' && <>
          <label className="flex min-h-11 items-center gap-2"><input type="checkbox" checked={read.has(amendment.id)} disabled={busy}
            onChange={event => setRead(previous => {
              const next = new Set(previous); if (event.target.checked) next.add(amendment.id); else next.delete(amendment.id); return next;
            })} />Особисто прочитав доповнення {amendment.id}</label>
          <Button type="button" disabled={busy || !read.has(amendment.id)} onClick={() => void action(amendment, 'acknowledge')}>Підтвердити ознайомлення з доповненням</Button>
        </>}
        {amendment.status === 'ACKNOWLEDGED' && <p>Ознайомився: {amendment.acknowledgedBy}; {amendment.acknowledgedAt}</p>}
      </section>)}
    </CardContent>
  </Card>;
}
