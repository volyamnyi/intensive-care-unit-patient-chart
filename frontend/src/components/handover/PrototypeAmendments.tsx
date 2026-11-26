import { useState, type Dispatch } from 'react';
import { Button } from '../ui/button';
import type { PrototypeAction, PrototypeRole, PrototypeState } from './prototypeModel';

export function PrototypeAmendments({ state, role, dispatch, readOnly = false }: {
  state: PrototypeState;
  role: PrototypeRole;
  dispatch: Dispatch<PrototypeAction>;
  readOnly?: boolean;
}) {
  const [reason, setReason] = useState('');
  const [content, setContent] = useState('');
  return (
    <section aria-label="Доповнення (демо)" className="space-y-3 rounded border p-3">
      <h2>Доповнення (демо)</h2>
      <p>Первинна передача незмінна. Доповнення мають окреме подання та ознайомлення.</p>
      {!readOnly && role === 'outgoing' && state.status === 'COMPLETED' && (
        <div className="space-y-2">
          <label htmlFor="demo-amendment-reason">Причина доповнення (демо)</label>
          <textarea id="demo-amendment-reason" className="block w-full rounded border p-2"
            value={reason} onChange={event => setReason(event.target.value)} />
          <label htmlFor="demo-amendment-content">Уточнення (демо)</label>
          <textarea id="demo-amendment-content" className="block w-full rounded border p-2"
            value={content} onChange={event => setContent(event.target.value)} />
          <Button disabled={!reason.trim() || !content.trim()} onClick={() => {
            dispatch({ type: 'amendmentCreate', role, reason, content });
            setReason(''); setContent('');
          }}>Створити доповнення (демо)</Button>
        </div>
      )}
      {state.amendments.length === 0 && <p>Доповнень немає.</p>}
      {state.amendments.map(amendment => (
        <article key={amendment.id} className="space-y-2 rounded border p-3">
          <h3>Доповнення {amendment.id} до редакції {amendment.originalRevision}</h3>
          <p>Автор: здаючий лікар (демо). Причина: {amendment.reason}</p>
          <p className="whitespace-pre-wrap break-words">{amendment.content}</p>
          <p>Статус: {amendment.status === 'DRAFT' ? 'Чернетка'
            : amendment.status === 'SUBMITTED' ? 'Очікує ознайомлення/підтвердження' : 'Підтверджено (демо)'}</p>
          {!readOnly && role === 'outgoing' && amendment.status === 'DRAFT' && (
            <Button onClick={() => dispatch({ type: 'amendmentSubmit', role, id: amendment.id })}>
              Подати доповнення {amendment.id} (демо)
            </Button>
          )}
          {!readOnly && role === 'incoming' && amendment.status === 'SUBMITTED' && (
            <Button onClick={() => dispatch({ type: 'amendmentAcknowledge', role, id: amendment.id })}>
              Підтвердити доповнення {amendment.id} (демо)
            </Button>
          )}
        </article>
      ))}
    </section>
  );
}
