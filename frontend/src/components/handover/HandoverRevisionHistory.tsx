import { useState } from 'react';
import { shiftHandoverApi, type HandoverPatientCard, type HandoverRevision } from '@/api/shiftHandover';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import {
  NOT_AVAILABLE,
  cardFieldLabel,
  cardValueLabel,
  inclusionReasonLabel,
  patientLabel,
  roleLabel,
  sideLabel,
} from '@/lib/handoverLabels';

/** Historical evidence is read-only and never feeds current confirmation controls. */
export function HandoverRevisionHistory({ id, latest }: { id: string; latest: number }) {
  const [number, setNumber] = useState(String(latest));
  const [revision, setRevision] = useState<HandoverRevision | null>(null);
  const [cards, setCards] = useState<HandoverPatientCard[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  async function load() {
    const requested = Number(number);
    if (!Number.isSafeInteger(requested) || requested < 1 || requested > latest) {
      setError(`Вкажіть редакцію від 1 до ${latest}.`);
      return;
    }
    setBusy(true); setError(null); setRevision(null); setCards([]);
    try {
      const [data, patients] = await Promise.all([
        shiftHandoverApi.revision(id, requested), shiftHandoverApi.patientCards(id, requested),
      ]);
      setRevision(data); setCards(patients);
    } catch { setError('Історична редакція недоступна. Поточні дані замість неї не підставляються.'); }
    finally { setBusy(false); }
  }
  return <Card>
    <CardHeader><CardTitle>Історичні редакції · лише читання</CardTitle></CardHeader>
    <CardContent className="space-y-3" aria-busy={busy}>
      <form className="flex flex-wrap items-end gap-2" onSubmit={event => { event.preventDefault(); void load(); }}>
        <div><Label htmlFor="handover-history-revision">Номер редакції для історичного перегляду</Label>
          <Input id="handover-history-revision" type="number" min={1} max={latest} disabled={busy} value={number} onChange={event => setNumber(event.target.value)} />
        </div>
        <Button type="submit" variant="outline" disabled={busy}>Відкрити історичну редакцію</Button>
      </form>
      {error && <Alert variant="destructive"><AlertDescription>{error}</AlertDescription></Alert>}
      {revision && <section className="space-y-3">
        <h3 className="font-semibold">Переглядається редакція {revision.revision}</h3>
        <p>{revision.frozenAt ? `Зафіксована: ${revision.frozenAt}` : 'Редакція ще не зафіксована. Це не остаточний звіт.'}</p>
        <p className="whitespace-pre-wrap">{revision.summary || NOT_AVAILABLE}</p>
        <p>Явне «без питань»: {revision.noIssues ? 'так' : 'ні'}</p>
        {(['OUTGOING', 'INCOMING'] as const).map(side => {
          const confirmation = revision.confirmations.find(item => item.side === side);
          return <p key={side}>{sideLabel(side)}: {confirmation
            ? `фактичний автор № ${confirmation.actorId}, роль ${roleLabel(confirmation.actorRole)}, ${confirmation.confirmedAt}; адміністративне: ${confirmation.administrative ? 'так' : 'ні'}; заміщений лікар № ${confirmation.replacedDoctorId}; причина: ${confirmation.reason ?? NOT_AVAILABLE}`
            : 'очікується / не зафіксовано в цій редакції'}</p>;
        })}
        {cards.map(card => <details key={card.id} className="rounded border p-3 [overflow-wrap:anywhere]">
          <summary className="min-h-11 cursor-pointer">Історична картка · {patientLabel(card.patientId, card.patientName)} · картка {card.id}</summary>
          <p>Листок: {card.prescriptionListId ?? NOT_AVAILABLE}; статус: {card.prescriptionStatus ?? NOT_AVAILABLE}</p>
          <p>Причина включення: {inclusionReasonLabel(card.inclusionReason)}</p>
          <dl>{Object.entries(card.content).map(([key, value]) => <div key={key}><dt className="font-medium">{cardFieldLabel(key)}</dt>
            <dd className="whitespace-pre-wrap">{cardValueLabel(key, value)}</dd></div>)}</dl>
        </details>)}
        <p>Цей перегляд не змінює робочу редакцію, особисті перегляди або підтвердження.</p>
      </section>}
    </CardContent>
  </Card>;
}
