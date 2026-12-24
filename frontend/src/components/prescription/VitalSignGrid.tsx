import { useState, useMemo } from 'react';
import { Button } from '@/components/ui/button';
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog';
import { cn } from '@/lib/utils';
import { ChevronLeft, ChevronRight, Loader2 } from 'lucide-react';
import type { VitalSignEntry } from '../../types/medication';

const PERIODS = ['morning', 'day', 'evening', 'night'] as const;
const PERIOD_LABELS: Record<string, string> = {
  morning: 'Р', day: 'Д', evening: 'В', night: 'Н',
};
const PERIOD_FULL: Record<string, string> = {
  morning: 'Ранок', day: 'День', evening: 'Вечір', night: 'Ніч',
};

function formatDate(iso: string) {
  const d = new Date(iso);
  return d.toLocaleDateString('uk-UA', { day: '2-digit', month: 'short' });
}

interface VitalParam {
  key: string;
  label: string;
  unit: string;
  numeric: boolean;
  min?: number;
  max?: number;
  step?: number;
}

const VITAL_PARAMS: VitalParam[] = [
  { key: 'temperature', label: 'Температура', unit: '°C', numeric: true, min: 34, max: 42, step: 0.1 },
  { key: 'systolicBp', label: 'АТ сист.', unit: 'мм рт.ст.', numeric: true, min: 50, max: 250, step: 1 },
  { key: 'diastolicBp', label: 'АТ діаст.', unit: 'мм рт.ст.', numeric: true, min: 30, max: 150, step: 1 },
  { key: 'spo2', label: 'SpO₂', unit: '%', numeric: true, min: 50, max: 100, step: 1 },
  { key: 'pulse', label: 'Пульс', unit: 'уд/хв', numeric: true, min: 0, max: 300, step: 1 },
  { key: 'painScore', label: 'Біль', unit: '0-10', numeric: true, min: 0, max: 10, step: 1 },
  { key: 'stool', label: 'Стул', unit: '', numeric: false },
];

interface VitalSignGridProps {
  days: { id: string; dayDate: string; entries: VitalSignEntry[] }[];
  canEdit: boolean;
  onCellUpdate: (dayId: string, period: string, paramKey: string, value: string) => Promise<void>;
  loading?: boolean;
}

function entryValue(entry: VitalSignEntry | undefined, key: string): string {
  if (!entry) return '';
  const v = (entry as unknown as Record<string, unknown>)[key];
  if (v === null || v === undefined) return '';
  return String(v);
}

function dayPartKey(dayId: string, period: string) { return `${dayId}|${period}`; }

