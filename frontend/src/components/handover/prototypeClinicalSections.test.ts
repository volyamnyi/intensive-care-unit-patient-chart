import { describe, expect, it } from 'vitest';
import {
  clinicalSectionProblems, createPrototypeSections, prototypeClinicalSections, visibleSectionFields,
} from './prototypeClinicalSections';
import { createPrototypeState, prototypeReducer } from './prototypeModel';

describe('proposed structured S2 forms', () => {
  it('has exactly the seven S2 content groups without adding a clinical threshold rule', () => {
    expect(prototypeClinicalSections.map(section => section.id)).toEqual([
      'attention', 'unscheduled', 'consultations', 'procedures', 'evacuation', 'reconstruction', 'tasks',
    ]);
    const reconstruction = prototypeClinicalSections.find(section => section.id === 'reconstruction')!;
    expect(reconstruction.fields.map(field => field.key)).toEqual([
      'flap', 'operationAt', 'protocol', 'method', 'latest', 'changes', 'frequency', 'deviation',
      'jointReview', 'jointAt', 'participants', 'jointResult', 'jointReason', 'source',
    ]);
  });

  it('has independent synthetic state for each card with explicit absence and one stable task snapshot', () => {
    const first = createPrototypeSections();
    const second = createPrototypeSections();
    expect(clinicalSectionProblems(first)).toEqual([]);
    first.tasks.values.action = 'Змінений приклад';
    expect(second.tasks.values.action).not.toBe('Змінений приклад');
  });

  it.each(prototypeClinicalSections)('does not treat an empty absence explanation as no data in $id', section => {
    const data = createPrototypeSections();
    data[section.id].mode = 'none';
    data[section.id].absenceReason = ' ';
    expect(clinicalSectionProblems(data)).toContain(`${section.title}: причина відсутності / незастосовності`);
  });

  it('requires a shared-review outcome or an unresolved reason, never invents an examination', () => {
    const data = createPrototypeSections();
    data.reconstruction.mode = 'included';
    data.reconstruction.values.jointReview = 'not_done';
    expect(visibleSectionFields('reconstruction', data.reconstruction).map(field => field.key))
      .toContain('jointReason');
    expect(visibleSectionFields('reconstruction', data.reconstruction).map(field => field.key))
      .not.toContain('jointAt');
    expect(clinicalSectionProblems(data)).toContain(
      'Реконструктивні втручання та спільний огляд: Причина відсутності спільного огляду');
    data.reconstruction.values.jointReview = 'done';
    for (const label of ['Фактичні дата й час спільного огляду', 'Учасники огляду / хірург за потреби', 'Результат спільного огляду']) {
      expect(clinicalSectionProblems(data)).toContain(`Реконструктивні втручання та спільний огляд: ${label}`);
    }
    expect(clinicalSectionProblems(data)).not.toContain(
      'Реконструктивні втручання та спільний огляд: Причина відсутності спільного огляду');
  });

  it('rejects unknown task status and requires the cancellation reason only when cancelled', () => {
    const data = createPrototypeSections();
    data.tasks.values.status = 'invented';
    expect(clinicalSectionProblems(data)).toContain('Невиконані завдання: Статус завдання у знімку');
    data.tasks.values.status = 'cancelled';
    expect(clinicalSectionProblems(data)).toContain('Невиконані завдання: Причина скасування');
    data.tasks.values.cancellationReason = 'Синтетична причина';
    expect(clinicalSectionProblems(data)).toEqual([]);
  });

  it('preserves hidden field values without putting them into the visible archive view', () => {
    const data = createPrototypeSections();
    data.reconstruction.values.jointAt = 'Синтетичний час';
    data.reconstruction.values.jointReview = 'not_done';
    expect(visibleSectionFields('reconstruction', data.reconstruction).some(field => field.key === 'jointAt')).toBe(false);
    expect(data.reconstruction.values.jointAt).toBe('Синтетичний час');
  });

  it('freezes structured content at submission and never mutates the prior revision', () => {
    let state = createPrototypeState('patients');
    state = prototypeReducer(state, { type: 'ready', role: 'outgoing' });
    const submitted = prototypeReducer(state, { type: 'submit', role: 'outgoing' });
    const returned = prototypeReducer(submitted, { type: 'return', role: 'incoming', reason: 'Уточнити секцію' });
    const edited = prototypeReducer(returned, {
      type: 'sectionValue', role: 'outgoing', patientId: 'demo-risk', sectionId: 'tasks',
      field: 'action', value: 'Нове уточнення',
    });
    expect(edited.clinicalSections['demo-risk'].tasks.values.action).toBe('Нове уточнення');
    expect(edited.snapshots[0].clinicalSections['demo-risk'].tasks.values.action).not.toBe('Нове уточнення');
    expect(submitted.clinicalSections['demo-risk'].tasks.values.action).not.toBe('Нове уточнення');
  });

  it('blocks section edits by a reader, with conflict or after submission and rejects unknown fields', () => {
    const draft = createPrototypeState('patients');
    const action = { type: 'sectionValue', patientId: 'demo-risk',
      sectionId: 'tasks', field: 'action', value: 'Правка' } as const;
    expect(prototypeReducer(draft, { ...action, role: 'reader' })).toBe(draft);
    expect(prototypeReducer(draft, { ...action, role: 'outgoing', field: 'invented' })).toBe(draft);
    const conflict = prototypeReducer(draft, { type: 'conflict', role: 'outgoing', patientId: 'demo-risk' });
    expect(prototypeReducer(conflict, { ...action, role: 'outgoing' })).toBe(conflict);
    const submitted = prototypeReducer(prototypeReducer(draft, { type: 'ready', role: 'outgoing' }),
      { type: 'submit', role: 'outgoing' });
    expect(prototypeReducer(submitted, { ...action, role: 'outgoing' })).toBe(submitted);
  });
});
