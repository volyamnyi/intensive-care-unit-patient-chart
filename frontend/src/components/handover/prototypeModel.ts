import {
  clinicalSectionProblems, createPrototypeSections, prototypeClinicalSections,
  type PrototypeSectionId, type PrototypeSections,
} from './prototypeClinicalSections';

/**
 * Synthetic UX model only (#478). No persistence, API, authorization or clinical rules.
 * Never use this reducer as the server's confirmation/assignment implementation.
 */
export type PrototypeRole = 'outgoing' | 'incoming' | 'head' | 'reader';
export type PrototypeStatus = 'DRAFT' | 'READY_TO_SUBMIT' | 'AWAITING_ACCEPTANCE'
  | 'RETURNED' | 'COMPLETED';

export const prototypeFields = [
  { key: 'state', label: 'Поточний стан' },
  { key: 'changes', label: 'Що змінилося' },
  { key: 'results', label: 'Результати обстежень' },
  { key: 'actions', label: 'Що зроблено' },
  { key: 'unresolved', label: 'Що невирішене' },
  { key: 'monitoring', label: 'Що контролювати' },
  { key: 'next', label: 'Наступна дія' },
  { key: 'escalation', label: 'Кого інформувати' },
] as const;
export type PrototypeField = typeof prototypeFields[number]['key'];
export type PrototypeCard = Record<PrototypeField, string>;
export interface PrototypeMeeting {
  summary: string;
  attention: string;
  patientId: string;
  provenance: string;
}
export interface PrototypeSnapshot {
  revision: number;
  cards: Record<string, PrototypeCard>;
  sourceUnavailable: boolean;
  fallbackReason: string;
  includedPatientIds: string[];
  noIssues: boolean;
  clinicalSections: Record<string, PrototypeSections>;
  meeting: PrototypeMeeting;
}

export interface PrototypeAmendment {
  id: number;
  originalRevision: number;
  reason: string;
  content: string;
  status: 'DRAFT' | 'SUBMITTED' | 'ACKNOWLEDGED';
}

export interface PrototypeState {
  status: PrototypeStatus;
  revision: number;
  reviewed: string[];
  submittedRevision: number | null;
  acceptedRevision: number | null;
  checklist: boolean;
  noShow: boolean;
  recipient: 'primary' | 'temporary';
  history: string[];
  cards: Record<string, PrototypeCard>;
  snapshots: PrototypeSnapshot[];
  sourceUnavailable: boolean;
  fallbackReason: string;
  pendingChanges: boolean;
  includedPatientIds: string[];
  noIssues: boolean;
  amendments: PrototypeAmendment[];
  conflict: { patientId: string; serverValue: string } | null;
  clinicalSections: Record<string, PrototypeSections>;
  meeting: PrototypeMeeting;
}

export const prototypePatients = [
  { id: 'demo-risk', name: 'Тестовий пацієнт А', group: 'risk', reason: 'Демонстраційна ознака ППР' },
  { id: 'demo-task', name: 'Тестовий пацієнт Б', group: 'other', reason: 'Демонстраційне невиконане завдання' },
] as const;

export const initialPrototypeState: PrototypeState = {
  status: 'DRAFT', revision: 1, reviewed: [], submittedRevision: null,
  acceptedRevision: null, checklist: false, noShow: false, recipient: 'primary', history: [],
  cards: Object.fromEntries(prototypePatients.map(patient => [patient.id, {
    state: 'Синтетичний стан для UX-перевірки, не клінічний запис.',
    changes: 'Без суттєвих змін (демо).',
    results: 'Немає нових результатів (демо).',
    actions: 'Додаткових дій не було (демо).',
    unresolved: 'Демонстраційне завдання очікує уточнення відповідального.',
    monitoring: 'Не застосовується у синтетичному прикладі.',
    next: 'Обговорити демонстраційне завдання під час рев’ю.',
    escalation: 'Не застосовується у синтетичному прикладі.',
  }])),
  snapshots: [], sourceUnavailable: false, fallbackReason: '', pendingChanges: false,
  includedPatientIds: prototypePatients.map(patient => patient.id),
  noIssues: false, amendments: [], conflict: null,
  meeting: { summary: 'Нараду ще не описано (синтетичний приклад).',
    attention: 'Інших ситуацій не зазначено (демо).', patientId: '',
    provenance: 'Ручний запис демонстраційного лікаря; не підтверджена особа чи клінічне джерело.' },
  clinicalSections: Object.fromEntries(prototypePatients.map(patient => [patient.id, createPrototypeSections()])),
};

