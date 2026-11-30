/**
 * Presentation-only labels for the shift-handover module.
 *
 * Wire codes stay English in the API and database; every user-visible string is Ukrainian.
 * Unknown codes deliberately fall back to a Ukrainian phrase instead of leaking the raw code.
 */

export const NOT_AVAILABLE = 'Недоступно';
export const NOT_KNOWN = 'Невідомо';

export const HANDOVER_STATUS_LABELS: Record<string, string> = {
  DRAFT: 'Чернетка',
  READY_TO_SUBMIT: 'Готова до здачі',
  AWAITING_ACCEPTANCE: 'Очікує прийняття',
  RETURNED: 'Повернута',
  COMPLETED: 'Прийнята',
};

export const AMENDMENT_STATUS_LABELS: Record<string, string> = {
  DRAFT: 'Чернетка',
  SUBMITTED: 'Подано на ознайомлення',
  ACKNOWLEDGED: 'Підтверджено ознайомлення',
};

export const TASK_STATUS_LABELS: Record<string, string> = {
  SCHEDULED: 'Заплановано',
  IN_PROGRESS: 'У роботі',
  COMPLETED: 'Виконано',
  CANCELLED: 'Скасовано',
  UNKNOWN: 'Невідомо',
};

export const SOURCE_CHANGE_STATUS_LABELS: Record<string, string> = {
  PENDING: 'Очікує рішення',
  APPLIED: 'Застосовано',
  DISMISSED: 'Відхилено',
};

export const NOTIFICATION_STATUS_LABELS: Record<string, string> = {
  PENDING: 'Очікує доставки',
  FAILED: 'Доставка не вдалася',
  DELIVERED: 'Доставлено',
};

export const NO_SHOW_ESCALATION_STATUS_LABELS: Record<string, string> = {
  PENDING: 'Очікує підтвердження завідувача',
  ACKNOWLEDGED: 'Завідувач ознайомився',
  FAILED: 'Не доставлено',
};

export const NOTIFICATION_ACTION_LABELS: Record<string, string> = {
  CREATE: 'Створення передачі',
  EDIT: 'Редагування підсумку',
  READY: 'Позначено готовність',
  SUBMIT: 'Здано зміну',
  ACCEPT: 'Прийнято зміну',
  RETURN: 'Повернуто',
  WITHDRAW: 'Відкликано',
  RECIPIENT_NO_SHOW: 'Неприбуття',
  RECIPIENT_ASSIGN: 'Перепризначення приймача',
  SOURCE_ATTEST: 'Ручне засвідчення джерела',
  SOURCE_ACK: 'Ознайомлення з джерелом',
  CARD_EDIT: 'Редагування картки',
  CARD_REVIEW: 'Особистий перегляд картки',
  CARD_UNREVIEW: 'Скасування перегляду картки',
  TASK_CREATED: 'Створення завдання',
  TASK_CHANGED: 'Зміна завдання',
  SOURCE_CHANGE_APPLIED: 'Застосування зміни джерела',
  SOURCE_CHANGE_DISMISSED: 'Відхилення зміни джерела',
  AMENDMENT_CREATE: 'Створення доповнення',
  AMENDMENT_EDIT: 'Редагування доповнення',
  AMENDMENT_SUBMIT: 'Подання доповнення',
  AMENDMENT_ACKNOWLEDGE: 'Ознайомлення з доповненням',
  AMENDMENT_ASSIGN: 'Перепризначення доповнення',
  REPORT_GENERATED: 'Створення PDF-звіту',
  REPORT_DRAFT_PRINTED: 'Друк чернетки',
  NEXT_SHIFT: 'Створення наступної зміни',
};

export const NOTIFICATION_ERROR_LABELS: Record<string, string> = {
  TRANSPORT_NOT_CONFIGURED: 'Транспорт сповіщень не налаштований',
  TRANSPORT_EXCEPTION: 'Помилка транспорту сповіщень',
  TRANSPORT_NO_RESULT: 'Транспорт не повернув результат',
  TRANSPORT_FAILED: 'Доставка не вдалася',
};

