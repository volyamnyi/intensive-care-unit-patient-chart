import { useState } from 'react';
import { shiftHandoverApi, type HandoverNotification } from '@/api/shiftHandover';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import {
  NOT_AVAILABLE,
  notificationActionLabel,
  notificationErrorLabel,
  notificationStatusLabel,
} from '@/lib/handoverLabels';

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
        Повідомлення в черзі вихідних сповіщень не доводить доставку. <strong>Очікує доставки</strong> означає очікування,
        <strong> Доставка не вдалася</strong> — зафіксовану невдалу спробу, <strong>Доставлено</strong> — підтверджену
        доставку налаштованим транспортом.
      </p>
      <Button type="button" variant="outline" disabled={busy} onClick={() => void load()}>
        Завантажити стан доставки
      </Button>
      {error && <Alert variant="destructive"><AlertDescription>{error}</AlertDescription></Alert>}
      <p role="status">
        {items === null ? 'Стан доставки не завантажено.' : `Записів у черзі сповіщень: ${items.length}.`}
      </p>
      {items?.length === 0 && <p>Для цієї передачі ще немає записів у черзі сповіщень.</p>}
      {items?.map(item => <article key={item.eventId} className="rounded border p-3 [overflow-wrap:anywhere]">
        <p>
          <strong>{notificationStatusLabel(item.status)}</strong> · подія {item.eventId} · дія {notificationActionLabel(item.action)}
        </p>
        <p>Спроб: {item.attempts}; остання спроба: {item.lastAttemptAt ?? NOT_AVAILABLE}; доставлено: {item.deliveredAt ?? NOT_AVAILABLE}</p>
        {item.lastError && <p>Причина помилки: {notificationErrorLabel(item.lastError)}</p>}
        {item.reason && <p className="whitespace-pre-wrap">Причина: {item.reason}</p>}
        {item.status === 'FAILED' && <Button type="button" variant="outline" disabled={busy}
          onClick={() => void retry(item)}>Повторити доставку</Button>}
      </article>)}
    </CardContent>
  </Card>;
}
