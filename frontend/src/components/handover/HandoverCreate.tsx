import { useEffect, useState } from 'react';
import { shiftHandoverApi, type HandoverDoctorOption } from '@/api/shiftHandover';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';

export function HandoverCreate({ departmentId, onCreated }: {
  departmentId: string; onCreated: (id: string) => Promise<void>;
}) {
  const [permitted, setPermitted] = useState<boolean | null>(null);
  const [date, setDate] = useState('');
  const [outgoing, setOutgoing] = useState('');
  const [incoming, setIncoming] = useState('');
  const [doctors, setDoctors] = useState<HandoverDoctorOption[]>([]);
  const [loadingDoctors, setLoadingDoctors] = useState(true);
  const [doctorsError, setDoctorsError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [attempted, setAttempted] = useState(false);

  useEffect(() => {
    let active = true;
    setLoadingDoctors(true);
    setDoctorsError(null);
    shiftHandoverApi.departmentDoctors(departmentId)
      .then(options => { if (active) setDoctors(options); })
      .catch(() => { if (active) setDoctorsError('Список лікарів відділення недоступний.'); })
      .finally(() => { if (active) setLoadingDoctors(false); });
    return () => { active = false; };
  }, [departmentId]);

  async function check() {
    setBusy(true); setError(null);
    try { setPermitted((await shiftHandoverApi.capabilities(departmentId)).canCreate); }
    catch { setPermitted(null); setError('Повноваження не підтверджені сервером.'); }
    finally { setBusy(false); }
  }
  async function create() {
    const outgoingId = Number(outgoing), incomingId = Number(incoming);
    if (busy || attempted || !permitted) return;
    if (!date || !Number.isSafeInteger(outgoingId) || outgoingId <= 0 || !Number.isSafeInteger(incomingId)
      || incomingId <= 0 || outgoingId === incomingId) {
      setError('Оберіть дату та двох різних лікарів відділення.');
      return;
    }
    setAttempted(true); setBusy(true); setError(null);
    try {
      const result = await shiftHandoverApi.create(departmentId, date, outgoingId, incomingId);
      await onCreated(result.id);
    } catch {
      setError('Створення не підтверджено. Перед новою спробою оновіть архів: для цього відділення/дати запис уже міг бути створений.');
    } finally {
      setBusy(false);
    }
  }
  const availableIncoming = doctors.filter(doctor => String(doctor.userId) !== outgoing);
  return <Card className="mt-5">
    <CardHeader><CardTitle>Явне створення передачі</CardTitle></CardHeader>
    <CardContent className="space-y-3">
      <p>Передача не створюється при відкритті сторінки. Призначення й доступ до відділення перевіряє сервер. Історичні підтвердження не створюються.</p>
      <Button type="button" variant="outline" disabled={busy} onClick={() => void check()}>Перевірити повноваження створення</Button>
      {error && <Alert variant="destructive"><AlertDescription>{error}</AlertDescription></Alert>}
      {doctorsError && <Alert variant="destructive"><AlertDescription>{doctorsError}</AlertDescription></Alert>}
      {!loadingDoctors && !doctorsError && doctors.length === 0 && <Alert>
        <AlertDescription>Немає лікарів у цьому відділенні. Адміністратор має додати членів відділення.</AlertDescription>
      </Alert>}
      {permitted === false && <p>Немає повноважень призначати лікарів у цьому відділенні.</p>}
      {permitted && <form className="grid gap-3 sm:grid-cols-2" onSubmit={event => { event.preventDefault(); void create(); }}>
        <div><Label htmlFor="create-handover-date">Дата вхідної зміни для створення</Label>
          <Input id="create-handover-date" type="date" required disabled={busy || attempted}
            value={date} onChange={event => setDate(event.target.value)} /></div>
        <div><Label htmlFor="create-handover-outgoing">Здаючий лікар</Label>
          <select id="create-handover-outgoing" required disabled={busy || attempted || loadingDoctors}
            value={outgoing} onChange={event => setOutgoing(event.target.value)}
            className="min-h-11 w-full rounded border bg-background p-2">
            <option value="">Оберіть лікаря</option>
            {doctors.map(doctor => <option key={doctor.userId} value={doctor.userId}>
              {doctor.fullName} ({doctor.login})
            </option>)}
          </select></div>
        <div><Label htmlFor="create-handover-incoming">Приймач</Label>
          <select id="create-handover-incoming" required disabled={busy || attempted || loadingDoctors}
            value={incoming} onChange={event => setIncoming(event.target.value)}
            className="min-h-11 w-full rounded border bg-background p-2">
            <option value="">Оберіть лікаря</option>
            {availableIncoming.map(doctor => <option key={doctor.userId} value={doctor.userId}>
              {doctor.fullName} ({doctor.login})
            </option>)}
          </select></div>
        <Button type="submit" disabled={busy || attempted || !outgoing || !incoming || outgoing === incoming}>
          Створити передачу явно
        </Button>
      </form>}
    </CardContent>
  </Card>;
}