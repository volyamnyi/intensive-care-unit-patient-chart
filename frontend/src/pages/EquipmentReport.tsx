import { useEffect, useState } from 'react';
import dayjs from 'dayjs';
import utc from 'dayjs/plugin/utc';
import timezone from 'dayjs/plugin/timezone';
import client from '../api/client';
import {
  filterReportItems,
  groupReportPlan,
  parseReport,
  parseTimeline,
  reportStatus,
  reportTotals,
  type ReportData,
  type ReportFilter,
  type ReportObservation,
} from '../equipment/report';

dayjs.extend(utc);
dayjs.extend(timezone);
const KYIV = 'Europe/Kyiv';
const endpoint = '/equipment-checks/report';

function todayKyiv(): string {
  return new Date().toLocaleDateString('sv-SE', { timeZone: KYIV });
}

function monthStart(today: string): string {
  return `${today.slice(0, 8)}01`;
}

function stateLabel(ok: boolean | null): string {
  if (ok === null) return 'Немає даних';
  return ok ? 'Справне' : 'Несправне';
}

function StateChart({ entries, from, to }: {
  entries: ReportObservation[];
  from: string;
  to: string;
}) {
  const start = dayjs.tz(from, KYIV).valueOf();
  const nextDate = dayjs.utc(to).add(1, 'day').format('YYYY-MM-DD');
  const end = Math.min(Date.now(), dayjs.tz(nextDate, KYIV).valueOf());
  if (end <= start) {
    return <p>Немає даних за цей період.</p>;
  }
  const intervals: Array<{ start: number; end: number; state: boolean | null }> = [];
  let state: boolean | null = null;
  let cursor = start;
  for (const entry of entries) {
    const [date, time] = entry.time.split(' ');
    const stamp = dayjs.tz(`${date.split('.').reverse().join('-')}T${time}`, KYIV).valueOf();
    if (stamp >= end) break;
    if (entry.ok === state) continue;
    if (stamp > cursor) {
      intervals.push({ start: cursor, end: stamp, state });
    }
    cursor = Math.max(start, stamp);
    state = entry.ok;
  }
  intervals.push({ start: cursor, end, state });
  const display = (value: number) => dayjs(value).tz(KYIV).format('DD.MM.YYYY HH:mm');
  return (
    <figure className="eq-state-chart">
      <figcaption>Стан за останньою перевіркою</figcaption>
      <div className="eq-state-bar">
        {intervals.map((interval, index) => (
          <span
            key={index}
            data-state={String(interval.state)}
            style={{ width: `${((interval.end - interval.start) / (end - start)) * 100}%` }}
            title={`${display(interval.start)} — ${display(interval.end)} · ${stateLabel(interval.state)}`}
            aria-label={`${display(interval.start)} — ${display(interval.end)} · ${stateLabel(interval.state)}`}
          />
        ))}
      </div>
      <div className="eq-chart-dates">
        <small>{display(start)}</small>
        <small>{display(end)}</small>
      </div>
      <div className="eq-chart-legend">
        {[true, false, null].map((value) => (
          <span key={String(value)}>
            <i data-state={String(value)} />
            {stateLabel(value)}
          </span>
        ))}
      </div>
    </figure>
  );
}

function Timeline({ item, from, to }: { item: number; from: string; to: string }) {
  const [entries, setEntries] = useState<ReportObservation[] | null>(null);
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    let active = true;
    setEntries(null);
    setFailed(false);
    client
      .get(`${endpoint}/${item}/timeline`)
      .then((response) => {
        if (!active) return;
        try {
          setEntries(parseTimeline(response.data));
        } catch {
          setFailed(true);
        }
      })
      .catch(() => {
        if (active) setFailed(true);
      });
    return () => {
      active = false;
    };
  }, [item]);
  if (failed) return <p role="alert">Не вдалося завантажити історію перевірок.</p>;
  if (!entries) return <p role="status">Завантаження історії…</p>;
  return (
    <>
      <StateChart entries={entries} from={from} to={to} />
      {entries.length === 0 && <p>Перевірок ще немає.</p>}
      <ol className="eq-timeline">
        {entries.map((entry, index) => (
          <li key={index} data-ok={String(entry.ok)}>
            <strong>
              {entry.time} · {stateLabel(entry.ok)}
            </strong>
            <div>
              {entry.room} · {entry.inspector}
            </div>
            {entry.note && <p>{entry.note}</p>}
          </li>
        ))}
      </ol>
    </>
  );
}

