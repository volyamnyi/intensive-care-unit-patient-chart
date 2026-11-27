import { describe, expect, it } from 'vitest';
import {
  acceptanceBlocker, createPrototypeState, prototypeReducer,
  readinessProblems, type PrototypeState,
} from './prototypeModel';
import { prototypeClinicalSections } from './prototypeClinicalSections';

function completeEmpty(): PrototypeState {
  let state = createPrototypeState('empty');
  state = prototypeReducer(state, { type: 'noIssues', role: 'outgoing', checked: true });
  state = prototypeReducer(state, { type: 'ready', role: 'outgoing' });
  state = prototypeReducer(state, { type: 'submit', role: 'outgoing' });
  state = prototypeReducer(state, { type: 'checklist', role: 'incoming', checked: true });
  return prototypeReducer(state, { type: 'accept', role: 'incoming' });
}

describe('extended UX scenarios (not backend behavior)', () => {
  it('requires explicit no-issues and both confirmations even for an empty handover', () => {
    let state = createPrototypeState('empty');
    expect(readinessProblems(state)).toContain('Явно підтвердьте, що суттєвих питань немає.');
    expect(prototypeReducer(state, { type: 'ready', role: 'outgoing' })).toBe(state);
    state = prototypeReducer(state, { type: 'noIssues', role: 'outgoing', checked: true });
    expect(prototypeReducer(state, { type: 'accept', role: 'incoming' })).toBe(state);
    expect(completeEmpty()).toMatchObject({
      status: 'COMPLETED', submittedRevision: 1, acceptedRevision: 1, includedPatientIds: [],
    });
    expect(completeEmpty().snapshots[0]).toMatchObject({ includedPatientIds: [], noIssues: true });
  });

  it('does not let the recipient declare no-issues on behalf of the outgoing doctor', () => {
    const state = createPrototypeState('empty');
    expect(prototypeReducer(state, { type: 'noIssues', role: 'incoming', checked: true })).toBe(state);
  });

  it.each(prototypeClinicalSections)('validates an explicit value for S2 section $id', section => {
    let state = prototypeReducer(createPrototypeState('patients'), {
      type: 'sectionMode', role: 'outgoing', patientId: 'demo-risk', sectionId: section.id, mode: 'included',
    });
    state = prototypeReducer(state, { type: 'sectionValue', role: 'outgoing',
      patientId: 'demo-risk', sectionId: section.id, field: section.fields[0].key, value: ' ' });
    expect(readinessProblems(state)).toContain(`Тестовий пацієнт А: ${section.title}: ${section.fields[0].label}`);
    expect(prototypeReducer(state, { type: 'ready', role: 'outgoing' })).toBe(state);
  });

  it.each(['local', 'server'] as const)('preserves local text during conflict until explicit %s choice', choice => {
    const draft = prototypeReducer(createPrototypeState('patients'), {
      type: 'edit', role: 'outgoing', patientId: 'demo-risk', field: 'state', value: 'Мій локальний текст',
    });
    const conflict = prototypeReducer(draft, { type: 'conflict', role: 'outgoing', patientId: 'demo-risk' });
    expect(conflict.cards['demo-risk'].state).toBe('Мій локальний текст');
    expect(readinessProblems(conflict)).toContain('Розв’яжіть конфлікт редакцій без втрати локального тексту.');
    expect(prototypeReducer(conflict, { type: 'ready', role: 'outgoing' })).toBe(conflict);
    expect(prototypeReducer(conflict, {
      type: 'edit', role: 'outgoing', patientId: 'demo-risk', field: 'state', value: 'Тиха заміна',
    })).toBe(conflict);
    const resolved = prototypeReducer(conflict, { type: 'resolveConflict', role: 'outgoing', choice });
    expect(resolved.conflict).toBeNull();
    expect(resolved.cards['demo-risk'].state).toBe(choice === 'local'
      ? 'Мій локальний текст' : conflict.conflict?.serverValue);
    expect(conflict.cards['demo-risk'].state).toBe('Мій локальний текст');
  });

  it('keeps amendments separate from the frozen original and primary confirmation', () => {
    const original = completeEmpty();
    const created = prototypeReducer(original, {
      type: 'amendmentCreate', role: 'outgoing', reason: 'Уточнення', content: 'Додатковий синтетичний текст',
    });
    expect(created.snapshots).toBe(original.snapshots);
    expect(created.status).toBe('COMPLETED');
    expect(created.acceptedRevision).toBe(original.acceptedRevision);
    expect(created.amendments[0]).toMatchObject({ status: 'DRAFT', originalRevision: 1 });
    expect(prototypeReducer(created, { type: 'amendmentAcknowledge', role: 'incoming', id: 1 })).toBe(created);
    const submitted = prototypeReducer(created, { type: 'amendmentSubmit', role: 'outgoing', id: 1 });
    expect(submitted.amendments[0].status).toBe('SUBMITTED');
    expect(prototypeReducer(submitted, { type: 'amendmentAcknowledge', role: 'outgoing', id: 1 })).toBe(submitted);
    const acknowledged = prototypeReducer(submitted, { type: 'amendmentAcknowledge', role: 'incoming', id: 1 });
    expect(acknowledged.amendments[0].status).toBe('ACKNOWLEDGED');
    expect(acknowledged.snapshots).toBe(original.snapshots);
    expect(acceptanceBlocker(acknowledged)).not.toBeNull();
    expect(original.amendments).toEqual([]);
  });

  it('rejects empty, unauthorized and premature amendments and duplicate submission', () => {
    const original = completeEmpty();
    for (const action of [
      { type: 'amendmentCreate', role: 'outgoing', reason: ' ', content: 'Текст' },
      { type: 'amendmentCreate', role: 'outgoing', reason: 'Причина', content: ' ' },
      { type: 'amendmentCreate', role: 'reader', reason: 'Причина', content: 'Текст' },
    ] as const) expect(prototypeReducer(original, action)).toBe(original);
    const draft = createPrototypeState('patients');
    expect(prototypeReducer(draft, {
      type: 'amendmentCreate', role: 'outgoing', reason: 'Причина', content: 'Текст',
    })).toBe(draft);
    let amended = prototypeReducer(original, {
      type: 'amendmentCreate', role: 'outgoing', reason: 'Причина', content: 'Текст',
    });
    amended = prototypeReducer(amended, { type: 'amendmentSubmit', role: 'outgoing', id: 1 });
    expect(prototypeReducer(amended, { type: 'amendmentSubmit', role: 'outgoing', id: 1 })).toBe(amended);
  });
});