export const ROLE_LABELS: Record<string, string> = {
  DOCTOR: 'Лікар',
  NURSE: 'Медична сестра',
  HEAD_OF_DEPARTMENT: 'Завідувач відділення',
  ADMINISTRATOR: 'Адміністратор',
  AUDITOR: 'Аудитор',
  ADJACENT_SPECIALIST: 'Суміжний спеціаліст',
  PROSTHETIST: 'Протезист',
  PROSTHETICS_ADMINISTRATOR: 'Адміністратор протезування',
  GUEST: 'Гість',
};

export const ALLOWED_ACTION_LABELS: Record<string, string> = {
  EDIT: 'Редагування проєкту',
  READY: 'Позначення готовності',
  SUBMIT: 'Здача зміни',
  ACCEPT: 'Прийняття зміни',
  RETURN: 'Повернення на доопрацювання',
  WITHDRAW: 'Відкликання',
  NO_SHOW: 'Фіксація неприбуття',
  RECIPIENT_ASSIGN: 'Перепризначення приймача',
  REVIEW: 'Особистий перегляд карток',
  SOURCE_ACK: 'Ознайомлення з джерелом',
  SOURCE_CHANGE_RESOLVE: 'Опрацювання змін джерела',
  NEXT_SHIFT: 'Створення наступної зміни',
  AMEND: 'Створення доповнення',
  AMEND_ACK: 'Ознайомлення з доповненням',
};

export const BLOCKING_REASON_LABELS: Record<string, string> = {
  HANDOVER_RECIPIENT_UNRESOLVED: 'Приймач не визначений',
  HANDOVER_COMPLETENESS_REQUIRED: 'Потрібна повнота передачі',
  HANDOVER_SOURCE_CHANGED: 'Джерело змінилося',
  HANDOVER_SOURCES_UNAVAILABLE: 'Джерела недоступні',
  HANDOVER_MANUAL_ACK_REQUIRED: 'Потрібне ознайомлення з ручним резервом',
  HANDOVER_REVIEW_REQUIRED: 'Потрібен особистий перегляд карток',
  HANDOVER_CARD_INCOMPLETE: 'Картка заповнена неповно',
  HANDOVER_WRITES_DISABLED: 'Запис у передачу вимкнено',
  HANDOVER_REVISION_CHANGED: 'Редакція змінилася',
  HANDOVER_ALREADY_CONFIRMED: 'Передачу вже підтверджено',
  HANDOVER_UNCONFIRMED_REVISION: 'Редакція не підтверджена',
  HANDOVER_AMENDMENT_NOT_ACKNOWLEDGED: 'Доповнення не підтверджене',
};

export const DATA_FRESHNESS_LABELS: Record<string, string> = {
  PENDING_SOURCE_CHANGE: 'Є неопрацьовані зміни джерела',
  UNVERIFIED: 'Не засвідчено',
  MANUAL_FROZEN: 'Ручний резерв зафіксовано',
  MANUAL_ATTESTED: 'Ручний резерв засвідчено',
  MANUAL_FALLBACK: 'Ручний резерв',
  UNKNOWN: 'Невідомо',
};

export const SOURCE_TYPE_LABELS: Record<string, string> = {
  MANUAL_FALLBACK: 'Ручний резерв',
  MANUAL_PPR: 'Ручне ППР',
  MANUAL: 'Ручне джерело',
  EXTERNAL: 'Зовнішнє джерело',
};

export const SOURCE_CHANGE_TYPE_LABELS: Record<string, string> = {
  PPR_ADDED: 'Додано ППР',
  PPR_REMOVED: 'Знято ППР',
  LIST_CHANGED: 'Змінено листок',
  STATUS_CHANGED: 'Змінено статус листка',
  EPISODE_CHANGED: 'Змінено листок',
  PATIENT_CHANGED: 'Змінено пацієнта',
  CARD_EDIT: 'Відредаговано картку',
  TASK_CREATED: 'Створено завдання',
  TASK_CHANGED: 'Змінено завдання',
};

export const TASK_SOURCE_LABELS: Record<string, string> = {
  MANUAL: 'Ручне завдання',
  MANUAL_FALLBACK: 'Ручний резерв',
  MANUAL_PPR: 'Ручне ППР',
  EXTERNAL: 'Зовнішнє джерело',
};

export const INCLUSION_REASON_LABELS: Record<string, string> = {
  PPR: 'ППР',
  TASK: 'Завдання',
  MANUAL: 'Ручне включення',
  MANUAL_PPR: 'Ручне ППР',
};

