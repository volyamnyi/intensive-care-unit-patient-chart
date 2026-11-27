import type { Dispatch } from 'react';
import { Button } from '../ui/button';
import { Tabs, TabsContent, TabsList, TabsTrigger } from '../ui/tabs';
import { PrototypeClinicalEditor } from './PrototypeClinicalEditor';
import { PrototypeClinicalSnapshot } from './PrototypeClinicalSnapshot';
import { prototypeClinicalSections } from './prototypeClinicalSections';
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
      <Tabs defaultValue="information">
        <TabsList aria-label="Розділи картки">
          <TabsTrigger value="information">Інформація для передачі</TabsTrigger>
          <TabsTrigger value="tasks">Невиконані завдання</TabsTrigger>
          <TabsTrigger value="history">Історія передач</TabsTrigger>
        </TabsList>
        <TabsContent value="information" className="space-y-3">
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
      <PrototypeClinicalEditor state={state} role={role} patientId={patientId} dispatch={dispatch}
        sectionIds={prototypeClinicalSections.filter(section => section.id !== 'tasks').map(section => section.id)} />
        </TabsContent>
        <TabsContent value="tasks">
          <PrototypeClinicalEditor state={state} role={role} patientId={patientId} dispatch={dispatch} sectionIds={['tasks']} />
        </TabsContent>
        <TabsContent value="history" className="space-y-3">
          <p>Лише знімки цього синтетичного сеансу для обраного епізоду; не історія із сервера.</p>
          {state.snapshots.filter(snapshot => snapshot.includedPatientIds.includes(patientId)).length === 0
            && <p>Зафіксованих редакцій цієї картки ще немає.</p>}
          {state.snapshots.filter(snapshot => snapshot.includedPatientIds.includes(patientId)).map(snapshot => (
            <details key={snapshot.revision} className="rounded border p-3">
              <summary>Історична редакція {snapshot.revision}</summary>
              <dl>{prototypeFields.map(field => (
                <div key={field.key}><dt>{field.label}</dt>
                  <dd className="whitespace-pre-wrap break-words">{snapshot.cards[patientId][field.key]}</dd></div>
              ))}</dl>
              <PrototypeClinicalSnapshot sections={snapshot.clinicalSections[patientId]} patientId={patientId} />
            </details>
          ))}
        </TabsContent>
      </Tabs>
      <Button variant="outline" disabled aria-describedby="handover-demo-prescription-reason">
        Відкрити листок призначень
      </Button>
      <p id="handover-demo-prescription-reason">
        Листок не зіставлений із синтетичним епізодом. Перехід до справжнього пацієнта заборонений у демо.
      </p>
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
