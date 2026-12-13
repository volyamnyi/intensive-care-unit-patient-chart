import { useEffect, useRef, useState } from 'react';
import { isAxiosError } from 'axios';
import client from '../api/client';
import EquipmentRecipients from './EquipmentRecipients';
import EquipmentNotificationPreview from './EquipmentNotificationPreview';
import {
  WEEKDAYS,
  formatKyivReminder,
  formatScheduleDate,
  parseSchedule,
  weekdayName,
  type EquipmentSchedule as Schedule,
} from '../equipment/schedule';

const endpoint = '/equipment-checks/schedule';

/**
 * Weekly check schedule for #533. Dates are calculated by the server in
 * Europe/Kyiv; the browser timezone only affects nothing because every display
 * uses an explicit Kyiv formatter. Editing is limited by the parent capability;
 * recipients and mail previews are deliberately not mounted yet (#535–#537).
 */
export default function EquipmentSchedule({ canEdit }: { canEdit: boolean }) {
  const [schedule, setSchedule] = useState<Schedule | null>(null);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState(false);
  const [time, setTime] = useState('');
  const [checkDay, setCheckDay] = useState(1);
  const [reminderDay, setReminderDay] = useState(2);
  const [preview, setPreview] = useState<Schedule | null>(null);
  const [previewStatus, setPreviewStatus] = useState<'idle' | 'loading' | 'ready' | 'error'>(
    'idle',
  );
  const [notice, setNotice] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [reloadToken, setReloadToken] = useState(0);
  const [settingsVersion, setSettingsVersion] = useState(0);
  const savingRef = useRef(false);
  const previewSequence = useRef(0);

  useEffect(() => {
    let active = true;
    setLoading(true);
    setLoadError(false);
    client
      .get(endpoint)
      .then((response) => {
        if (!active) return;
        try {
          const data = parseSchedule(response.data);
          setSchedule(data);
          setTime(data.reminderTime);
          setCheckDay(data.checkDay);
          setReminderDay(data.reminderDay);
        } catch {
          setLoadError(true);
        }
      })
      .catch(() => {
        if (active) setLoadError(true);
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [reloadToken]);

  const dirty = schedule !== null
    && (time !== schedule.reminderTime
      || checkDay !== schedule.checkDay
      || reminderDay !== schedule.reminderDay);

  useEffect(() => {
    if (!schedule || !dirty || !time) {
      setPreview(null);
      setPreviewStatus('idle');
      return;
    }
    let active = true;
    const sequence = ++previewSequence.current;
    setPreviewStatus('loading');
    client
      .get(`${endpoint}/preview`, { params: { checkDay, reminderDay, time } })
      .then((response) => {
        if (!active || sequence !== previewSequence.current) return;
        try {
          setPreview(parseSchedule(response.data));
          setPreviewStatus('ready');
        } catch {
          setPreviewStatus('error');
        }
      })
      .catch(() => {
        if (active && sequence === previewSequence.current) {
          setPreviewStatus('error');
        }
      });
    return () => {
      active = false;
    };
  }, [checkDay, dirty, reminderDay, schedule, time]);

  async function save() {
    if (!schedule || !time || busy || savingRef.current || !dirty) return;
    savingRef.current = true;
    setBusy(true);
    setNotice('');
    setError('');
    try {
      const response = await client.put(endpoint, {
        checkDay,
        reminderDay,
        reminderTime: time,
        revision: schedule.revision,
      });
      const data = parseSchedule(response.data);
      setSchedule(data);
      setTime(data.reminderTime);
      setCheckDay(data.checkDay);
      setReminderDay(data.reminderDay);
      setPreview(null);
      setPreviewStatus('idle');
      setSettingsVersion((value) => value + 1);
      setNotice('Графік збережено.');
    } catch (failure) {
      if (isAxiosError(failure) && failure.response?.status === 409) {
        setError('Графік уже змінено. Перегляньте актуальні налаштування.');
        setReloadToken((value) => value + 1);
      } else {
        setError('Не вдалося підтвердити збереження.');
      }
    } finally {
      savingRef.current = false;
      setBusy(false);
    }
  }

  return (
    <section className="eq-schedule">
      <h2>Графік перевірок</h2>
      {notice && <p role="status">{notice}</p>}
      {error && <p role="alert">{error}</p>}
      {loading ? (
        <p role="status">Завантаження графіка…</p>
      ) : loadError || !schedule ? (
        <p role="alert">
          Не вдалося завантажити графік.{' '}
          <button type="button" onClick={() => setReloadToken((value) => value + 1)}>
            Оновити
          </button>
        </p>
      ) : (
        <>
          <h3>Планова перевірка — {weekdayName(schedule.checkDay)}</h3>
          <p>
            Найближчий день перевірки:{' '}
            <strong>{formatScheduleDate(schedule.nextCheck)}</strong>.
          </p>
          <h3>
            Нагадування — {weekdayName(schedule.reminderDay)} о {schedule.reminderTime}
          </h3>
          <p>
            Якщо за плановий день перевірки є кабінети без планового чек-листа,
            отримувачам нагадування заплановано один лист із їх переліком.
          </p>
          <p>
            Найближче нагадування за графіком:{' '}
            <strong>{formatKyivReminder(schedule.nextReminder)}</strong> за Києвом. За
            перевірку від {formatScheduleDate(schedule.reminderFor)}.
          </p>
          <p>
            <strong>Автоматична розсилка:</strong> вимкнено.
          </p>

          {canEdit ? (
            <form
              className="eq-inventory-form"
              onSubmit={(event) => {
                event.preventDefault();
                void save();
              }}
            >
              <fieldset disabled={busy}>
                <label>
                  День планової перевірки
                  <select
                    value={checkDay}
                    onChange={(event) => {
                      setCheckDay(Number(event.target.value));
                      setNotice('');
                      setError('');
                    }}
                  >
                    {WEEKDAYS.map((day, index) => (
                      <option key={day} value={index + 1}>
                        {day}
                      </option>
                    ))}
                  </select>
                </label>
                <label>
                  День нагадування
                  <select
                    value={reminderDay}
                    onChange={(event) => {
                      setReminderDay(Number(event.target.value));
                      setNotice('');
                      setError('');
                    }}
                  >
                    {WEEKDAYS.map((day, index) => (
                      <option key={day} value={index + 1}>
                        {day}
                      </option>
                    ))}
                  </select>
                </label>
                <label>
                  Час нагадування (Київ)
                  <input
                    type="time"
                    required
                    value={time}
                    onChange={(event) => {
                      setTime(event.target.value);
                      setNotice('');
                      setError('');
                    }}
                  />
                </label>
                {dirty && time && (
                  <p aria-live="polite">
                    {previewStatus === 'loading'
                      ? 'Розраховуємо дати…'
                      : previewStatus === 'error'
                        ? 'Не вдалося розрахувати дати.'
                        : preview
                          ? `За новим графіком: найближча перевірка ${formatScheduleDate(preview.nextCheck)}. Нагадування ${formatKyivReminder(preview.nextReminder)} за Києвом, за перевірку від ${formatScheduleDate(preview.reminderFor)}.`
                          : null}
                  </p>
                )}
                <div>
                  <button
                    className="eq-submit"
                    type="submit"
                    disabled={busy || !time || !dirty}
                  >
                    Зберегти графік
                  </button>
                </div>
              </fieldset>
            </form>
          ) : (
            <p>Редагування графіка доступне з правом керування.</p>
          )}
          {canEdit && (
            <>
              <EquipmentRecipients onChanged={() => setSettingsVersion((value) => value + 1)} />
              <EquipmentNotificationPreview refreshKey={settingsVersion} />
            </>
          )}
        </>
      )}
    </section>
  );
}