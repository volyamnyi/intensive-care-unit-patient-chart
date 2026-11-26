import { describe, expect, it } from 'vitest';
import {
  acceptanceBlocker, initialPrototypeState, prototypePatients, prototypeReducer,
  readinessProblems, type PrototypeState,
} from './prototypeModel';

const awaiting = (): PrototypeState => prototypeReducer(
  prototypeReducer(initialPrototypeState, { type: 'ready', role: 'outgoing' }),
  { type: 'submit', role: 'outgoing' });

const reviewed = (): PrototypeState => prototypePatients.reduce(
  (state, patient) => prototypeReducer(state, { type: 'review', role: 'incoming', patientId: patient.id }),
  awaiting());

describe('isolated handover UX model (not server authorization)', () => {
  it('requires readiness before submission', () => {
    expect(prototypeReducer(initialPrototypeState, { type: 'submit', role: 'outgoing' }))
      .toBe(initialPrototypeState);
  });
  it('does not review cards on submission and considers every inclusion group', () => {
    const state = prototypeReducer(awaiting(), { type: 'review', role: 'incoming', patientId: 'demo-risk' });
    expect(awaiting().reviewed).toEqual([]);
    expect(acceptanceBlocker(state)).toContain('всі картки');
    expect(prototypeReducer(state, { type: 'accept', role: 'incoming' })).toBe(state);
  });
  it('requires the completion checklist', () => {
    expect(acceptanceBlocker(reviewed())).toContain('контрольний перелік');
  });
  it('accepts the submitted revision without changing the previous state', () => {
    const previous = prototypeReducer(reviewed(), { type: 'checklist', role: 'incoming', checked: true });
    const completed = prototypeReducer(previous, { type: 'accept', role: 'incoming' });
    expect(completed.status).toBe('COMPLETED');
    expect(completed.acceptedRevision).toBe(completed.submittedRevision);
    expect(previous.status).toBe('AWAITING_ACCEPTANCE');
    expect(prototypeReducer(completed, { type: 'noShow', role: 'outgoing' })).toBe(completed);
  });
  it('does not let the outgoing viewpoint accept', () => {
    const state = prototypeReducer(reviewed(), { type: 'checklist', role: 'incoming', checked: true });
    expect(prototypeReducer(state, { type: 'accept', role: 'outgoing' })).toBe(state);
  });
  it('requires a return reason and resets reviews on the next revision', () => {
    const state = reviewed();
    expect(prototypeReducer(state, { type: 'return', role: 'incoming', reason: ' ' })).toBe(state);
    const returned = prototypeReducer(state, { type: 'return', role: 'incoming', reason: 'Уточнення' });
    expect(returned).toMatchObject({ status: 'RETURNED', revision: 2, reviewed: [], submittedRevision: null });
    expect(returned.history.join(' ')).toContain('редакції 1');
  });
  it('blocks no-show until a reasoned assignment and keeps the submitted revision', () => {
    const state = prototypeReducer(reviewed(), { type: 'noShow', role: 'outgoing' });
    expect(acceptanceBlocker(state)).toContain('неприбуття');
    expect(prototypeReducer(state, { type: 'assign', role: 'reader', reason: 'Демо' })).toBe(state);
    expect(prototypeReducer(state, { type: 'assign', role: 'head', reason: ' ' })).toBe(state);
    expect(prototypeReducer(state, { type: 'assign', role: 'head', reason: 'Демо' }))
      .toMatchObject({ recipient: 'temporary', reviewed: [], revision: 1, submittedRevision: 1, noShow: false });
  });
  it('ignores unknown or duplicate card reviews', () => {
    const state = reviewed();
    expect(prototypeReducer(state, { type: 'review', role: 'incoming', patientId: 'unknown' })).toBe(state);
    expect(prototypeReducer(state, { type: 'review', role: 'incoming', patientId: 'demo-risk' })).toBe(state);
  });
  it('freezes submitted card content across return and edits', () => {
    const submitted = awaiting();
    const returned = prototypeReducer(submitted, { type: 'return', role: 'incoming', reason: 'Уточнення' });
    const edited = prototypeReducer(returned, {
      type: 'edit', role: 'outgoing', patientId: 'demo-risk', field: 'state', value: 'Нова редакція',
    });
    expect(edited.cards['demo-risk'].state).toBe('Нова редакція');
    expect(edited.snapshots[0].cards['demo-risk'].state).toBe(initialPrototypeState.cards['demo-risk'].state);
    expect(submitted.cards['demo-risk'].state).not.toBe('Нова редакція');
  });
  it('does not edit a submitted card or let a reader edit a draft', () => {
    const state = awaiting();
    expect(prototypeReducer(state, {
      type: 'edit', role: 'outgoing', patientId: 'demo-risk', field: 'state', value: 'Зміна',
    })).toBe(state);
    expect(prototypeReducer(initialPrototypeState, {
      type: 'edit', role: 'reader', patientId: 'demo-risk', field: 'state', value: 'Зміна',
    })).toBe(initialPrototypeState);
  });
  it('requires a reasoned manual fallback for unavailable sources', () => {
    const state = prototypeReducer(initialPrototypeState, { type: 'sourceUnavailable', unavailable: true });
    expect(readinessProblems(state)).toHaveLength(1);
    expect(prototypeReducer(state, { type: 'ready', role: 'outgoing' })).toBe(state);
    const fallback = prototypeReducer(state, { type: 'fallback', role: 'outgoing', reason: 'Демо: ручний підсумок, джерело недоступне' });
    expect(readinessProblems(fallback)).toEqual([]);
  });
  it('blocks an otherwise acceptable revision after a material source change', () => {
    const state = prototypeReducer(
      prototypeReducer(reviewed(), { type: 'checklist', role: 'incoming', checked: true }),
      { type: 'materialChange' });
    expect(acceptanceBlocker(state)).toContain('нові дані');
    expect(prototypeReducer(state, { type: 'accept', role: 'incoming' })).toBe(state);
    const next = prototypeReducer(state, { type: 'withdraw', role: 'outgoing', reason: 'Опрацювання нових даних (демо)' });
    expect(next).toMatchObject({ revision: 2, pendingChanges: false, reviewed: [], submittedRevision: null });
    expect(next.snapshots).toHaveLength(1);
  });
});