export const UNIT_LABELS: Record<string, string> = {
  episodes: 'епізодів',
  patients: 'пацієнтів',
  events: 'подій',
  records: 'записів',
};

export const METRIC_SOURCE_LABELS: Record<string, string> = {
  LOCAL_PPR_REGISTRY: 'Локальний реєстр ППР',
  NO_APPROVED_SOURCE_ADAPTER: 'Немає погодженого джерела даних',
  MANUAL_ATTESTED: 'Ручне засвідчення',
};

export const METRIC_STATUS_LABELS: Record<string, string> = {
  LOCAL_MEASURED: 'Локальний вимір',
  MANUAL_ATTESTED: 'Ручне засвідчення',
  UNAVAILABLE: 'Недоступно',
  RULE_NOT_CONFIGURED: 'Правило не налаштоване',
};

export const OPERATIONAL_STATUS_LABELS: Record<string, string> = {
  UNAVAILABLE: 'Недоступно',
  RULE_NOT_CONFIGURED: 'Правило не налаштоване',
  UNKNOWN: 'Невідомо',
};

export const HANDOVER_CARD_FIELD_LABELS: Record<string, string> = {
  state: 'Поточний стан',
  changes: 'Зміни стану',
  results: 'Результати обстежень',
  actions: 'Виконані дії',
  unresolved: 'Невирішені питання',
  monitoring: 'Контроль',
  next: 'Наступні дії',
  escalation: 'Ескалація',
  attention: 'Особлива увага',
  unscheduled: 'Позапланові події',
  consultations: 'Консультації',
  procedures: 'Процедури',
  evacuation: 'Евакуація',
  reconstruction: 'Реконструктивні втручання',
  tasks: 'Завдання',
  evacuationPlanStatus: 'Стан планування евакуації',
  evacuationDate: 'Дата евакуації',
  evacuationEtaStatus: 'Стан очікуваного часу бригади',
  evacuationEta: 'Очікуваний час бригади',
  evacuationPreparation: 'Підготовка до евакуації',
  evacuationEscort: 'Супровід та забезпечення',
  evacuationUnresolved: 'Невирішені питання евакуації',
  evacuationResponsible: 'Відповідальний за евакуацію',
  reconstructionFlap: 'Опис клаптя',
  reconstructionLocation: 'Локалізація',
  reconstructionBorders: 'Межі',
  reconstructionMonitoringMethod: 'Методика моніторингу',
  reconstructionMonitoringSigns: 'Ознаки моніторингу',
  reconstructionLastResult: 'Останній результат',
  reconstructionLastResultAt: 'Час останнього результату',
  reconstructionShiftChanges: 'Зміни за зміну',
  reconstructionFrequency: 'Фактично призначена частота',
  reconstructionOrders: 'Призначення',
  reconstructionJointReviewStatus: 'Спільний огляд',
  reconstructionJointReviewAt: 'Дата й час огляду',
  reconstructionJointReviewParticipants: 'Учасники огляду',
  reconstructionJointReviewResult: 'Результат огляду',
  reconstructionJointReviewReason: 'Причина відсутності огляду',
};

export const CONDITIONAL_CARD_FIELDS = new Set([
  'attention', 'unscheduled', 'consultations', 'procedures',
  'evacuation', 'reconstruction', 'tasks',
]);

const CARD_VALUE_LABELS: Record<string, string> = {
  UNKNOWN: 'Невідомо',
  APPLICABLE: 'Застосовується',
  NOT_APPLICABLE: 'Не застосовується',
  PLANNED: 'Заплановано',
  AGREED: 'Погоджено',
  KNOWN: 'Відомо',
  PERFORMED: 'Проведено',
  NOT_PERFORMED: 'Не проведено',
  true: 'Так',
  false: 'Ні',
  EVERY_1_HOUR: 'Щогодини',
  EVERY_2_HOURS: 'Кожні 2 години',
  EVERY_4_HOURS: 'Кожні 4 години',
  OTHER: 'Інша частота',
};

export const SIDE_LABELS: Record<string, string> = {
  OUTGOING: 'Здаюча сторона',
  INCOMING: 'Приймаюча сторона',
};

function labelOf(labels: Record<string, string>, code: string | null | undefined, fallback: string): string {
  if (!code) return fallback;
  return labels[code] ?? fallback;
}

