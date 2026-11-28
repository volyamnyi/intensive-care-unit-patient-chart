/** Wire codes stay English; only presentation is Ukrainian. */
export const HANDOVER_STATUS_LABELS: Record<string, string> = {
  DRAFT: 'Чернетка',
  READY_TO_SUBMIT: 'Готова до здачі',
  AWAITING_ACCEPTANCE: 'Очікує прийняття',
  RETURNED: 'Повернута',
  COMPLETED: 'Прийнята',
};

export function handoverStatusLabel(status: string | null | undefined): string {
  if (!status) return 'Невідомий статус';
  return HANDOVER_STATUS_LABELS[status] ?? `Невідомий статус (${status})`;
}