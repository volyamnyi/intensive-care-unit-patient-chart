import { useCallback, useEffect, useRef, useState } from 'react';
import { isAxiosError } from 'axios';
import client from '../api/client';
import {
  InventoryParseError,
  filterMovements,
  filterRetirements,
  inventoryItems,
  inventoryRooms,
  parseInventory,
  parseMovements,
  parseRetirements,
  type InventoryItemRow,
  type InventoryMovement,
  type InventoryRetirement,
  type InventoryRow,
} from '../equipment/inventory';

const endpoint = '/equipment-checks/inventory';
type Mode = 'add' | 'move' | 'replace' | 'retire' | null;
type HistoryError = '' | 'load' | 'format';
type HistoryType = 'movements' | 'retirements';

const titles: Record<Exclude<Mode, null>, string> = {
  add: 'Додати обладнання',
  move: 'Перемістити обладнання',
  replace: 'Замінити обладнання',
  retire: 'Вивести з експлуатації',
};

const reasons: Record<Exclude<Mode, null>, string> = {
  add: 'додавання',
  move: 'переміщення',
  replace: 'заміни',
  retire: 'виведення з експлуатації',
};

const success: Record<Exclude<Mode, null>, string> = {
  add: 'Обладнання додано.',
  move: 'Обладнання переміщено.',
  replace: 'Обладнання замінено.',
  retire: 'Обладнання виведено з експлуатації.',
};

/**
 * Room inventory for #531: add an item, move it, and return the latest movement
 * under MANAGE. Replacement/retirement are deliberately absent (EQ-13/#532).
 */
