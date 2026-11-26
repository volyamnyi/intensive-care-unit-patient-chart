import type { Dispatch } from 'react';
import { Button } from '../ui/button';
import { prototypeFields, type PrototypeAction, type PrototypeRole, type PrototypeState } from './prototypeModel';

export function PrototypeCardEditor({ state, role, patientId, dispatch }: {
  state: PrototypeState;
  role: PrototypeRole;
  patientId: string;
  dispatch: Dispatch<PrototypeAction>;
}) {
  const editable = role === 'outgoing' && ['DRAFT', 'RETURNED', 'READY_TO_SUBMIT'].includes(state.status);
  return (
    <div className="space-y-3">
      <p>У спеціальних секціях зазначте дані або явне «не було / немає / не застосовується».
        Текст передачі не змінює первинні призначення.</p>
      {prototypeFields.map(field => (
        <div key={field.key}>
          <label className="block" htmlFor={`handover-demo-${field.key}`}>{field.label}</label>
          <textarea id={`handover-demo-${field.key}`}
            className="block min-h-16 w-full rounded border p-2" value={state.cards[patientId][field.key]}
            disabled={!editable || state.conflict !== null}
            onChange={event => dispatch({
              type: 'edit', role, patientId, field: field.key, value: event.target.value,
            })} />
        </div>
      ))}
      {editable && (
        <Button variant="outline" disabled={state.conflict !== null}
          onClick={() => dispatch({ type: 'conflict', role, patientId })}>
          Симулювати конфлікт редакцій
        </Button>
      )}
      {state.conflict?.patientId === patientId && (
        <section aria-label="Порівняння редакцій (демо)" className="space-y-2 rounded border p-3">
          <h3>Конфлікт редакцій — локальний текст збережено</h3>
          <p>Це симуляція, не відповідь сервера. Порівняйте тексти перед явним вибором.</p>
          <dl>
            <dt>Мій локальний поточний стан</dt><dd>{state.cards[patientId].state}</dd>
            <dt>Серверний поточний стан (демо)</dt><dd>{state.conflict.serverValue}</dd>
          </dl>
          <div className="flex flex-wrap gap-2">
            <Button onClick={() => dispatch({ type: 'resolveConflict', role, choice: 'local' })}>
              Залишити мій текст (демо)
            </Button>
            <Button variant="outline" onClick={() => dispatch({ type: 'resolveConflict', role, choice: 'server' })}>
              Використати серверний текст (демо)
            </Button>
          </div>
        </section>
      )}
    </div>
  );
}
