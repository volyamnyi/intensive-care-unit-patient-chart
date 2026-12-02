import { useEffect, useRef, useState } from 'react';
import { Check, Minus } from 'lucide-react';
import {
  shiftHandoverApi,
  type PatientPprAction,
  type PatientPprState,
} from '@/api/shiftHandover';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { Label } from '@/components/ui/label';
import { Textarea } from '@/components/ui/textarea';

const BLOCKED_LABELS: Record<string, string> = {
  NOT_MEMBER: 'Немає доступу до цього відділення',
  NOT_ON_DUTY: 'Керує ППР лише чинний приймач зміни або завідувач',
  ROLE: 'Лише лікар або завідувач може керувати ППР',
  UNAVAILABLE: 'Сервіс передачі зміни недоступний',
};

function messageOf(failure: unknown, fallback: string): string {
  const message = (failure as { response?: { data?: { message?: string } } })?.response?.data?.message;
  return message && message.trim() ? message : fallback;
}

export function PatientPprControl({ departmentId, patientId, patientName, state, canChangePpr,
  blockedReason, onSaved }: {
  departmentId: string;
  patientId: number;
  patientName: string;
  state: PatientPprState | null;
  canChangePpr: boolean;
  blockedReason: string | null;
  onSaved: () => Promise<void> | void;
}) {
  const [open, setOpen] = useState(false);
  const [comment, setComment] = useState('');
  const [confirmClear, setConfirmClear] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const attempt = useRef<{ fingerprint: string; key: string } | null>(null);

  const reason = blockedReason ? (BLOCKED_LABELS[blockedReason] ?? 'ППР недоступний') : null;
  const editable = Boolean(departmentId) && canChangePpr;
  const trimmed = comment.trim();
  const action: PatientPprAction = state?.active ? 'EDIT' : 'SET';
  const expectedVersion = state?.version ?? 0;
  const unchanged = Boolean(state?.active) && trimmed === (state?.comment ?? '');
  const dirty = open && trimmed.length > 0;

  useEffect(() => {
    if (!dirty) return undefined;
    const warn = (event: BeforeUnloadEvent) => {
      event.preventDefault();
      event.returnValue = '';
    };
    window.addEventListener('beforeunload', warn);
    return () => window.removeEventListener('beforeunload', warn);
  }, [dirty]);

  function openEditor() {
    if (!editable || busy) return;
    setComment(state?.comment ?? '');
    setError(null);
    setConfirmClear(false);
    setOpen(true);
  }

  function requestKey(fingerprint: string): string {
    if (attempt.current?.fingerprint === fingerprint) return attempt.current.key;
    const key = crypto.randomUUID();
    attempt.current = { fingerprint, key };
    return key;
  }

  async function send(nextAction: PatientPprAction, value: string | null, version: number) {
    if (!departmentId || busy) return;
    setBusy(true);
    setError(null);
    const fingerprint = JSON.stringify([patientId, nextAction, value, version]);
    try {
      await shiftHandoverApi.changePatientPpr(departmentId, patientId, {
        action: nextAction,
        comment: nextAction === 'CLEAR' ? null : value,
        expectedVersion: version,
        requestKey: requestKey(fingerprint),
      });
      attempt.current = null;
      setOpen(false);
      setComment('');
      setConfirmClear(false);
      await onSaved();
    } catch (failure) {
      setError(messageOf(failure, 'ППР не збережено. Оновіть дані перед повторенням.'));
      await onSaved();
    } finally {
      setBusy(false);
    }
  }

  const confirmClearView = confirmClear && state?.active;

  return (
    <>
      <Button type="button" size="sm" variant={state?.active ? 'default' : state ? 'outline' : 'ghost'}
        className="h-8 gap-1 px-2 text-xs" disabled={!editable || busy} onClick={openEditor}
        aria-label={`ППР: ${patientName}`} title={reason ?? (state?.active ? 'ППР встановлено' : 'Керувати ППР')}
        data-testid={`ppr-control-${patientId}`}>
        {state?.active ? <Check className="size-3.5" /> : state ? <Minus className="size-3.5" /> : null}
        {state?.active ? 'ППР' : state ? 'Знято' : '—'}
      </Button>

      <Dialog open={open} onOpenChange={next => { if (!next) { setOpen(false); setConfirmClear(false); } }}>
        <DialogContent data-testid="ppr-dialog" showCloseButton={false}>
          <DialogHeader>
            <DialogTitle>ППР пацієнта</DialogTitle>
            <DialogDescription>
              {patientName}. Позначка зберігається разом із коментарем; зняття не видаляє історію.
            </DialogDescription>
          </DialogHeader>
          <div className="space-y-2">
            <p className="text-sm">Поточний стан: {state?.active ? 'ППР встановлено' : state ? 'явно знято' : 'рішення немає'}</p>
            <Label htmlFor={`ppr-comment-${patientId}`}>Коментар (обов’язковий)</Label>
            <Textarea id={`ppr-comment-${patientId}`} value={comment} maxLength={500} disabled={busy}
              aria-describedby={`ppr-comment-hint-${patientId}`}
              onChange={event => { setComment(event.target.value); setConfirmClear(false); }} />
            <p id={`ppr-comment-hint-${patientId}`} className="text-xs text-muted-foreground">
              Порожній або самий лише пробіл коментар не зберігається. «Скасувати» не змінює ознаку.
            </p>
            {error && <Alert variant="destructive"><AlertDescription>{error}</AlertDescription></Alert>}
            {confirmClearView && (
              <Alert variant="destructive">
                <AlertDescription>
                  Зняти ознаку ППР? Текст коментаря залишиться в історії.
                  <span className="mt-2 flex gap-2">
                    <Button type="button" size="sm" variant="destructive" disabled={busy}
                      onClick={() => { if (state) void send('CLEAR', null, state.version); }}>
                      Так, зняти
                    </Button>
                    <Button type="button" size="sm" variant="outline" disabled={busy}
                      onClick={() => setConfirmClear(false)}>Залишити</Button>
                  </span>
                </AlertDescription>
              </Alert>
            )}
          </div>
          <DialogFooter>
            <Button type="button" variant="outline" disabled={busy}
              onClick={() => { setOpen(false); setConfirmClear(false); }}>Скасувати</Button>
            {state?.active && !confirmClearView && (
              <Button type="button" variant="destructive" disabled={busy}
                onClick={() => setConfirmClear(true)}>Зняти ППР</Button>
            )}
            <Button type="button" disabled={busy || trimmed.length === 0 || unchanged}
              onClick={() => { void send(action, trimmed, expectedVersion); }}>Зберегти</Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </>
  );
}