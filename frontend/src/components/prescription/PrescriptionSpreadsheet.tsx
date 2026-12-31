import { useEffect, useMemo, useRef, useState } from 'react';
import { ChevronLeft, ChevronRight, Clock, Loader2, Plus, Minus, Trash2, X, Undo2, Eraser } from 'lucide-react';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Tooltip, TooltipContent, TooltipProvider, TooltipTrigger } from '@/components/ui/tooltip';
import type { PrescriptionDayPart, PrescriptionInteractionsResponse, PairInteractionWarning as PairInteraction } from '../../types/medication';
import type { GridItem } from './PrescriptionGrid';
import { gridDateMeta, shouldMarkAddedCell, formatDay as formatDate, plusDays, MAX_PRESCRIPTION_DAYS } from './prescriptionDateMeta';
import ExtendDayPopover from './ExtendDayPopover';
import { PENDING_ROUTE } from './RouteReview';
import { INTERACTION_SEVERITY, SEVERITY_LABELS, SEVERITY_ORDER } from './interactionSeverity';
import { formatActualTime } from '@/lib/actualTime';
import { cn } from '@/lib/utils';
import { BLOOD_COMPONENT_ROW_CLASS, isBloodComponentMedicine } from '@/lib/bloodComponents';

/** Warned-cell border color per severity (#351); status fills still win, only chrome is tinted. */
const WARN_BORDER: Record<string, string> = { critical: '#DC2626', high: '#EA580C', medium: '#D97706' };

/** Warned-name cell accent per severity (#351): left indicator + light tint, never a full saturated row. */
const NAME_ACCENT: Record<string, string> = {
  critical: 'border-l-4 border-l-destructive bg-destructive/5',
  high: 'border-l-4 border-l-[#EA580C] bg-[#EA580C]/5',
  medium: 'border-l-4 border-l-warning bg-warning/10',
};

const PERIODS = ['morning', 'day', 'evening', 'night'] as const;
const PERIOD_LABELS: Record<string, string> = {
  morning: 'Р', day: 'Д', evening: 'В', night: 'Н',
};
const PERIOD_FULL: Record<string, string> = {
  morning: 'Ранок', day: 'День', evening: 'Вечір', night: 'Ніч',
};

// Inclusive day list of an overlap period (capped for safety, ISO dates).
function rangeDays(start: string, end: string): string[] {
  const out: string[] = [];
  const d = new Date(start);
  const endD = new Date(end);
  for (let i = 0; i < 62 && d <= endD; i++) {
    out.push(d.toISOString().slice(0, 10));
    d.setUTCDate(d.getUTCDate() + 1);
  }
  return out;
}

function cellBg(part: PrescriptionDayPart | undefined) {
  if (!part) return 'var(--color-muted)';
  if (part.isCompletedFinished) return '#C8E6C9';
  if (part.isCompleted) return '#C8E6C9';
  if (part.isPlannedFinished) return '#E1BEE7';
  if (part.isPlanned) return '#BBDEFB';
  return '#fff';
}

function cellLabel(part: PrescriptionDayPart | undefined) {
  if (!part) return '';
  if (part.isCompletedFinished) return '✓';
  if (part.isCompleted) return '✓';
  if (part.isPlannedFinished) return '✕';
  if (part.isPlanned) return part.dose ?? '+';
  return '';
}

function dayPartKey(date: string, period: string) { return `${date}|${period}`; }

/**
 * Lower bound of the list period for one item (V3): the first non-deleted day
 * of that item. Mirrors the server-side `minNonDeletedDayDate`.
 */
function itemMinDayDate(item: GridItem): string | undefined {
  let min: string | undefined;
  item.cells.forEach((dp) => {
    if (!dp.dayDate) return;
    if (!min || dp.dayDate < min) min = dp.dayDate;
  });
  return min;
}

// «−» removes the LAST non-deleted day of the row: the dayId behind the
// maximum dayDate among the item's cells. Computed from domain data at click
// time (never a hardcoded index); ties resolve to the first-seen dayId.
function lastDayOf(item: GridItem) {
  let best: { dayDate: string; dayId: string } | undefined;
  item.cells.forEach((dp) => {
    if (!dp.dayDate || !dp.dayId) return;
    if (!best || dp.dayDate > best.dayDate) best = { dayDate: dp.dayDate, dayId: dp.dayId };
  });
  return best;
}

