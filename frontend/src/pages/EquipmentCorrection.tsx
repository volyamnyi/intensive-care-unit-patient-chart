import { useEffect, useRef, useState } from 'react';
import { isAxiosError } from 'axios';
import client from '../api/client';
import {
  EquipmentSheetError,
  parseCorrectionHistory,
  type EquipmentCorrectionEntry,
  type EquipmentSheet,
  type EquipmentSheetItem,
} from '../equipment/checkSheet';
import { Button } from '@/components/ui/button';

function answer(ok: boolean): string {
  return ok ? 'Так, справне' : 'Ні, несправне';
}

/**
 * Append-only correction editor for one selected sheet. The effective snapshot
 * is read from the journal row; every accepted correction advances the sheet
 * revision, so an editor opened on an older revision is closed on 409 and the
 * parent reloads the same UUID. The history is visible to readers without
 * CORRECT.
 */
export default function EquipmentCorrection({
  sheet,
  canEdit,
  onReload,
}: {
  sheet: EquipmentSheet;
  canEdit: boolean;
  onReload: (message: string) => void;
}) {
  const [panel, setPanel] = useState<'edit' | 'history' | null>(null);
  const [item, setItem] = useState<EquipmentSheetItem | null>(null);
  const [ok, setOk] = useState(false);
  const [note, setNote] = useState('');
  const [reason, setReason] = useState('');
  const [requestId, setRequestId] = useState('');
  const [pending, setPending] = useState(false);
  const [conflict, setConflict] = useState(false);
  const [error, setError] = useState('');
  const [entries, setEntries] = useState<EquipmentCorrectionEntry[] | null>(null);
  const [historyLoading, setHistoryLoading] = useState(false);
  const [historyError, setHistoryError] = useState('');
  const [editRevision, setEditRevision] = useState(sheet.revision);
  const savingRef = useRef(false);
  const endpoint = `/equipment-checks/${sheet.id}/corrections`;

  useEffect(() => {
    if (panel !== 'history') {
      return;
    }
    let active = true;
    setEntries(null);
    setHistoryError('');
    setHistoryLoading(true);
    client
      .get(endpoint)
      .then((response) => {
        if (!active) return;
        try {
          setEntries(parseCorrectionHistory(response.data));
        } catch (failure) {
          setHistoryError(
            failure instanceof EquipmentSheetError
              ? 'Отримано некоректну історію виправлень.'
              : 'Не вдалося завантажити історію виправлень.',
          );
        }
      })
      .catch(() => {
        if (active) {
          setHistoryError('Не вдалося завантажити історію виправлень.');
        }
      })
      .finally(() => {
        if (active) setHistoryLoading(false);
      });
    return () => {
      active = false;
    };
  }, [endpoint, panel, sheet.revision]);

  // A reload with a newer revision must not keep an editor bound to the old one.
  useEffect(() => {
    if (panel === 'edit' && sheet.revision !== editRevision && !pending) {
      setPanel(null);
      setConflict(false);
      setError('');
    }
  }, [editRevision, panel, pending, sheet.revision]);

  const normalizedNote = ok ? '' : note.trim();
  const changed = item !== null && (item.ok !== ok || (item.note ?? '') !== normalizedNote);

  function startEdit() {
    setPanel('edit');
    setItem(null);
    setOk(false);
    setNote('');
    setReason('');
    setRequestId(crypto.randomUUID());
    setConflict(false);
    setError('');
    setEditRevision(sheet.revision);
  }

  function select(id: number) {
    const selected = sheet.items.find((candidate) => candidate.id === id) ?? null;
    setItem(selected);
    setOk(selected?.ok ?? false);
    setNote(selected?.note ?? '');
    setError('');
    setConflict(false);
  }

  function refreshAfterConflict() {
    setPanel(null);
    setConflict(false);
    setError('');
    onReload('Журнал оновлено.');
  }

  async function save() {
    if (!item || pending || conflict || !changed || reason.trim() === '' || savingRef.current) {
      return;
    }
    savingRef.current = true;
    setPending(true);
    setError('');
    try {
      await client.post(endpoint, {
        requestId,
        revision: sheet.revision,
        item: item.id,
        ok,
        note: normalizedNote,
        reason: reason.trim(),
      });
      setPanel(null);
      setItem(null);
      setReason('');
      setConflict(false);
      setRequestId(crypto.randomUUID());
      onReload('Виправлення збережено.');
    } catch (failure) {
      if (isAxiosError(failure) && failure.response?.status === 409) {
        setConflict(true);
        setError('Запис уже змінився. Оновіть журнал, щоб переглянути актуальну версію.');
      } else if (isAxiosError(failure) && failure.response?.status === 400) {
        setError('Дані не збережено: перевірте опис і причину або оновіть журнал.');
      } else {
        setError('Не вдалося підтвердити збереження. Повторіть запит з тим самим ID.');
      }
    } finally {
      savingRef.current = false;
      setPending(false);
    }
  }

  return (
    <div className="eq-correction">
      <div className="eq-correction-actions">
        {sheet.revision > 0 && (
          <Button
            type="button"
            size="sm"
            variant="outline"
            aria-expanded={panel === 'history'}
            disabled={pending}
            onClick={() => {
              setError('');
              setPanel(panel === 'history' ? null : 'history');
            }}
          >
            Виправлено · Історія ({sheet.revision})
          </Button>
        )}
        {canEdit && panel !== 'edit' && (
          <Button type="button" size="sm" variant="outline" onClick={startEdit}>
            Виправити запис
          </Button>
        )}
      </div>

      {panel === 'history' && (
        <div className="eq-correction-history">
          {historyLoading ? (
            <p role="status">Завантаження історії виправлень…</p>
          ) : historyError ? (
            <p role="alert">{historyError}</p>
          ) : entries && entries.length > 0 ? (
            <ol>
              {entries.map((entry) => (
                <li key={entry.revision}>
                  <strong>
                    {entry.name} · № {entry.item}
                  </strong>
                  <p>
                    Було: {answer(entry.wasOk)}
                    {entry.wasNote ? ` — ${entry.wasNote}` : ''}
                  </p>
                  <p>
                    Стало: {answer(entry.ok)}
                    {entry.note ? ` — ${entry.note}` : ''}
                  </p>
                  <p>Причина: {entry.reason}</p>
                  <p>
                    {entry.time} · {entry.actor}
                  </p>
                </li>
              ))}
            </ol>
          ) : (
            <p>Історія виправлень порожня.</p>
          )}
        </div>
      )}

      {panel === 'edit' && (
        <form
          className="eq-inventory-form"
          onSubmit={(event) => {
            event.preventDefault();
            void save();
          }}
        >
          <fieldset disabled={pending || conflict}>
            <h3>Виправлення позиції</h3>
            <label>
              Обладнання
              <select
                value={item?.id ?? ''}
                onChange={(event) => select(Number(event.target.value))}
              >
                <option value="">Оберіть апарат</option>
                {sheet.items.map((candidate) => (
                  <option key={candidate.id} value={candidate.id}>
                    {candidate.name} · № {candidate.id}
                  </option>
                ))}
              </select>
            </label>
            {item && (
              <>
                <p>
                  Поточний запис: {answer(item.ok)}
                  {item.note ? ` — ${item.note}` : ''}
                </p>
                <label>
                  Справність
                  <select value={String(ok)} onChange={(event) => setOk(event.target.value === 'true')}>
                    <option value="true">{answer(true)}</option>
                    <option value="false">{answer(false)}</option>
                  </select>
                </label>
                {!ok && (
                  <label>
                    Опис несправності
                    <textarea
                      value={note}
                      maxLength={1000}
                      onChange={(event) => setNote(event.target.value)}
                    />
                  </label>
                )}
                <label>
                  Причина виправлення
                  <textarea
                    required
                    value={reason}
                    maxLength={1000}
                    onChange={(event) => setReason(event.target.value)}
                  />
                </label>
              </>
            )}
            <button
              className="eq-submit"
              type="submit"
              disabled={!item || !changed || reason.trim() === '' || pending || conflict}
            >
              Зберегти виправлення
            </button>
          </fieldset>
          <Button
            type="button"
            size="sm"
            variant="outline"
            disabled={pending}
            onClick={() => {
              setPanel(null);
              setError('');
              setConflict(false);
            }}
          >
            Скасувати
          </Button>
        </form>
      )}

      {error && (
        <p role="alert">
          {error}{' '}
          {conflict && (
            <Button type="button" size="sm" variant="outline" onClick={refreshAfterConflict}>
              Оновити журнал
            </Button>
          )}
        </p>
      )}
    </div>
  );
}