import { describe, expect, it } from 'vitest';
import { HANDOVER_STATUS_LABELS, handoverStatusLabel } from './handoverStatus';

describe('handoverStatusLabel', () => {
  it('localizes every wire status and never leaks a raw code', () => {
    expect(handoverStatusLabel('DRAFT')).toBe('Чернетка');
    expect(handoverStatusLabel('READY_TO_SUBMIT')).toBe('Готова до здачі');
    expect(handoverStatusLabel('AWAITING_ACCEPTANCE')).toBe('Очікує прийняття');
    expect(handoverStatusLabel('RETURNED')).toBe('Повернута');
    expect(handoverStatusLabel('COMPLETED')).toBe('Прийнята');
    expect(Object.keys(HANDOVER_STATUS_LABELS)).toHaveLength(5);
    for (const [code, label] of Object.entries(HANDOVER_STATUS_LABELS)) {
      expect(label).not.toBe(code);
    }
  });

  it('falls back explicitly for unknown or absent status', () => {
    expect(handoverStatusLabel('SOMETHING_NEW')).toBe('Невідомий статус (SOMETHING_NEW)');
    expect(handoverStatusLabel(null)).toBe('Невідомий статус');
    expect(handoverStatusLabel('')).toBe('Невідомий статус');
  });
});