export default function EquipmentReport() {
  const initialToday = todayKyiv();
  const [from, setFrom] = useState(monthStart(initialToday));
  const [to, setTo] = useState(initialToday);
  const [data, setData] = useState<ReportData | null>(null);
  const [loading, setLoading] = useState(true);
  const [failed, setFailed] = useState(false);
  const [filter, setFilter] = useState<ReportFilter>('broken');
  const [query, setQuery] = useState('');
  const [expanded, setExpanded] = useState<number | null>(null);
  const [reload, setReload] = useState(0);
  const invalid = !from || !to || from > to;

  useEffect(() => {
    let active = true;
    setData(null);
    setFailed(false);
    setExpanded(null);
    if (invalid) {
      setLoading(false);
      return;
    }
    setLoading(true);
    client
      .get(endpoint, { params: { from, to } })
      .then((response) => {
        if (!active) return;
        try {
          setData(parseReport(response.data));
        } catch {
          setFailed(true);
        }
      })
      .catch(() => {
        if (active) setFailed(true);
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [from, invalid, reload, to]);

  const totals = data ? reportTotals(data.items, data.mondays) : null;
  const visible = data ? filterReportItems(data.items, filter, query) : [];
  const days = data ? groupReportPlan(data.mondays) : [];

  return (
    <section className="eq-report">
      <h2>Звіт керівника</h2>
      <div className="eq-filters">
        <label>
          Від
          <input type="date" value={from} onChange={(event) => setFrom(event.target.value)} />
        </label>
        <label>
          До
          <input type="date" value={to} min={from} onChange={(event) => setTo(event.target.value)} />
        </label>
        <button type="button" onClick={() => setReload((value) => value + 1)}>
          Оновити
        </button>
      </div>

      {invalid ? (
        <p role="status">Оберіть коректний період.</p>
      ) : loading ? (
        <p role="status">Завантаження звіту…</p>
      ) : failed || !data || !totals ? (
        <p role="alert">
          Не вдалося завантажити звіт.{' '}
          <button type="button" onClick={() => setReload((value) => value + 1)}>
            Оновити
          </button>
        </p>
      ) : (
        <>
          <div className="eq-report-totals">
            <div data-metric="broken">
              <strong>{totals.broken}</strong>
              Несправні зараз
            </div>
            <div data-metric="faults">
              <strong>{totals.faults}</strong>
              Випадки несправності за період
            </div>
            <div data-metric="late">
              <strong>{totals.late}</strong>
              Перевірено із запізненням
            </div>
            <div data-metric="missed">
              <strong>{totals.missed}</strong>
              Невиконані планові перевірки
            </div>
          </div>

          <h3>Обладнання</h3>
          <div className="eq-filters">
            <label>
              Показати
              <select
                value={filter}
                onChange={(event) => setFilter(event.target.value as ReportFilter)}
              >
                <option value="broken">Несправне зараз</option>
                <option value="unknown">Ще не перевірене</option>
                <option value="all">Усе діюче обладнання</option>
                <option value="faults">З поломками за період</option>
              </select>
            </label>
            <label>
              Пошук
              <input
                type="search"
                placeholder="Апарат, номер або кабінет"
                value={query}
                onChange={(event) => setQuery(event.target.value)}
              />
            </label>
          </div>
          {visible.length === 0 && <p>За цими умовами обладнання немає.</p>}
          {visible.map((item) => (
            <div className="eq-report-item" key={item.id}>
              <strong>
                {item.name} · № {item.id}
              </strong>
              <p>
                {item.room} · {reportStatus(item)}
                {item.since && item.active ? ` з ${item.since}` : ''}
              </p>
              <p>
                {item.checked && `Остання перевірка: ${item.checked} · `}
                Випадки за період: {item.faults}
              </p>
              {item.ok === false && item.note && <p>{item.note}</p>}
              <button
                type="button"
                aria-expanded={expanded === item.id}
                onClick={() => setExpanded(expanded === item.id ? null : item.id)}
              >
                Історія стану
              </button>
              {expanded === item.id && (
                <Timeline key={item.id} item={item.id} from={from} to={to} />
              )}
            </div>
          ))}

          <h3>Планові перевірки за графіком</h3>
          <p>
            Період визначає планові дати. Для кожного кабінету враховано першу планову
            перевірку до наступної планової дати.
          </p>
          {days.length === 0 && (
            <p>
              У вибраному періоді немає запланованих днів перевірки від початку ведення
              журналу.
            </p>
          )}
          {days.map((group) => (
            <details key={group.day}>
              <summary>
                {group.day} · Перевірено {group.rooms.filter((room) => room.done).length} із{' '}
                {group.rooms.length}
              </summary>
              <ul>
                {group.rooms.map((room) => (
                  <li key={`${group.day}-${room.room}`}>
                    {room.room} —{' '}
                    {room.late
                      ? 'Перевірено із запізненням'
                      : room.done
                        ? 'Перевірено вчасно'
                        : room.today
                          ? 'Очікує перевірки'
                          : 'Пропущено'}
                    {room.checked && ` · ${room.checked}`}
                  </li>
                ))}
              </ul>
            </details>
          ))}
        </>
      )}
    </section>
  );
}