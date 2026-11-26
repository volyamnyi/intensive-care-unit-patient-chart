import { describe, it, expect } from 'vitest';
import {
  BLOOD_COMPONENTS_MEDICINE_PACKAGE,
  BLOOD_COMPONENT_ROW_CLASS,
  isBloodComponentMedicine,
} from './bloodComponents';
import type { PrescriptionItem } from '../types/medication';

const BLOOD = BLOOD_COMPONENTS_MEDICINE_PACKAGE;

describe('BLOOD_COMPONENTS_MEDICINE_PACKAGE', () => {
  it('is exactly the MIS package «Компоненти та препарати крові»', () => {
    expect(BLOOD_COMPONENTS_MEDICINE_PACKAGE).toBe('Компоненти та препарати крові');
  });

  it('uses the documented single dedicated row class', () => {
    expect(BLOOD_COMPONENT_ROW_CLASS).toBe('prescription-row--blood-component');
  });
});

describe('isBloodComponentMedicine', () => {
  it('is true iff medicinePackageName is exactly the blood-component package', () => {
    expect(isBloodComponentMedicine({ medicinePackageName: BLOOD })).toBe(true);
  });

  it('accepts a partial PrescriptionItem', () => {
    const item: Partial<PrescriptionItem> = { medicinePackageName: BLOOD };
    expect(isBloodComponentMedicine(item)).toBe(true);
  });

  it('false for null / undefined / empty string', () => {
    expect(isBloodComponentMedicine({ medicinePackageName: null })).toBe(false);
    expect(isBloodComponentMedicine({ medicinePackageName: undefined })).toBe(false);
    expect(isBloodComponentMedicine({ medicinePackageName: '' })).toBe(false);
    expect(isBloodComponentMedicine({})).toBe(false);
    expect(isBloodComponentMedicine(null)).toBe(false);
    expect(isBloodComponentMedicine(undefined)).toBe(false);
  });

  it('false for any other package', () => {
    expect(isBloodComponentMedicine({ medicinePackageName: 'Інший пакет' })).toBe(false);
    expect(isBloodComponentMedicine({ medicinePackageName: 'Компоненти та препарати крові ' })).toBe(false);
    expect(isBloodComponentMedicine({ medicinePackageName: ' Компоненти та препарати крові' })).toBe(false);
    expect(isBloodComponentMedicine({ medicinePackageName: 'компоненти та препарати крові' })).toBe(false);
    expect(isBloodComponentMedicine({ medicinePackageName: 'КОМПОНЕНТИ ТА ПРЕПАРАТИ КРОВІ' })).toBe(false);
  });

  it('is case-sensitive', () => {
    expect(isBloodComponentMedicine({ medicinePackageName: BLOOD.toUpperCase() })).toBe(false);
    expect(isBloodComponentMedicine({ medicinePackageName: BLOOD.toLowerCase() })).toBe(false);
  });

  it('does NOT check medicineName (a blood drug name with another package is false)', () => {
    // A drug named «Еритроцитарна маса» whose package is NOT the blood-component package ⇒ false.
    expect(isBloodComponentMedicine({
      medicineName: 'Еритроцитарна маса',
      medicinePackageName: 'Інший пакет',
    } as Partial<PrescriptionItem>)).toBe(false);
    // A non-blood name whose package IS the blood-component package ⇒ true.
    expect(isBloodComponentMedicine({
      medicineName: 'Paracetamol 500 mg',
      medicinePackageName: BLOOD,
    } as Partial<PrescriptionItem>)).toBe(true);
  });

  it('does NOT derive membership from medicineCategoryId / ATC / itemKindCode', () => {
    expect(isBloodComponentMedicine({ medicineCategoryId: 5 } as Partial<PrescriptionItem>)).toBe(false);
    expect(isBloodComponentMedicine({ medicineAtcCode: 'B05AX01' } as Partial<PrescriptionItem>)).toBe(false);
    expect(isBloodComponentMedicine({ medicineCategoryId: 5, medicineAtcCode: 'B05AX01' } as Partial<PrescriptionItem>)).toBe(false);
  });

  it('is pure (no mutation, deterministic)', () => {
    const item = { medicinePackageName: BLOOD };
    expect(isBloodComponentMedicine(item)).toBe(isBloodComponentMedicine(item));
    expect(item).toEqual({ medicinePackageName: BLOOD });
  });
});