export default function VitalSignGrid({
  days, canEdit, onCellUpdate, loading,
}: VitalSignGridProps) {
  const today = useMemo(() => new Date().toISOString().slice(0, 10), []);
  const startIdx = Math.max(0, days.findIndex(d => d.dayDate >= today));
  const [viewStart, setViewStart] = useState(Math.max(0, startIdx));
  const daysToShow = 7;
  const visibleDays = days.slice(viewStart, viewStart + daysToShow);

  const shiftLeft = () => setViewStart(Math.max(0, viewStart - daysToShow));
  const shiftRight = () => {
    if (viewStart + daysToShow < days.length) setViewStart(viewStart + daysToShow);
  };

  const entriesByDayPeriod = useMemo(() => {
    const map = new Map<string, VitalSignEntry>();
    for (const day of days) {
      for (const entry of day.entries) {
        map.set(dayPartKey(day.id, entry.period), entry);
      }
    }
    return map;
  }, [days]);

  const [draft, setDraft] = useState<{
    dayId: string; date: string; period: string; param: VitalParam; value: string;
  } | null>(null);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');

  const commitEdit = async () => {
    if (!draft || !canEdit || saving || loading) return;
    const { dayId, period, param } = draft;
    let value = draft.value.trim();
    if (!value) return;
    if (param.numeric) {
      value = value.replace(',', '.');
      const format = param.step === 1 ? /^\d+$/ : /^\d+(?:\.\d)?$/;
      if (!format.test(value) || Number(value) < param.min! || Number(value) > param.max!) {
        setError(`Введіть ${param.step === 1 ? 'ціле число' : 'число з точністю до десятих'} від ${param.min} до ${param.max}.`);
        return;
      }
    }
    setSaving(true);
    try {
      await onCellUpdate(dayId, period, param.key, value);
      setDraft(null);
    } catch {
      setError('Не вдалося зберегти показник. Перевірте доступ і стан листка.');
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="flex flex-col gap-2">
      <div className="flex flex-wrap items-center gap-2 rounded-xl border border-border bg-card p-3 text-card-foreground shadow-sm">
        <Button variant="ghost" className="size-11" aria-label="Попередні дати показників" onClick={shiftLeft} disabled={viewStart === 0}>
          <ChevronLeft className="size-4" />
        </Button>
        <span className="min-w-[120px] text-center text-sm font-semibold font-rubik">
          {visibleDays.length > 0
            ? `${formatDate(visibleDays[0].dayDate)} — ${formatDate(visibleDays[visibleDays.length - 1].dayDate)}`
            : 'Немає даних'}
        </span>
        <Button variant="ghost" className="size-11" aria-label="Наступні дати показників" onClick={shiftRight} disabled={viewStart + daysToShow >= days.length}>
          <ChevronRight className="size-4" />
        </Button>
        <span className="text-sm text-muted-foreground">
          {canEdit ? 'Торкніться клітинки для введення' : 'Лише перегляд'}
        </span>
      </div>

      {loading ? (
        <Loader2 className="mx-auto mt-4 size-6 animate-spin text-primary" />
      ) : days.length === 0 ? (
        <div className="rounded-xl border border-border bg-card p-4 text-center text-card-foreground shadow-sm">
          <p className="text-muted-foreground font-mulish">Немає даних життєвих показників</p>
        </div>
      ) : (
        <div className="clinical-grid relative overflow-auto rounded-xl border border-border bg-card shadow-sm">
          {/* Tablet scroll affordance: right-edge gradient fade */}
          <div aria-hidden className="pointer-events-none sticky right-0 top-0 z-[5] float-right h-full w-8 bg-gradient-to-l from-border/40 to-transparent" />
          <table className="border-collapse md:table-fixed" style={{ minWidth: 200 + visibleDays.length * 300 }}>
            <thead>
              <tr>
                <th
                  className="sticky left-0 z-[2] min-w-[180px] md:min-w-[140px] border-b border-l border-r border-border bg-card p-[6px_8px] text-left shadow-[2px_0_4px_rgba(0,0,0,0.05)]"
                  style={{ borderRight: '2px solid #94a3b8', borderBottom: '2px solid #94a3b8' }}
                >
                  <span className="text-xs font-bold font-rubik">Показник</span>
                </th>
                {visibleDays.map((day, dayIdx) => (
                  <th
                    key={day.id}
                    colSpan={4}
                    className="border-b border-border bg-muted p-[4px_2px] text-center"
                    style={dayIdx === visibleDays.length - 1
                      ? { borderBottom: '2px solid #94a3b8' }
                      : { borderRight: '2px solid #94a3b8', borderBottom: '2px solid #94a3b8' }}
                  >
                    <span className="text-xs font-bold font-rubik">{formatDate(day.dayDate)}</span>
                  </th>
                ))}
              </tr>
              <tr>
                <th className="sticky left-0 z-[2] border-r border-border bg-card" style={{ borderRight: '2px solid #94a3b8' }} />
                {visibleDays.map((day, dayIdx) =>
                  PERIODS.map((p, pIdx) => (
                    <th
                      key={`${day.id}-${p}`}
                      className="border border-border w-[68px] p-[2px] text-[10px] text-muted-foreground font-mulish"
                      style={pIdx === PERIODS.length - 1 && dayIdx !== visibleDays.length - 1
                        ? { borderRight: '2px solid #94a3b8' }
                        : undefined}
                    >
                      {PERIOD_LABELS[p]}
                    </th>
                  ))
                )}
              </tr>
            </thead>
            <tbody>
              {VITAL_PARAMS.map(param => (
                <tr key={param.key}>
                  <td
                    className="sticky left-0 z-[1] min-w-[180px] md:min-w-[140px] border border-border bg-card p-[4px_8px] shadow-[2px_0_4px_rgba(0,0,0,0.05)]"
                    style={{ borderRight: '2px solid #94a3b8' }}
                  >
                    <span className="text-sm font-semibold font-rubik">{param.label}</span>
                    {param.unit && (
                      <span className="block text-xs text-muted-foreground font-mulish">{param.unit}</span>
                    )}
                  </td>

                  {visibleDays.map((day, dayIdx) =>
                    PERIODS.map((period, pIdx) => {
                      const entry = entriesByDayPeriod.get(dayPartKey(day.id, period));
                      const value = entryValue(entry, param.key);
                      const cellKey = `${day.id}|${period}|${param.key}`;
                      const label = `${param.label}, ${day.dayDate}, ${PERIOD_FULL[period]}`;
                      return (
                        <td
                          key={cellKey}
                          className={cn('w-[68px] bg-card text-center align-middle text-sm break-words',
                            value && 'font-semibold text-primary')}
                          style={{
                            border: '1px solid var(--color-border)',
                            ...(pIdx === PERIODS.length - 1 && dayIdx !== visibleDays.length - 1
                              ? { borderRight: '2px solid #94a3b8' } : {}),
                            ...(param.key === VITAL_PARAMS[VITAL_PARAMS.length - 1].key
                              ? { borderBottom: '2px solid #94a3b8' } : {}),
                          }}
                        >
                          {canEdit ? (
                            <button
                              type="button"
                              aria-label={`${label}, ${value || 'порожньо'}`}
                              className="min-h-11 w-full cursor-pointer hover:bg-muted focus-visible:ring-2"
                              onClick={() => {
                                setError('');
                                setDraft({ dayId: day.id, date: day.dayDate, period, param, value });
                              }}
                            >
                              {value}
                            </button>
                          ) : <span title={label}>{value}</span>}
                        </td>
                      );
                    })
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {draft && canEdit && (
        <Dialog open onOpenChange={open => { if (!open && !saving) setDraft(null); }}>
          <DialogContent>
            <DialogHeader>
              <DialogTitle>{draft.param.label} {draft.param.unit}</DialogTitle>
              <DialogDescription>{draft.date} • {PERIOD_FULL[draft.period]}</DialogDescription>
            </DialogHeader>
            <form className="grid gap-4" onSubmit={event => { event.preventDefault(); void commitEdit(); }}>
              <input
                autoFocus
                aria-label={draft.param.label}
                className="h-12 rounded-lg border px-3 text-lg"
                inputMode={!draft.param.numeric ? 'text' : draft.param.step === 1 ? 'numeric' : 'decimal'}
                value={draft.value}
                disabled={saving}
                onChange={event => { setError(''); setDraft({ ...draft, value: event.target.value }); }}
              />
              {error && <p role="alert" className="text-destructive">{error}</p>}
              <DialogFooter>
                <Button className="min-h-11" type="button" variant="outline" disabled={saving}
                  onClick={() => setDraft(null)}>Скасувати</Button>
                <Button className="min-h-11" type="submit" disabled={saving || !draft.value.trim()}>Зберегти</Button>
              </DialogFooter>
            </form>
          </DialogContent>
        </Dialog>
      )}
    </div>
  );
}