export function createPrototypeState(scenario: 'patients' | 'empty'): PrototypeState {
  const state = structuredClone(initialPrototypeState);
  return scenario === 'empty' ? { ...state, includedPatientIds: [] } : state;
}

export function includedPrototypePatients(state: Pick<PrototypeState, 'includedPatientIds'>) {
  return prototypePatients.filter(patient => state.includedPatientIds.includes(patient.id));
}

export type PrototypeAction =
  | { type: 'meeting'; role: PrototypeRole; field: keyof PrototypeMeeting; value: string }
  | { type: 'ready' | 'submit' | 'accept' | 'noShow'; role: PrototypeRole }
  | { type: 'review'; role: PrototypeRole; patientId: string }
  | { type: 'checklist'; role: PrototypeRole; checked: boolean }
  | { type: 'return' | 'assign' | 'withdraw'; role: PrototypeRole; reason: string }
  | { type: 'edit'; role: PrototypeRole; patientId: string; field: PrototypeField; value: string }
  | { type: 'sectionMode'; role: PrototypeRole; patientId: string; sectionId: PrototypeSectionId; mode: 'included' | 'none' }
  | { type: 'sectionValue'; role: PrototypeRole; patientId: string; sectionId: PrototypeSectionId; field: string; value: string }
  | { type: 'sectionAbsenceReason'; role: PrototypeRole; patientId: string; sectionId: PrototypeSectionId; value: string }
  | { type: 'fallback'; role: PrototypeRole; reason: string }
  | { type: 'sourceUnavailable'; unavailable: boolean }
  | { type: 'materialChange' }
  | { type: 'noIssues'; role: PrototypeRole; checked: boolean }
  | { type: 'conflict'; role: PrototypeRole; patientId: string }
  | { type: 'resolveConflict'; role: PrototypeRole; choice: 'local' | 'server' }
  | { type: 'amendmentCreate'; role: PrototypeRole; reason: string; content: string }
  | { type: 'amendmentSubmit' | 'amendmentAcknowledge'; role: PrototypeRole; id: number };

export function readinessProblems(state: PrototypeState): string[] {
  const problems = includedPrototypePatients(state).flatMap(patient => prototypeFields
    .filter(field => !state.cards[patient.id][field.key].trim())
    .map(field => `${patient.name}: ${field.label}`));
  for (const patient of includedPrototypePatients(state)) {
    problems.push(...clinicalSectionProblems(state.clinicalSections[patient.id])
      .map(problem => `${patient.name}: ${problem}`));
  }
  if (state.sourceUnavailable && !state.fallbackReason.trim()) {
    problems.push('Потрібен ручний резерв із причиною недоступності джерела (демо).');
  }
  if (state.includedPatientIds.length === 0 && !state.noIssues) {
    problems.push('Явно підтвердьте, що суттєвих питань немає.');
  }
  if (state.conflict) problems.push('Розв’яжіть конфлікт редакцій без втрати локального тексту.');
  if (!state.meeting.summary.trim() || !state.meeting.attention.trim() || !state.meeting.provenance.trim()) {
    problems.push('Заповніть підсумок наради, ситуації уваги та ручне походження (демо).');
  }
  return problems;
}

export function acceptanceBlocker(state: PrototypeState): string | null {
  if (state.status !== 'AWAITING_ACCEPTANCE') return 'Передача ще не очікує прийняття.';
  if (state.noShow) return 'Потрібне призначення приймача після неприбуття.';
  if (state.pendingChanges) return 'З’явилися нові дані. Потрібна нова редакція та повторна здача.';
  if (includedPrototypePatients(state).some(patient => !state.reviewed.includes(patient.id))) {
    return 'Перегляньте всі картки, включно з прихованими фільтром.';
  }
  if (!state.checklist) return 'Підтвердьте контрольний перелік завершення.';
  return null;
}