export function handoverStatusLabel(status: string | null | undefined): string {
  return labelOf(HANDOVER_STATUS_LABELS, status, 'Невідомий статус');
}

export function amendmentStatusLabel(status: string | null | undefined): string {
  return labelOf(AMENDMENT_STATUS_LABELS, status, 'Невідомий статус доповнення');
}

export function taskStatusLabel(status: string | null | undefined): string {
  return labelOf(TASK_STATUS_LABELS, status, 'Невідомий статус завдання');
}

export function sourceChangeStatusLabel(status: string | null | undefined): string {
  return labelOf(SOURCE_CHANGE_STATUS_LABELS, status, 'Невідомий статус зміни');
}

export function notificationStatusLabel(status: string | null | undefined): string {
  return labelOf(NOTIFICATION_STATUS_LABELS, status, 'Невідомий стан доставки');
}

export function notificationActionLabel(action: string | null | undefined): string {
  return labelOf(NOTIFICATION_ACTION_LABELS, action, 'Подія передачі');
}

export function notificationErrorLabel(code: string | null | undefined): string {
  return labelOf(NOTIFICATION_ERROR_LABELS, code, 'Помилка доставки');
}

export function roleLabel(role: string | null | undefined): string {
  return labelOf(ROLE_LABELS, role, 'Невідома роль');
}

export function allowedActionLabel(action: string | null | undefined): string {
  return labelOf(ALLOWED_ACTION_LABELS, action, 'Невідома дія');
}

export function blockingReasonLabel(code: string | null | undefined): string {
  return labelOf(BLOCKING_REASON_LABELS, code, 'Причина блокування');
}

export function dataFreshnessLabel(status: string | null | undefined): string {
  return labelOf(DATA_FRESHNESS_LABELS, status, NOT_KNOWN);
}

export function sourceTypeLabel(type: string | null | undefined): string {
  return labelOf(SOURCE_TYPE_LABELS, type, 'Джерело не вказано');
}

export function sourceChangeTypeLabel(type: string | null | undefined): string {
  return labelOf(SOURCE_CHANGE_TYPE_LABELS, type, 'Зміна джерела');
}

export function taskSourceLabel(source: string | null | undefined): string {
  return labelOf(TASK_SOURCE_LABELS, source, 'Інше джерело');
}

export function inclusionReasonLabel(reason: string | null | undefined): string {
  if (!reason) return NOT_AVAILABLE;
  return INCLUSION_REASON_LABELS[reason.trim().toUpperCase()] ?? reason;
}

/** Patient number first, then the verified MIS full name when available. */
export function patientLabel(patientId: number, patientName?: string | null): string {
  return patientName && patientName.trim()
    ? `Пацієнт № ${patientId} — ${patientName.trim()}`
    : `Пацієнт № ${patientId}`;
}

export function unitLabel(unit: string | null | undefined): string {
  return labelOf(UNIT_LABELS, unit, 'одиниць');
}

export function metricSourceLabel(source: string | null | undefined): string {
  return labelOf(METRIC_SOURCE_LABELS, source, 'Джерело не вказано');
}

export function metricStatusLabel(status: string | null | undefined): string {
  return labelOf(METRIC_STATUS_LABELS, status, 'Невідомий стан показника');
}

export function operationalStatusLabel(value: string | null | undefined): string {
  return labelOf(OPERATIONAL_STATUS_LABELS, value, NOT_AVAILABLE);
}

export function cardFieldLabel(key: string): string {
  if (key.endsWith('Applicability')) {
    const base = key.slice(0, -'Applicability'.length);
    return `${HANDOVER_CARD_FIELD_LABELS[base] ?? 'Поле картки'}: застосовність`;
  }
  return HANDOVER_CARD_FIELD_LABELS[key] ?? 'Поле картки';
}

export function cardValueLabel(key: string, value: string | null | undefined): string {
  if (!value) return NOT_AVAILABLE;
  if (key.endsWith('Applicability')
      || key === 'evacuationPlanStatus'
      || key === 'evacuationEtaStatus'
      || key === 'reconstructionJointReviewStatus') {
    return CARD_VALUE_LABELS[value] ?? 'Не визначено';
  }
  return value;
}

export function sideLabel(side: string | null | undefined): string {
  return labelOf(SIDE_LABELS, side, 'Сторона передачі');
}