export default function EquipmentInventory({ onChanged }: { onChanged: () => void }) {
  const [rows, setRows] = useState<InventoryRow[]>([]);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState(false);
  const [room, setRoom] = useState(0);
  const [mode, setMode] = useState<Mode>(null);
  const [item, setItem] = useState<InventoryItemRow | null>(null);
  const [destination, setDestination] = useState(0);
  const [name, setName] = useState('');
  const [reason, setReason] = useState('');
  const [requestId, setRequestId] = useState('');
  const [pending, setPending] = useState(false);
  const savingRef = useRef(false);
  const [notice, setNotice] = useState('');
  const [error, setError] = useState('');
  const [showHistory, setShowHistory] = useState(false);
  const [historyType, setHistoryType] = useState<HistoryType>('movements');
  const [movements, setMovements] = useState<InventoryMovement[]>([]);
  const [retirements, setRetirements] = useState<InventoryRetirement[]>([]);
  const [historyStatus, setHistoryStatus] = useState<'loading' | 'ready' | 'error'>('loading');
  const [historyError, setHistoryError] = useState<HistoryError>('');
  const [historyVersion, setHistoryVersion] = useState(0);
  const [returning, setReturning] = useState<InventoryMovement | null>(null);
  const [search, setSearch] = useState('');

  const refresh = useCallback(async () => {
    try {
      const response = await client.get(endpoint);
      setRows(parseInventory(response.data));
      setLoadError(false);
    } catch {
      setLoadError(true);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void refresh();
  }, [refresh]);

  useEffect(() => {
    if (!showHistory) {
      return;
    }
    let active = true;
    setHistoryStatus('loading');
    setHistoryError('');
    client
      .get(`${endpoint}/${historyType}`)
      .then((response) => {
        if (!active) return;
        try {
          if (historyType === 'movements') {
            setMovements(parseMovements(response.data));
          } else {
            setRetirements(parseRetirements(response.data));
          }
          setHistoryStatus('ready');
        } catch (failure) {
          setHistoryError(failure instanceof InventoryParseError ? 'format' : 'load');
          setHistoryStatus('error');
        }
      })
      .catch(() => {
        if (active) {
          setHistoryError('load');
          setHistoryStatus('error');
        }
      });
    return () => {
      active = false;
    };
  }, [historyType, historyVersion, showHistory]);

  const rooms = inventoryRooms(rows);
  const items = inventoryItems(rows, room);
  const visibleMovements = filterMovements(movements, search);
  const visibleRetirements = filterRetirements(retirements, search);

  function clearForm() {
    setMode(null);
    setItem(null);
    setDestination(0);
    setName('');
    setReason('');
    setError('');
    setRequestId('');
  }

  function openAdd() {
    setMode('add');
    setItem(null);
    setDestination(0);
    setName('');
    setReason('');
    setRequestId(crypto.randomUUID());
    setError('');
    setNotice('');
    setReturning(null);
  }

  function openItemMode(next: 'move' | 'replace' | 'retire', row: InventoryItemRow) {
    setMode(next);
    setItem(row);
    setDestination(0);
    setName('');
    setReason('');
    setRequestId(crypto.randomUUID());
    setError('');
    setNotice('');
    setReturning(null);
  }

  function openHistory() {
    setMode(null);
    setItem(null);
    setReturning(null);
    setNotice('');
    setError('');
    setSearch('');
    setHistoryType('movements');
    setRetirements([]);
    setShowHistory(true);
    setHistoryStatus('loading');
    setHistoryVersion((value) => value + 1);
  }

  function closeHistory() {
    setShowHistory(false);
    setHistoryType('movements');
    setReturning(null);
    setSearch('');
    setNotice('');
    setError('');
    void refresh();
  }

  async function save() {
    if (!mode || pending || savingRef.current) return;
    if (reason.trim() === '') return;
    if ((mode === 'add' || mode === 'replace') && name.trim() === '') return;
    if (mode === 'move' && (!item || destination === 0)) return;
    if (mode !== 'add' && !item) return;
    savingRef.current = true;
    setPending(true);
    setError('');
    const retirement = mode === 'replace' || mode === 'retire';
    const payload = retirement
      ? {
          requestId,
          item: item!.id,
          room: item!.room,
          reason: reason.trim(),
          replacementName: mode === 'replace' ? name.trim() : null,
        }
      : mode === 'add'
        ? { requestId, toRoom: room, name: name.trim(), reason: reason.trim() }
        : {
            requestId,
            item: item!.id,
            fromRoom: item!.room,
            toRoom: destination,
            reason: reason.trim(),
          };
    try {
      await client.post(retirement ? `${endpoint}/retirements` : endpoint, payload);
      setNotice(success[mode]);
      clearForm();
      setHistoryVersion((value) => value + 1);
      await refresh();
      onChanged();
    } catch (failure) {
      if (isAxiosError(failure) && failure.response?.status === 409) {
        clearForm();
        setReturning(null);
        setHistoryVersion((value) => value + 1);
        await refresh();
        setError('Дані змінилися. Перевірте розташування та історію.');
      } else {
        setError('Не вдалося підтвердити збереження. Повторіть запит з тим самим ID.');
      }
    } finally {
      savingRef.current = false;
      setPending(false);
    }
  }

  function startReturn(movement: InventoryMovement) {
    setReturning(movement);
    setMode(null);
    setItem(null);
    setReason('');
    setRequestId(crypto.randomUUID());
    setError('');
    setNotice('');
  }

  async function confirmReturn() {
    if (!returning || reason.trim() === '' || pending || savingRef.current) return;
    savingRef.current = true;
    setPending(true);
    setError('');
    try {
      await client.post(endpoint, {
        requestId,
        item: returning.item,
        fromRoom: returning.destinationId,
        toRoom: returning.sourceId,
        reversalOf: returning.id,
        reason: reason.trim(),
      });
      setNotice(`Обладнання повернуто: ${returning.source}.`);
      setReturning(null);
      setReason('');
      setHistoryVersion((value) => value + 1);
      await refresh();
      onChanged();
    } catch (failure) {
      if (isAxiosError(failure) && failure.response?.status === 409) {
        setReturning(null);
        setHistoryVersion((value) => value + 1);
        await refresh();
        setError('Дані змінилися. Перевірте розташування та історію.');
      } else {
        setError('Не вдалося підтвердити повернення. Повторіть запит з тим самим ID.');
      }
    } finally {
      savingRef.current = false;
      setPending(false);
    }
  }

  function toggleHistory() {
    if (showHistory) {
      closeHistory();
    } else {
      openHistory();
    }
  }

  return (
    <section className="eq-inventory">
      <h2>Обладнання кабінетів</h2>
      <button type="button" aria-expanded={showHistory} disabled={pending} onClick={toggleHistory}>
        {showHistory ? 'До обладнання кабінетів' : 'Історія обладнання'}
      </button>

      {showHistory ? (
        <section className="eq-movements">
          <label>
            Вид історії
            <select
              value={historyType}
              disabled={pending}
              onChange={(event) => {
                setReturning(null);
                setError('');
                setNotice('');
                setHistoryStatus('loading');
                setHistoryType(event.target.value as HistoryType);
              }}
            >
              <option value="movements">Історія переміщень</option>
              <option value="retirements">Заміни та виведення з експлуатації</option>
            </select>
          </label>
          <label>
            Пошук за апаратом, номером або кабінетом
            <input
              type="search"
              value={search}
              disabled={pending}
              onChange={(event) => setSearch(event.target.value)}
            />
          </label>
          {historyStatus === 'loading' && <p role="status">Завантаження історії…</p>}
          {historyStatus === 'error' && (
            <p role="alert">
              {historyError === 'format'
                ? 'Отримано некоректну історію.'
                : 'Не вдалося завантажити історію.'}{' '}
              <button type="button" onClick={() => setHistoryVersion((value) => value + 1)}>
                Оновити
              </button>
            </p>
          )}
          {notice && <p role="status">{notice}</p>}
          {returning && (
            <form
              className="eq-inventory-form"
              onSubmit={(event) => {
                event.preventDefault();
                void confirmReturn();
              }}
            >
              <h3>Повернути обладнання · № {returning.item}</h3>
              <p>{returning.name}</p>
              <p>
                {returning.destination} → {returning.source}
              </p>
              <label>
                Причина повернення
                <textarea
                  autoFocus
                  required
                  maxLength={1000}
                  value={reason}
                  disabled={pending}
                  onChange={(event) => setReason(event.target.value)}
                />
              </label>
              <div>
                <button
                  className="eq-submit"
                  type="submit"
                  disabled={pending || reason.trim() === ''}
                >
                  Підтвердити повернення
                </button>
                <button
                  type="button"
                  disabled={pending}
                  onClick={() => {
                    setReturning(null);
                    setReason('');
                    setError('');
                  }}
                >
                  Скасувати
                </button>
              </div>
            </form>
          )}
          {historyStatus === 'ready' && historyType === 'movements' &&
            (visibleMovements.length > 0 ? (
              <ol>
                {visibleMovements.map((movement) => (
                  <li key={movement.id}>
                    <strong>
                      {movement.name} · № {movement.item}
                    </strong>
                    <p>
                      {movement.source} → {movement.destination}
                    </p>
                    <p>
                      {movement.time} · {movement.actor}
                    </p>
                    <p>Причина: {movement.reason}</p>
                    {movement.canReturn && !returning && (
                      <button type="button" onClick={() => startReturn(movement)}>
                        Повернути назад
                      </button>
                    )}
                  </li>
                ))}
              </ol>
            ) : (
              <p>
                {search.trim()
                  ? 'За цим запитом переміщень не знайдено.'
                  : 'Переміщень ще немає.'}
              </p>
            ))}
          {historyStatus === 'ready' && historyType === 'retirements' &&
            (visibleRetirements.length > 0 ? (
              <ol>
                {visibleRetirements.map((retirement) => (
                  <li key={retirement.id}>
                    <strong>
                      {retirement.replacementId
                        ? 'Заміна'
                        : 'Виведення з експлуатації'}{' '}
                      · {retirement.source}
                    </strong>
                    <p>
                      {retirement.name} · № {retirement.item}
                    </p>
                    {retirement.replacementId !== null && (
                      <p>
                        Новий апарат: {retirement.replacementName} · №{' '}
                        {retirement.replacementId}
                      </p>
                    )}
                    <p>
                      {retirement.time} · {retirement.actor}
                    </p>
                    <p>Причина: {retirement.reason}</p>
                  </li>
                ))}
              </ol>
            ) : (
              <p>
                {search.trim()
                  ? 'За цим запитом записів не знайдено.'
                  : 'Замін і виведень ще немає.'}
              </p>
            ))}
          {error && <p role="alert">{error}</p>}
        </section>
      ) : (
        <>
          {loading ? (
            <p role="status">Завантаження переліку…</p>
          ) : loadError ? (
            <p role="alert">
              Не вдалося завантажити перелік.{' '}
              <button type="button" onClick={() => void refresh()}>
                Оновити
              </button>
            </p>
          ) : (
            <fieldset disabled={pending}>
              <label>
                Кабінет / зона
                <select
                  value={room}
                  onChange={(event) => {
                    setRoom(Number(event.target.value));
                    setMode(null);
                    setItem(null);
                    setReturning(null);
                    setNotice('');
                    setError('');
                  }}
                >
                  <option value={0}>Оберіть приміщення</option>
                  {rooms.map((entry) => (
                    <option key={entry.room} value={entry.room}>
                      {entry.location}
                    </option>
                  ))}
                </select>
              </label>

              {room > 0 && (
                <>
                  {!mode && !returning && (
                    <button className="eq-submit" type="button" onClick={openAdd}>
                      Додати обладнання
                    </button>
                  )}
                  {mode && (
                    <form
                      className="eq-inventory-form"
                      onSubmit={(event) => {
                        event.preventDefault();
                        void save();
                      }}
                    >
                      <h3>{titles[mode]}</h3>
                      {item && (
                        <p>
                          {item.name} · № {item.id} · {item.location}
                        </p>
                      )}
                      {(mode === 'add' || mode === 'replace') && (
                        <label>
                          {mode === 'replace'
                            ? 'Назва та позначення нового апарата'
                            : 'Назва та позначення апарата'}
                          <input
                            autoFocus
                            required
                            maxLength={250}
                            value={name}
                            onChange={(event) => setName(event.target.value)}
                          />
                        </label>
                      )}
                      {mode === 'move' && (
                        <label>
                          До якого кабінету
                          <select
                            required
                            value={destination || ''}
                            onChange={(event) => setDestination(Number(event.target.value))}
                          >
                            <option value="">Оберіть приміщення</option>
                            {rooms
                              .filter((entry) => entry.room !== room)
                              .map((entry) => (
                                <option key={entry.room} value={entry.room}>
                                  {entry.location}
                                </option>
                              ))}
                          </select>
                        </label>
                      )}
                      <label>
                        Причина {reasons[mode]}
                        <textarea
                          required
                          rows={2}
                          maxLength={1000}
                          value={reason}
                          onChange={(event) => setReason(event.target.value)}
                        />
                      </label>
                      <div>
                        <button
                          type="submit"
                          className="eq-submit"
                          disabled={
                            pending ||
                            reason.trim() === '' ||
                            ((mode === 'add' || mode === 'replace') && name.trim() === '') ||
                            (mode === 'move' && destination === 0)
                          }
                        >
                          {mode === 'replace' || mode === 'retire'
                            ? titles[mode]
                            : 'Зберегти'}
                        </button>
                        <button type="button" disabled={pending} onClick={clearForm}>
                          Скасувати
                        </button>
                      </div>
                    </form>
                  )}
                  {notice && <p role="status">{notice}</p>}
                  {error && <p role="alert">{error}</p>}
                  {items.length === 0 ? (
                    <p>У кабінеті ще немає обладнання.</p>
                  ) : (
                    items.map((row) => (
                      <div className="eq-item" key={row.id}>
                        <span>
                          {row.name} <small>№ {row.id}</small>
                        </span>
                        {!mode && !returning && (
                          <div className="eq-inventory-actions">
                            <button type="button" onClick={() => openItemMode('move', row)}>
                              Перемістити
                            </button>
                            <button type="button" onClick={() => openItemMode('replace', row)}>
                              Замінити
                            </button>
                            <button type="button" onClick={() => openItemMode('retire', row)}>
                              Вивести з експлуатації
                            </button>
                          </div>
                        )}
                      </div>
                    ))
                  )}
                </>
              )}
            </fieldset>
          )}
        </>
      )}
    </section>
  );
}