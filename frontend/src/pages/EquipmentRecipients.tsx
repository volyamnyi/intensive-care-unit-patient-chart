import { useEffect, useState } from 'react';
import { isAxiosError } from 'axios';
import client from '../api/client';

const endpoint = '/equipment-checks/schedule/recipients';

type Recipients = { faults: string; missed: string; revision: number };

const fields = [
  {
    key: 'faults',
    title: 'Несправності обладнання',
    hint: 'Адреси тих, хто має отримувати повідомлення про виявлену несправність.',
    example: 'service@example.org; engineer@example.org',
  },
  {
    key: 'missed',
    title: 'Пропущені планові перевірки',
    hint: 'Адреси тих, кому надійде перелік неперевірених кабінетів за графіком.',
    example: 'manager@example.org; coordinator@example.org',
  },
] as const;

/**
 * Two independent recipient lists (#535). Saving them never enables automatic
 * mail and never chooses the manual-test recipient. The server owns splitting,
 * Jakarta Mail validation, dedup and the separate recipients revision; this
 * form only marks the failing field and refreshes after 409.
 */
export default function EquipmentRecipients({ onChanged }: { onChanged?: () => void }) {
  const [saved, setSaved] = useState<Recipients | null>(null);
  const [draft, setDraft] = useState({ faults: '', missed: '' });
  const [errorField, setErrorField] = useState('');
  const [notice, setNotice] = useState('');
  const [loadError, setLoadError] = useState(false);
  const [busy, setBusy] = useState(false);
  const [conflict, setConflict] = useState(false);
  const [reload, setReload] = useState(0);

  useEffect(() => {
    let active = true;
    setSaved(null);
    setLoadError(false);
    setNotice('');
    setConflict(false);
    setErrorField('');
    client
      .get(endpoint)
      .then(({ data }) => {
        if (!active) return;
        const recipients = data as Recipients;
        setSaved(recipients);
        setDraft({ faults: recipients.faults, missed: recipients.missed });
      })
      .catch(() => {
        if (active) setLoadError(true);
      });
    return () => {
      active = false;
    };
  }, [reload]);

  async function save() {
    if (!saved || busy || conflict) return;
    setBusy(true);
    setNotice('');
    setErrorField('');
    try {
      const { data } = await client.put<Recipients>(endpoint, {
        ...draft,
        revision: saved.revision,
      });
      setSaved(data);
      setDraft({ faults: data.faults, missed: data.missed });
      setNotice('Списки отримувачів збережено.');
      onChanged?.();
    } catch (error) {
      if (isAxiosError(error) && error.response?.status === 400) {
        const field = (error.response.data as { field?: string } | undefined)?.field;
        setErrorField(field === 'faults' || field === 'missed' ? field : '');
        setNotice(
          field === 'faults' || field === 'missed'
            ? ''
            : 'Не вдалося перевірити адреси. Перевірте обидва поля.',
        );
      } else if (isAxiosError(error) && error.response?.status === 409) {
        setConflict(true);
        setNotice('Списки вже змінили. Оновіть їх перед редагуванням.');
      } else {
        setNotice('Не вдалося підтвердити збереження.');
      }
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="eq-recipients">
      <h3>Отримувачі сповіщень</h3>
      {loadError ? (
        <p role="alert">
          Не вдалося завантажити списки отримувачів.{' '}
          <button type="button" onClick={() => setReload((value) => value + 1)}>
            Оновити
          </button>
        </p>
      ) : !saved ? (
        <p role="status">Завантаження списків отримувачів…</p>
      ) : (
        <form
          className="eq-inventory-form"
          onSubmit={(event) => {
            event.preventDefault();
            void save();
          }}
        >
          {fields.map((field) => (
            <div key={field.key}>
              <label htmlFor={`eq-mail-${field.key}`}>{field.title}</label>
              <p id={`eq-hint-${field.key}`}>
                {field.hint} Відокремлюйте адреси крапкою з комою (;) або новим рядком.
              </p>
              <textarea
                id={`eq-mail-${field.key}`}
                rows={2}
                value={draft[field.key]}
                placeholder={field.example}
                aria-describedby={`eq-hint-${field.key}`}
                aria-invalid={errorField === field.key || undefined}
                disabled={busy || conflict}
                onChange={(event) => {
                  setDraft({ ...draft, [field.key]: event.target.value });
                  setErrorField('');
                  setNotice('');
                }}
              />
              {errorField === field.key && (
                <p role="alert">
                  Перевірте адреси в цьому полі. Приклад: {field.example}
                </p>
              )}
            </div>
          ))}
          <div>
            <button
              className="eq-submit"
              type="submit"
              disabled={
                busy
                || conflict
                || (draft.faults === saved.faults && draft.missed === saved.missed)
              }
            >
              Зберегти отримувачів
            </button>
          </div>
        </form>
      )}
      {notice && <p role="status">{notice}</p>}
      {conflict && (
        <button type="button" onClick={() => setReload((value) => value + 1)}>
          Оновити списки
        </button>
      )}
    </section>
  );
}