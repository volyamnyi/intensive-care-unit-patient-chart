import { Fragment, useCallback, useEffect, useRef, useState } from 'react';
import {
  shiftHandoverApi,
  type HandoverCalendar as CalendarData,
  type HandoverCalendarDay,
  type HandoverCalendarSide,
  type HandoverDutySide,
} from '@/api/shiftHandover';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import {
  addDaysIso,
  blockedReasonLabel,
  formatCalendarDay,
  formatKyivTime,
  kyivToday,
} from '@/lib/handoverCalendar';

function messageOf(failure: unknown, fallback: string): string {
  const message = (failure as { response?: { data?: { message?: string } } })?.response?.data?.message;
  return message && message.trim() ? message : fallback;
}

interface DutyCellProps {
  day: HandoverCalendarDay;
  side: HandoverDutySide;
  busy: boolean;
  onConfirm: (date: string, version: number) => void;
  onAccept: (version: number) => void;
}

function DutyCell({ day, side, busy, onConfirm, onAccept }: DutyCellProps) {
  const state: HandoverCalendarSide | null = side === 'OUTGOING' ? day.outgoing : day.incoming;
  const label = side === 'OUTGOING' ? 'Здав' : 'Прийняв';
  const confirmed = Boolean(state?.active && state.confirmedAt);
  const tone = confirmed
    ? side === 'OUTGOING'
      ? 'bg-sky-50 text-sky-950 dark:bg-sky-950 dark:text-sky-100'
      : 'bg-emerald-50 text-emerald-950 dark:bg-emerald-950 dark:text-emerald-100'
    : '';
  return <td data-testid={`duty-cell-${side}-${day.date}`} data-state={confirmed ? 'confirmed' : 'pending'}
    className={`min-w-[150px] border-l border-t p-2 align-top ${tone}`}>
    {!day.handoverId || !state ? (
      <p className="text-xs text-muted-foreground">Немає призначення</p>
    ) : confirmed ? (
      <>
        <p className="text-xs font-semibold">
          {label}: {state.confirmedActorName || `Лікар № ${state.confirmedActorId}`}
        </p>
        <p className="text-xs">{state.confirmedAt ? formatKyivTime(state.confirmedAt) : ''}</p>
        <p className="text-xs">Підтверджено сервером</p>
      </>
    ) : (
      <>
        <p className="text-xs font-medium">
          Призначено: {state.assignedDoctorName || `Лікар № ${state.assignedDoctorId}`}
        </p>
        {state.confirmedAt && (
          <p className="text-xs text-muted-foreground">
            Попередній підпис: {state.confirmedActorName || `Лікар № ${state.confirmedActorId}`}
            {', '}{formatKyivTime(state.confirmedAt)}
          </p>
        )}
        {state.canConfirm && (
          <Button type="button" size="sm" variant="outline" className="mt-1" disabled={busy}
            onClick={() => side === 'OUTGOING' ? onConfirm(day.date, state.version) : onAccept(state.version)}>
            {side === 'OUTGOING' ? 'Підтвердити здачу' : 'Підтвердити приймання'}
          </Button>
        )}
        {!state.canConfirm && state.blockedReason && (
          <p className="text-xs text-muted-foreground">
            {blockedReasonLabel(state.blockedReason)}
          </p>
        )}
      </>
    )}
  </td>;
}

