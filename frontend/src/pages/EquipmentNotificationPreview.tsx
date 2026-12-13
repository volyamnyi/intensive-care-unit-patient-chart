import { useEffect, useRef, useState } from 'react';
import client from '../api/client';

type Letter = { subject: string; body: string };
type Preview = {
  day: string;
  reminderAt: string;
  checkFor: string;
  faultRecipients: string;
  missedRecipients: string;
  faults: Letter[];
  missed: Letter | null;
  applicable: boolean;
};

const endpoint = '/equipment-checks/schedule/notifications';

function displayDate(iso: string): string {
  return iso.split('-').reverse().join('.');
}

/**
 * Read-only notification preview (#536). It never sends mail and has no test
 * recipient field yet (#537); changing the date clears the previous letters so
 * no address or letter carries over. A schedule/recipient change marks an open
 * preview stale and offers an explicit reload.
 */
export default function EquipmentNotificationPreview({ refreshKey = 0 }: { refreshKey?: number }) {
  const [preview, setPreview] = useState<Preview | null>(null);
  const [day, setDay] = useState('');
  const [opened, setOpened] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(false);
  const [stale, setStale] = useState(false);
  const sequence = useRef(0);
  const lastRefreshKey = useRef(refreshKey);

  useEffect(() => {
    if (refreshKey !== lastRefreshKey.current) {
      lastRefreshKey.current = refreshKey;
      if (opened) {
        setStale(true);
      }
    }
  }, [opened, refreshKey]);

  async function load(selected: string) {
    const request = ++sequence.current;
    setBusy(true);
    setError(false);
    setPreview(null);
    setStale(false);
    try {
      const { data } = await client.get<Preview>(endpoint, {
        params: selected ? { day: selected } : undefined,
      });
      if (request !== sequence.current) return;
      setDay(data.day);
      setPreview(data);
      setOpened(true);
    } catch {
      if (request === sequence.current) setError(true);
    } finally {
      if (request === sequence.current) setBusy(false);
    }
  }

  return (
    <section className="eq-notification-preview">
      <h3>Попередній перегляд сповіщень</h3>
      <button type="button" disabled={busy} onClick={() => void load(day)}>
        Переглянути сповіщення
      </button>
      {opened && (
        <label>
          Дата перегляду
          <input
            type="date"
            value={day}
            disabled={busy}
            onChange={(event) => {
              if (event.target.value) {
                setDay(event.target.value);
                void load(event.target.value);
              }
            }}
          />
        </label>
      )}
      {busy && <p role="status">Завантаження попереднього перегляду…</p>}
      {error && (
        <p role="alert">
          Не вдалося завантажити попередній перегляд.{' '}
          <button type="button" onClick={() => void load(day)}>
            Спробувати ще раз
          </button>
        </p>
      )}
      {stale && (
        <p role="alert">
          Налаштування графіка або отримувачів змінилися. Оновіть перегляд.{' '}
          <button type="button" onClick={() => void load(day)}>
            Оновити перегляд
          </button>
        </p>
      )}
      {preview && (
        <>
          <p>
            Перегляд за збереженим графіком і наявними чек-листами. Автоматичну
            розсилку вимкнено.
          </p>
          <p>Дата перегляду: {displayDate(preview.day)}.</p>
          <p>
            Час нагадування за графіком — {preview.reminderAt} (Київ). Планова
            перевірка за {displayDate(preview.checkFor)}.
          </p>

          <h4>Нові несправності за обраний день</h4>
          <p>Кому: {preview.faultRecipients || 'отримувачів не вказано'}</p>
          {preview.faults.length === 0 ? (
            <p>Нових несправностей не зафіксовано.</p>
          ) : (
            preview.faults.map((letter, index) => (
              <article key={`${letter.subject}-${index}`}>
                <strong>{letter.subject}</strong>
                <p style={{ whiteSpace: 'pre-line' }}>{letter.body}</p>
              </article>
            ))
          )}

          <h4>Нагадування про пропущену перевірку</h4>
          <p>Кому: {preview.missedRecipients || 'отримувачів не вказано'}</p>
          {!preview.applicable ? (
            <p>На дату перевірки цей графік ще не діяв.</p>
          ) : preview.missed ? (
            <article>
              <strong>{preview.missed.subject}</strong>
              <p style={{ whiteSpace: 'pre-line' }}>{preview.missed.body}</p>
            </article>
          ) : (
            <p>Усі кабінети перевірено. Нагадування не потрібне.</p>
          )}
        </>
      )}
    </section>
  );
}