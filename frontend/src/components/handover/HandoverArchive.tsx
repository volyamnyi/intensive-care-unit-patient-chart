import { useEffect, useRef, useState, type FormEvent } from 'react';
import { shiftHandoverApi, type HandoverArchiveFilters, type HandoverDoctorOption,
  type HandoverEpisodeOption, type HandoverPage, type HandoverResult } from '@/api/shiftHandover';
import { handoverStatusLabel, HANDOVER_STATUS_LABELS } from '@/lib/handoverStatus';
import { patientLabel } from '@/lib/handoverLabels';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';

/** Filtering is server-side and department-scoped; missing records are not clinical zeroes. */
export function HandoverArchive({ departmentId, departmentName, initial, onOpen }: {
  departmentId: string; departmentName?: string; initial: HandoverPage<HandoverResult>; onOpen?: (id: string) => Promise<void>;
}) {
  const [page, setPage] = useState(initial);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [filters, setFilters] = useState<HandoverArchiveFilters>({});
  const [doctors, setDoctors] = useState<HandoverDoctorOption[]>([]);
  const [episodes, setEpisodes] = useState<HandoverEpisodeOption[]>([]);
  const sequence = useRef(0);

  useEffect(() => {
    let active = true;
    Promise.all([
      shiftHandoverApi.departmentDoctors(departmentId),
      shiftHandoverApi.departmentEpisodes(departmentId),
    ]).then(([doctorOptions, episodeOptions]) => {
      if (!active) return;
      setDoctors(doctorOptions);
      setEpisodes(episodeOptions);
    }).catch(() => {
      if (active) { setDoctors([]); setEpisodes([]); }
    });
    return () => { active = false; };
  }, [departmentId]);
  const patients = [...new Map(episodes.map(item => [item.patientId, item])).values()]
    .sort((left, right) => left.patientId - right.patientId);

  async function load(nextPage: number, nextFilters: HandoverArchiveFilters) {
    const request = ++sequence.current;
    setBusy(true);
    setError(null);
    try {
      const result = await shiftHandoverApi.list(departmentId, nextPage, initial.size, nextFilters);
      if (request === sequence.current) {
        setPage(result);
        setFilters(nextFilters);
      }
    } catch {
      if (request === sequence.current) setError('Архів недоступний. Показано попередній результат, не результат нових фільтрів.');
    } finally { if (request === sequence.current) setBusy(false); }
  }

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    const next: HandoverArchiveFilters = {};
    for (const field of ['from', 'to', 'status', 'episodeId'] as const) {
      const value = String(data.get(field) ?? '').trim();
      if (value) next[field] = value;
    }
    for (const field of ['outgoingDoctorId', 'incomingDoctorId', 'patientId'] as const) {
      const value = String(data.get(field) ?? '').trim();
      if (value) {
        const number = Number(value);
        if (!Number.isSafeInteger(number) || number <= 0) {
          setError('Ідентифікатори лікарів і пацієнта мають бути додатними цілими числами.');
          return;
        }
        next[field] = number;
      }
    }
    if (next.from && next.to && next.from > next.to) {
      setError('Кінцева дата не може передувати початковій.');
      return;
    }
    void load(0, next);
  }

  return <Card className="mt-5">
    <CardHeader><CardTitle>Архів відділення</CardTitle></CardHeader>
    <CardContent className="space-y-3" aria-busy={busy}>
      <p className="[overflow-wrap:anywhere]">Відділення: {departmentName ?? 'Обране відділення'}. Незавершені минулі передачі не закриваються автоматично.</p>
      <form onSubmit={submit} className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
        <div><Label htmlFor="archive-from">Дата зміни від</Label><Input id="archive-from" name="from" type="date" /></div>
        <div><Label htmlFor="archive-to">Дата зміни до</Label><Input id="archive-to" name="to" type="date" /></div>
        <div><Label htmlFor="archive-status">Статус передачі</Label>
          <select id="archive-status" name="status" className="min-h-11 w-full rounded border bg-background p-2">
            <option value="">Усі статуси</option>
            {Object.entries(HANDOVER_STATUS_LABELS).map(([code, label]) => <option key={code} value={code}>{label}</option>)}
          </select>
        </div>
        <div><Label htmlFor="archive-outgoing">Здаючий лікар</Label>
          <select id="archive-outgoing" name="outgoingDoctorId" className="min-h-11 w-full rounded border bg-background p-2">
            <option value="">Усі лікарі</option>
            {doctors.map(doctor => <option key={doctor.userId} value={doctor.userId}>
              {doctor.fullName} ({doctor.login})
            </option>)}
          </select></div>
        <div><Label htmlFor="archive-incoming">Приймач</Label>
          <select id="archive-incoming" name="incomingDoctorId" className="min-h-11 w-full rounded border bg-background p-2">
            <option value="">Усі лікарі</option>
            {doctors.map(doctor => <option key={doctor.userId} value={doctor.userId}>
              {doctor.fullName} ({doctor.login})
            </option>)}
          </select></div>
        <div><Label htmlFor="archive-patient">Пацієнт</Label>
          <select id="archive-patient" name="patientId" className="min-h-11 w-full rounded border bg-background p-2">
            <option value="">Усі пацієнти</option>
            {patients.map(patient => <option key={patient.patientId} value={patient.patientId}>
              {patientLabel(patient.patientId, patient.patientName)}
            </option>)}
          </select></div>
        <div><Label htmlFor="archive-episode">Епізод</Label>
          <select id="archive-episode" name="episodeId" className="min-h-11 w-full rounded border bg-background p-2">
            <option value="">Усі епізоди</option>
            {episodes.map(episode => <option key={episode.episodeId} value={episode.episodeId}>
              {`${patientLabel(episode.patientId, episode.patientName)} · палата ${episode.ward ?? '—'} · ліжко ${episode.bed ?? '—'}`}
            </option>)}
          </select></div>
        <Button type="submit" disabled={busy}>Застосувати фільтри архіву</Button>
      </form>
      {error && <Alert variant="destructive"><AlertDescription>{error}</AlertDescription></Alert>}
      <div role="status">{busy ? 'Завантаження архіву…' : `Усього записів: ${page.total}. Сторінка ${page.page + 1}.`}</div>
      {page.items.length ? <ul className="space-y-2">{page.items.map(item => <li key={item.id} className="[overflow-wrap:anywhere]">
        {item.id}; редакція {item.revision}; {handoverStatusLabel(item.status)}; версія {item.version}
        {onOpen && <Button className="ml-2" type="button" variant="outline" disabled={busy}
          onClick={() => void onOpen(item.id)}>Відкрити передачу {item.id}</Button>}
      </li>)}</ul> : <p>Архів порожній для застосованих фільтрів. Це не означає відсутність клінічних подій.</p>}
      <nav aria-label="Сторінки архіву" className="flex flex-wrap gap-2">
        <Button type="button" variant="outline" disabled={busy || page.page === 0} onClick={() => void load(page.page - 1, filters)}>Попередня сторінка</Button>
        <Button type="button" variant="outline" disabled={busy || (page.page + 1) * page.size >= page.total} onClick={() => void load(page.page + 1, filters)}>Наступна сторінка</Button>
      </nav>
    </CardContent>
  </Card>;
}
