import { describe, it, expect } from 'vitest';
import { requiresSecondNurse, SECOND_NURSE_CATEGORY_ID } from '../../lib/secondNurse';

/**
 * UX mirror of the server-owned rule (#467). The server stays the authority;
 * these assertions pin the client-side behaviour that decides whether the
 * second-nurse dialog is shown.
 */
describe('requiresSecondNurse (#467 UX mirror)', () => {
  it('requires the second nurse for MIS medicine category 7', () => {
    expect(SECOND_NURSE_CATEGORY_ID).toBe(7);
    expect(requiresSecondNurse(7)).toBe(true);
  });

  it('does not require the second nurse for any other known category', () => {
    [1, 2, 3, 4, 5, 6, 8, 9, 12, 42].forEach((category) => {
      expect(requiresSecondNurse(category)).toBe(false);
    });
  });

  it('fails closed for an unknown category (null / missing)', () => {
    expect(requiresSecondNurse(null)).toBe(true);
    expect(requiresSecondNurse(undefined)).toBe(true);
  });

  it('fails closed for a non-positive category sentinel', () => {
    expect(requiresSecondNurse(0)).toBe(true);
    expect(requiresSecondNurse(-1)).toBe(true);
  });
});