function dayCountOf(item: GridItem): number {
  const dates = new Set<string>();
  item.cells.forEach((dp) => {
    if (dp.dayDate) dates.add(dp.dayDate);
  });
  return dates.size;
}

interface PrescriptionCellProps {
  dp: PrescriptionDayPart | undefined;
  date: string;
  period: string;
  dateIdx: number;
  visibleDatesLen: number;
  markedAdded: boolean;
  isWarnedCell: boolean;
  /** Max pair severity for this cell (#351); undefined when not warned. */
  warnSeverity?: string;
  isEditing: boolean;
  editingDose: string;
  onEditDoseChange: (v: string) => void;
  onCommitEdit: (dp: PrescriptionDayPart) => void;
  onClick: (e: React.MouseEvent) => void;
  onOpenDayMenu: (e: MouseEvent, date: string, dp: PrescriptionDayPart) => void;
  label: string;
  itemPairs: PairInteraction[];
  itemName: string;
  PERIOD_FULL: Record<string, string>;
  SEVERITY_ORDER: Record<string, number>;
  SEVERITY_LABELS: Record<string, string>;
}

function PrescriptionCell({
  dp, date, period, dateIdx, visibleDatesLen, markedAdded, isWarnedCell, warnSeverity,
  isEditing, editingDose, onEditDoseChange, onCommitEdit,
  onClick, onOpenDayMenu, label, itemPairs, itemName, PERIOD_FULL,
  SEVERITY_ORDER, SEVERITY_LABELS,
}: PrescriptionCellProps) {
  const tdRef = useRef<HTMLTableCellElement>(null);
  useEffect(() => {
    if (!dp || !tdRef.current) return;
    const handler = (e: MouseEvent) => {
      e.preventDefault();
      e.stopPropagation();
      onOpenDayMenu(e, date, dp);
    };
    const el = tdRef.current;
    el.addEventListener('contextmenu', handler);
    return () => el.removeEventListener('contextmenu', handler);
  }, [dp, date, onOpenDayMenu]);

  const bg = cellBg(dp);
  const warnColor = isWarnedCell ? (WARN_BORDER[warnSeverity ?? ''] ?? '#EF4444') : null;

  return (
    <td
      key={`${date}-${period}`}
      ref={tdRef}
      data-added-day={markedAdded ? 'true' : undefined}
      data-interaction-warn={isWarnedCell ? 'true' : undefined}
      data-interaction-severity={warnColor ? (warnSeverity ?? undefined) : undefined}
      style={{
        width: 68, height: 32, cursor: bg === '#fff' || !dp ? 'default' : 'pointer',
        backgroundColor: bg, textAlign: 'center', verticalAlign: 'middle',
        boxShadow: markedAdded ? 'inset 0 3px var(--color-primary)' : undefined,
        position: 'relative',
        border: warnColor ? `2px solid ${warnColor}` : '1px solid var(--color-border)',
        ...(warnColor ? { borderRightColor: warnColor, borderBottomColor: warnColor, borderLeftColor: warnColor, borderTopColor: warnColor } : null),
        ...(period === 'night' && dateIdx < visibleDatesLen - 1
          ? { borderRightWidth: 2, borderRightColor: '#94a3b8' }
          : null),
      }}
      onClick={onClick}
    >
      {isEditing ? (
        <form onSubmit={e => { e.preventDefault(); if (dp) onCommitEdit(dp); }}
          className="absolute inset-0 z-30 flex">
          <input autoFocus value={editingDose}
            onChange={e => onEditDoseChange(e.target.value)}
            onBlur={() => dp && onCommitEdit(dp)}
            style={{
              width: '100%', border: '2px solid #1976d2',
              textAlign: 'center', fontSize: 11, padding: 0, outline: 'none',
            }} />
        </form>
      ) : (
        <TooltipProvider>
          <Tooltip>
            <TooltipTrigger>
              <span className="text-[10px] leading-[32px] select-none"
                style={{
                  color: dp?.isPlanned ? '#1565c0' : dp?.isCompleted ? '#2e7d32' : undefined,
                  fontWeight: dp?.isPlanned || dp?.isCompleted ? 600 : 400,
                }}>
                {label}
                {dp?.administeredAtManual && (
                  <Clock
                    className="ml-0.5 inline size-2.5 align-middle"
                    role="img"
                    aria-label="Фактичний час уточнено вручну"
                  />
                )}
              </span>
            </TooltipTrigger>
            {dp && (
              <TooltipContent>
                <p>{`${PERIOD_FULL[dp.period]}: ${dp.dose ?? '—'}`}</p>
                {dp.administeredAt && (
                  <div className="mt-1 border-t border-current/20 pt-1">
                    <p className="text-[10px]">Введено: {formatActualTime(dp.administeredAt)}</p>
                    {dp.dispensedAt && (
                      <p className="text-[10px]">Видано: {formatActualTime(dp.dispensedAt)}</p>
                    )}
                    {dp.administeredAtManual && (
                      <p className="text-[10px]">(уточнено вручну)</p>
                    )}
                  </div>
                )}
                {(() => {
                  const pairs = itemPairs
                    .filter(p => rangeDays(p.overlapStart, p.overlapEnd).includes(date))
                    .sort((x, y) => (SEVERITY_ORDER[y.severity] ?? 0) - (SEVERITY_ORDER[x.severity] ?? 0));
                  if (pairs.length === 0) return null;
                  return (
                    <div className="mt-1 border-t border-current/20 pt-1">
                      <p className="text-[10px] font-bold">Взаємодії: {itemName}</p>
                      {pairs.map((p, i) => (
                        <p key={i} className="text-[10px]">
                          ⚠ {p.otherNameUk} ({SEVERITY_LABELS[p.severity] ?? p.severity}) — {p.interactionText}
                        </p>
                      ))}
                    </div>
                  );
                })()}
              </TooltipContent>
            )}
          </Tooltip>
        </TooltipProvider>
      )}
    </td>
  );
}

