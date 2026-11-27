import { describe, expect, it } from 'vitest';
import { createPrototypeState, prototypeReducer, readinessProblems } from './prototypeModel';

describe('synthetic meeting summary', () => {
  it('requires summary, explicit attention and provenance', () => {
    for (const field of ['summary', 'attention', 'provenance'] as const) {
      const state = prototypeReducer(createPrototypeState('patients'), {
        type: 'meeting', role: 'outgoing', field, value: ' ',
      });
      expect(readinessProblems(state)).toContain('Заповніть підсумок наради, ситуації уваги та ручне походження (демо).');
    }
  });
  it('only links included patients, including the empty scenario', () => {
    const empty = createPrototypeState('empty');
    expect(prototypeReducer(empty, { type: 'meeting', role: 'outgoing', field: 'patientId', value: 'demo-risk' })).toBe(empty);
    const state = createPrototypeState('patients');
    expect(prototypeReducer(state, { type: 'meeting', role: 'outgoing', field: 'patientId', value: 'foreign' })).toBe(state);
  });
  it('invalidates readiness and freezes submitted content across return and edit', () => {
    let state = prototypeReducer(createPrototypeState('patients'), { type: 'ready', role: 'outgoing' });
    state = prototypeReducer(state, { type: 'meeting', role: 'outgoing', field: 'summary', value: 'Первинний підсумок' });
    expect(state.status).toBe('DRAFT');
    state = prototypeReducer(prototypeReducer(state, { type: 'ready', role: 'outgoing' }), { type: 'submit', role: 'outgoing' });
    state = prototypeReducer(state, { type: 'return', role: 'incoming', reason: 'Уточнення' });
    state = prototypeReducer(state, { type: 'meeting', role: 'outgoing', field: 'summary', value: 'Нова редакція' });
    expect(state.snapshots[0].meeting.summary).toBe('Первинний підсумок');
    expect(state.meeting.summary).toBe('Нова редакція');
  });
  it('rejects reader, conflict and submitted edits', () => {
    const draft = createPrototypeState('patients');
    const action = { type: 'meeting', field: 'summary', value: 'Правка' } as const;
    expect(prototypeReducer(draft, { ...action, role: 'reader' })).toBe(draft);
    const conflict = prototypeReducer(draft, { type: 'conflict', role: 'outgoing', patientId: 'demo-risk' });
    expect(prototypeReducer(conflict, { ...action, role: 'outgoing' })).toBe(conflict);
    const submitted = prototypeReducer(prototypeReducer(draft, { type: 'ready', role: 'outgoing' }), { type: 'submit', role: 'outgoing' });
    expect(prototypeReducer(submitted, { ...action, role: 'outgoing' })).toBe(submitted);
  });
});
