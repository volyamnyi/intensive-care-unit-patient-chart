import { useRef, useState } from 'react';
import { shiftHandoverApi, type HandoverResult, type HandoverSource } from '@/api/shiftHandover';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Textarea } from '@/components/ui/textarea';
import { NOT_AVAILABLE, operationalStatusLabel, sourceTypeLabel } from '@/lib/handoverLabels';

export function HandoverSourcePanel({ handover, allowed, onChanged }: {
  handover: HandoverResult; allowed: string[]; onChanged: () => Promise<void>;
}) {
  const [source, setSource] = useState<HandoverSource | null>(null);
  const [reason, setReason] = useState('');
  const [provenance, setProvenance] = useState('');
  const [complete, setComplete] = useState(false);
  const [acknowledged, setAcknowledged] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const keys = useRef(new Map<string, string>());

  async function load() {
    setBusy(true);
    setError(null);
    try { setSource(await shiftHandoverApi.source(handover.id, handover.revision)); }
    catch { setSource(null); setError('Джерело недоступне. Свіжість і повнота не підтверджені.'); }
    finally { setBusy(false); }
  }
  async function mutate(operation: 'ATTEST' | 'ACK') {
    if (busy || (operation === 'ATTEST' ? !complete || !reason.trim() || !provenance.trim() : !acknowledged)) return;
    const fingerprint = JSON.stringify([operation, handover, reason.trim(), provenance.trim(), source?.id]);
    const key = keys.current.get(fingerprint) ?? crypto.randomUUID();
    keys.current.set(fingerprint, key);
    const mutation = { requestKey: key, expectedVersion: handover.version, revision: handover.revision };
    setBusy(true);
    setError(null);
    try {
      if (operation === 'ATTEST') await shiftHandoverApi.attestSource(handover.id, mutation, reason.trim(), provenance.trim());
      else await shiftHandoverApi.acknowledgeSource(handover.id, mutation);
      await onChanged();
    } catch (failure) {
      setError((failure as { response?: { data?: { message?: string } } })?.response?.data?.message
        || 'Підтвердження не збережено. Оновіть серверний стан.');
    } finally { setBusy(false); }
  }
  return <Card>
    <CardHeader><CardTitle>Походження та ознайомлення з джерелом</CardTitle></CardHeader>
    <CardContent className="space-y-3" aria-busy={busy}>
      <p>Ручний резерв не є автоматичним підтвердженням повноти МІС. Атестація стосується лише фактично перевіреного складу поточної редакції.</p>
      <Button type="button" variant="outline" disabled={busy} onClick={() => void load()}>Завантажити походження даних</Button>
      {error && <Alert variant="destructive"><AlertDescription>{error}</AlertDescription></Alert>}
      {source && <div className="space-y-1 [overflow-wrap:anywhere]">
        <p>Режим: {sourceTypeLabel(source.mode)}; статистика: {operationalStatusLabel(source.statisticsStatus)}</p>
        <p>Атестація: {source.id ?? NOT_AVAILABLE}; автор: {source.actorId || NOT_AVAILABLE}; час: {source.attestedAt ?? NOT_AVAILABLE}</p>
        <p className="whitespace-pre-wrap">{source.provenance || NOT_AVAILABLE}</p>
        <p>{source.warning}</p>
      </div>}
      {allowed.includes('EDIT') && <>
        <Label htmlFor="source-attestation-reason">Підстава ручного резерву</Label>
        <Input id="source-attestation-reason" maxLength={500} disabled={busy} value={reason} onChange={event => setReason(event.target.value)} />
        <Label htmlFor="source-provenance">Перевірені джерела та межі покриття</Label>
        <Textarea id="source-provenance" maxLength={2000} disabled={busy} value={provenance} onChange={event => setProvenance(event.target.value)} />
        <label className="flex min-h-11 items-center gap-2"><input type="checkbox" checked={complete} disabled={busy}
          onChange={event => setComplete(event.target.checked)} />Особисто перевірив повноту ручного резерву для цієї редакції</label>
        <Button type="button" disabled={busy || !complete || !reason.trim() || !provenance.trim()}
          onClick={() => void mutate('ATTEST')}>Зафіксувати ручну атестацію</Button>
      </>}
      {allowed.includes('SOURCE_ACK') && <>
        <label className="flex min-h-11 items-center gap-2"><input type="checkbox" checked={acknowledged} disabled={busy || !source?.id}
          onChange={event => setAcknowledged(event.target.checked)} />Особисто ознайомився з наведеним джерелом та його обмеженнями</label>
        <Button type="button" disabled={busy || !source?.id || !acknowledged} onClick={() => void mutate('ACK')}>Підтвердити ознайомлення з джерелом</Button>
      </>}
    </CardContent>
  </Card>;
}
