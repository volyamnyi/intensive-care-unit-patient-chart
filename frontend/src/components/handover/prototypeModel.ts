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
export interface PrototypeSnapshot {
  revision: number;
  cards: Record<string, PrototypeCard>;
  sourceUnavailable: boolean;
  fallbackReason: string;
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
};

export type PrototypeAction =
  | { type: 'ready' | 'submit' | 'accept' | 'noShow'; role: PrototypeRole }
  | { type: 'review'; role: PrototypeRole; patientId: string }
  | { type: 'checklist'; role: PrototypeRole; checked: boolean }
  | { type: 'return' | 'assign' | 'withdraw'; role: PrototypeRole; reason: string }
  | { type: 'edit'; role: PrototypeRole; patientId: string; field: PrototypeField; value: string }
  | { type: 'fallback'; role: PrototypeRole; reason: string }
  | { type: 'sourceUnavailable'; unavailable: boolean }
  | { type: 'materialChange' };

export function readinessProblems(state: PrototypeState): string[] {
  const problems = prototypePatients.flatMap(patient => prototypeFields
    .filter(field => !state.cards[patient.id][field.key].trim())
    .map(field => `${patient.name}: ${field.label}`));
  if (state.sourceUnavailable && !state.fallbackReason.trim()) {
    problems.push('Потрібен ручний резерв із причиною недоступності джерела (демо).');
  }
  return problems;
}

export function acceptanceBlocker(state: PrototypeState): string | null {
  if (state.status !== 'AWAITING_ACCEPTANCE') return 'Передача ще не очікує прийняття.';
  if (state.noShow) return 'Потрібне призначення приймача після неприбуття.';
  if (state.pendingChanges) return 'З’явилися нові дані. Потрібна нова редакція та повторна здача.';
  if (prototypePatients.some(patient => !state.reviewed.includes(patient.id))) {
    return 'Перегляньте всі картки, включно з прихованими фільтром.';
  }
  if (!state.checklist) return 'Підтвердьте контрольний перелік завершення.';
  return null;
}

export function prototypeReducer(state: PrototypeState, action: PrototypeAction): PrototypeState {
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
            sourceUnavailable: state.sourceUnavailable, fallbackReason: state.fallbackReason,
          }],
          history: [...state.history, `Демонстраційна здача редакції ${state.revision}`] } : state;
    case 'review':
      return action.role === 'incoming' && state.status === 'AWAITING_ACCEPTANCE'
        && !state.noShow && prototypePatients.some(patient => patient.id === action.patientId)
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
        && prototypePatients.some(patient => patient.id === action.patientId)
        ? { ...state, status: state.status === 'READY_TO_SUBMIT' ? 'DRAFT' : state.status,
          cards: { ...state.cards, [action.patientId]: {
            ...state.cards[action.patientId], [action.field]: action.value,
          } } } : state;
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
  }
}