export function prototypeReducer(state: PrototypeState, action: PrototypeAction): PrototypeState {
  if (action.type === 'meeting') {
    if (action.role !== 'outgoing' || !['DRAFT', 'RETURNED', 'READY_TO_SUBMIT'].includes(state.status)
      || state.conflict || (action.field === 'patientId' && action.value !== ''
        && !state.includedPatientIds.includes(action.value))) return state;
    return { ...state, status: state.status === 'READY_TO_SUBMIT' ? 'DRAFT' : state.status,
      meeting: { ...state.meeting, [action.field]: action.value } };
  }
  // Separate amendment lifecycle never reopens or rewrites the primary revision.
  if (action.type === 'amendmentCreate') {
    return state.status === 'COMPLETED' && action.role === 'outgoing'
      && action.reason.trim() && action.content.trim()
      ? { ...state, amendments: [...state.amendments, {
        id: state.amendments.length + 1, originalRevision: state.revision,
        reason: action.reason.trim(), content: action.content.trim(), status: 'DRAFT',
      }] } : state;
  }
  if (action.type === 'amendmentSubmit' || action.type === 'amendmentAcknowledge') {
    const submit = action.type === 'amendmentSubmit';
    const amendment = state.amendments.find(item => item.id === action.id);
    if (state.status !== 'COMPLETED' || action.role !== (submit ? 'outgoing' : 'incoming')
      || amendment?.status !== (submit ? 'DRAFT' : 'SUBMITTED')) return state;
    return { ...state, amendments: state.amendments.map(item => item.id === action.id
      ? { ...item, status: submit ? 'SUBMITTED' : 'ACKNOWLEDGED' } : item) };
  }
  if (state.status === 'COMPLETED') return state;
  switch (action.type) {
    case 'ready':
      return action.role === 'outgoing' && ['DRAFT', 'RETURNED'].includes(state.status)
        && readinessProblems(state).length === 0
        ? { ...state, status: 'READY_TO_SUBMIT' } : state;
    case 'submit':
      return action.role === 'outgoing' && state.status === 'READY_TO_SUBMIT'
        && readinessProblems(state).length === 0
        ? { ...state, status: 'AWAITING_ACCEPTANCE', submittedRevision: state.revision,
          snapshots: [...state.snapshots, {
            revision: state.revision,
            cards: structuredClone(state.cards),
            clinicalSections: structuredClone(state.clinicalSections),
            meeting: structuredClone(state.meeting),
            sourceUnavailable: state.sourceUnavailable, fallbackReason: state.fallbackReason,
            includedPatientIds: [...state.includedPatientIds], noIssues: state.noIssues,
          }],
          history: [...state.history, `Демонстраційна здача редакції ${state.revision}`] } : state;
    case 'review':
      return action.role === 'incoming' && state.status === 'AWAITING_ACCEPTANCE'
        && !state.noShow && state.includedPatientIds.includes(action.patientId)
        && !state.reviewed.includes(action.patientId)
        ? { ...state, reviewed: [...state.reviewed, action.patientId] } : state;
    case 'checklist':
      return action.role === 'incoming' && state.status === 'AWAITING_ACCEPTANCE' && !state.noShow
        ? { ...state, checklist: action.checked } : state;
    case 'accept':
      return action.role === 'incoming' && acceptanceBlocker(state) === null
        ? { ...state, status: 'COMPLETED', acceptedRevision: state.revision,
          history: [...state.history, `Демонстраційне прийняття редакції ${state.revision}`] } : state;
    case 'return':
    case 'withdraw':
      return action.role === (action.type === 'return' ? 'incoming' : 'outgoing')
        && state.status === 'AWAITING_ACCEPTANCE'
        && !state.noShow && action.reason.trim()
        ? { ...state, status: 'RETURNED', revision: state.revision + 1, reviewed: [],
          checklist: false, submittedRevision: null, pendingChanges: false,
          history: [...state.history, `${action.type === 'return' ? 'Повернення' : 'Відкликання'} редакції ${state.revision}: ${action.reason.trim()}`] } : state;
    case 'noShow':
      return action.role === 'outgoing' && state.status === 'AWAITING_ACCEPTANCE'
        ? { ...state, noShow: true, reviewed: [], checklist: false,
          history: [...state.history, 'Демонстраційне неприбуття; доставка повідомлення не підтверджена'] } : state;
    case 'assign':
      return action.role === 'head' && state.noShow && action.reason.trim()
        ? { ...state, recipient: 'temporary', noShow: false, reviewed: [], checklist: false,
          history: [...state.history, `Демонстраційне перепризначення: ${action.reason.trim()}`] } : state;
    case 'edit':
      return action.role === 'outgoing' && ['DRAFT', 'RETURNED', 'READY_TO_SUBMIT'].includes(state.status)
        && state.includedPatientIds.includes(action.patientId) && !state.conflict
        ? { ...state, status: state.status === 'READY_TO_SUBMIT' ? 'DRAFT' : state.status,
          cards: { ...state.cards, [action.patientId]: {
            ...state.cards[action.patientId], [action.field]: action.value,
          } } } : state;
    case 'sectionMode':
    case 'sectionValue':
    case 'sectionAbsenceReason': {
      if (action.role !== 'outgoing' || !['DRAFT', 'RETURNED', 'READY_TO_SUBMIT'].includes(state.status)
        || !state.includedPatientIds.includes(action.patientId) || state.conflict) return state;
      const definition = prototypeClinicalSections.find(section => section.id === action.sectionId);
      if (!definition || (action.type === 'sectionValue'
        && !definition.fields.some(field => field.key === action.field))) return state;
      const current = state.clinicalSections[action.patientId][action.sectionId];
      const section = action.type === 'sectionMode' ? { ...current, mode: action.mode }
        : action.type === 'sectionAbsenceReason' ? { ...current, absenceReason: action.value }
        : { ...current, values: { ...current.values, [action.field]: action.value } };
      return { ...state, status: state.status === 'READY_TO_SUBMIT' ? 'DRAFT' : state.status,
        clinicalSections: { ...state.clinicalSections, [action.patientId]: {
          ...state.clinicalSections[action.patientId], [action.sectionId]: section,
        } } };
    }
    case 'fallback':
      return action.role === 'outgoing' && ['DRAFT', 'RETURNED', 'READY_TO_SUBMIT'].includes(state.status)
        ? { ...state, status: state.status === 'READY_TO_SUBMIT' ? 'DRAFT' : state.status,
          fallbackReason: action.reason } : state;
    case 'sourceUnavailable':
      return { ...state, sourceUnavailable: action.unavailable,
        status: state.status === 'READY_TO_SUBMIT' ? 'DRAFT' : state.status,
        pendingChanges: state.pendingChanges || state.status === 'AWAITING_ACCEPTANCE' };
    case 'materialChange':
      return state.status === 'AWAITING_ACCEPTANCE'
        ? { ...state, pendingChanges: true,
          history: [...state.history, 'Симуляція істотної події: потрібне опрацювання в новій редакції'] } : state;
    case 'noIssues':
      return action.role === 'outgoing' && state.includedPatientIds.length === 0
        && ['DRAFT', 'RETURNED', 'READY_TO_SUBMIT'].includes(state.status)
        ? { ...state, noIssues: action.checked,
          status: state.status === 'READY_TO_SUBMIT' ? 'DRAFT' : state.status } : state;
    case 'conflict':
      return action.role === 'outgoing' && ['DRAFT', 'RETURNED', 'READY_TO_SUBMIT'].includes(state.status)
        && state.includedPatientIds.includes(action.patientId) && !state.conflict
        ? { ...state, status: 'DRAFT', conflict: {
          patientId: action.patientId, serverValue: 'Синтетична редакція іншого користувача (демо конфлікту).',
        } } : state;
    case 'resolveConflict':
      if (action.role !== 'outgoing' || !state.conflict) return state;
      return { ...state, conflict: null, cards: action.choice === 'server'
        ? { ...state.cards, [state.conflict.patientId]: {
          ...state.cards[state.conflict.patientId], state: state.conflict.serverValue,
        } } : state.cards,
      history: [...state.history, `Демо конфлікту: явно обрано ${action.choice === 'local' ? 'локальний' : 'серверний'} текст`] };
  }
}