export interface DayContextMenuState {
  clientX: number;
  clientY: number;
  cellLabel: string;
  cancelEnabled: boolean;
  restoreEnabled: boolean;
  cancelAssignmentEnabled: boolean;
  cancelDayPart: PrescriptionDayPart | null;
}

export interface PrescriptionSpreadsheetProps {
  canEdit: boolean;
  isDoctor: boolean;
  isNurse: boolean;
  gridItems: GridItem[];
  visibleDates: string[];
  allDates: string[];
  viewStart: number;
  daysToShow: number;
  loading?: boolean;
  onShiftLeft: () => void;
  onShiftRight: () => void;
  onAddDay?: (itemId: string, count: number, end: string) => Promise<void> | void;
  extending?: boolean;
  revealDate?: string;
  onRemoveDay?: (itemId: string, dayId: string) => Promise<void> | void;
  onPlan: (dayPartId: string, dose: string) => Promise<void>;
  onCancelMedication: (dayPartId: string) => Promise<void>;
  onRestoreToPlanned: (dayPartId: string) => Promise<void>;
  onCancelAssignment: (dayPartId: string) => Promise<void>;
  onOpenExecute: (dp: PrescriptionDayPart, el: HTMLElement, minDate?: string) => void;
  onOpenDeleteConfirm: (itemId: string, el: HTMLElement) => void;
  /** Server-computed interaction warnings (#304); null = not fetched. */
  interactions?: PrescriptionInteractionsResponse | null;
  /** True when the user holds PRESCRIPTION_ACTUAL_TIME_EDIT (#444/#446). */
  canCorrectActualTime?: boolean;
  /** Opens the correction dialog for an executed dose (#446). */
  onOpenActualTimeCorrection?: (dp: PrescriptionDayPart, minDate?: string) => void;
}

