import { useEffect, useRef, useState } from 'react';
import { shiftHandoverApi, type HandoverEpisodeOption, type HandoverPatientCard, type HandoverResult } from '@/api/shiftHandover';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Textarea } from '@/components/ui/textarea';

const fields: Record<string, string> = {
  state: 'Поточний стан', changes: 'Зміни стану', results: 'Результати обстежень', actions: 'Виконані дії',
  unresolved: 'Невирішені питання', monitoring: 'Контроль', next: 'Наступні дії', escalation: 'Ескалація',
  attention: 'Особлива увага', unscheduled: 'Позапланові події', consultations: 'Консультації',
  procedures: 'Процедури', evacuation: 'Евакуація', reconstruction: 'Реконструктивні втручання', tasks: 'Завдання',
};
const conditional = new Set(['attention', 'unscheduled', 'consultations', 'procedures',
  'evacuation', 'reconstruction', 'tasks']);
export function HandoverPatients({ handover, departmentId, canReview, canEdit = false, onChanged }: {
  handover: HandoverResult; departmentId: string; canReview: boolean; canEdit?: boolean; onChanged: () => Promise<void>;
}) {
  const [cards, setCards] = useState<HandoverPatientCard[] | null>(null);
  const [episodes, setEpisodes] = useState<HandoverEpisodeOption[]>([]);
  const [query, setQuery] = useState('');
  const [filter, setFilter] = useState('ALL');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [episode, setEpisode] = useState('');
  const [inclusion, setInclusion] = useState('');
  const [content, setContent] = useState<Record<string, string>>({});
  const keys = useRef(new Map<string, string>());

  useEffect(() => {
    let active = true;
    shiftHandoverApi.departmentEpisodes(departmentId)
      .then(options => { if (active) setEpisodes(options); })
      .catch(() => { if (active) setEpisodes([]); });
    return () => { active = false; };
  }, [departmentId]);
  const episodeOptions = episodes.some(option => option.episodeId === episode) || !episode
    ? episodes
    : [{ episodeId: episode, patientId: 0, ward: null, bed: null, status: 'UNKNOWN', version: 0 }, ...episodes];

  async function load() {
    setBusy(true);
    setError(null);
    try { setCards(await shiftHandoverApi.patientCards(handover.id, handover.revision)); }
    catch { setCards(null); setError('Картки недоступні. Повноту передачі не підтверджено.'); }
    finally { setBusy(false); }
  }
  async function review(card: HandoverPatientCard) {
    if (busy || !canReview) return;
    setBusy(true);
    setError(null);
    const operation = `${card.id}:${!card.reviewed}`;
    const key = keys.current.get(operation) ?? crypto.randomUUID();
    keys.current.set(operation, key);
    try {
      await shiftHandoverApi.reviewCard(handover.id, card.id, {
        requestKey: key, expectedVersion: handover.version, revision: handover.revision,
      }, !card.reviewed);
      await onChanged();
    } catch { setError('Перегляд не підтверджено. Оновіть серверний стан; версія або призначення могли змінитися.'); }
    finally { setBusy(false); }
  }
  async function save() {
    if (busy || !canEdit || !episode.trim() || !inclusion.trim()) return;
    setBusy(true);
    setError(null);
    const payload = JSON.stringify([handover, episode.trim(), inclusion.trim(), content]);
    const key = keys.current.get(payload) ?? crypto.randomUUID();
    keys.current.set(payload, key);
    try {
      await shiftHandoverApi.savePatientCard(handover.id, {
        requestKey: key, expectedVersion: handover.version, revision: handover.revision,
      }, episode.trim(), inclusion.trim(), content);
      await onChanged();
    } catch (failure) {
      setError((failure as { response?: { data?: { message?: string } } })?.response?.data?.message
        || 'Картку не збережено. Перевірте джерело епізоду, права та версію.');
    } finally { setBusy(false); }
  }
  const filtered = cards?.filter(card => `${card.patientId} ${card.episodeId} ${card.ward ?? ''} ${card.inclusionReason}`
    .toLocaleLowerCase('uk').includes(query.toLocaleLowerCase('uk')))
    .filter(card => filter === 'ALL'
      || (filter === 'REVIEWED' ? card.reviewed
        : filter === 'UNREVIEWED' ? !card.reviewed
          : filter === 'PPR' ? card.inclusionReason.trim().toUpperCase() === 'PPR'
            : card.inclusionReason.trim().toUpperCase() !== 'PPR'))
    .sort((left, right) => Number(left.reviewed) - Number(right.reviewed) || left.patientId - right.patientId);
  return <Card>
    <CardHeader><CardTitle>Картки передачі · редакція {handover.revision}</CardTitle></CardHeader>
    <CardContent className="space-y-3" aria-busy={busy}>
      <p>Відкриття картки не є підтвердженням перегляду. Фільтр не змінює загальний прогрес і склад PDF.</p>
      <Button type="button" variant="outline" disabled={busy} onClick={() => void load()}>Завантажити картки</Button>
      <Label htmlFor="handover-patient-search">Пошук за ID, епізодом, палатою або причиною</Label>
      <Input id="handover-patient-search" value={query} onChange={event => setQuery(event.target.value)} />
      <Label htmlFor="handover-review-filter">Фільтр карток</Label>
      <select id="handover-review-filter" value={filter} onChange={event => setFilter(event.target.value)}
        className="min-h-11 w-full rounded border bg-background p-2">
        <option value="ALL">Усі</option><option value="PPR">ППР</option><option value="OTHER">Інші питання</option>
        <option value="UNREVIEWED">Не переглянуті</option><option value="REVIEWED">Переглянуті</option>
      </select>
      {error && <Alert variant="destructive"><AlertDescription>{error}</AlertDescription></Alert>}
      <p role="status">{cards === null ? 'Картки не завантажено.' : `Усього карток: ${cards.length}; показано: ${filtered?.length}.`}</p>
      {canEdit && <details className="rounded border p-3">
        <summary className="min-h-11 cursor-pointer">Додати або редагувати ручну картку</summary>
        <form className="space-y-3" onSubmit={event => { event.preventDefault(); void save(); }}>
          <p>Використовуйте чинний епізод цього відділення. Пацієнта й госпіталізацію визначає сервер. Це не виставляє ознаку ППР.</p>
          <Label htmlFor="handover-card-episode">Епізод для картки</Label>
          <select id="handover-card-episode" required disabled={busy} value={episode}
            onChange={event => setEpisode(event.target.value)}
            className="min-h-11 w-full rounded border bg-background p-2">
            <option value="">Оберіть епізод</option>
            {episodeOptions.map(option => <option key={option.episodeId} value={option.episodeId}>
              {option.patientId > 0
                ? `Пацієнт ${option.patientId} · палата ${option.ward ?? '—'} · ліжко ${option.bed ?? '—'}`
                : 'Поточний епізод картки'}
            </option>)}
          </select>
          <Label htmlFor="handover-card-inclusion">Причина включення картки</Label>
          <Input id="handover-card-inclusion" required maxLength={500} disabled={busy} value={inclusion} onChange={event => setInclusion(event.target.value)} />
           {Object.entries(fields).map(([key, label]) => <div key={key} className="space-y-2">
             {conditional.has(key) && <>
               <Label htmlFor={`handover-applicability-${key}`}>{label}: застосовність</Label>
               <select id={`handover-applicability-${key}`} disabled={busy}
                 value={content[`${key}Applicability`] ?? (content[key]?.trim() ? 'APPLICABLE' : 'UNKNOWN')}
                 onChange={event => setContent(previous => {
                   const next = { ...previous, [`${key}Applicability`]: event.target.value };
                   if (event.target.value === 'NOT_APPLICABLE') delete next[key];
                   if (key === 'evacuation' && event.target.value !== 'APPLICABLE') {
                     for (const field of ['evacuationPlanStatus', 'evacuationDate', 'evacuationEtaStatus',
                       'evacuationEta', 'evacuationPreparation', 'evacuationEscort',
                       'evacuationUnresolved', 'evacuationResponsible']) delete next[field];
                   }
                   if (key === 'reconstruction' && event.target.value !== 'APPLICABLE') {
                     for (const field of ['reconstructionFlap', 'reconstructionLocation',
                       'reconstructionBorders', 'reconstructionMonitoringMethod', 'reconstructionMonitoringSigns',
                       'reconstructionLastResult', 'reconstructionLastResultAt', 'reconstructionShiftChanges',
                       'reconstructionFrequency', 'reconstructionOrders', 'reconstructionJointReviewStatus',
                       'reconstructionJointReviewAt', 'reconstructionJointReviewParticipants',
                       'reconstructionJointReviewResult', 'reconstructionJointReviewReason']) delete next[field];
                   }
                   return next;
                 })} className="min-h-11 w-full rounded border bg-background p-2">
                 <option value="UNKNOWN">Не визначено — блокує готовність</option>
                 <option value="APPLICABLE">Застосовується — заповнити</option>
                 <option value="NOT_APPLICABLE">Не застосовується — явне рішення</option>
               </select>
             </>}
             <Label htmlFor={`handover-edit-${key}`}>{label}</Label>
             <Textarea id={`handover-edit-${key}`} maxLength={2000}
               disabled={busy || content[`${key}Applicability`] === 'NOT_APPLICABLE'}
               value={content[key] ?? ''}
               onChange={event => setContent(previous => ({ ...previous, [key]: event.target.value }))} />
             {key === 'evacuation' && content.evacuationApplicability === 'APPLICABLE' && <fieldset
               className="space-y-3 rounded border p-3">
               <legend className="font-semibold">Деталі евакуації (вносить лікар)</legend>
               <Label htmlFor="handover-evacuation-plan">Стан планування/погодження</Label>
               <select id="handover-evacuation-plan" disabled={busy}
                 value={content.evacuationPlanStatus ?? 'UNKNOWN'}
                 onChange={event => setContent(previous => ({ ...previous, evacuationPlanStatus: event.target.value }))}
                 className="min-h-11 w-full rounded border bg-background p-2">
                 <option value="UNKNOWN">Невідомо — блокує готовність</option>
                 <option value="PLANNED">Заплановано</option>
                 <option value="AGREED">Погоджено</option>
               </select>
               <Label htmlFor="handover-evacuation-date">Дата евакуації</Label>
               <Input id="handover-evacuation-date" type="date" disabled={busy}
                 value={content.evacuationDate ?? ''}
                 onChange={event => setContent(previous => ({ ...previous, evacuationDate: event.target.value }))} />
               <Label htmlFor="handover-evacuation-eta-status">Очікуваний час бригади</Label>
               <select id="handover-evacuation-eta-status" disabled={busy}
                 value={content.evacuationEtaStatus ?? ''}
                 onChange={event => setContent(previous => {
                   const next: Record<string, string> = { ...previous, evacuationEtaStatus: event.target.value };
                   if (event.target.value === 'UNKNOWN') delete next.evacuationEta;
                   return next;
                 })} className="min-h-11 w-full rounded border bg-background p-2">
                 <option value="">Не визначено — блокує готовність</option>
                 <option value="KNOWN">Відомий</option>
                 <option value="UNKNOWN">Невідомий (явно підтверджено)</option>
               </select>
               {content.evacuationEtaStatus === 'KNOWN' && <>
                 <Label htmlFor="handover-evacuation-eta">Час прибуття бригади (за перевіреним джерелом)</Label>
                 <Input id="handover-evacuation-eta" disabled={busy} maxLength={2000}
                   value={content.evacuationEta ?? ''}
                   onChange={event => setContent(previous => ({ ...previous, evacuationEta: event.target.value }))} />
               </>}
               {([
                 ['evacuationPreparation', 'Підготовка'],
                 ['evacuationEscort', 'Супровід та забезпечення'],
                 ['evacuationUnresolved', 'Невирішені питання (або явно «немає»)'],
                 ['evacuationResponsible', 'Відповідальний'],
               ] as const).map(([field, label]) => <div key={field} className="space-y-2">
                 <Label htmlFor={`handover-${field}`}>{label}</Label>
                 <Textarea id={`handover-${field}`} disabled={busy} maxLength={2000}
                   value={content[field] ?? ''}
                   onChange={event => setContent(previous => ({ ...previous, [field]: event.target.value }))} />
               </div>)}
             </fieldset>}
             {key === 'reconstruction' && content.reconstructionApplicability === 'APPLICABLE' && <fieldset
               className="space-y-3 rounded border p-3">
               <legend className="font-semibold">Реконструктивний моніторинг (фактичні дані)</legend>
               {([
                 ['reconstructionFlap', 'Опис клаптя'],
                 ['reconstructionLocation', 'Локалізація'],
                 ['reconstructionBorders', 'Межі'],
                 ['reconstructionMonitoringMethod', 'Методика моніторингу'],
                 ['reconstructionMonitoringSigns', 'Ознаки моніторингу'],
                 ['reconstructionLastResult', 'Останній результат'],
                 ['reconstructionShiftChanges', 'Зміни за зміну'],
                 ['reconstructionFrequency', 'Фактично призначена частота'],
                 ['reconstructionOrders', 'Призначення (опис і посилання, без їх зміни)'],
               ] as const).map(([field, label]) => <div key={field} className="space-y-2">
                 <Label htmlFor={`handover-${field}`}>{label}</Label>
                 <Textarea id={`handover-${field}`} disabled={busy} maxLength={2000}
                   value={content[field] ?? ''}
                   onChange={event => setContent(previous => ({ ...previous, [field]: event.target.value }))} />
               </div>)}
               <Label htmlFor="handover-reconstruction-last-result-at">Час останнього результату</Label>
               <Input id="handover-reconstruction-last-result-at" type="datetime-local" step="1" disabled={busy}
                 value={content.reconstructionLastResultAt ?? ''}
                 onChange={event => setContent(previous => ({ ...previous, reconstructionLastResultAt: event.target.value }))} />
               <Label htmlFor="handover-reconstruction-review-status">Спільний огляд</Label>
               <select id="handover-reconstruction-review-status" disabled={busy}
                 value={content.reconstructionJointReviewStatus ?? ''}
                 onChange={event => setContent(previous => {
                   const next: Record<string, string> = { ...previous, reconstructionJointReviewStatus: event.target.value };
                   for (const field of event.target.value === 'PERFORMED'
                     ? ['reconstructionJointReviewReason']
                     : ['reconstructionJointReviewAt', 'reconstructionJointReviewParticipants',
                       'reconstructionJointReviewResult']) delete next[field];
                   return next;
                 })} className="min-h-11 w-full rounded border bg-background p-2">
                 <option value="">Не визначено — блокує готовність</option>
                 <option value="PERFORMED">Проведено</option>
                 <option value="NOT_PERFORMED">Не проведено</option>
               </select>
               {content.reconstructionJointReviewStatus === 'PERFORMED' && <>
                 <Label htmlFor="handover-reconstruction-review-at">Дата й час огляду</Label>
                 <Input id="handover-reconstruction-review-at" type="datetime-local" step="1" disabled={busy}
                   value={content.reconstructionJointReviewAt ?? ''}
                   onChange={event => setContent(previous => ({ ...previous,
                     reconstructionJointReviewAt: event.target.value }))} />
                 {([
                   ['reconstructionJointReviewParticipants', 'Учасники огляду'],
                   ['reconstructionJointReviewResult', 'Результат огляду'],
                 ] as const).map(([field, label]) => <div key={field} className="space-y-2">
                   <Label htmlFor={`handover-${field}`}>{label}</Label>
                   <Textarea id={`handover-${field}`} disabled={busy} maxLength={2000}
                     value={content[field] ?? ''}
                     onChange={event => setContent(previous => ({ ...previous, [field]: event.target.value }))} />
                 </div>)}
               </>}
               {content.reconstructionJointReviewStatus === 'NOT_PERFORMED' && <>
                 <Label htmlFor="handover-reconstruction-review-reason">Причина відсутності огляду (невирішене питання)</Label>
                 <Textarea id="handover-reconstruction-review-reason" disabled={busy} maxLength={2000}
                   value={content.reconstructionJointReviewReason ?? ''}
                   onChange={event => setContent(previous => ({ ...previous,
                     reconstructionJointReviewReason: event.target.value }))} />
               </>}
             </fieldset>}
           </div>)}
          <p>Невідомі дані не заповнюються автоматично. Явні «немає» або «не застосовується» вводьте лише після перевірки.</p>
          <Button type="submit" disabled={busy || !episode.trim() || !inclusion.trim()}>Зберегти ручну картку</Button>
        </form>
      </details>}
      {filtered?.map(card => <details key={card.id} className="rounded border p-3 [overflow-wrap:anywhere]">
        <summary className="min-h-11 cursor-pointer">Пацієнт ID {card.patientId} · {card.reviewed ? 'Особисто переглянуто' : 'Не переглянуто'}</summary>
        <p>Епізод: {card.episodeId}; палата: {card.ward ?? 'UNAVAILABLE'}; ліжко: {card.bed ?? 'UNAVAILABLE'}</p>
        <p>Причина включення: {card.inclusionReason}</p>
        {canEdit && <Button type="button" variant="outline" disabled={busy} onClick={() => {
          setEpisode(card.episodeId); setInclusion(card.inclusionReason); setContent({ ...card.content });
        }}>Підготувати картку до редагування</Button>}
         <dl className="space-y-2">{Object.entries(fields).map(([key, label]) => <div key={key}>
           <dt className="font-semibold">{label}</dt><dd className="whitespace-pre-wrap">
             {card.content[`${key}Applicability`] === 'NOT_APPLICABLE'
               ? 'Не застосовується (явне рішення)' : card.content[key] || 'UNAVAILABLE'}
           </dd>
         </div>)}</dl>
         {card.content.evacuationApplicability === 'APPLICABLE' && <dl className="space-y-2">
           {([
             ['evacuationPlanStatus', 'Стан евакуації'],
             ['evacuationDate', 'Дата'],
             ['evacuationEtaStatus', 'Стан очікуваного часу бригади'],
             ['evacuationEta', 'Очікуваний час бригади'],
             ['evacuationPreparation', 'Підготовка'],
             ['evacuationEscort', 'Супровід/забезпечення'],
             ['evacuationUnresolved', 'Невирішені питання'],
             ['evacuationResponsible', 'Відповідальний'],
           ] as const).map(([field, label]) => <div key={field}>
             <dt className="font-semibold">{label}</dt>
             <dd className="whitespace-pre-wrap">{card.content[field] || 'UNAVAILABLE'}</dd>
           </div>)}
         </dl>}
         {card.content.reconstructionApplicability === 'APPLICABLE' && <dl className="space-y-2">
           {([
             ['reconstructionFlap', 'Опис клаптя'], ['reconstructionLocation', 'Локалізація'],
             ['reconstructionBorders', 'Межі'], ['reconstructionMonitoringMethod', 'Методика моніторингу'],
             ['reconstructionMonitoringSigns', 'Ознаки'], ['reconstructionLastResult', 'Останній результат'],
             ['reconstructionLastResultAt', 'Час результату'], ['reconstructionShiftChanges', 'Зміни за зміну'],
             ['reconstructionFrequency', 'Фактична частота'], ['reconstructionOrders', 'Призначення'],
             ['reconstructionJointReviewStatus', 'Спільний огляд'], ['reconstructionJointReviewAt', 'Час огляду'],
             ['reconstructionJointReviewParticipants', 'Учасники'], ['reconstructionJointReviewResult', 'Результат огляду'],
             ['reconstructionJointReviewReason', 'Причина відсутності огляду'],
           ] as const).map(([field, label]) => <div key={field}>
             <dt className="font-semibold">{label}</dt>
             <dd className="whitespace-pre-wrap">{card.content[field] || 'UNAVAILABLE'}</dd>
           </div>)}
         </dl>}
        {canReview && <Button type="button" disabled={busy} onClick={() => void review(card)}>
          {card.reviewed ? 'Скасувати мій перегляд' : 'Особисто переглянув картку'}
        </Button>}
      </details>)}
    </CardContent>
  </Card>;
}
