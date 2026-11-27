import { useReducer, useRef, useState } from 'react';
import { Button } from '../ui/button';
import { Dialog, DialogClose, DialogContent, DialogDescription, DialogTitle } from '../ui/dialog';
import { PrototypeContext } from './PrototypeContext';
import { PrototypeMeeting, PrototypeMeetingSnapshot } from './PrototypeMeeting';
import { PrototypeCardEditor } from './PrototypeCardEditor';
import { PrototypeAmendments } from './PrototypeAmendments';
import { PrototypeReportPreview } from './PrototypeReportPreview';
import { PrototypeClinicalSnapshot } from './PrototypeClinicalSnapshot';
import {
  acceptanceBlocker, createPrototypeState, includedPrototypePatients, prototypePatients, prototypeReducer,
  prototypeFields, readinessProblems, type PrototypeRole,
} from './prototypeModel';

/**
 * Isolated review prototype (#478), intentionally not mounted in App/router.
 * Role switching simulates viewpoints, not separate authenticated sessions.
 */
export function HandoverPrototype({ scenario = 'patients' }: { scenario?: 'patients' | 'empty' }) {
  const [state, dispatch] = useReducer(prototypeReducer, scenario, createPrototypeState);
  const [role, setRole] = useState<PrototypeRole>('outgoing');
  const [filter, setFilter] = useState('all');
  const [query, setQuery] = useState('');
  const [selected, setSelected] = useState<string | null>(null);
  const [reason, setReason] = useState('');
  const [reviewFilter, setReviewFilter] = useState('all');
  const [view, setView] = useState<'current' | 'archive'>('current');
  const [loadState, setLoadState] = useState<'ready' | 'loading' | 'error'>('ready');
  const cardTrigger = useRef<HTMLButtonElement | null>(null);
  const blocker = acceptanceBlocker(state);
  const problems = readinessProblems(state);
  const included = includedPrototypePatients(state);
  const patients = included.filter(patient =>
    (filter === 'all' || patient.group === filter)
    && (reviewFilter === 'all' || state.reviewed.includes(patient.id) === (reviewFilter === 'reviewed'))
    && patient.name.toLocaleLowerCase('uk').includes(query.toLocaleLowerCase('uk')));

  return (
    <section className="space-y-4 p-4" aria-label="Прототип передачі чергування">
      <h1 className="text-xl font-semibold">Передача чергування — UX-прототип</h1>
      <p role="note">
        Лише синтетичні дані. Не клінічний запис і не серверне підтвердження.
        Розклад, відділення та повноваження потребують погодження.
        Перемикач ролей не є автентифікацією.
      </p>
      <label className="block">Стан завантаження (симуляція)
        <select className="m-2 rounded border p-2" value={loadState}
          onChange={event => setLoadState(event.target.value as typeof loadState)}>
          <option value="ready">Готово</option><option value="loading">Завантаження</option>
          <option value="error">Помилка</option>
        </select>
      </label>
      {loadState === 'loading' ? <p role="status">Завантаження передачі (демо)…</p>
        : loadState === 'error' ? <div role="alert">
          <p>Не вдалося завантажити передачу (симуляція). Локальний текст не втрачено.</p>
          <Button onClick={() => setLoadState('ready')}>Повторити (демо)</Button>
        </div> : <>
      <div className="flex flex-wrap gap-2" aria-label="Режим перегляду">
        <Button variant={view === 'current' ? 'default' : 'outline'} onClick={() => setView('current')}>
          Поточна передача
        </Button>
        <Button variant={view === 'archive' ? 'default' : 'outline'} onClick={() => setView('archive')}>
          Архів передач
        </Button>
      </div>
      <PrototypeContext unavailable={state.sourceUnavailable} />
      <PrototypeMeeting state={state} role={role} dispatch={dispatch} />
      <PrototypeReportPreview state={state} />
      {view === 'archive' ? (
        <section aria-label="Архів демонстраційних редакцій" className="space-y-3">
          <h2>Архів демонстраційних редакцій</h2>
          <p>Лише знімки цього локального сеансу, не серверний архів.</p>
          {state.snapshots.length === 0 && <p>Ще немає зафіксованих редакцій.</p>}
          {state.snapshots.map(snapshot => (
            <details className="rounded border p-3" key={snapshot.revision}>
              <summary>Редакція {snapshot.revision}: {state.acceptedRevision === snapshot.revision
                ? 'Завершена (демо)' : 'Передача не завершена (демо)'}</summary>
              <p>Джерело: {snapshot.sourceUnavailable ? 'Недоступне; ручний резерв (демо)' : 'Синтетичні дані'}</p>
              {snapshot.fallbackReason && <p>Причина резерву: {snapshot.fallbackReason}</p>}
              {snapshot.noIssues && <p>Суттєвих питань немає (демо, явно зазначено).</p>}
              <PrototypeMeetingSnapshot meeting={snapshot.meeting} />
              {includedPrototypePatients(snapshot).map(patient => (
                <div key={patient.id}><h3>{patient.name}</h3><dl>
                  {prototypeFields.map(field => (
                    <div key={field.key}><dt>{field.label}</dt><dd>{snapshot.cards[patient.id][field.key]}</dd></div>
                  ))}
                </dl>
                  <PrototypeClinicalSnapshot sections={snapshot.clinicalSections[patient.id]} patientId={patient.id} />
                </div>
              ))}
            </details>
          ))}
          <PrototypeAmendments state={state} role={role} dispatch={dispatch} readOnly />
        </section>
      ) : <>
      <label className="block">
        Демонстраційна роль
        <select className="m-2 rounded border p-2" value={role}
          onChange={event => setRole(event.target.value as PrototypeRole)}>
          <option value="outgoing">Здаючий лікар</option>
          <option value="incoming">Приймаючий лікар</option>
          <option value="head">Завідувач</option>
          <option value="reader">Спостерігач</option>
        </select>
      </label>
      <p>Статус: {state.status}. Редакція: {state.revision}.</p>
      <details className="rounded border p-3">
        <summary>Симуляція джерел — лише UX</summary>
        <label className="flex min-h-11 items-center gap-2">
          <input type="checkbox" checked={state.sourceUnavailable} disabled={state.status === 'COMPLETED'}
            onChange={event => dispatch({ type: 'sourceUnavailable', unavailable: event.target.checked })} />
          Джерело недоступне (демо)
        </label>
        <Button variant="outline" disabled={state.status !== 'AWAITING_ACCEPTANCE'}
          onClick={() => dispatch({ type: 'materialChange' })}>Симулювати нові істотні дані</Button>
        {state.sourceUnavailable && (
          <label className="block">Причина й походження ручного резерву (демо)
            <textarea className="block w-full rounded border p-2" value={state.fallbackReason}
              disabled={role !== 'outgoing' || !['DRAFT', 'RETURNED', 'READY_TO_SUBMIT'].includes(state.status)}
              onChange={event => dispatch({ type: 'fallback', role, reason: event.target.value })} />
          </label>
        )}
      </details>
      {problems.length > 0 && <div role="status"><h2>Перевірте перед здачею</h2>
        <ul>{problems.map(problem => <li key={problem}>{problem}</li>)}</ul>
      </div>}
      <div className="grid gap-4 sm:grid-cols-2">
        <section className="rounded border p-3" aria-label="Зміну здав">
          <h2>Зміну здав</h2>
          <p>{state.submittedRevision === null ? 'Не підтверджено' : `Демо: редакція ${state.submittedRevision}`}</p>
          {role === 'outgoing' && (
            <div className="flex flex-wrap gap-2">
              <Button disabled={!['DRAFT', 'RETURNED'].includes(state.status) || problems.length > 0}
                onClick={() => dispatch({ type: 'ready', role })}>Перевірити готовність (демо)</Button>
              <Button disabled={state.status !== 'READY_TO_SUBMIT'}
                onClick={() => dispatch({ type: 'submit', role })}>Підтвердити: зміну здав (демо)</Button>
              <Button variant="outline" disabled={state.status !== 'AWAITING_ACCEPTANCE' || state.noShow}
                onClick={() => dispatch({ type: 'noShow', role })}>Приймач не прибув (демо)</Button>
            </div>
          )}
        </section>
        <section className="rounded border p-3" aria-label="Зміну прийняв">
          <h2>Зміну прийняв</h2>
          <p>Приймач: {state.recipient === 'primary' ? 'Основний (демо)' : 'Тимчасовий (демо)'}</p>
          <p>Переглянуто {state.reviewed.length} із {included.length} карток</p>
          <div id="handover-demo-blocker">{state.acceptedRevision !== null
            ? <p>Демо: прийнято редакцію {state.acceptedRevision}</p>
            : <p>{blocker ?? 'Демонстраційне прийняття доступне.'}</p>}</div>
          {role === 'incoming' && (
            <>
              <label className="flex min-h-11 items-center gap-2">
                <input type="checkbox" checked={state.checklist}
                  disabled={state.status !== 'AWAITING_ACCEPTANCE' || state.noShow}
                  onChange={event => dispatch({ type: 'checklist', role, checked: event.target.checked })} />
                Ризики, питання й наступні завдання обговорено (демо)
              </label>
              <Button disabled={blocker !== null} aria-describedby="handover-demo-blocker"
                onClick={() => dispatch({ type: 'accept', role })}>Підтвердити: зміну прийняв (демо)</Button>
            </>
          )}
        </section>
      </div>
      {included.length === 0 && (
        <section aria-label="Порожня передача" className="rounded border p-3">
          <p>У демонстраційному сценарії немає включених пацієнтів. Перевірте всі питання передачі, не лише ППР.</p>
          <label className="flex min-h-11 items-center gap-2">
            <input type="checkbox" checked={state.noIssues}
              disabled={role !== 'outgoing' || !['DRAFT', 'RETURNED', 'READY_TO_SUBMIT'].includes(state.status)}
              onChange={event => dispatch({ type: 'noIssues', role, checked: event.target.checked })} />
            Суттєвих питань немає (демо)
          </label>
          <p>Порожній список не скасовує двох персональних підтверджень.</p>
        </section>
      )}
      <div className="flex flex-wrap items-center gap-3">
        <label>Пошук <input className="rounded border p-2" value={query}
          onChange={event => setQuery(event.target.value)} /></label>
        <label>Причина включення <select className="rounded border p-2" value={filter}
          onChange={event => setFilter(event.target.value)}>
          <option value="all">Усі</option><option value="risk">ППР</option>
          <option value="other">Інші питання передачі</option>
        </select></label>
        <label>Стан перегляду <select className="rounded border p-2" value={reviewFilter}
          onChange={event => setReviewFilter(event.target.value)}>
          <option value="all">Усі</option><option value="unreviewed">Не переглянуті</option>
          <option value="reviewed">Переглянуті</option>
        </select></label>
      </div>
      <ul className="space-y-2">
        {patients.map(patient => (
          <li className="flex flex-wrap items-center gap-3 rounded border p-3" key={patient.id}>
            <Button variant="outline" onClick={event => {
              cardTrigger.current = event.currentTarget; setSelected(patient.id);
            }}>{patient.name}</Button>
            <span>{patient.reason}</span>
            <span>{state.reviewed.includes(patient.id) ? 'Переглянуто' : 'Не переглянуто'}</span>
          </li>
        ))}
      </ul>
      {patients.length === 0 && included.length > 0
        && <p>Немає карток за цим пошуком. Склад передачі не змінився.</p>}
      <Dialog open={selected !== null} onOpenChange={open => { if (!open) setSelected(null); }}>
        {selected && <DialogContent mobileFullscreen finalFocus={cardTrigger}
          className="max-h-[90dvh] overflow-auto sm:max-w-xl md:max-w-2xl">
          <DialogTitle>{prototypePatients.find(patient => patient.id === selected)?.name}</DialogTitle>
          <DialogDescription>Синтетична картка. Відкриття не означає перегляду; це не медичні рекомендації.</DialogDescription>
          <PrototypeCardEditor state={state} role={role} patientId={selected} dispatch={dispatch} />
          <p>Демонстраційне завдання залишається відкритим після прийняття.</p>
          {role === 'incoming' && (
            <Button disabled={state.status !== 'AWAITING_ACCEPTANCE' || state.noShow
              || state.reviewed.includes(selected)}
              onClick={() => dispatch({ type: 'review', role, patientId: selected })}>
              Позначити як переглянуто (демо)
            </Button>
          )}
          <DialogClose render={<Button variant="outline" />}>Повернутися до списку</DialogClose>
        </DialogContent>}
      </Dialog>
      {(role === 'incoming' || role === 'head' || role === 'outgoing') && (
        <div className="space-y-2">
          <label className="block">Причина повернення / перепризначення (демо)
            <textarea className="block w-full rounded border p-2" value={reason}
              onChange={event => setReason(event.target.value)} />
          </label>
          {role === 'incoming'
            ? <Button variant="outline" disabled={!reason.trim() || state.status !== 'AWAITING_ACCEPTANCE' || state.noShow}
              onClick={() => { dispatch({ type: 'return', role, reason }); setReason(''); }}>
              Повернути на доопрацювання (демо)
            </Button>
            : role === 'head' ? <Button disabled={!reason.trim() || !state.noShow}
              onClick={() => { dispatch({ type: 'assign', role, reason }); setReason(''); }}>
              Призначити тимчасового приймача (демо)
            </Button> : <Button variant="outline"
              disabled={!reason.trim() || state.status !== 'AWAITING_ACCEPTANCE' || state.noShow}
              onClick={() => { dispatch({ type: 'withdraw', role, reason }); setReason(''); }}>
              Відкликати для нової редакції (демо)
            </Button>}
        </div>
      )}
      <details><summary>Демонстраційна історія (не аудит)</summary>
        <ul>{state.history.map((entry, index) => <li key={`${index}-${entry}`}>{entry}</li>)}</ul>
      </details>
      {state.status === 'COMPLETED' && <PrototypeAmendments state={state} role={role} dispatch={dispatch} />}
      </>}
      </>}
    </section>
  );
}