export default function PrescriptionSpreadsheet({
  canEdit, isDoctor, isNurse, gridItems, visibleDates, allDates, viewStart, daysToShow, extending, revealDate,
  loading, onShiftLeft, onShiftRight, onAddDay, onRemoveDay, onPlan, onCancelMedication, onRestoreToPlanned, onCancelAssignment, onOpenExecute, onOpenDeleteConfirm,
  interactions, canCorrectActualTime, onOpenActualTimeCorrection,
}: PrescriptionSpreadsheetProps) {
  const [editingCell, setEditingCell] = useState<string | null>(null);
  const [editingDose, setEditingDose] = useState('');
  const [dayMenu, setDayMenu] = useState<DayContextMenuState | null>(null);
  const scrollArea = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const area = scrollArea.current;
    if (!area || !revealDate) return;
    const header = area.querySelector<HTMLElement>(`th[data-date="${revealDate}"]`);
    const anchor = area.querySelector<HTMLElement>('th.sticky');
    if (header && anchor) area.scrollLeft = Math.max(0, header.offsetLeft - anchor.offsetWidth);
  }, [revealDate]);

  const startEdit = (dp: PrescriptionDayPart) => {
    if (!canEdit || !isDoctor) return;
    setEditingCell(dp.id);
    setEditingDose(dp.dose ?? '');
  };

  const commitEdit = async (dp: PrescriptionDayPart) => {
    const dose = editingDose.trim();
    setEditingCell(null);
    setEditingDose('');
    if (!dose || dose === (dp.dose ?? '')) return;
    await onPlan(dp.id, dose);
  };

  const canMenu = canEdit && isDoctor;

  // Interaction warnings (#304): per-item pairs (from both sides), the ids of
  // warned items, and the set of warned (item, date) cells with a red border.
  const itemPairs = useMemo(() => {
    const map = new Map<string, PairInteraction[]>();
    if (interactions) {
      for (const w of interactions.warnings) {
        for (const p of w.interactions) {
          if (!map.has(w.itemId)) map.set(w.itemId, []);
          if (!map.has(p.otherItemId)) map.set(p.otherItemId, []);
          map.get(w.itemId)!.push(p);
          map.get(p.otherItemId)!.push({ ...p, otherItemId: w.itemId, otherNameUk: w.nameUk });
        }
      }
    }
    return map;
  }, [interactions]);
  // Max severity per warned item and per warned (item, date) cell (#351).
  // Relative order matches the old blink-era contract; only chrome (not fills) is tinted.
  const warnedItemSeverity = useMemo(() => {
    const map = new Map<string, string>();
    if (interactions) {
      for (const w of interactions.warnings) {
        for (const p of w.interactions) {
          for (const id of [w.itemId, p.otherItemId]) {
            const cur = map.get(id);
            if (!cur || (SEVERITY_ORDER[p.severity] ?? 0) > (SEVERITY_ORDER[cur] ?? 0)) map.set(id, p.severity);
          }
        }
      }
    }
    return map;
  }, [interactions]);
  const warnedCellSeverity = useMemo(() => {
    const map = new Map<string, Map<string, string>>();
    const put = (id: string, date: string, sev: string) => {
      let perItem = map.get(id);
      if (!perItem) { perItem = new Map(); map.set(id, perItem); }
      const cur = perItem.get(date);
      if (!cur || (SEVERITY_ORDER[sev] ?? 0) > (SEVERITY_ORDER[cur] ?? 0)) perItem.set(date, sev);
    };
    if (interactions) {
      for (const w of interactions.warnings) {
        for (const p of w.interactions) {
          for (const d of rangeDays(p.overlapStart, p.overlapEnd)) {
            put(w.itemId, d, p.severity);
            put(p.otherItemId, d, p.severity);
          }
        }
      }
    }
    return map;
  }, [interactions]);
  const warnedDates = useMemo(() => {
    const map = new Map<string, Set<string>>();
    if (interactions) {
      for (const w of interactions.warnings) {
        for (const p of w.interactions) {
          const days = rangeDays(p.overlapStart, p.overlapEnd);
          if (!map.has(w.itemId)) map.set(w.itemId, new Set());
          if (!map.has(p.otherItemId)) map.set(p.otherItemId, new Set());
          for (const d of days) {
            map.get(w.itemId)!.add(d);
            map.get(p.otherItemId)!.add(d);
          }
        }
      }
    }
    return map;
  }, [interactions]);

  // Derived added/removed-day metadata (no persistence): per-item added dates
  // beyond the 21-day base window, union header flags, and gap edge markers.
  const dateMeta = useMemo(() => gridDateMeta(
    gridItems.map((g) => ({
      id: g.id,
      medicineName: g.medicineName,
      dayDates: (g.dayParts ?? []).map((dp) => dp.dayDate).filter((d): d is string => Boolean(d)),
    })),
  ), [gridItems]);

  const dayMenuOpenedAt = useRef(0);

  const openDayMenu = (e: MouseEvent, date: string, dp: PrescriptionDayPart) => {
    e.preventDefault();
    if (!canMenu) return;
    const cancelEnabled = Boolean(dp.isPlanned && !dp.isPlannedFinished && !dp.isCompleted && !dp.isCompletedFinished);
    const restoreEnabled = Boolean(dp.isPlannedFinished && !dp.isCompleted && !dp.isCompletedFinished);
    const cancelAssignmentEnabled = Boolean((dp.isPlanned || dp.isPlannedFinished) && !dp.isCompleted && !dp.isCompletedFinished);
    dayMenuOpenedAt.current = Date.now();
    setDayMenu({
      clientX: e.clientX,
      clientY: e.clientY,
      cellLabel: `${formatDate(date)} · ${PERIOD_FULL[dp.period] ?? dp.period}`,
      cancelEnabled,
      restoreEnabled,
      cancelAssignmentEnabled,
      cancelDayPart: dp,
    });
  };

  const closeDayMenu = () => setDayMenu(null);

  const dayMenuRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    if (!dayMenu) return;
    const onDocPointerDown = (e: PointerEvent) => {
      if (dayMenuRef.current && !dayMenuRef.current.contains(e.target as Node)) closeDayMenu();
    };
    const onKey = (e: KeyboardEvent) => { if (e.key === 'Escape') closeDayMenu(); };
    // The menu is fixed at the click coords, so user scrolling must close it.
    // Ignore the short window after opening: Playwright centers the cell with
    // scrollIntoViewIfNeeded before the right-click and that scroll commits
    // (fires 'scroll') asynchronously, sometimes after the menu is open.
    const onScroll = () => { if (Date.now() - dayMenuOpenedAt.current < 1000) return; closeDayMenu(); };
    document.addEventListener('pointerdown', onDocPointerDown);
    document.addEventListener('keydown', onKey);
    window.addEventListener('scroll', onScroll, true);
    return () => {
      document.removeEventListener('pointerdown', onDocPointerDown);
      document.removeEventListener('keydown', onKey);
      window.removeEventListener('scroll', onScroll, true);
    };
  }, [dayMenu]);

  const handleCancelFromMenu = async () => {
    const dp = dayMenu?.cancelDayPart;
    if (dp) await onCancelMedication(dp.id);
    closeDayMenu();
  };

  const handleRestoreFromMenu = async () => {
    const dp = dayMenu?.cancelDayPart;
    if (dp) await onRestoreToPlanned(dp.id);
    closeDayMenu();
  };

  const handleCancelAssignmentFromMenu = async () => {
    const dp = dayMenu?.cancelDayPart;
    if (dp) await onCancelAssignment(dp.id);
    closeDayMenu();
  };

  return (
    <>
      <div className="rounded-xl border bg-card text-card-foreground shadow-sm p-1.5 flex items-center gap-2 flex-wrap">
        <Button variant="ghost" size="icon-xs" aria-label="Попередні дні призначень" onClick={onShiftLeft} disabled={viewStart === 0}>
          <ChevronLeft className="size-3" />
        </Button>
        <p className="font-semibold text-sm min-w-[120px] text-center">
          {visibleDates.length > 0
            ? `${formatDate(visibleDates[0])} — ${formatDate(visibleDates[visibleDates.length - 1])}`
            : 'Немає даних'}
        </p>
        <Button variant="ghost" size="icon-xs" aria-label="Наступні дні призначень" onClick={onShiftRight} disabled={viewStart + daysToShow >= allDates.length}>
          <ChevronRight className="size-3" />
        </Button>
        <div className="flex-1" />
        <div className="flex gap-1.5 flex-wrap">
          {[
            ['#BBDEFB', 'Заплановано'],
            ['#C8E6C9', 'Виконано'],
            ['#E1BEE7', 'Відмінено'],
          ].map(([color, label]) => (
            <div key={label} className="flex items-center gap-0.5">
              <div className="size-3.5 rounded-sm" style={{ backgroundColor: color, border: '1px solid #ccc' }} />
              <span className="text-[10px]">{label}</span>
            </div>
          ))}
          <div className="flex items-center gap-0.5">
            <div className="size-3.5 border-t-[3px] border-primary" title="Дні понад базовий 21-денний курс" />
            <span className="text-[10px]">Доданий день</span>
          </div>
          <div className="flex items-center gap-0.5">
            <div className="size-3.5 rounded-sm bg-muted" style={{ border: '1px solid #ccc' }} />
            <span className="text-[10px]">День відсутній у призначенні</span>
          </div>
          <div className="flex items-center gap-0.5">
            <div className="h-3.5 w-1 rounded-sm" style={{ backgroundColor: '#94a3b8' }} title="Межа пропущеного (видаленого) дня" />
            <span className="text-[10px]">Пропущений день</span>
          </div>
        </div>
      </div>

      {loading ? (
        <Loader2 className="size-6 animate-spin text-primary mx-auto mt-4" />
      ) : gridItems.length === 0 ? (
        <div className="rounded-xl border bg-card text-card-foreground shadow-sm p-4 text-center">
          <p className="text-muted-foreground">
            {isDoctor
              ? 'Немає препаратів. Додайте препарат щоб розпочати.'
              : 'Немає призначень для виконання.'}
          </p>
        </div>
      ) : (
        <div ref={scrollArea} className="clinical-grid relative rounded-xl border border-border bg-card text-card-foreground shadow-sm overflow-auto [scrollbar-gutter:stable]">
          {/* Tablet scroll affordance: right-edge gradient fade */}
          <div aria-hidden className="pointer-events-none sticky right-0 top-0 z-[5] float-right h-full w-8 bg-gradient-to-l from-border/40 to-transparent" />
          <table className="w-full border-collapse md:table-fixed" style={{ minWidth: 200 + visibleDates.length * 300 }}>
            <thead>
              <tr>
                <th
                  className="sticky left-0 bg-card z-20 min-w-[180px] lg:min-w-[220px] p-1.5 md:p-1 border border-border text-left shadow-[2px_0_4px_rgba(0,0,0,0.05)]"
                  style={{ width: 220, borderRightWidth: 2, borderRightColor: '#94a3b8' }}
                >
                  <span className="text-[10px] font-bold">Препарат / Метод</span>
                </th>
                {visibleDates.map((date, dateIdx) => {
                  const addedNames = dateMeta.headerAdded.get(date);
                  const gapAfter = dateMeta.headerGapAfter.has(date);
                  return (
                    <th
                      key={date}
                      colSpan={4}
                      className={`p-1 border border-border text-center ${addedNames ? 'bg-accent' : 'bg-muted'}`}
                      data-added-day={addedNames ? 'true' : undefined}
                      data-date={date}
                      data-removed-gap={gapAfter ? 'true' : undefined}
                      title={
                        addedNames
                          ? `Доданий день для: ${addedNames.join(', ')}`
                          : gapAfter
                            ? `Пропущений день перед: ${formatDate(date)}`
                            : undefined
                      }
                      style={{
                        ...(dateIdx < visibleDates.length - 1
                          ? { borderRightWidth: 2, borderRightColor: '#94a3b8' }
                          : null),
                        ...(gapAfter ? { borderLeftWidth: 2, borderLeftColor: '#94a3b8' } : null),
                      }}
                    >
                      <span className="text-[10px] font-bold">
                        {formatDate(date)}
                      </span>
                    </th>
                  );
                })}
              </tr>
              <tr>
                <th
                  className="sticky left-0 bg-card z-20 border border-border md:min-w-[140px] shadow-[2px_0_4px_rgba(0,0,0,0.05)]"
                  style={{ borderRightWidth: 2, borderRightColor: '#94a3b8', borderBottomWidth: 2, borderBottomColor: '#94a3b8' }}
                />
                {visibleDates.map((date, dateIdx) =>
                  PERIODS.map(p => {
                    const dayEdge = p === 'night' && dateIdx < visibleDates.length - 1;
                    return (
                      <th
                        key={`${date}-${p}`}
                        className="w-[68px] text-[10px] text-muted-foreground p-0.5 border border-border"
                        style={{
                          borderBottomWidth: 2,
                          borderBottomColor: '#94a3b8',
                          ...(dayEdge ? { borderRightWidth: 2, borderRightColor: '#94a3b8' } : null),
                        }}
                      >
                        {PERIOD_LABELS[p]}
                      </th>
                    );
                  })
                )}
              </tr>
            </thead>
            <tbody>
              {gridItems.map(item => {
                const itemSev = warnedItemSeverity.get(item.id);
                const sevDef = itemSev ? INTERACTION_SEVERITY[itemSev as keyof typeof INTERACTION_SEVERITY] : undefined;
                const ItemIcon = sevDef?.icon;
                // #475: whole-row blinking background when the MIS package is exactly
                // «Компоненти та препарати крові». Purely derived from current
                // `medicinePackageName`; no state, no JS animation, no re-mount,
                // no per-cell change; stable key keeps CSS animation untouched.
                const bloodComponent = isBloodComponentMedicine(item);
                const last = lastDayOf(item);
                const count = dayCountOf(item);
                const remaining = MAX_PRESCRIPTION_DAYS - count;
                const next = last && plusDays(last.dayDate, 1);
                const editable = canEdit && isDoctor;
                const addButton = editable && last && next && remaining > 0 && (
                  <Button variant="outline" size="sm" aria-label="Додати день"
                    title={`Додати ${formatDate(next)} · ${item.medicineName}`}
                    disabled={!onAddDay || extending}
                    onClick={() => onAddDay?.(item.id, 1, last.dayDate)}>
                    <Plus className="size-3" />{formatDate(next)}
                  </Button>
                );
                return (
                <tr
                  key={item.id}
                  data-blood-component={bloodComponent ? 'true' : undefined}
                  className={cn(bloodComponent && BLOOD_COMPONENT_ROW_CLASS)}
                >
                  <td
                    data-item-id={item.id}
                    className={`sticky left-0 bg-card z-10 p-1 min-w-[180px] lg:min-w-[220px] border border-border shadow-[2px_0_4px_rgba(0,0,0,0.05)]${itemSev ? ` ${NAME_ACCENT[itemSev] ?? ''}` : ''}`}
                    style={{ borderRightWidth: 2, borderRightColor: '#94a3b8' }}
                  >
                    <div className="flex items-start gap-0.5">
                      {canEdit && isDoctor && (
                        <Button
                          variant="ghost"
                          size="icon-xs"
                          aria-label="Видалити препарат"
                          title="Видалити препарат"
                          onClick={(e) => onOpenDeleteConfirm(item.id, e.currentTarget as HTMLElement)}
                        >
                          <Trash2 className="size-3" />
                        </Button>
                      )}
                      <div className="flex-1 min-w-0">
                        <p
                          title={item.medicineName}
                          className={itemSev
                            ? 'text-sm font-semibold text-[#7F1D1D] dark:text-[#FCA5A5] [overflow-wrap:anywhere] [hyphens:auto]'
                            : 'text-sm font-semibold [overflow-wrap:anywhere] [hyphens:auto]'}
                        >
                          {ItemIcon && <ItemIcon aria-hidden className="mr-1 inline size-3.5 align-[-2px]" />}
                          {item.medicineName}
                        </p>
                        {item.medicineMethod?.trim() ? (
                          <p className={cn("text-xs font-semibold [overflow-wrap:anywhere]", item.medicineMethod === PENDING_ROUTE && "text-destructive")}>
                            <span className="font-normal text-muted-foreground">Спосіб введення </span>
                            {item.medicineMethod}
                          </p>
                        ) : (
                          <p className="text-xs font-semibold text-destructive">Спосіб введення не вказано</p>
                        )}
                        {item.regime && <p className="text-xs text-muted-foreground [overflow-wrap:anywhere]">{item.regime}</p>}
                        {itemSev && sevDef && (
                          <Badge className={sevDef.badgeClass}>{sevDef.label}</Badge>
                        )}
                      </div>
                    </div>
                    {editable && last && (
                      <div className="mt-2 flex flex-wrap items-center gap-1">
                        <span className="text-xs">До {formatDate(last.dayDate)} · {count}/{MAX_PRESCRIPTION_DAYS}</span>
                        <Button variant="ghost" size="icon-xs" aria-label="Видалити день"
                          title={`Видалити ${formatDate(last.dayDate)}`}
                          disabled={!onRemoveDay || count <= 1 || extending}
                          onClick={() => onRemoveDay?.(item.id, last.dayId)}>
                          <Minus className="size-3" />
                        </Button>
                        <div className="flex w-full flex-wrap gap-1">
                          {next && !visibleDates.includes(next) && addButton}
                          {remaining > 0 && (
                            <ExtendDayPopover key={last.dayDate} medicine={item.medicineName}
                              end={last.dayDate} remaining={remaining} disabled={!onAddDay || !!extending}
                              onExtend={n => onAddDay?.(item.id, n, last.dayDate)} />
                          )}
                        </div>
                      </div>
                    )}
                  </td>

                  {visibleDates.map((date, dateIdx) =>
                    date === next && addButton ? (
                      <td key={date} colSpan={4} className="border border-border bg-muted text-center"
                        style={{ borderRight: '2px solid #94a3b8' }}>
                        {addButton}
                      </td>
                    ) : PERIODS.map(period => {
                      const dp = item.cells.get(dayPartKey(date, period));
                      const label = cellLabel(dp);
                      const isEditing = editingCell === (dp?.id);
                      const markedAdded = shouldMarkAddedCell(dateMeta.perItem.get(item.id), date, dp);
                      const isWarnedCell = !!(
                        dp && dp.isPlanned && !dp.isPlannedFinished && !dp.isCompleted && !dp.isCompletedFinished
                          && warnedDates.get(item.id)?.has(date)
                      );

                      const onClick = (e: React.MouseEvent) => {
                        if (!dp || !canEdit) return;
                        if (dp.isCompleted || dp.isCompletedFinished) {
                          // Executed dose: the only action is the actual-time
                          // correction (#446), gated by the permission.
                          if (canCorrectActualTime && onOpenActualTimeCorrection) {
                            onOpenActualTimeCorrection(dp, itemMinDayDate(item));
                          }
                          return;
                        }
                        if (isDoctor) { startEdit(dp); return; }
                        if (isNurse && dp.isPlanned && item.medicineMethod !== PENDING_ROUTE) { onOpenExecute(dp, e.currentTarget as HTMLElement, itemMinDayDate(item)); return; }
                      };

                      return (
                        <PrescriptionCell
                          key={`${date}-${period}`}
                          dp={dp}
                          date={date}
                          period={period}
                          dateIdx={dateIdx}
                          visibleDatesLen={visibleDates.length}
                          markedAdded={markedAdded}
                          isWarnedCell={isWarnedCell}
                          warnSeverity={isWarnedCell ? warnedCellSeverity.get(item.id)?.get(date) : undefined}
                          isEditing={isEditing}
                          editingDose={editingDose}
                          onEditDoseChange={setEditingDose}
                          onCommitEdit={commitEdit}
                          onClick={onClick}
                          onOpenDayMenu={openDayMenu}
                          label={label}
                          itemPairs={itemPairs.get(item.id) ?? []}
                          itemName={item.medicineName}
                          PERIOD_FULL={PERIOD_FULL}
                          SEVERITY_ORDER={SEVERITY_ORDER}
                          SEVERITY_LABELS={SEVERITY_LABELS}
                        />
                      );
                    })
                  )}

                </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}

      {dayMenu && (
        <div
          ref={dayMenuRef}
          className="fixed z-50"
          style={{ top: dayMenu.clientY, left: dayMenu.clientX }}
          role="menu"
          aria-label="Контекстне меню дня"
        >
          <div className="rounded-xl border bg-popover text-popover-foreground shadow-md p-1 min-w-[200px] text-sm">
            <p className="px-2 py-1 text-[10px] font-bold text-muted-foreground uppercase">
              {dayMenu.cellLabel}
            </p>
            {dayMenu.cancelEnabled && dayMenu.cancelDayPart && (
              <button
                type="button"
                role="menuitem"
                className="w-full flex items-center gap-1.5 px-2 py-1.5 text-left rounded-md hover:bg-muted"
                onClick={handleCancelFromMenu}
              >
                <X className="size-3.5 text-muted-foreground" />
                Відмінити препарат
              </button>
            )}
            {dayMenu.restoreEnabled && dayMenu.cancelDayPart && (
              <button
                type="button"
                role="menuitem"
                className="w-full flex items-center gap-1.5 px-2 py-1.5 text-left rounded-md hover:bg-muted"
                onClick={handleRestoreFromMenu}
              >
                <Undo2 className="size-3.5 text-muted-foreground" />
                Повернути у Заплановано
              </button>
            )}
            {dayMenu.cancelAssignmentEnabled && dayMenu.cancelDayPart && (
              <button
                type="button"
                role="menuitem"
                className="w-full flex items-center gap-1.5 px-2 py-1.5 text-left rounded-md hover:bg-muted text-destructive"
                onClick={handleCancelAssignmentFromMenu}
              >
                <Eraser className="size-3.5" />
                Відмінити це призначення
              </button>
            )}
          </div>
        </div>
      )}
    </>
  );
}
