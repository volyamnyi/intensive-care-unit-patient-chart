import { useEffect, useRef, useState } from 'react';
import { shiftHandoverApi, type HandoverEpisodeOption, type HandoverPprEvent } from '@/api/shiftHandover';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';

export function HandoverPpr({ departmentId, onChanged }: { departmentId: string; onChanged: () => Promise<void> }) {
  const [episode, setEpisode] = useState('');
  const [episodes, setEpisodes] = useState<HandoverEpisodeOption[]>([]);
  const [loadingEpisodes, setLoadingEpisodes] = useState(true);
  const [episodesError, setEpisodesError] = useState<string | null>(null);
  const [loadedEpisode, setLoadedEpisode] = useState('');
  const [events, setEvents] = useState<HandoverPprEvent[] | null>(null);
  const [reason, setReason] = useState('');
  const [permitted, setPermitted] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const keys = useRef(new Map<string, string>());

  useEffect(() => {
    let active = true;
    setLoadingEpisodes(true);
    setEpisodesError(null);
    shiftHandoverApi.departmentEpisodes(departmentId)
      .then(options => { if (active) setEpisodes(options); })
      .catch(() => { if (active) setEpisodesError('Список епізодів відділення недоступний.'); })
      .finally(() => { if (active) setLoadingEpisodes(false); });
    return () => { active = false; };
  }, [departmentId]);

  async function load() {
    if (!episode || busy) return;
    setBusy(true); setError(null); setEvents(null); setPermitted(false);
    try {
      const [history, permissions] = await Promise.all([
        shiftHandoverApi.pprHistory(departmentId, episode), shiftHandoverApi.capabilities(departmentId),
      ]);
      setLoadedEpisode(episode); setEvents(history); setPermitted(permissions.canChangePpr === true);
    } catch { setError('Історія ППР недоступна. Ознака не вважається знятою або неактивною.'); }
    finally { setBusy(false); }
  }
  async function change(active: boolean) {
    if (busy || !permitted || events === null || loadedEpisode !== episode || !reason.trim()) return;
    const expectedSourceVersion = events.length ? events[events.length - 1].sourceVersion : 0;
    const payload = { departmentId, expectedSourceVersion, active, reason: reason.trim() };
    const fingerprint = JSON.stringify([loadedEpisode, payload]);
    const requestKey = keys.current.get(fingerprint) ?? crypto.randomUUID();
    keys.current.set(fingerprint, requestKey);
    setBusy(true); setError(null);
    try {
      await shiftHandoverApi.changePpr(loadedEpisode, { requestKey, ...payload });
      setEvents(await shiftHandoverApi.pprHistory(departmentId, loadedEpisode));
      setReason('');
      await onChanged();
    } catch (failure) {
      setEvents(null);
      setError((failure as { response?: { data?: { message?: string } } })?.response?.data?.message
        || 'Зміну ППР не підтверджено. Оновіть історію перед повторенням.');
    } finally {
      setBusy(false);
    }
  }
  const latest = events?.at(-1);
  return <Card className="mt-5">
    <CardHeader><CardTitle>ППР епізоду · явне рішення лікаря</CardTitle></CardHeader>
    <CardContent className="space-y-3" aria-busy={busy}>
      <p>Ознака належить епізоду, не профілю пацієнта. Зняття не видаляє історію чи картки. Це локальне джерело MANUAL_PPR, не автоматичний ризик і не запис у MIS.</p>
      <form className="space-y-2" onSubmit={event => { event.preventDefault(); void load(); }}>
        <Label htmlFor="ppr-episode">Епізод для ППР</Label>
        <select id="ppr-episode" disabled={busy || loadingEpisodes} value={episode} onChange={event => {
          setEpisode(event.target.value); setEvents(null); setPermitted(false);
        }} className="min-h-11 w-full rounded border bg-background p-2">
          <option value="">{loadingEpisodes ? 'Завантаження епізодів…' : 'Оберіть епізод'}</option>
          {episodes.map(item => <option key={item.episodeId} value={item.episodeId}>
            {`Пацієнт ${item.patientId} · палата ${item.ward ?? '—'} · ліжко ${item.bed ?? '—'}`}
          </option>)}
        </select>
        {episodesError && <Alert variant="destructive"><AlertDescription>{episodesError}</AlertDescription></Alert>}
        {!loadingEpisodes && !episodesError && episodes.length === 0 && <Alert>
          <AlertDescription>Немає активних епізодів цього відділення.</AlertDescription>
        </Alert>}
        <Button type="submit" variant="outline" disabled={busy || !episode}>Завантажити історію ППР</Button>
      </form>
      {error && <Alert variant="destructive"><AlertDescription>{error}</AlertDescription></Alert>}
      <p role="status">Стан ППР: {latest ? latest.active ? 'активний' : 'явно знятий' : 'UNKNOWN — немає перевіреного рішення'}</p>
      {permitted && events !== null && <>
        <Label htmlFor="ppr-reason">Причина встановлення або зняття ППР</Label>
        <Input id="ppr-reason" disabled={busy} maxLength={500} value={reason} onChange={event => setReason(event.target.value)} />
        <div className="flex flex-wrap gap-2">
          <Button type="button" disabled={busy || !reason.trim()} onClick={() => void change(true)}>Явно встановити ППР</Button>
          <Button type="button" variant="outline" disabled={busy || !reason.trim()} onClick={() => void change(false)}>Явно зняти ППР</Button>
        </div>
      </>}
      {events && <ul className="space-y-2">{events.map(item => <li key={item.id} className="[overflow-wrap:anywhere]">
        Версія {item.sourceVersion} · {item.active ? 'Встановлено' : 'Знято'} · автор {item.actorId} · {item.recordedAt} · {item.reason}
      </li>)}</ul>}
    </CardContent>
  </Card>;
}