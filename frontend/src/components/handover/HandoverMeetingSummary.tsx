import { useRef, useState } from 'react';
import { shiftHandoverApi, type HandoverStatistics } from '@/api/shiftHandover';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Textarea } from '@/components/ui/textarea';
import { metricSourceLabel, metricStatusLabel, unitLabel } from '@/lib/handoverLabels';

const ATTESTABLE: Record<string, string> = {
  NEW_HOSPITALIZATIONS: 'Нові госпіталізації',
  DISCHARGES: 'Виписки',
  ICU_TRANSFERS: 'Переведення у ВАІТ',
  ACTIVE_INPATIENT_EPISODES: 'Загальна кількість пацієнтів',
  ICU_PATIENTS: 'Пацієнти в ПІТ',
  TEMPERATURE_OUT_OF_RANGE: 'Температура поза межами',
  BP_OUT_OF_RANGE: 'Артеріальний тиск поза межами',
  PAIN_OUT_OF_RANGE: 'Біль поза межами',
  OTHER_ATTENTION: 'Інші ситуації уваги',
};

/** Meeting summary. Unavailable metrics are shown as such; they are never rendered as a clinical zero. */
export function HandoverMeetingSummary({ handoverId, canAttest = false }: { handoverId: string; canAttest?: boolean }) {
  const [data, setData] = useState<HandoverStatistics | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [metricCode, setMetricCode] = useState('NEW_HOSPITALIZATIONS');
  const [value, setValue] = useState('');
  const [asOf, setAsOf] = useState('');
  const [provenance, setProvenance] = useState('');
  const [reason, setReason] = useState('');
  const keys = useRef(new Map<string, string>());

  async function load() {
    setBusy(true); setError(null);
    try { setData(await shiftHandoverApi.statistics(handoverId)); }
    catch { setData(null); setError('Підсумок недоступний. Числа не підставляються.'); }
    finally { setBusy(false); }
  }
  async function attest() {
    if (busy || !canAttest || value.trim() === '' || !asOf || !provenance.trim() || !reason.trim()) return;
    setBusy(true); setError(null); setNotice(null);
    const payload = JSON.stringify([handoverId, metricCode, value, asOf, provenance, reason]);
    const key = keys.current.get(payload) ?? crypto.randomUUID();
    keys.current.set(payload, key);
    try {
      await shiftHandoverApi.attestStatistic(handoverId, {
        requestKey: key, metricCode, value: Number(value), asOf, provenance: provenance.trim(), reason: reason.trim(),
      });
      setNotice('Ручне значення збережено з вашим авторством і походженням. Воно не є автоматичним джерелом.');
      setValue(''); setProvenance(''); setReason('');
      await load();
    } catch (failure) {
      const message = (failure as { response?: { data?: { message?: string } } })?.response?.data?.message;
      setError(message || 'Ручне значення не збережено. Перевірте права, показник і версію даних.');
    } finally { setBusy(false); }
  }

  return <Card className="mt-5">
    <CardHeader><CardTitle>Підсумок наради</CardTitle></CardHeader>
    <CardContent className="space-y-3" aria-busy={busy}>
      <Button type="button" variant="outline" disabled={busy} onClick={() => void load()}>Завантажити підсумок наради</Button>
      <p>Показники мають окреме джерело та час. «Недоступно» або «Правило не налаштоване» не означає нуль пацієнтів.</p>
      {error && <Alert variant="destructive"><AlertDescription>{error}</AlertDescription></Alert>}
      {notice && <Alert role="status"><AlertDescription>{notice}</AlertDescription></Alert>}
      {data && <>
        <p>Вихідний інтервал: {data.outgoingStart} — {data.outgoingEnd} (напіввідкритий). Станом на {data.measuredAt}.</p>
        <div className="overflow-x-auto touch-pan-x">
          <table className="w-full min-w-[720px] text-sm">
            <caption className="sr-only">Показники підсумку наради з джерелом, автором і статусом</caption>
            <thead><tr>
              <th scope="col" className="p-2 text-left">Показник</th>
              <th scope="col" className="p-2 text-left">Значення</th>
              <th scope="col" className="p-2 text-left">Одиниця</th>
              <th scope="col" className="p-2 text-left">Статус</th>
              <th scope="col" className="p-2 text-left">Джерело / автор</th>
            </tr></thead>
            <tbody>{data.metrics.map(metric => <tr key={metric.code}>
              <th scope="row" className="p-2 text-left font-medium">{metric.label}</th>
              <td className="p-2">{metric.value ?? '—'}</td>
              <td className="p-2">{unitLabel(metric.unit)}</td>
              <td className="p-2">{metricStatusLabel(metric.status)}<span className="block text-xs">{metric.note}</span></td>
              <td className="p-2">{metricSourceLabel(metric.source)}
                {metric.authorId != null && <span className="block text-xs">Автор № {metric.authorId}</span>}
                {metric.provenance && <span className="block text-xs">Походження: {metric.provenance}</span>}
              </td>
            </tr>)}</tbody>
          </table>
        </div>
      </>}
      {canAttest && <details className="rounded border p-3">
        <summary className="min-h-11 cursor-pointer">Зафіксувати ручне значення показника</summary>
        <form className="mt-3 space-y-3" onSubmit={event => { event.preventDefault(); void attest(); }}>
          <p>Ручне значення — явне рішення лікаря. Воно зберігається з вашим номером користувача і походженням і не маскується під автоматичне джерело.</p>
          <Label htmlFor="handover-statistic-metric">Показник</Label>
          <select id="handover-statistic-metric" value={metricCode} disabled={busy}
            onChange={event => setMetricCode(event.target.value)}
            className="min-h-11 w-full rounded border bg-background p-2">
            {Object.entries(ATTESTABLE).map(([code, label]) => <option key={code} value={code}>{label}</option>)}
          </select>
          <Label htmlFor="handover-statistic-value">Значення</Label>
          <Input id="handover-statistic-value" type="number" min={0} step={1} disabled={busy}
            value={value} onChange={event => setValue(event.target.value)} />
          <Label htmlFor="handover-statistic-as-of">Станом на (локальний час)</Label>
          <Input id="handover-statistic-as-of" type="datetime-local" step={1} disabled={busy}
            value={asOf} onChange={event => setAsOf(event.target.value)} />
          <Label htmlFor="handover-statistic-provenance">Походження (перевірене джерело)</Label>
          <Textarea id="handover-statistic-provenance" maxLength={1000} disabled={busy}
            value={provenance} onChange={event => setProvenance(event.target.value)} />
          <Label htmlFor="handover-statistic-reason">Причина ручного запису</Label>
          <Textarea id="handover-statistic-reason" maxLength={1000} disabled={busy}
            value={reason} onChange={event => setReason(event.target.value)} />
          <Button type="submit" disabled={busy || value.trim() === '' || !asOf || !provenance.trim() || !reason.trim()}>
            Зберегти ручне значення
          </Button>
        </form>
      </details>}
      <p role="status">{busy ? 'Завантаження підсумку…' : data ? 'Показано серверний знімок підсумку.' : 'Підсумок не завантажено.'}</p>
    </CardContent>
  </Card>;
}