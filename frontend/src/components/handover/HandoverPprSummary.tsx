import { useCallback, useEffect, useState } from 'react';
import {
  shiftHandoverApi,
  type HandoverPprPatient,
  type HandoverPprView,
  type PatientPprEvent,
} from '@/api/shiftHandover';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Badge } from '@/components/ui/badge';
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
import { formatKyivTime } from '@/lib/handoverCalendar';

const EVENT_LABELS: Record<string, string> = {
  SET: 'Встановлено',
  EDIT: 'Редагування коментаря',
  CLEAR: 'Знято',
};

function patientLabel(patient: HandoverPprPatient): string {
  return patient.patientName ?? `Пацієнт № ${patient.patientId}`;
}

function commentTransition(event: PatientPprEvent): string {
  const before = event.oldComment ? `«${event.oldComment}»` : '—';
  const after = event.newComment ? `«${event.newComment}»` : '—';
  return `${before} → ${after}`;
}

/** Read-only PPR projection of one revision: live state or the frozen picture the receiver saw. */
export function HandoverPprSummary({ handoverId, revision, departmentId }: {
  handoverId: string;
  revision: number;
  departmentId: string;
}) {
  const [view, setView] = useState<HandoverPprView | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [historyFor, setHistoryFor] = useState<HandoverPprPatient | null>(null);
  const [events, setEvents] = useState<PatientPprEvent[] | null>(null);
  const [historyLoading, setHistoryLoading] = useState(false);
  const [historyError, setHistoryError] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      setView(await shiftHandoverApi.handoverPpr(handoverId, revision));
    } catch {
      setView(null);
      setError('Стан ППР недоступний. Позначки не вигадуються.');
    } finally {
      setLoading(false);
    }
  }, [handoverId, revision]);

  useEffect(() => { void load(); }, [load]);

  async function openHistory(patient: HandoverPprPatient) {
    setHistoryFor(patient);
    setEvents(null);
    setHistoryError(null);
    setHistoryLoading(true);
    try {
      setEvents(await shiftHandoverApi.patientPprHistory(departmentId, patient.patientId));
    } catch {
      setHistoryError('Історія ППР недоступна.');
    } finally {
      setHistoryLoading(false);
    }
  }

  function closeHistory() {
    setHistoryFor(null);
    setEvents(null);
    setHistoryError(null);
  }

  return (
    <Card data-testid="handover-ppr-summary">
      <CardHeader>
        <div className="flex flex-wrap items-center gap-2">
          <CardTitle>ППР пацієнтів у передачі</CardTitle>
          {view && <Badge variant="outline">{view.frozen ? 'Стан на момент передавання' : 'Поточний стан'}</Badge>}
        </div>
      </CardHeader>
      <CardContent className="space-y-3">
        <p className="text-sm text-muted-foreground">
          Лише для читання. Керування ППР — у реєстрі листків лікарських призначень. Заморожена редакція
          відтворюється з незмінних подій і не змінюється пізнішими правками.
        </p>
        {loading && <p role="status">Завантаження стану ППР…</p>}
        {error && <Alert variant="destructive"><AlertDescription>{error}</AlertDescription></Alert>}
        {view && view.patients.length === 0 && <p>Немає пацієнтів з ППР у цій редакції.</p>}
        {view && view.patients.length > 0 && (
          <ul className="space-y-2">
            {view.patients.map(patient => (
              <li key={patient.patientId}
                className="flex flex-wrap items-start justify-between gap-2 rounded border p-2">
                <div className="space-y-1">
                  <p className="font-medium">{patientLabel(patient)}</p>
                  <p className="flex flex-wrap items-center gap-2 text-sm">
                    {patient.active ? <Badge>ППР</Badge> : <Badge variant="outline">Знято</Badge>}
                    {patient.active && patient.comment && <span>{patient.comment}</span>}
                  </p>
                  <p className="text-xs text-muted-foreground">
                    Автор: Лікар № {patient.changedBy} · {formatKyivTime(patient.changedAt)}
                  </p>
                </div>
                <Button type="button" size="sm" variant="outline"
                  onClick={() => { void openHistory(patient); }}>Історія</Button>
              </li>
            ))}
          </ul>
        )}

        <Dialog open={historyFor !== null} onOpenChange={open => { if (!open) closeHistory(); }}>
          <DialogContent data-testid="ppr-history-dialog">
            <DialogHeader>
              <DialogTitle>Історія ППР</DialogTitle>
              <DialogDescription>
                {historyFor ? patientLabel(historyFor) : ''}. Повна історія відділення; у замороженому
                зрізі вище можуть бути пізніші зміни, які сюди не входять.
              </DialogDescription>
            </DialogHeader>
            {historyLoading && <p role="status">Завантаження історії…</p>}
            {historyError && <Alert variant="destructive"><AlertDescription>{historyError}</AlertDescription></Alert>}
            {events && events.length === 0 && <p>Історії немає.</p>}
            {events && events.length > 0 && (
              <ol className="space-y-2">
                {events.map(event => (
                  <li key={event.id} className="rounded border p-2 text-sm">
                    <p className="font-medium">
                      {event.version}. {EVENT_LABELS[event.eventType] ?? event.eventType}
                    </p>
                    <p className="break-words">{commentTransition(event)}</p>
                    <p className="text-xs text-muted-foreground">
                      Лікар № {event.actorId} · {formatKyivTime(event.occurredAt)}
                    </p>
                  </li>
                ))}
              </ol>
            )}
            <DialogFooter>
              <Button type="button" variant="outline" onClick={closeHistory}>Закрити</Button>
            </DialogFooter>
          </DialogContent>
        </Dialog>
      </CardContent>
    </Card>
  );
}