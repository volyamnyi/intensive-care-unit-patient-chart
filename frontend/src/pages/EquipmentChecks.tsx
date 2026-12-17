import { useCallback, useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { isAxiosError } from 'axios';
import { Check, MessageSquarePlus, X } from 'lucide-react';
import client from '../api/client';
import { useAuth } from '../services/AuthContext';
import { equipmentCapabilities } from '../equipment/access';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import EquipmentJournal from './EquipmentJournal';
import EquipmentInventory from './EquipmentInventory';
import EquipmentSchedule from './EquipmentSchedule';
import EquipmentReport from './EquipmentReport';
import './equipment-checks.css';

type CatalogItem = { room: number; location: string; id: number; name: string };
type Kind = 'weekly' | 'extra';
const endpoint = '/equipment-checks';

function newCheckId(): string {
  return crypto.randomUUID();
}

export default function EquipmentChecks() {
  const { hasRole, hasPermission } = useAuth();
  const access = equipmentCapabilities(hasRole, hasPermission);
  const [tab, setTab] = useState<'check' | 'history' | 'inventory' | 'schedule' | 'report'>(() => {
    if (access.canCheck) return 'check';
    if (access.canHistory) return 'history';
    return access.canManage ? 'inventory' : 'check';
  });
  const [catalog, setCatalog] = useState<CatalogItem[]>([]);
  const [loading, setLoading] = useState(access.canCheck);
  const [error, setError] = useState('');
  const [room, setRoom] = useState(0);
  const [kind, setKind] = useState<Kind>('weekly');
  const [answers, setAnswers] = useState<Record<number, boolean>>({});
  const [notes, setNotes] = useState<Record<number, string>>({});
  const [checkId, setCheckId] = useState(newCheckId);
  const [busy, setBusy] = useState(false);
  const [status, setStatus] = useState('');
  const [retry, setRetry] = useState(false);
  const savingRef = useRef(false);

  const loadCatalog = useCallback(async (resetForm = false) => {
    setLoading(true);
    setError('');
    try {
      const res = await client.get<CatalogItem[]>(`${endpoint}/catalog`);
      setCatalog(res.data);
      if (resetForm) {
        setRoom(0);
        setAnswers({});
        setNotes({});
        setCheckId(newCheckId());
        setRetry(false);
        setStatus('Перелік обладнання оновлено. Заповніть форму повторно.');
      }
    } catch {
      setError('Не вдалося завантажити перелік обладнання.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (access.canCheck) {
      void loadCatalog(false);
      return;
    }
    setCatalog([]);
    setLoading(false);
    setError('');
    setRoom(0);
    setAnswers({});
    setNotes({});
    setStatus('');
    setRetry(false);
  }, [access.canCheck, loadCatalog]);

  // A runtime permission change (user switch in AuthContext) removes the tab
  // that is no longer allowed and keeps the remaining one usable.
  useEffect(() => {
    if (tab === 'check' && !access.canCheck) {
      setTab(access.canHistory ? 'history' : access.canManage ? 'inventory' : 'check');
    } else if (tab === 'history' && !access.canHistory) {
      setTab(access.canCheck ? 'check' : access.canManage ? 'inventory' : 'check');
    } else if (tab === 'inventory' && !access.canManage) {
      setTab(access.canCheck ? 'check' : access.canHistory ? 'history' : 'check');
    } else if (tab === 'schedule' && !access.visible) {
      setTab('check');
    } else if (tab === 'report' && !access.canHistory) {
      setTab(access.canCheck ? 'check' : access.canManage ? 'inventory' : 'check');
    }
  }, [access.canCheck, access.canHistory, access.canManage, access.visible, tab]);

  const rooms = new Map<number, string>();
  for (const item of catalog) rooms.set(item.room, item.location);
  const selected = catalog.filter((item) => item.room === room);
  const answered = Object.keys(answers).length;
  const weeklyComplete = kind === 'weekly' && answered === selected.length && selected.length > 0;
  const extraValid = kind === 'extra' && answered > 0;
  const canSave = !busy && !loading && room > 0 && (weeklyComplete || extraValid);

  function inventoryChanged() {
    if (access.canCheck) {
      void loadCatalog(true);
    }
  }

  function resetForSelection(nextRoom: number, nextKind: Kind) {
    setRoom(nextRoom);
    setKind(nextKind);
    setAnswers({});
    setNotes({});
    setCheckId(newCheckId());
    setStatus('');
    setRetry(false);
  }

  function answer(itemId: number, ok: boolean) {
    setAnswers((previous) => ({ ...previous, [itemId]: ok }));
    if (ok) {
      setNotes((previous) => {
        const next = { ...previous };
        delete next[itemId];
        return next;
      });
    }
    setStatus('');
    setRetry(false);
  }

  async function save() {
    if (!canSave || savingRef.current) return;
    savingRef.current = true;
    setBusy(true);
    setStatus('');
    const payloadNotes = Object.fromEntries(
      Object.entries(notes)
        .filter(([, note]) => note.trim().length > 0)
        .map(([id, note]) => [id, note.trim()]),
    );
    try {
      await client.post(endpoint, {
        id: checkId,
        room,
        kind,
        answers,
        notes: payloadNotes,
      });
      setStatus('Перевірку збережено.');
      setRetry(false);
      setAnswers({});
      setNotes({});
      setRoom(0);
      setKind('weekly');
      setCheckId(newCheckId());
    } catch (failure) {
      setRetry(true);
      if (isAxiosError(failure) && failure.response?.status === 400) {
        setStatus('Дані не збережено: перелік обладнання змінився або відповіді некоректні. Оновіть перелік і повторіть.');
      } else {
        setStatus('Результат збереження не підтверджено. Введені дані збережено — повторіть запит з тим самим ID.');
      }
    } finally {
      savingRef.current = false;
      setBusy(false);
    }
  }

  return (
    <main className="equipment">
      <header>
        <div className="eq-brand">
          <img src="/superhumans.svg" alt="Superhumans" />
          <Link to="/select">← До вибору додатка</Link>
        </div>
        <h1>Перевірка обладнання</h1>
        {access.visible && (access.canCheck || access.canHistory || access.canManage) && (
          <nav aria-label="Розділи обладнання">
            {access.canCheck && (
              <button
                type="button"
                aria-pressed={tab === 'check'}
                onClick={() => {
                  setTab('check');
                  setStatus('');
                }}
              >
                Нова перевірка
              </button>
            )}
            {access.canHistory && (
              <button
                type="button"
                aria-pressed={tab === 'history'}
                onClick={() => {
                  setTab('history');
                  setStatus('');
                }}
              >
                Журнал перевірок
              </button>
            )}
            {access.canManage && (
              <button
                type="button"
                aria-pressed={tab === 'inventory'}
                onClick={() => {
                  setTab('inventory');
                  setStatus('');
                }}
              >
                Обладнання кабінетів
              </button>
            )}
            <button
              type="button"
              aria-pressed={tab === 'schedule'}
              onClick={() => {
                setTab('schedule');
                setStatus('');
              }}
            >
              Графік перевірок
            </button>
            {access.canHistory && (
              <button
                type="button"
                aria-pressed={tab === 'report'}
                onClick={() => {
                  setTab('report');
                  setStatus('');
                }}
              >
                Звіт керівника
              </button>
            )}
          </nav>
        )}
      </header>

      {!access.visible && (
        <Alert variant="destructive">
          <AlertDescription>Немає доступу до перевірки обладнання.</AlertDescription>
        </Alert>
      )}

      {tab === 'schedule' && access.visible && (
        <EquipmentSchedule canEdit={access.canManage} />
      )}

      {tab === 'report' && access.canHistory && <EquipmentReport />}

      {tab === 'inventory' && access.canManage && (
        <EquipmentInventory onChanged={inventoryChanged} />
      )}

      {tab === 'history' && access.canHistory && (
        <EquipmentJournal canCorrect={access.canCorrect} />
      )}

      {tab === 'check' && access.canCheck && (
        <section aria-labelledby="equipment-check-title">
          <h2 id="equipment-check-title">Нова перевірка</h2>
          {loading ? (
            <p role="status">Завантаження переліку обладнання…</p>
          ) : error ? (
            <Alert variant="destructive">
              <AlertDescription className="flex flex-wrap items-center gap-2">
                {error}
                <Button size="sm" variant="outline" onClick={() => void loadCatalog(false)}>
                  Спробувати ще
                </Button>
              </AlertDescription>
            </Alert>
          ) : catalog.length === 0 ? (
            <Alert>
              <AlertDescription className="flex flex-wrap items-center gap-2">
                Немає доступного активного обладнання.
                <Button size="sm" variant="outline" onClick={() => void loadCatalog(false)}>
                  Оновити перелік
                </Button>
              </AlertDescription>
            </Alert>
          ) : (
            <fieldset disabled={busy}>
              <div className="eq-settings">
                <label htmlFor="equipment-room">
                  Кабінет / зона
                  <select
                    id="equipment-room"
                    value={room}
                    onChange={(event) => resetForSelection(Number(event.target.value), kind)}
                  >
                    <option value={0}>Оберіть приміщення</option>
                    {[...rooms].map(([id, name]) => (
                      <option key={id} value={id}>{name}</option>
                    ))}
                  </select>
                </label>
                <label htmlFor="equipment-kind">
                  Вид перевірки
                  <select
                    id="equipment-kind"
                    value={kind}
                    onChange={(event) => resetForSelection(room, event.target.value as Kind)}
                  >
                    <option value="weekly">Планова</option>
                    <option value="extra">Позапланова</option>
                  </select>
                </label>
              </div>

              {room > 0 && (
                <div className="eq-list-title">
                  <h2>Чи справне обладнання?</h2>
                  <span>Перевірено {answered} із {selected.length}</span>
                </div>
              )}

              {selected.map((item, index) => (
                <section className="eq-item" key={item.id} aria-labelledby={`equipment-item-${item.id}`}>
                  <h3 id={`equipment-item-${item.id}`}>{index + 1}. {item.name}</h3>
                  <div className="eq-choices" role="radiogroup" aria-labelledby={`equipment-item-${item.id}`}>
                    <label className="eq-good">
                      <input
                        type="radio"
                        name={`equipment-item-${item.id}`}
                        checked={answers[item.id] === true}
                        onChange={() => answer(item.id, true)}
                      />
                      <Check size={16} /> Так, справне
                    </label>
                    <label className="eq-broken">
                      <input
                        type="radio"
                        name={`equipment-item-${item.id}`}
                        checked={answers[item.id] === false}
                        onChange={() => answer(item.id, false)}
                      />
                      <X size={16} /> Ні, несправне
                    </label>
                  </div>
                  {answers[item.id] === false && (
                    <div className="eq-note">
                      {notes[item.id] === undefined ? (
                        <button
                          type="button"
                          onClick={() => setNotes((previous) => ({ ...previous, [item.id]: '' }))}
                        >
                          <MessageSquarePlus size={16} /> Додати опис несправності
                        </button>
                      ) : (
                        <label>
                          Опис несправності
                          <textarea
                            autoFocus
                            rows={2}
                            maxLength={1000}
                            value={notes[item.id]}
                            onChange={(event) => setNotes((previous) => ({
                              ...previous,
                              [item.id]: event.target.value,
                            }))}
                            placeholder="Що саме не працює?"
                          />
                        </label>
                      )}
                    </div>
                  )}
                </section>
              ))}

              <button
                className="eq-submit"
                type="button"
                disabled={!canSave}
                onClick={() => void save()}
              >
                {busy ? 'Збереження…' : 'Зберегти перевірку'}
              </button>

              {retry && (
                <p className="eq-history-note">
                  Повтор попереднього збереження з тим самим ID. Не створюйте нову форму до підтвердження.
                </p>
              )}

              {status && <p role="status">{status}</p>}

              {retry && (
                <div className="eq-filters">
                  <Button type="button" size="sm" variant="outline" onClick={() => void save()}>
                    Повторити збереження
                  </Button>
                  <Button type="button" size="sm" variant="outline" onClick={() => void loadCatalog(true)}>
                    Оновити перелік
                  </Button>
                </div>
              )}
            </fieldset>
          )}
        </section>
      )}
    </main>
  );
}