import { useState } from 'react';
import { shiftHandoverApi, type HandoverNotification } from '@/api/shiftHandover';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';

const labels: Record<HandoverNotification['status'], string> = {
  PENDING: 'Очікує доставки',
  FAILED: 'Доставка не вдалася',
  DELIVERED: 'Доставлено',
};

export function HandoverNotifications({ handoverId, onChanged }: {
  handoverId: string;
  onChanged: () => Promise<void>;
}) {
  const [items, setItems] = useState<HandoverNotification[] | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function load() {
    setBusy(true);
    setError(null);
    try {
      setItems(await shiftHandoverApi.notifications(handoverId));
    } catch {
      setItems(null);
      setError('Стан доставки недоступний. Це не означає, що повідомлення доставлено або не існує.');
    } finally {
      setBusy(false);
    }
  }

  async function retry(item: HandoverNotification) {
    if (busy || item.status !== 'FAILED') return;
    setBusy(true);
    setError(null);
    try {
      await shiftHandoverApi.retryNotification(handoverId, item.eventId);
      await load();
      await onChanged();
    } catch (reason) {
      const response = (reason as { response?: { data?: { message?: string } } })?.response;
      setError(response?.data?.message || 'Повторну доставку не замовлено. Оновіть фактичний стан.');
    } finally {
      setBusy(false);
    }
  }

  return <Card>
    <CardHeader><CardTitle>Стан сповіщень</CardTitle></CardHeader>
    <CardContent className="space-y-3" aria-busy={busy}>
      <p>
        Подія в outbox не доводить доставку. <strong>PENDING</strong> означає очікування,
        <strong> FAILED</strong> — зафіксовану невдалу спробу, <strong>DELIVERED</strong> — підтверджену
        доставку налаштованим транспортом.
      </p>
      <Button type="button" variant="outline" disabled={busy} onClick={() => void load()}>
        Завантажити стан доставки
      </Button>
      {error && <Alert variant="destructive"><AlertDescription>{error}</AlertDescription></Alert>}
      <p role="status">
        {items === null ? 'Стан доставки не завантажено.' : `Записів у outbox: ${items.length}.`}
      </p>
      {items?.length === 0 && <p>Для цієї передачі ще немає записів outbox.</p>}
      {items?.map(item => <article key={item.eventId} className="rounded border p-3 [overflow-wrap:anywhere]">
        <p>
          <strong>{labels[item.status]}</strong> · подія {item.eventId} · дія {item.action}
        </p>
        <p>Спроб: {item.attempts}; остання спроба: {item.lastAttemptAt ?? 'UNAVAILABLE'}; доставлено: {item.deliveredAt ?? 'UNAVAILABLE'}</p>
        {item.lastError && <p>Код помилки: {item.lastError}</p>}
        {item.reason && <p className="whitespace-pre-wrap">Причина: {item.reason}</p>}
        {item.status === 'FAILED' && <Button type="button" variant="outline" disabled={busy}
          onClick={() => void retry(item)}>Повторити доставку</Button>}
      </article>)}
    </CardContent>
  </Card>;
}
