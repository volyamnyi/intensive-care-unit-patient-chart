/** Proposed S2 form structure for UX review only; no clinical recommendation engine. */
export type PrototypeSectionId = 'attention' | 'unscheduled' | 'consultations'
  | 'procedures' | 'evacuation' | 'reconstruction' | 'tasks';

interface SectionField {
  key: string;
  label: string;
  options?: readonly { value: string; label: string }[];
  when?: { key: string; value: string };
}

interface SectionDefinition {
  id: PrototypeSectionId;
  title: string;
  fields: readonly SectionField[];
}

const source: SectionField = { key: 'source', label: 'Джерело / посилання або ручне походження' };

export const prototypeClinicalSections: readonly SectionDefinition[] = [
  { id: 'attention', title: 'Особлива увага', fields: [
    { key: 'event', label: 'Що сталося / значущі зміни' },
    { key: 'actions', label: 'Що зроблено щодо ситуації' },
    { key: 'state', label: 'Стан після виконаних дій' },
    { key: 'next', label: 'Подальша дія / посилене спостереження' },
    source,
  ] },
  { id: 'unscheduled', title: 'Позапланові призначення', fields: [
    { key: 'intervention', label: 'Препарат або лікувальний захід' },
    { key: 'reason', label: 'Причина позапланового призначення' },
    { key: 'orderedAt', label: 'Фактичний час призначення або його невідомість' },
    { key: 'executedAt', label: 'Час виконання / не виконано' },
    { key: 'followUp', label: 'Подальший контроль за чинним призначенням' },
    source,
  ] },
  { id: 'consultations', title: 'Консультації та обстеження', fields: [
    { key: 'performed', label: 'Виконане обстеження / консультація' },
    { key: 'result', label: 'Значущий результат і дата' },
    { key: 'planned', label: 'Заплановане на наступну зміну' },
    { key: 'pending', label: 'Очікувані результати / немає очікуваних' },
    { key: 'assignee', label: 'Хто переглядає результат' },
    { key: 'next', label: 'Дія після отримання результату' },
    source,
  ] },
  { id: 'procedures', title: 'Процедури та перев’язки', fields: [
    { key: 'action', label: 'Процедура / перев’язка / огляд рани' },
    { key: 'followUp', label: 'Контроль після втручання' },
    { key: 'deadline', label: 'Строк або умова виконання' },
    { key: 'assignee', label: 'Відповідальна особа / роль' },
    { key: 'reason', label: 'Причина невиконання / виконано' },
    source,
  ] },
  { id: 'evacuation', title: 'Евакуації', fields: [
    { key: 'approval', label: 'Стан погодження евакуації' },
    { key: 'date', label: 'Дата / дата невідома' },
    { key: 'teamArrival', label: 'Очікуваний час бригади / невідомо' },
    { key: 'preparation', label: 'Підготовка пацієнта' },
    { key: 'support', label: 'Супровід і забезпечення' },
    { key: 'unresolved', label: 'Невирішені питання евакуації / немає' },
    { key: 'assignee', label: 'Відповідальний за евакуацію' },
    source,
  ] },
  { id: 'reconstruction', title: 'Реконструктивні втручання та спільний огляд', fields: [
    { key: 'flap', label: 'Опис, локалізація й межі клаптя' },
    { key: 'operationAt', label: 'Час операції / невідомо' },
    { key: 'protocol', label: 'Версія чинного локального протоколу' },
    { key: 'method', label: 'Методика та ознаки моніторингу' },
    { key: 'latest', label: 'Останній результат моніторингу й час' },
    { key: 'changes', label: 'Зміни реконструктивного стану за зміну' },
    { key: 'frequency', label: 'Фактичне призначення / частота контролю' },
    { key: 'deviation', label: 'Обґрунтоване відхилення від протоколу / немає' },
    { key: 'jointReview', label: 'Спільний огляд', options: [
      { value: 'done', label: 'Проведено' },
      { value: 'not_done', label: 'Не проведено — невирішене питання' },
    ] },
    { key: 'jointAt', label: 'Фактичні дата й час спільного огляду', when: { key: 'jointReview', value: 'done' } },
    { key: 'participants', label: 'Учасники огляду / хірург за потреби', when: { key: 'jointReview', value: 'done' } },
    { key: 'jointResult', label: 'Результат спільного огляду', when: { key: 'jointReview', value: 'done' } },
    { key: 'jointReason', label: 'Причина відсутності спільного огляду', when: { key: 'jointReview', value: 'not_done' } },
    source,
  ] },
  { id: 'tasks', title: 'Невиконані завдання', fields: [
    { key: 'action', label: 'Дія завдання' },
    { key: 'deadline', label: 'Строк або умова завдання' },
    { key: 'assignee', label: 'Виконавець / відповідальна роль' },
    { key: 'risks', label: 'Особливості та ризики / немає' },
    { key: 'reason', label: 'Причина невиконання / очікування' },
    { key: 'status', label: 'Статус завдання у знімку', options: [
      { value: 'planned', label: 'Заплановано' },
      { value: 'in_progress', label: 'У роботі' },
      { value: 'completed', label: 'Виконано' },
      { value: 'cancelled', label: 'Скасовано' },
    ] },
    { key: 'cancellationReason', label: 'Причина скасування', when: { key: 'status', value: 'cancelled' } },
    source,
  ] },
];

export interface PrototypeSection {
  mode: 'included' | 'none';
  absenceReason: string;
  values: Record<string, string>;
}
export type PrototypeSections = Record<PrototypeSectionId, PrototypeSection>;

export function createPrototypeSections(): PrototypeSections {
  return Object.fromEntries(prototypeClinicalSections.map(section => [section.id, {
    mode: section.id === 'tasks' ? 'included' : 'none',
    absenceReason: 'Не застосовується у синтетичному прикладі.',
    values: section.id === 'tasks' ? {
      action: 'Уточнити відповідального під час UX-рев’ю (демо).',
      deadline: 'Умову виконання уточнюють учасники демосценарію.',
      assignee: 'Демонстраційна роль; не призначений користувач системи.',
      risks: 'Не застосовується у синтетичному прикладі.',
      reason: 'Очікує обговорення під час UX-рев’ю.',
      status: 'planned',
      source: 'Ручний синтетичний запис; не клінічне завдання.',
    } : {},
  }])) as PrototypeSections;
}

export function visibleSectionFields(sectionId: PrototypeSectionId, data: PrototypeSection) {
  return prototypeClinicalSections.find(section => section.id === sectionId)!.fields
    .filter(field => !field.when || data.values[field.when.key] === field.when.value);
}

export function clinicalSectionProblems(sections: PrototypeSections): string[] {
  return prototypeClinicalSections.flatMap(section => {
    const data = sections[section.id];
    if (data.mode === 'none') {
      return data.absenceReason.trim() ? [] : [`${section.title}: причина відсутності / незастосовності`];
    }
    return visibleSectionFields(section.id, data)
      .filter(field => !data.values[field.key]?.trim()
        || (field.options && !field.options.some(option => option.value === data.values[field.key])))
      .map(field => `${section.title}: ${field.label}`);
  });
}
