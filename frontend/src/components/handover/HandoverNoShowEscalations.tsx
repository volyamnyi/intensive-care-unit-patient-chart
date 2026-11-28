import { useEffect, useState } from 'react';
import { shiftHandoverApi, type HandoverNoShowEscalation } from '@/api/shiftHandover';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { NOT_AVAILABLE, NO_SHOW_ESCALATION_STATUS_LABELS } from '@/lib/handoverLabels';

/** Real in-app channel: the head of department sees and acknowledges the no-show escalation. */
export function HandoverNoShowEscalations({ handoverId, canAcknowledge, onChanged }: {
  handoverId: string; canAcknowledge: boolean; onChanged: () => Promise<void>;
}) {
  const [items, setItems] = useState<HandoverNoShowEscalation[] | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function load() {
    setBusy(true);
    setError(null);
    try {
      setItems(await shiftHandoverApi.noShowEscalations(handoverId));
    } catch {
      setItems(null);
      setError('Стан інформування завідувача недоступний.');
    } finally {
      setBusy(false);
    }
  }

  useEffect(() => {
    void load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [handoverId]);

  async function acknowledge(item: HandoverNoShowEscalation) {
    if (busy) return;
    setBusy(true);
    setError(null);
    try {
      await shiftHandoverApi.acknowledgeNoShowEscalation(handoverId, item.id);
      await load();
      await onChanged();
    } catch (failure) {
      const message = (failure as { response?: { data?: { message?: string } } })?.response?.data?.message;
      setError(message ?? 'Підтвердження ознайомлення не збережено.');
    } finally {
      setBusy(false);
    }
  }

  if (items === null && !error) {
    return null;
  }
  if (items && items.length === 0 && !error) {
    return null;
  }

  return <Card>
    <CardHeader><CardTitle>Інформування завідувача про неприбуття</CardTitle></CardHeader>
    <CardContent className="space-y-3" aria-busy={busy}>
      <p>Це реальний внутрішній канал: завідувач бачить ескалацію та підтверджує ознайомлення.</p>
      {error && <Alert variant="destructive"><AlertDescription>{error}</AlertDescription></Alert>}
      {items?.length === 0 && <p>{NOT_AVAILABLE}: ескалацій немає.</p>}
      {items?.map(item => <section key={item.id} className="space-y-2 rounded border p-3 [overflow-wrap:anywhere]">
        <p><strong>{NO_SHOW_ESCALATION_STATUS_LABELS[item.status] ?? 'Невідомий стан'}</strong> · редакція {item.revision}</p>
        <p>Очікуваний лікар № {item.expectedDoctorId}; автор № {item.authorId}; отримувач № {item.recipientUserId}</p>
        <p>Причина: {item.reason}; створено: {item.createdAt}</p>
        {item.acknowledgedAt && <p>Ознайомлення: {item.acknowledgedAt}, користувач № {item.acknowledgedBy}</p>}
        {canAcknowledge && item.status === 'PENDING' && <Button type="button" variant="outline" disabled={busy}
          onClick={() => void acknowledge(item)}>Підтвердити ознайомлення</Button>}
      </section>)}
    </CardContent>
  </Card>;
}