import type { Dispatch } from 'react';
import type { PrototypeAction, PrototypeRole, PrototypeState } from './prototypeModel';
import { prototypeClinicalSections, visibleSectionFields, type PrototypeSectionId } from './prototypeClinicalSections';

export function PrototypeClinicalEditor({ state, role, patientId, sectionIds, dispatch }: {
  state: PrototypeState;
  role: PrototypeRole;
  patientId: string;
  sectionIds: readonly PrototypeSectionId[];
  dispatch: Dispatch<PrototypeAction>;
}) {
  const disabled = role !== 'outgoing' || !['DRAFT', 'RETURNED', 'READY_TO_SUBMIT'].includes(state.status)
    || state.conflict !== null;
  return (
    <div className="space-y-3">
      <p>Ручні синтетичні записи для погодження структури. Не створюють призначень,
        не змінюють живі клінічні завдання. Час і частота контролю не обчислюються з PNG.</p>
      {prototypeClinicalSections.filter(section => sectionIds.includes(section.id)).map(section => {
        const data = state.clinicalSections[patientId][section.id];
        const prefix = `demo-${patientId}-${section.id}`;
        return (
          <details key={section.id} className="rounded border p-3">
            <summary>{section.title}</summary>
            {section.id === 'tasks' && <p>Стабільний демонстраційний taskId: {patientId}-TASK-1.
              Це знімок, а не нове завдання для кожної редакції.</p>}
            {section.id === 'reconstruction' && <p>
              Частоту беруть лише з фактичного призначення. Післяопераційну добу та
              допустимі винятки огляду погоджує клінічний власник (D-08).
              Причина непроведеного огляду фіксує невирішене питання, не дозволяє клінічний виняток.
            </p>}
            <fieldset disabled={disabled} className="space-y-2">
              <legend className="sr-only">{section.title}</legend>
              <label htmlFor={`${prefix}-mode`}>Застосовність: {section.title}</label>
              <select id={`${prefix}-mode`} className="block min-h-11 max-w-full rounded border p-2"
                value={data.mode} onChange={event => dispatch({
                  type: 'sectionMode', role, patientId, sectionId: section.id,
                  mode: event.target.value as 'included' | 'none',
                })}>
                <option value="none">Немає / не застосовується</option>
                <option value="included">Є дані для передачі</option>
              </select>
              {data.mode === 'none' ? (
                <>
                  <label htmlFor={`${prefix}-absence`}>Причина відсутності / незастосовності: {section.title}</label>
                  <textarea id={`${prefix}-absence`} className="block min-h-16 w-full rounded border p-2"
                    value={data.absenceReason} onChange={event => dispatch({
                      type: 'sectionAbsenceReason', role, patientId, sectionId: section.id,
                      value: event.target.value,
                    })} />
                </>
              ) : visibleSectionFields(section.id, data).map(field => (
                <div key={field.key}>
                  <label htmlFor={`${prefix}-${field.key}`}>{field.label}</label>
                  {field.options ? (
                    <select id={`${prefix}-${field.key}`}
                      className="block min-h-11 max-w-full rounded border p-2"
                      value={data.values[field.key] ?? ''} onChange={event => dispatch({
                        type: 'sectionValue', role, patientId, sectionId: section.id,
                        field: field.key, value: event.target.value,
                      })}>
                      <option value="">Оберіть значення</option>
                      {field.options.map(option => <option key={option.value} value={option.value}>{option.label}</option>)}
                    </select>
                  ) : (
                    <textarea id={`${prefix}-${field.key}`} className="block min-h-16 w-full rounded border p-2"
                      value={data.values[field.key] ?? ''} onChange={event => dispatch({
                        type: 'sectionValue', role, patientId, sectionId: section.id,
                        field: field.key, value: event.target.value,
                      })} />
                  )}
                </div>
              ))}
            </fieldset>
          </details>
        );
      })}
    </div>
  );
}
