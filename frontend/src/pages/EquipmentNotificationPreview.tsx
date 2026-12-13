import { useEffect, useRef, useState } from 'react';
import { isAxiosError } from 'axios';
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
type SendTarget = { key: string; letter: Letter };

const endpoint = '/equipment-checks/schedule/notifications';

function displayDate(iso: string): string {
  return iso.split('-').reverse().join('.');
}

/**
 * Notification preview with one explicitly confirmed manual test send (#537).
 * The server recalculates the letter before sending, so the preview is never
 * trusted as text. Opening the form, changing the date or cancelling never
 * sends; the saved recipient lists are display-only and the entered test
 * address is never stored in them.
 */
export default function EquipmentNotificationPreview({ refreshKey = 0 }: { refreshKey?: number }) {
  const [preview, setPreview] = useState<Preview | null>(null);
  const [day, setDay] = useState('');
  const [opened, setOpened] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState(false);
  const [stale, setStale] = useState(false);
  const [sendTarget, setSendTarget] = useState<SendTarget | null>(null);
  const [recipient, setRecipient] = useState('');
  const [sending, setSending] = useState(false);
  const [sendError, setSendError] = useState('');
  const [sendNotice, setSendNotice] = useState('');
  const sequence = useRef(0);
  const lastRefreshKey = useRef(refreshKey);
  const sendingRef = useRef(false);

  function resetSend() {
    setSendTarget(null);
    setRecipient('');
    setSendError('');
  }

  useEffect(() => {
    if (refreshKey !== lastRefreshKey.current) {
      lastRefreshKey.current = refreshKey;
      if (opened) {
        setStale(true);
        resetSend();
      }
    }
  }, [opened, refreshKey]);

  async function load(selected: string) {
    const request = ++sequence.current;
    setBusy(true);
    setError(false);
    setPreview(null);
    setStale(false);
    setSendNotice('');
    resetSend();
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

  function openSend(key: string, letter: Letter) {
    if (sendingRef.current || stale) return;
    setSendTarget({ key, letter });
    setRecipient('');
    setSendError('');
    setSendNotice('');
  }

  function cancelSend() {
    if (sendingRef.current) return;
    resetSend();
  }

  async function send() {
    if (!sendTarget || sendingRef.current) return;
    sendingRef.current = true;
    setSending(true);
    setSendError('');
    setSendNotice('');
    try {
      await client.post(`${endpoint}/test`, {
        day,
        recipient,
        letter: sendTarget.letter,
      });
      setSendNotice(
        'Поштовий сервер прийняв тестовий лист. Отримання адресатом перевіряється окремо.',
      );
      setSendTarget(null);
      setRecipient('');
    } catch (failure) {
      const status = isAxiosError(failure) ? failure.response?.status : undefined;
      if (status === 400) {
        setSendError('Потрібна одна електронна адреса.');
      } else if (status === 409) {
        setSendTarget(null);
        setRecipient('');
        setSendError(
          'Лист уже не актуальний. Оновіть перегляд і підтвердьте надсилання знову.',
        );
        setStale(true);
      } else if (status === 503) {
        setSendError('Відправника не налаштовано. Інші можливості працюють.');
      } else if (status === 502) {
        setSendError(
          'Поштовий сервер повернув помилку. Адресат міг не отримати лист; автоматичного повтору немає.',
        );
      } else {
        setSendError('Не вдалося надіслати тестовий лист. Спробуйте пізніше.');
      }
    } finally {
      sendingRef.current = false;
      setSending(false);
    }
  }

  function letterActions(key: string, letter: Letter) {
    if (sendTarget?.key !== key) {
      return (
        <button
          type="button"
          disabled={sending || stale}
          onClick={() => openSend(key, letter)}
        >
          Надіслати тестовий лист
        </button>
      );
    }
    return (
      <div>
        <label htmlFor="eq-notification-test-recipient">Тестова електронна адреса</label>
        <input
          id="eq-notification-test-recipient"
          type="email"
          value={recipient}
          disabled={sending}
          onChange={(event) => setRecipient(event.target.value)}
        />
        <button type="button" disabled={sending} onClick={() => void send()}>
          Підтвердити надсилання
        </button>
        <button type="button" disabled={sending} onClick={cancelSend}>
          Скасувати
        </button>
      </div>
    );
  }

  return (
    <section className="eq-notification-preview">
      <h3>Попередній перегляд сповіщень</h3>
      <button type="button" disabled={busy || sending} onClick={() => void load(day)}>
        Переглянути сповіщення
      </button>
      {opened && (
        <label>
          Дата перегляду
          <input
            type="date"
            value={day}
            disabled={busy || sending}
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
      {sendNotice && <p role="status">{sendNotice}</p>}
      {sendError && <p role="alert">{sendError}</p>}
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
          <p>
            Збережені списки отримувачів використовуються лише для відображення.
            Тестовий лист надсилається на введену адресу після окремого
            підтвердження.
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
                {letterActions(`fault-${index}`, letter)}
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
              {letterActions('missed', preview.missed)}
            </article>
          ) : (
            <p>Усі кабінети перевірено. Нагадування не потрібне.</p>
          )}
        </>
      )}
    </section>
  );
}