import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { toast } from 'sonner';
import { ArrowRightLeft, RefreshCw } from 'lucide-react';
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Checkbox } from '@/components/ui/checkbox';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Skeleton } from '@/components/ui/skeleton';
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table';
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs';
import { Textarea } from '@/components/ui/textarea';
import { delegationApi } from '@/api/prosthetics';
import { useAuth } from '@/services/AuthContext';
import { getErrorMessage } from '@/utils/errorMessage';
import type {
  DelegationEligibleInstance,
  DelegationRecipient,
  DelegationRequest,
  DelegationStatus,
} from '@/prosthetics/types';

const STATUS_LABELS: Record<DelegationStatus, string> = {
  PENDING: 'Очікує',
  ACCEPTED: 'Прийнято',
  DECLINED: 'Відхилено',
  CANCELLED: 'Скасовано',
  EXPIRED: 'Прострочено',
  INVALID: 'Недійсна',
};

const STATUS_VARIANTS: Record<DelegationStatus, 'default' | 'secondary' | 'destructive' | 'outline'> = {
  PENDING: 'default',
  ACCEPTED: 'secondary',
  DECLINED: 'destructive',
  CANCELLED: 'outline',
  EXPIRED: 'outline',
  INVALID: 'destructive',
};

function formatDateTime(value: string | null): string {
  if (!value) return '—';
  return new Date(value).toLocaleString('uk-UA');
}

function isExpired(request: DelegationRequest): boolean {
  if (request.status !== 'PENDING') return false;
  const expiresAt = Date.parse(request.expiresAt);
  return Number.isFinite(expiresAt) && expiresAt <= Date.now();
}

function shortId(id: string): string {
  return `#${id.slice(0, 8)}`;
}

interface Props {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  onChanged?: () => void;
  initialForce?: boolean;
  initialInstanceId?: string | null;
}

