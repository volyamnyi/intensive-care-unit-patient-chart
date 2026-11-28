import { useEffect, useRef, useState } from 'react';
import { shiftHandoverApi, type HandoverPatientCard, type HandoverPrescriptionListOption, type HandoverResult } from '@/api/shiftHandover';
import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardHeader, CardTitle } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Textarea } from '@/components/ui/textarea';
import {
  CONDITIONAL_CARD_FIELDS as conditional,
  HANDOVER_CARD_FIELD_LABELS as fields,
  NOT_AVAILABLE,
  cardValueLabel,
  inclusionReasonLabel,
  patientLabel,
} from '@/lib/handoverLabels';
import { HandoverStructuredSection } from './HandoverStructuredSection';

export function HandoverPatients({ handover, departmentId, canReview, canEdit = false, onChanged }: {
  handover: HandoverResult; departmentId: string; canReview: boolean; canEdit?: boolean;
  onChanged: () => Promise<void>;
}) {
  const [cards, setCards] = useState<HandoverPatientCard[] | null>(null);
  const [lists, setLists] = useState<HandoverPrescriptionListOption[]>([]);
  const [query, setQuery] = useState('');
  const [filter, setFilter] = useState('ALL');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [listId, setListId] = useState('');
  const [inclusion, setInclusion] = useState('');
  const [content, setContent] = useState<Record<string, string>>({});
  const keys = useRef(new Map<string, string>());
  const specialAttention = content.attentionApplicability === 'APPLICABLE'
    || inclusion.trim().toUpperCase() === 'PPR';
  const baseFields = new Set(['state', 'changes', 'results', 'actions', 'unresolved', 'monitoring', 'next', 'escalation']);
  const minimalFields = new Set(['state', 'unresolved', 'next']);

  useEffect(() => {
    let active = true;
    shiftHandoverApi.departmentPrescriptionLists(departmentId)
      .then(options => { if (active) setLists(options); })
      .catch(() => { if (active) setLists([]); });
    return () => { active = false; };
  }, [departmentId]);
  const listOptions = lists.some(option => option.listId === listId) || !listId
    ? lists
    : [{ listId, patientId: 0, patientName: null, departmentId: 0, hospitalizationId: null,
      documentName: 'Поточний листок картки', status: 'UNKNOWN', version: 0, itemCount: 0 }, ...lists];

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
    if (busy || !canEdit || !listId.trim() || !inclusion.trim()) return;
    setBusy(true);
    setError(null);
    const payload = JSON.stringify([handover, listId.trim(), inclusion.trim(), content]);
    const key = keys.current.get(payload) ?? crypto.randomUUID();
    keys.current.set(payload, key);
    try {
      await shiftHandoverApi.savePatientCard(handover.id, {
        requestKey: key, expectedVersion: handover.version, revision: handover.revision,
      }, null, inclusion.trim(), content, listId.trim());
      await onChanged();
    } catch (failure) {
      setError((failure as { response?: { data?: { message?: string } } })?.response?.data?.message
        || 'Картку не збережено. Перевірте листок, права та версію.');
    } finally { setBusy(false); }
  }
  const filtered = cards?.filter(card => `${card.patientId} ${card.prescriptionDocumentName ?? ''} ${card.ward ?? ''} ${card.inclusionReason}`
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
      <Label htmlFor="handover-patient-search">Пошук за номером пацієнта, епізодом, палатою або причиною</Label>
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
          <Label htmlFor="handover-card-list">Листок лікарських призначень для картки</Label>
          <select id="handover-card-list" required disabled={busy} value={listId}
            onChange={event => setListId(event.target.value)}
            className="min-h-11 w-full rounded border bg-background p-2">
            <option value="">Оберіть листок</option>
            {listOptions.map(option => <option key={option.listId} value={option.listId}>
              {option.patientId > 0
                ? `${patientLabel(option.patientId, option.patientName)} · ${option.documentName ?? 'Листок'} · ${option.status}`
                : 'Поточний листок картки'}
            </option>)}
          </select>
          <Label htmlFor="handover-card-inclusion">Причина включення картки</Label>
          <Input id="handover-card-inclusion" required maxLength={500} disabled={busy} value={inclusion} onChange={event => setInclusion(event.target.value)} />
           {Object.entries(fields).map(([key, label]) => {
             if (baseFields.has(key) && !specialAttention && !minimalFields.has(key)) return null;
             return <div key={key} className="space-y-2">
             {conditional.has(key) && <>
               <Label htmlFor={`handover-applicability-${key}`}>{label}: застосовність</Label>
               <select id={`handover-applicability-${key}`} disabled={busy}
                 value={content[`${key}Applicability`] ?? (content[key]?.trim() ? 'APPLICABLE' : 'UNKNOWN')}
                 onChange={event => setContent(previous => {
                   const next = { ...previous, [`${key}Applicability`]: event.target.value };
                   if (event.target.value === 'NOT_APPLICABLE') delete next[key];
                   const structuredKey = key === 'unscheduled' ? 'unscheduledOrders'
                     : key === 'consultations' ? 'consultationRecords'
                       : key === 'procedures' ? 'procedureRecords' : null;
                   if (structuredKey && event.target.value !== 'APPLICABLE') delete next[structuredKey];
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
              {key === 'unscheduled' || key === 'consultations' || key === 'procedures' ? (
                content[`${key}Applicability`] === 'APPLICABLE' ? <HandoverStructuredSection
                  section={key as 'unscheduled' | 'consultations' | 'procedures'}
                  value={content[key === 'unscheduled' ? 'unscheduledOrders'
                    : key === 'consultations' ? 'consultationRecords' : 'procedureRecords']}
                  disabled={busy}
                  onChange={value => setContent(previous => ({
                    ...previous,
                    [key === 'unscheduled' ? 'unscheduledOrders'
                      : key === 'consultations' ? 'consultationRecords' : 'procedureRecords']: value,
                  }))} /> : null
              ) : <>
                <Label htmlFor={`handover-edit-${key}`}>{label}</Label>
                <Textarea id={`handover-edit-${key}`} maxLength={2000}
                  disabled={busy || content[`${key}Applicability`] === 'NOT_APPLICABLE'}
                  value={content[key] ?? ''}
                  onChange={event => setContent(previous => ({ ...previous, [key]: event.target.value }))} />
              </>}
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
               <Label htmlFor="handover-reconstruction-surgery-at">Дата й час операції</Label>
                <Input id="handover-reconstruction-surgery-at" type="datetime-local" step="1" disabled={busy}
                  value={content.reconstructionSurgeryAt ?? ''}
                  onChange={event => setContent(previous => ({ ...previous, reconstructionSurgeryAt: event.target.value }))} />
                <p className="text-sm text-muted-foreground">Норматив пам’ятки: 1-ша доба — щогодини; 2-га — кожні 2 години; 3-тя — кожні 4 години.</p>
                <Label htmlFor="handover-reconstruction-actual-frequency">Фактична частота моніторингу</Label>
                <select id="handover-reconstruction-actual-frequency" disabled={busy}
                  value={content.reconstructionActualFrequency ?? ''}
                  onChange={event => setContent(previous => ({ ...previous, reconstructionActualFrequency: event.target.value }))}
                  className="min-h-11 w-full rounded border bg-background p-2">
                  <option value="">Оберіть частоту</option>
                  <option value="EVERY_1_HOUR">Щогодини</option>
                  <option value="EVERY_2_HOURS">Кожні 2 години</option>
                  <option value="EVERY_4_HOURS">Кожні 4 години</option>
                  <option value="OTHER">Інша (з обґрунтуванням)</option>
                </select>
                <Label htmlFor="handover-reconstruction-deviation">Обґрунтування відхилення від нормативу</Label>
                <Textarea id="handover-reconstruction-deviation" disabled={busy} maxLength={2000}
                  value={content.reconstructionDeviationReason ?? ''}
                  onChange={event => setContent(previous => ({ ...previous, reconstructionDeviationReason: event.target.value }))} />
                <Label htmlFor="handover-reconstruction-perfusion">Підозра порушення перфузії клаптя</Label>
                <select id="handover-reconstruction-perfusion" disabled={busy}
                  value={content.reconstructionPerfusionSuspicion ?? 'false'}
                  onChange={event => setContent(previous => ({ ...previous, reconstructionPerfusionSuspicion: event.target.value }))}
                  className="min-h-11 w-full rounded border bg-background p-2">
                  <option value="false">Немає</option>
                  <option value="true">Є — негайно інформувати</option>
                </select>
                {content.reconstructionPerfusionSuspicion === 'true' && <>
                  <Label htmlFor="handover-reconstruction-escalation-recipient">Кому повідомлено</Label>
                  <Input id="handover-reconstruction-escalation-recipient" disabled={busy} maxLength={500}
                    value={content.reconstructionEscalationRecipient ?? ''}
                    onChange={event => setContent(previous => ({ ...previous, reconstructionEscalationRecipient: event.target.value }))} />
                  <Label htmlFor="handover-reconstruction-escalation-at">Час повідомлення</Label>
                  <Input id="handover-reconstruction-escalation-at" type="datetime-local" step="1" disabled={busy}
                    value={content.reconstructionEscalationAt ?? ''}
                    onChange={event => setContent(previous => ({ ...previous, reconstructionEscalationAt: event.target.value }))} />
                </>}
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
           </div>; })}
          <p>Невідомі дані не заповнюються автоматично. Явні «немає» або «не застосовується» вводьте лише після перевірки.</p>
          <Button type="submit" disabled={busy || !listId.trim() || !inclusion.trim()}>Зберегти ручну картку</Button>
        </form>
      </details>}
      {filtered?.map(card => <details key={card.id} className="rounded border p-3 [overflow-wrap:anywhere]">
        <summary className="min-h-11 cursor-pointer">{patientLabel(card.patientId, card.patientName)} · {card.reviewed ? 'Особисто переглянуто' : 'Не переглянуто'}</summary>
        {card.prescriptionListId ? <>
          <p>Листок: {card.prescriptionDocumentName ?? 'без назви'} · статус: {card.prescriptionStatus ?? NOT_AVAILABLE}</p>
          <p><a className="underline" href={`/prescriptions/doctor/${card.prescriptionListId}`} target="_blank"
            rel="noreferrer">Відкрити листок лікарських призначень</a></p>
          <PrescriptionSnapshotReadOnly value={card.prescriptionSnapshot} />
        </> : <p>ICU-епізод: {card.episodeId}; палата: {card.ward ?? NOT_AVAILABLE}; ліжко: {card.bed ?? NOT_AVAILABLE}</p>}
        <p>Причина включення: {inclusionReasonLabel(card.inclusionReason)}</p>
        {canEdit && <Button type="button" variant="outline" disabled={busy || !card.prescriptionListId} onClick={() => {
          setListId(card.prescriptionListId ?? ''); setInclusion(card.inclusionReason); setContent({ ...card.content });
        }}>Підготувати картку до редагування</Button>}
         <dl className="space-y-2">{Object.entries(fields).map(([key, label]) => <div key={key}>
           <dt className="font-semibold">{label}</dt><dd className="whitespace-pre-wrap">
             {card.content[`${key}Applicability`] === 'NOT_APPLICABLE'
               ? 'Не застосовується (явне рішення)' : cardValueLabel(key, card.content[key])}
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
             <dd className="whitespace-pre-wrap">{cardValueLabel(field, card.content[field])}</dd>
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
              ['reconstructionSurgeryAt', 'Дата операції'], ['reconstructionActualFrequency', 'Фактична частота'],
              ['reconstructionDeviationReason', 'Відхилення від нормативу'],
              ['reconstructionPerfusionSuspicion', 'Підозра порушення перфузії'],
              ['reconstructionEscalationRecipient', 'Кому повідомлено'],
              ['reconstructionEscalationAt', 'Час повідомлення'],
           ] as const).map(([field, label]) => <div key={field}>
             <dt className="font-semibold">{label}</dt>
             <dd className="whitespace-pre-wrap">{cardValueLabel(field, card.content[field])}</dd>
           </div>)}
         </dl>}
         <StructuredReadOnly label="2.2 Позапланові призначення" value={card.content.unscheduledOrders}
           fields={[['order', 'Що призначено'], ['reason', 'Причина'], ['prescribedAt', 'Час призначення'],
             ['performedAt', 'Час виконання'], ['followUp', 'Подальший контроль'], ['owner', 'Хто контролює']]} />
         <StructuredReadOnly label="2.3 Консультації та обстеження" value={card.content.consultationRecords}
           fields={[['urgency', 'Ургентність'], ['requestedAt', 'Час запиту'], ['performedAt', 'Час виконання'],
             ['result', 'Результат'], ['resultStatus', 'Стан результату'], ['nextAction', 'Дія наступній зміні'],
             ['responsible', 'Відповідальний']]} />
         <StructuredReadOnly label="2.4 Процедури та перев’язки" value={card.content.procedureRecords}
           fields={[['type', 'Тип'], ['performedAt', 'Час виконання'], ['result', 'Результат'],
             ['nextReviewAt', 'Наступний огляд'], ['nextReviewCondition', 'Умова наступного огляду'],
             ['responsible', 'Відповідальний'], ['unresolved', 'Невирішені питання']]} />
        {canReview && <Button type="button" disabled={busy} onClick={() => void review(card)}>
          {card.reviewed ? 'Скасувати мій перегляд' : 'Особисто переглянув картку'}
        </Button>}
      </details>)}
    </CardContent>
  </Card>;
}

function PrescriptionSnapshotReadOnly({ value }: { value?: string | null }) {
  if (!value) return null;
  let items: { medicineName?: string; method?: string; regime?: string; status?: string }[] = [];
  try {
    const parsed = JSON.parse(value);
    items = Array.isArray(parsed) ? parsed : [];
  } catch {
    items = [];
  }
  if (items.length === 0) return <p>Призначення в листку: немає активних позицій.</p>;
  return <section className="space-y-1 rounded border p-3">
    <h4 className="font-semibold">Призначення на момент здачі</h4>
    <ul className="list-disc space-y-1 pl-5 text-sm">{items.map((item, index) => <li key={index}>
      <strong>{item.medicineName ?? 'Без назви'}</strong>
      {item.method ? ` · ${item.method}` : ''}{item.regime ? ` · ${item.regime}` : ''}
      {item.status ? ` · ${item.status}` : ''}
    </li>)}</ul>
  </section>;
}

function StructuredReadOnly({ label, value, fields }: {
  label: string; value: string | undefined; fields: [string, string][];
}) {
  if (!value) return null;
  let rows: Record<string, string>[] = [];
  try {
    const parsed = JSON.parse(value);
    rows = Array.isArray(parsed) ? parsed : [];
  } catch {
    rows = [];
  }
  if (rows.length === 0) return null;
  return <section className="space-y-1 rounded border p-3">
    <h4 className="font-semibold">{label}</h4>
    <ul className="space-y-2 text-sm">{rows.map((row, index) => <li key={index}>
      {fields.filter(([key]) => row[key]).map(([key, fieldLabel]) => <span key={key} className="mr-2">
        <strong>{fieldLabel}:</strong> {row[key]};
      </span>)}
    </li>)}</ul>
  </section>;
}