/** Paired duty cells per date: the left cell is the outgoing side, the right one the incoming side. */
export function HandoverCalendar({ departmentId }: { departmentId: string }) {
  const [data, setData] = useState<CalendarData | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [busyKey, setBusyKey] = useState<string | null>(null);
  const [pendingAcceptance, setPendingAcceptance] = useState<{ date: string; expectedVersion: number } | null>(null);
  const sequence = useRef(0);

  const load = useCallback(async () => {
    if (!departmentId) return;
    const request = ++sequence.current;
    setLoading(true);
    setError(null);
    try {
      const today = kyivToday();
      const calendar = await shiftHandoverApi.calendar(departmentId, addDaysIso(today, -1), addDaysIso(today, 7));
      if (request === sequence.current) setData(calendar);
    } catch {
      if (request === sequence.current) {
        setData(null);
        setError('Календар змін недоступний. Жодне підтвердження не вигадується.');
      }
    } finally {
      if (request === sequence.current) setLoading(false);
    }
  }, [departmentId]);

  useEffect(() => {
    void load();
    return () => { sequence.current += 1; };
  }, [load]);

  async function confirm(date: string, side: HandoverDutySide, expectedVersion: number) {
    if (busyKey) return;
    setBusyKey(`${date}:${side}`);
    setNotice(null);
    try {
      await shiftHandoverApi.confirmDuty(departmentId, date, side, {
        requestKey: crypto.randomUUID(),
        expectedVersion,
      });
      await load();
      setNotice(side === 'OUTGOING'
        ? 'Здачу зміни підтверджено сервером.'
        : 'Приймання зміни підтверджено сервером.');
    } catch (failure) {
      await load();
      setError(messageOf(failure, 'Підтвердження не збережено. Оновіть календар перед повторенням.'));
    } finally {
      setBusyKey(null);
      setPendingAcceptance(null);
    }
  }

  function openAcceptance(day: HandoverCalendarDay, expectedVersion: number) {
    if (busyKey || !day.incoming?.canConfirm) return;
    setPendingAcceptance({ date: day.date, expectedVersion });
  }

  const busy = busyKey !== null;
  return (
    <Card className="mb-5" data-testid="handover-calendar">
      <CardHeader><CardTitle>Календар змін · особисті підтвердження</CardTitle></CardHeader>
      <CardContent className="space-y-3" aria-busy={loading || busy}>
        <p className="text-sm text-muted-foreground">
          Дати створює система; лікарів призначає уповноважена особа. Пара «Зміну здав / Зміну прийняв»
          підтверджує лише факт вашого чергування, не клінічний пакет. Дії доступні з 08:30 до 09:30
          ({data?.zone ?? 'Europe/Kyiv'}). Час, автора й версію фіксує сервер.
        </p>
        {error && <Alert variant="destructive"><AlertDescription>{error}</AlertDescription></Alert>}
        {notice && <Alert role="status"><AlertDescription>{notice}</AlertDescription></Alert>}
        {loading && !data ? (
          <p role="status">Завантаження календаря…</p>
        ) : data ? (
          <div className="overflow-x-auto touch-pan-x [scrollbar-gutter:stable]">
            <table className="min-w-full border-collapse text-left text-sm">
              <thead>
                <tr>
                  <th scope="col" className="sticky left-0 z-10 bg-card p-2 text-xs font-semibold text-muted-foreground">
                    Зміна
                  </th>
                  {data.days.map(day => (
                    <th key={`date:${day.date}`} scope="colgroup" colSpan={2}
                      className="whitespace-nowrap border-l p-2 text-center text-xs font-semibold">
                      {formatCalendarDay(day.date)}{day.date === data.currentDate ? ' · сьогодні' : ''}
                    </th>
                  ))}
                </tr>
                <tr>
                  <th scope="col" className="sticky left-0 z-10 bg-card p-2 text-xs font-semibold text-muted-foreground">
                    Підтвердження
                  </th>
                  {data.days.map(day => (
                    <Fragment key={`labels:${day.date}`}>
                      <th scope="col" className="whitespace-nowrap border-l p-2 text-xs font-medium">Зміну здав</th>
                      <th scope="col" className="whitespace-nowrap p-2 text-xs font-medium">Зміну прийняв</th>
                    </Fragment>
                  ))}
                </tr>
              </thead>
              <tbody>
                <tr>
                  <th scope="row" className="sticky left-0 z-10 bg-card p-2 text-xs font-semibold text-muted-foreground">
                    Стан
                  </th>
                  {data.days.map(day => (
                    <Fragment key={`cells:${day.date}`}>
                      <DutyCell day={day} side="OUTGOING" busy={busy}
                        onConfirm={(date, version) => { void confirm(date, 'OUTGOING', version); }}
                        onAccept={() => undefined} />
                      <DutyCell day={day} side="INCOMING" busy={busy}
                        onConfirm={() => undefined}
                        onAccept={(version) => openAcceptance(day, version)} />
                    </Fragment>
                  ))}
                </tr>
              </tbody>
            </table>
          </div>
        ) : null}
        <Dialog open={pendingAcceptance !== null}
          onOpenChange={open => { if (!open) setPendingAcceptance(null); }}>
          <DialogContent data-testid="duty-dialog" showCloseButton={false}>
            <DialogHeader>
              <DialogTitle>Чи сьогодні точно Ви чергуєте?</DialogTitle>
              <DialogDescription>
                Підтвердження стосується лише факту вашого особистого чергування.
                «Ні» закриває діалог без запиту і без жодних змін.
              </DialogDescription>
            </DialogHeader>
            <DialogFooter>
              <Button type="button" variant="outline" onClick={() => setPendingAcceptance(null)}>Ні</Button>
              <Button type="button" disabled={busy} onClick={() => {
                if (pendingAcceptance) void confirm(pendingAcceptance.date, 'INCOMING', pendingAcceptance.expectedVersion);
              }}>Так</Button>
            </DialogFooter>
          </DialogContent>
        </Dialog>
      </CardContent>
    </Card>
  );
}