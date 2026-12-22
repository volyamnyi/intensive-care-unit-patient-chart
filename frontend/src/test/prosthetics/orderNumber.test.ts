import { describe, expect, it } from 'vitest';
import { documentNumber, localNumber, matchedNumber } from '@/prosthetics/orderNumber';

describe('prosthetics order numbers', () => {
  const order = { patientId: '123', orderNumber: 'MIS-123-45' };
  it('never substitutes an internal key or another document', () => {
    expect(localNumber(order)).toBeNull();
    expect(matchedNumber(order, [
      { patientId: 123, documentId: 44, orderNumber: 'wrong' },
      { patientId: 321, documentId: 45, orderNumber: 'wrong' },
    ])).toBeNull();
  });

  it('keeps the supplied number, including spaces, and repairs only known prefixes', () => {
    expect(documentNumber({ documentTemplateId: 120, orderNumber: 'ПВ-26-123 - 40' })).toBe('ПВ-26-123 - 40');
    expect(documentNumber({ documentTemplateId: 121, orderNumber: '??-26-123-40' })).toBe('ПН-26-123-40');
    expect(documentNumber({ orderNumber: '??-26-123-40' })).toBeNull();
    expect(localNumber({ ...order, misOrderNumber: 'ПВ-26-123-40' })).toBe('ПВ-26-123-40');
  });
});
