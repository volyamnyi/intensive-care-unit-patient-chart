import { useState } from 'react';
import { shiftHandoverApi } from '@/api/shiftHandover';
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
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [attempted, setAttempted] = useState(false);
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
      setError('Вкажіть дату та два різні додатні ID чинних лікарів.');
      return;
    }
    setAttempted(true); setBusy(true); setError(null);
    try {
      const result = await shiftHandoverApi.create(departmentId, date, outgoingId, incomingId);
      await onCreated(result.id);
    } catch {
      setError('Створення не підтверджено. Перед новою спробою оновіть архів: для цього відділення/дати запис уже міг бути створений.');
    } finally { setBusy(false); }
  }
  return <Card className="mt-5">
    <CardHeader><CardTitle>Явне створення передачі</CardTitle></CardHeader>
    <CardContent className="space-y-3">
      <p>Передача не створюється при відкритті сторінки. Призначення й доступ до відділення перевіряє сервер. Історичні підтвердження не створюються.</p>
      <Button type="button" variant="outline" disabled={busy} onClick={() => void check()}>Перевірити повноваження створення</Button>
      {error && <Alert variant="destructive"><AlertDescription>{error}</AlertDescription></Alert>}
      {permitted === false && <p>Немає повноважень призначати лікарів у цьому відділенні.</p>}
      {permitted && <form className="grid gap-3 sm:grid-cols-2" onSubmit={event => { event.preventDefault(); void create(); }}>
        <div><Label htmlFor="create-handover-date">Дата вхідної зміни для створення</Label><Input id="create-handover-date" type="date" required disabled={busy || attempted} value={date} onChange={event => setDate(event.target.value)} /></div>
        <div><Label htmlFor="create-handover-outgoing">ID здаючого лікаря для створення</Label><Input id="create-handover-outgoing" required inputMode="numeric" disabled={busy || attempted} value={outgoing} onChange={event => setOutgoing(event.target.value)} /></div>
        <div><Label htmlFor="create-handover-incoming">ID приймача для створення</Label><Input id="create-handover-incoming" required inputMode="numeric" disabled={busy || attempted} value={incoming} onChange={event => setIncoming(event.target.value)} /></div>
        <Button type="submit" disabled={busy || attempted}>Створити передачу явно</Button>
      </form>}
    </CardContent>
  </Card>;
}
