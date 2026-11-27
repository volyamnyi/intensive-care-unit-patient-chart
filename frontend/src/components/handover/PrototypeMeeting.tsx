import type { Dispatch } from 'react';
import { includedPrototypePatients, prototypePatients, type PrototypeAction, type PrototypeMeeting as Meeting,
  type PrototypeRole, type PrototypeState } from './prototypeModel';

export function PrototypeMeetingSnapshot({ meeting }: { meeting: Meeting }) {
  return <section className="space-y-2 rounded border p-3">
    <h3>Підсумок наради (ручний демозапис)</h3>
    <p className="whitespace-pre-wrap break-words">{meeting.summary}</p>
    <p className="whitespace-pre-wrap break-words">Інші ситуації уваги: {meeting.attention}</p>
    <p>Прив’язка: {prototypePatients.find(patient => patient.id === meeting.patientId)?.name ?? 'Відділення загалом'}</p>
    <p className="whitespace-pre-wrap break-words">Походження: {meeting.provenance}</p>
    <p>Контрольний час / час отримання / остання синхронізація невідомі.
      Числова статистика не зафіксована: джерела не підключені; правила відхилень не налаштовані.</p>
  </section>;
}

export function PrototypeMeeting({ state, role, dispatch }: {
  state: PrototypeState; role: PrototypeRole; dispatch: Dispatch<PrototypeAction>;
}) {
  const disabled = role !== 'outgoing' || !['DRAFT', 'RETURNED', 'READY_TO_SUBMIT'].includes(state.status)
    || state.conflict !== null;
  return <details className="rounded border p-3">
    <summary>Підсумок наради — ручний демозапис</summary>
    <p>Загальна кількість пацієнтів / пацієнти в ПІТ: джерела не підключені.
      Поточна кількість карток не підміняє ці показники.</p>
    <p>Температура / АТ / біль поза межами: правило не налаштоване.</p>
    <p>Події мають рахуватися за клінічним часом у [початок; кінець) вихідної зміни.
      Інтервали не погоджені; час браузера не є часом синхронізації.</p>
    <fieldset disabled={disabled} className="space-y-2">
      <legend>Ручний підсумок для UX-рев’ю</legend>
      {([
        ['summary', 'Обговорення та домовленості наради'],
        ['attention', 'Інші ситуації уваги на нараді / немає'],
        ['provenance', 'Автор і походження ручного підсумку (демо)'],
      ] as const).map(([field, label]) => <div key={field}>
        <label htmlFor={`meeting-${field}`}>{label}</label>
        <textarea id={`meeting-${field}`} className="block min-h-16 w-full rounded border p-2"
          value={state.meeting[field]} onChange={event => dispatch({ type: 'meeting', role, field, value: event.target.value })} />
      </div>)}
      <label htmlFor="meeting-patient">Ситуація стосується</label>
      <select id="meeting-patient" className="block min-h-11 max-w-full rounded border p-2"
        value={state.meeting.patientId} onChange={event => dispatch({
          type: 'meeting', role, field: 'patientId', value: event.target.value,
        })}>
        <option value="">Відділення загалом</option>
        {includedPrototypePatients(state).map(patient => <option key={patient.id} value={patient.id}>{patient.name}</option>)}
      </select>
    </fieldset>
  </details>;
}