export default function DelegationDialog({
  open,
  onOpenChange,
  onChanged,
  initialForce = false,
  initialInstanceId = null,
}: Props) {
  const { hasPermission } = useAuth();
  const canForce = hasPermission('PROSTHETICS_INSTANCE_FORCE_DELEGATE');
  const canDelegate = hasPermission('PROSTHETICS_INSTANCE_DELEGATE');
  const canReceive = hasPermission('PROSTHETICS_INSTANCE_RECEIVE');

  const [tab, setTab] = useState('own');
  const [forceMode, setForceMode] = useState(false);
  const [eligible, setEligible] = useState<DelegationEligibleInstance[]>([]);
  const [selected, setSelected] = useState<Record<string, number>>({});
  const [recipients, setRecipients] = useState<DelegationRecipient[]>([]);
  const [recipientQuery, setRecipientQuery] = useState('');
  const [recipientId, setRecipientId] = useState('');
  const [reason, setReason] = useState('');
  const [incoming, setIncoming] = useState<DelegationRequest[]>([]);
  const [outgoing, setOutgoing] = useState<DelegationRequest[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const eligibleAbort = useRef<AbortController | null>(null);
  const recipientsAbort = useRef<AbortController | null>(null);
  const requestKeyRef = useRef<string>(crypto.randomUUID());

  const selectedIds = useMemo(() => Object.keys(selected), [selected]);
  const selectionKey = selectedIds.slice().sort().join(',');

  useEffect(() => {
    requestKeyRef.current = crypto.randomUUID();
  }, [forceMode, recipientId, reason, selectionKey]);

  const loadEligible = useCallback(async () => {
    eligibleAbort.current?.abort();
    const controller = new AbortController();
    eligibleAbort.current = controller;
    setLoading(true);
    setError(null);
    try {
      const res = await delegationApi.eligible(
        { scope: forceMode ? 'all' : 'own', page: 0, size: 100 },
        controller.signal,
      );
      setEligible(res.data.content);
      if (initialInstanceId) {
        const target = res.data.content.find((item) => item.id === initialInstanceId);
        if (target) {
          setSelected({ [target.id]: target.expectedVersion });
        }
      }
    } catch (err) {
      if ((err as { code?: string })?.code === 'ERR_CANCELED') return;
      setError(getErrorMessage(err, 'Не вдалося завантажити процеси'));
    } finally {
      setLoading(false);
    }
  }, [forceMode, initialInstanceId]);

  const loadRecipients = useCallback(async (query: string) => {
    recipientsAbort.current?.abort();
    const controller = new AbortController();
    recipientsAbort.current = controller;
    try {
      const res = await delegationApi.recipients(
        { query: query.trim() || undefined, instanceIds: selectedIds.join(',') || undefined, page: 0, size: 50 },
        controller.signal,
      );
      setRecipients(res.data.content);
    } catch (err) {
      if ((err as { code?: string })?.code === 'ERR_CANCELED') return;
      setRecipients([]);
    }
  }, [selectedIds]);

  const loadRequests = useCallback(async () => {
    try {
      const [incomingRes, outgoingRes] = await Promise.all([
        canReceive ? delegationApi.incoming({ page: 0, size: 50 }) : Promise.resolve(null),
        canDelegate || canForce ? delegationApi.outgoing({ page: 0, size: 50 }) : Promise.resolve(null),
      ]);
      setIncoming(incomingRes?.data.content ?? []);
      setOutgoing(outgoingRes?.data.content ?? []);
    } catch (err) {
      setError(getErrorMessage(err, 'Не вдалося завантажити заявки'));
    }
  }, [canDelegate, canForce, canReceive]);

  useEffect(() => {
    if (!open) return;
    setTab('own');
    setForceMode(Boolean(initialForce));
    setSelected({});
    setRecipientId('');
    setReason('');
    setError(null);
    void loadRequests();
    return () => {
      eligibleAbort.current?.abort();
      recipientsAbort.current?.abort();
    };
  }, [open, loadRequests, initialForce]);

  useEffect(() => {
    if (!open) return;
    void loadEligible();
  }, [open, loadEligible]);

  useEffect(() => {
    if (!open) return;
    const timer = window.setTimeout(() => void loadRecipients(recipientQuery), 300);
    return () => window.clearTimeout(timer);
  }, [open, recipientQuery, loadRecipients, selectionKey]);

  const toggle = (instance: DelegationEligibleInstance) => {
    setSelected((current) => {
      const next = { ...current };
      if (next[instance.id] !== undefined) {
        delete next[instance.id];
      } else if (Object.keys(next).length < 20) {
        next[instance.id] = instance.expectedVersion;
      }
      return next;
    });
  };

  const submit = async () => {
    if (busy || selectedIds.length === 0 || !recipientId) return;
    if (forceMode && !reason.trim()) {
      toast.error('Для примусової передачі причина обов’язкова');
      return;
    }
    setBusy(true);
    try {
      await delegationApi.offer({
        requestKey: requestKeyRef.current,
        recipientUserId: Number(recipientId),
        items: selectedIds.map((instanceId) => ({
          instanceId,
          expectedVersion: selected[instanceId],
        })),
        reason: reason.trim() || undefined,
        force: forceMode,
      });
      toast.success('Заявку надіслано, очікує приймання');
      setSelected({});
      setRecipientId('');
      setReason('');
      setTab('outgoing');
      await Promise.all([loadRequests(), loadEligible()]);
      onChanged?.();
    } catch (err) {
      toast.error(getErrorMessage(err, 'Не вдалося надіслати заявку'));
    } finally {
      setBusy(false);
    }
  };

  const decide = async (request: DelegationRequest, action: 'accept' | 'decline' | 'cancel') => {
    if (busy) return;
    setBusy(true);
    try {
      if (action === 'accept') await delegationApi.accept(request.requestId);
      if (action === 'decline') await delegationApi.decline(request.requestId);
      if (action === 'cancel') await delegationApi.cancel(request.requestId);
      toast.success(
        action === 'accept' ? 'Заявку прийнято' : action === 'decline' ? 'Заявку відхилено' : 'Заявку скасовано',
      );
      await Promise.all([loadRequests(), loadEligible()]);
      onChanged?.();
    } catch (err) {
      toast.error(getErrorMessage(err, 'Не вдалося виконати дію'));
    } finally {
      setBusy(false);
    }
  };

  const requestRow = (request: DelegationRequest, direction: 'in' | 'out') => {
    const expired = isExpired(request);
    const pending = request.status === 'PENDING' && !expired;
    return (
      <TableRow key={request.requestId}>
        <TableCell className="font-mono text-xs">{shortId(request.requestId)}</TableCell>
        <TableCell>
          {direction === 'in' ? request.initiatorName ?? '—' : request.recipientName ?? '—'}
        </TableCell>
        <TableCell>{request.itemCount}</TableCell>
        <TableCell>{request.force ? 'Примусова' : 'Звичайна'}</TableCell>
        <TableCell>
          <Badge variant={expired ? 'outline' : STATUS_VARIANTS[request.status]}>
            {expired ? 'Термін минув' : STATUS_LABELS[request.status]}
          </Badge>
        </TableCell>
        <TableCell className="text-xs text-muted-foreground">{formatDateTime(request.expiresAt)}</TableCell>
        <TableCell className="text-right">
          {pending && direction === 'in' && (
            <div className="flex justify-end gap-2">
              <Button size="sm" disabled={busy} onClick={() => void decide(request, 'accept')}>
                Прийняти
              </Button>
              <Button size="sm" variant="outline" disabled={busy} onClick={() => void decide(request, 'decline')}>
                Відхилити
              </Button>
            </div>
          )}
          {pending && direction === 'out' && (
            <Button size="sm" variant="outline" disabled={busy} onClick={() => void decide(request, 'cancel')}>
              Скасувати
            </Button>
          )}
        </TableCell>
      </TableRow>
    );
  };

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent mobileFullscreen className="max-h-[90dvh] max-w-4xl overflow-y-auto">
        <DialogHeader>
          <DialogTitle className="flex items-center gap-2">
            <ArrowRightLeft className="size-5" />
            Делегування процесів
          </DialogTitle>
          <DialogDescription>
            Заявка не змінює відповідального до приймання. Після приймання процес переходить отримувачу.
          </DialogDescription>
        </DialogHeader>

        {error && (
          <Alert variant="destructive">
            <AlertTitle>Помилка</AlertTitle>
            <AlertDescription className="flex flex-wrap items-center gap-2">
              {error}
              <Button size="sm" variant="outline" onClick={() => void loadEligible()}>
                <RefreshCw className="size-4" />
                Спробувати знову
              </Button>
            </AlertDescription>
          </Alert>
        )}

        <Tabs value={tab} onValueChange={setTab}>
          <TabsList>
            <TabsTrigger value="own">Мої процеси</TabsTrigger>
            {canReceive && <TabsTrigger value="incoming">Вхідні</TabsTrigger>}
            {(canDelegate || canForce) && <TabsTrigger value="outgoing">Вихідні</TabsTrigger>}
          </TabsList>

          <TabsContent value="own" className="space-y-4">
            {canForce && (
              <label className="flex items-center gap-2 text-sm">
                <Checkbox checked={forceMode} onCheckedChange={(value) => setForceMode(value === true)} />
                Примусово перепризначити чужий процес (потрібна причина)
              </label>
            )}
            {forceMode && (
              <Alert variant="warning">
                <AlertDescription>
                  Примусова передача доступна адміністратору. Поточний відповідальний бачить заявку, але не має вето.
                </AlertDescription>
              </Alert>
            )}

            {loading ? (
              <div className="space-y-2">
                <Skeleton className="h-10 w-full" />
                <Skeleton className="h-10 w-full" />
                <Skeleton className="h-10 w-full" />
              </div>
            ) : eligible.length === 0 ? (
              <p className="py-6 text-center text-sm text-muted-foreground">
                Немає доступних процесів для передачі
              </p>
            ) : (
              <div className="max-h-72 overflow-auto rounded border">
                <Table>
                  <TableHeader>
                    <TableRow>
                      <TableHead className="w-10" />
                      <TableHead>Процес</TableHead>
                      <TableHead>Шаблон</TableHead>
                      <TableHead>Етап / крок</TableHead>
                      <TableHead>Статус</TableHead>
                    </TableRow>
                  </TableHeader>
                  <TableBody>
                    {eligible.map((instance) => (
                      <TableRow key={instance.id} className="cursor-pointer" onClick={() => toggle(instance)}>
                        <TableCell onClick={(event) => event.stopPropagation()}>
                          <Checkbox
                            checked={selected[instance.id] !== undefined}
                            onCheckedChange={() => toggle(instance)}
                          />
                        </TableCell>
                        <TableCell className="font-mono text-xs">{shortId(instance.id)}</TableCell>
                        <TableCell>{instance.templateName ?? '—'}</TableCell>
                        <TableCell className="text-sm">
                          {[instance.currentStageName, instance.currentStepName].filter(Boolean).join(' · ') || '—'}
                        </TableCell>
                        <TableCell className="text-xs">{instance.status}</TableCell>
                      </TableRow>
                    ))}
                  </TableBody>
                </Table>
              </div>
            )}

            <div className="grid gap-3 sm:grid-cols-2">
              <div className="space-y-1">
                <Label htmlFor="delegation-recipient-search">Пошук отримувача</Label>
                <Input
                  id="delegation-recipient-search"
                  value={recipientQuery}
                  onChange={(event) => setRecipientQuery(event.target.value)}
                  placeholder="ПІБ"
                />
              </div>
              <div className="space-y-1">
                <Label htmlFor="delegation-recipient">Отримувач</Label>
                <select
                  id="delegation-recipient"
                  className="min-h-11 w-full rounded border bg-background p-2"
                  value={recipientId}
                  onChange={(event) => setRecipientId(event.target.value)}
                >
                  <option value="">Оберіть отримувача</option>
                  {recipients.map((recipient) => (
                    <option key={recipient.id} value={recipient.id}>
                      {recipient.fullName} ({recipient.role ?? '—'})
                    </option>
                  ))}
                </select>
              </div>
            </div>

            <div className="space-y-1">
              <Label htmlFor="delegation-reason">Причина</Label>
              <Textarea
                id="delegation-reason"
                maxLength={500}
                value={reason}
                onChange={(event) => setReason(event.target.value)}
                placeholder={forceMode ? 'Обов’язково для примусової передачі' : 'Необов’язково'}
              />
              <p className="text-xs text-muted-foreground">{reason.length}/500</p>
            </div>

            <div className="flex flex-wrap items-center justify-between gap-2">
              <span className="text-sm text-muted-foreground">
                Обрано: {selectedIds.length} (максимум 20)
              </span>
              <Button
                disabled={busy || selectedIds.length === 0 || !recipientId || (forceMode && !reason.trim())}
                onClick={() => void submit()}
              >
                Надіслати заявку
              </Button>
            </div>
          </TabsContent>

          {canReceive && (
            <TabsContent value="incoming" className="space-y-3">
              {incoming.length === 0 ? (
                <p className="py-6 text-center text-sm text-muted-foreground">Вхідних заявок немає</p>
              ) : (
                <div className="overflow-auto rounded border">
                  <Table>
                    <TableHeader>
                      <TableRow>
                        <TableHead>Заявка</TableHead>
                        <TableHead>Від кого</TableHead>
                        <TableHead>Процесів</TableHead>
                        <TableHead>Тип</TableHead>
                        <TableHead>Статус</TableHead>
                        <TableHead>Діє до</TableHead>
                        <TableHead />
                      </TableRow>
                    </TableHeader>
                    <TableBody>{incoming.map((request) => requestRow(request, 'in'))}</TableBody>
                  </Table>
                </div>
              )}
            </TabsContent>
          )}

          {(canDelegate || canForce) && (
            <TabsContent value="outgoing" className="space-y-3">
              {outgoing.length === 0 ? (
                <p className="py-6 text-center text-sm text-muted-foreground">Вихідних заявок немає</p>
              ) : (
                <div className="overflow-auto rounded border">
                  <Table>
                    <TableHeader>
                      <TableRow>
                        <TableHead>Заявка</TableHead>
                        <TableHead>Кому</TableHead>
                        <TableHead>Процесів</TableHead>
                        <TableHead>Тип</TableHead>
                        <TableHead>Статус</TableHead>
                        <TableHead>Діє до</TableHead>
                        <TableHead />
                      </TableRow>
                    </TableHeader>
                    <TableBody>{outgoing.map((request) => requestRow(request, 'out'))}</TableBody>
                  </Table>
                </div>
              )}
            </TabsContent>
          )}
        </Tabs>
      </DialogContent>
    </Dialog>
  );
}