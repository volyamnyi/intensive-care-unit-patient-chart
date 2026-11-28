import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { Textarea } from '@/components/ui/textarea';
import type { ConsultationRecord, ProcedureRecord, UnscheduledOrderRecord } from '@/api/shiftHandover';

type Section = 'unscheduled' | 'consultations' | 'procedures';

const EMPTY_UNSCHEDULED: UnscheduledOrderRecord = {
  order: '', reason: '', prescribedAt: '', performedAt: '', followUp: '', owner: '',
};
const EMPTY_CONSULTATION: ConsultationRecord = {
  urgency: 'PLANNED', requestedAt: '', performedAt: '', result: '', resultStatus: 'PENDING',
  resultReviewer: '', nextAction: '', responsible: '',
};
const EMPTY_PROCEDURE: ProcedureRecord = {
  type: 'DRESSING', performedAt: '', result: '', plannedAt: '', condition: '',
  nextReviewAt: '', nextReviewCondition: '', responsible: '', unresolved: '',
};

function parse<T>(value: string | undefined): T[] {
  if (!value) return [];
  try {
    const parsed = JSON.parse(value);
    return Array.isArray(parsed) ? parsed as T[] : [];
  } catch {
    return [];
  }
}

export function HandoverStructuredSection({ section, value, disabled, onChange }: {
  section: Section;
  value: string | undefined;
  disabled: boolean;
  onChange: (value: string) => void;
}) {
  if (section === 'unscheduled') {
    const rows = parse<UnscheduledOrderRecord>(value);
    const write = (next: UnscheduledOrderRecord[]) => onChange(JSON.stringify(next));
    return <fieldset className="space-y-3 rounded border p-3">
      <legend className="font-semibold">2.2 Позапланові призначення</legend>
      <p className="text-sm text-muted-foreground">Кожен рядок: що призначено, причина, час, контроль ефекту і відповідальний.</p>
      {rows.map((row, index) => <div key={index} className="space-y-2 rounded border p-3">
        <div className="grid gap-2 sm:grid-cols-2">
          <div><Label htmlFor={`unscheduled-order-${index}`}>Що призначено</Label>
            <Input id={`unscheduled-order-${index}`} disabled={disabled} value={row.order}
              onChange={event => write(rows.map((item, i) => i === index ? { ...item, order: event.target.value } : item))} /></div>
          <div><Label htmlFor={`unscheduled-reason-${index}`}>Причина</Label>
            <Input id={`unscheduled-reason-${index}`} disabled={disabled} value={row.reason}
              onChange={event => write(rows.map((item, i) => i === index ? { ...item, reason: event.target.value } : item))} /></div>
          <div><Label htmlFor={`unscheduled-prescribed-${index}`}>Час призначення</Label>
            <Input id={`unscheduled-prescribed-${index}`} type="datetime-local" step="1" disabled={disabled}
              value={row.prescribedAt} onChange={event => write(rows.map((item, i) => i === index ? { ...item, prescribedAt: event.target.value } : item))} /></div>
          <div><Label htmlFor={`unscheduled-performed-${index}`}>Час виконання (якщо виконано)</Label>
            <Input id={`unscheduled-performed-${index}`} type="datetime-local" step="1" disabled={disabled}
              value={row.performedAt ?? ''} onChange={event => write(rows.map((item, i) => i === index ? { ...item, performedAt: event.target.value } : item))} /></div>
          <div><Label htmlFor={`unscheduled-followup-${index}`}>Подальший контроль</Label>
            <Input id={`unscheduled-followup-${index}`} disabled={disabled} value={row.followUp}
              onChange={event => write(rows.map((item, i) => i === index ? { ...item, followUp: event.target.value } : item))} /></div>
          <div><Label htmlFor={`unscheduled-owner-${index}`}>Хто контролює</Label>
            <Input id={`unscheduled-owner-${index}`} disabled={disabled} value={row.owner}
              onChange={event => write(rows.map((item, i) => i === index ? { ...item, owner: event.target.value } : item))} /></div>
        </div>
        <Button type="button" variant="outline" disabled={disabled}
          onClick={() => write(rows.filter((_, i) => i !== index))}>Видалити призначення</Button>
      </div>)}
      <Button type="button" variant="outline" disabled={disabled}
        onClick={() => write([...rows, { ...EMPTY_UNSCHEDULED }])}>Додати позапланове призначення</Button>
    </fieldset>;
  }

  if (section === 'consultations') {
    const rows = parse<ConsultationRecord>(value);
    const write = (next: ConsultationRecord[]) => onChange(JSON.stringify(next));
    return <fieldset className="space-y-3 rounded border p-3">
      <legend className="font-semibold">2.3 Консультації та обстеження</legend>
      <p className="text-sm text-muted-foreground">Ургентність, результат або очікування, дія наступній зміні та відповідальний.</p>
      {rows.map((row, index) => <div key={index} className="space-y-2 rounded border p-3">
        <div className="grid gap-2 sm:grid-cols-2">
          <div><Label htmlFor={`consultation-urgency-${index}`}>Ургентність</Label>
            <select id={`consultation-urgency-${index}`} disabled={disabled} value={row.urgency}
              onChange={event => write(rows.map((item, i) => i === index ? { ...item, urgency: event.target.value as ConsultationRecord['urgency'] } : item))}
              className="min-h-11 w-full rounded border bg-background p-2">
              <option value="URGENT">Ургентна</option>
              <option value="PLANNED">Планова</option>
            </select></div>
          <div><Label htmlFor={`consultation-requested-${index}`}>Час запиту</Label>
            <Input id={`consultation-requested-${index}`} type="datetime-local" step="1" disabled={disabled}
              value={row.requestedAt} onChange={event => write(rows.map((item, i) => i === index ? { ...item, requestedAt: event.target.value } : item))} /></div>
          <div><Label htmlFor={`consultation-performed-${index}`}>Час виконання (якщо виконано)</Label>
            <Input id={`consultation-performed-${index}`} type="datetime-local" step="1" disabled={disabled}
              value={row.performedAt ?? ''} onChange={event => write(rows.map((item, i) => i === index ? { ...item, performedAt: event.target.value } : item))} /></div>
          <div><Label htmlFor={`consultation-status-${index}`}>Стан результату</Label>
            <select id={`consultation-status-${index}`} disabled={disabled} value={row.resultStatus ?? 'PENDING'}
              onChange={event => write(rows.map((item, i) => i === index ? { ...item, resultStatus: event.target.value as ConsultationRecord['resultStatus'] } : item))}
              className="min-h-11 w-full rounded border bg-background p-2">
              <option value="PENDING">Очікується</option>
              <option value="RECEIVED">Отримано</option>
              <option value="NOT_APPLICABLE">Не застосовується</option>
            </select></div>
          <div className="sm:col-span-2"><Label htmlFor={`consultation-result-${index}`}>Результат або очікуваний результат</Label>
            <Textarea id={`consultation-result-${index}`} disabled={disabled} value={row.result ?? ''}
              onChange={event => write(rows.map((item, i) => i === index ? { ...item, result: event.target.value } : item))} /></div>
          <div><Label htmlFor={`consultation-reviewer-${index}`}>Хто перегляне результат</Label>
            <Input id={`consultation-reviewer-${index}`} disabled={disabled} value={row.resultReviewer ?? ''}
              onChange={event => write(rows.map((item, i) => i === index ? { ...item, resultReviewer: event.target.value } : item))} /></div>
          <div><Label htmlFor={`consultation-responsible-${index}`}>Відповідальний</Label>
            <Input id={`consultation-responsible-${index}`} disabled={disabled} value={row.responsible}
              onChange={event => write(rows.map((item, i) => i === index ? { ...item, responsible: event.target.value } : item))} /></div>
          <div className="sm:col-span-2"><Label htmlFor={`consultation-next-${index}`}>Що потрібно наступній зміні</Label>
            <Input id={`consultation-next-${index}`} disabled={disabled} value={row.nextAction}
              onChange={event => write(rows.map((item, i) => i === index ? { ...item, nextAction: event.target.value } : item))} /></div>
        </div>
        <Button type="button" variant="outline" disabled={disabled}
          onClick={() => write(rows.filter((_, i) => i !== index))}>Видалити консультацію</Button>
      </div>)}
      <Button type="button" variant="outline" disabled={disabled}
        onClick={() => write([...rows, { ...EMPTY_CONSULTATION }])}>Додати консультацію або обстеження</Button>
    </fieldset>;
  }

  const rows = parse<ProcedureRecord>(value);
  const write = (next: ProcedureRecord[]) => onChange(JSON.stringify(next));
  return <fieldset className="space-y-3 rounded border p-3">
    <legend className="font-semibold">2.4 Процедури та перев’язки</legend>
    <p className="text-sm text-muted-foreground">Що виконано або заплановано, наступний огляд, контроль і відповідальний.</p>
    {rows.map((row, index) => <div key={index} className="space-y-2 rounded border p-3">
      <div className="grid gap-2 sm:grid-cols-2">
        <div><Label htmlFor={`procedure-type-${index}`}>Тип</Label>
          <select id={`procedure-type-${index}`} disabled={disabled} value={row.type}
            onChange={event => write(rows.map((item, i) => i === index ? { ...item, type: event.target.value as ProcedureRecord['type'] } : item))}
            className="min-h-11 w-full rounded border bg-background p-2">
            <option value="DRESSING">Перев’язка</option>
            <option value="PROCEDURE">Процедура</option>
            <option value="WOUND_REVIEW">Огляд рани</option>
          </select></div>
        <div><Label htmlFor={`procedure-performed-${index}`}>Час виконання (якщо виконано)</Label>
          <Input id={`procedure-performed-${index}`} type="datetime-local" step="1" disabled={disabled}
            value={row.performedAt ?? ''} onChange={event => write(rows.map((item, i) => i === index ? { ...item, performedAt: event.target.value } : item))} /></div>
        <div><Label htmlFor={`procedure-planned-${index}`}>Запланований час (якщо не виконано)</Label>
          <Input id={`procedure-planned-${index}`} type="datetime-local" step="1" disabled={disabled}
            value={row.plannedAt ?? ''} onChange={event => write(rows.map((item, i) => i === index ? { ...item, plannedAt: event.target.value } : item))} /></div>
        <div><Label htmlFor={`procedure-condition-${index}`}>Умова виконання</Label>
          <Input id={`procedure-condition-${index}`} disabled={disabled} value={row.condition ?? ''}
            onChange={event => write(rows.map((item, i) => i === index ? { ...item, condition: event.target.value } : item))} /></div>
        <div><Label htmlFor={`procedure-result-${index}`}>Результат</Label>
          <Textarea id={`procedure-result-${index}`} disabled={disabled} value={row.result ?? ''}
            onChange={event => write(rows.map((item, i) => i === index ? { ...item, result: event.target.value } : item))} /></div>
        <div><Label htmlFor={`procedure-next-review-${index}`}>Наступний огляд</Label>
          <Input id={`procedure-next-review-${index}`} type="datetime-local" step="1" disabled={disabled}
            value={row.nextReviewAt ?? ''} onChange={event => write(rows.map((item, i) => i === index ? { ...item, nextReviewAt: event.target.value } : item))} /></div>
        <div><Label htmlFor={`procedure-next-condition-${index}`}>Або умова наступного огляду</Label>
          <Input id={`procedure-next-condition-${index}`} disabled={disabled} value={row.nextReviewCondition ?? ''}
            onChange={event => write(rows.map((item, i) => i === index ? { ...item, nextReviewCondition: event.target.value } : item))} /></div>
        <div><Label htmlFor={`procedure-responsible-${index}`}>Відповідальний</Label>
          <Input id={`procedure-responsible-${index}`} disabled={disabled} value={row.responsible ?? ''}
            onChange={event => write(rows.map((item, i) => i === index ? { ...item, responsible: event.target.value } : item))} /></div>
        <div className="sm:col-span-2"><Label htmlFor={`procedure-unresolved-${index}`}>Невирішені питання</Label>
          <Input id={`procedure-unresolved-${index}`} disabled={disabled} value={row.unresolved ?? ''}
            onChange={event => write(rows.map((item, i) => i === index ? { ...item, unresolved: event.target.value } : item))} /></div>
      </div>
      <Button type="button" variant="outline" disabled={disabled}
        onClick={() => write(rows.filter((_, i) => i !== index))}>Видалити процедуру</Button>
    </div>)}
    <Button type="button" variant="outline" disabled={disabled}
      onClick={() => write([...rows, { ...EMPTY_PROCEDURE }])}>Додати процедуру або перев’язку</Button>
  </fieldset>;
}