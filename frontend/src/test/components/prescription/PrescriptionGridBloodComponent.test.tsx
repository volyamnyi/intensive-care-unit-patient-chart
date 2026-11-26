import { describe, it, expect, vi } from 'vitest';
import { render } from '@testing-library/react';
import { ThemeModeProvider } from '../../../styles/ThemeContext';
import PrescriptionGrid from '../../../components/prescription/PrescriptionGrid';
import type { PrescriptionItem } from '../../../types/medication';
import { BLOOD_COMPONENTS_MEDICINE_PACKAGE, BLOOD_COMPONENT_ROW_CLASS } from '../../../lib/bloodComponents';

function renderGrid(items: PrescriptionItem[]) {
  return render(
    <ThemeModeProvider>
      <PrescriptionGrid
        items={items}
        canEdit
        isDoctor
        isNurse={false}
        onPlan={vi.fn()}
        onCancelMedication={vi.fn()}
        onRestoreToPlanned={vi.fn()}
        onCancelAssignment={vi.fn()}
        onAddItem={vi.fn()}
        onRemoveItem={vi.fn()}
        onSearchMedicine={vi.fn().mockResolvedValue([])}
      />
    </ThemeModeProvider>,
  );
}

describe('PrescriptionGrid — passes medicinePackageName through to the row (#474/#475)', () => {
  const base: PrescriptionItem = {
    id: 'item-1', listId: 'list-1', medicineName: 'X', medicineMethod: 'IV', regime: '',
    status: 'Active', sortOrder: 0, medicineAtcCode: null, dayParts: [],
  };

  it('a blood-component item produces a blood-component row', () => {
    const { container } = renderGrid([{ ...base, medicinePackageName: BLOOD_COMPONENTS_MEDICINE_PACKAGE }]);
    const tr = container.querySelector('tbody tr')!;
    expect(tr).toHaveClass(BLOOD_COMPONENT_ROW_CLASS);
    expect(tr).toHaveAttribute('data-blood-component', 'true');
  });

  it('a non-matching / missing medicinePackageName does not', () => {
    const { container } = renderGrid([{ ...base, medicinePackageName: 'Other' }]);
    expect(container.querySelector('tbody tr')!).not.toHaveClass(BLOOD_COMPONENT_ROW_CLASS);
  });
});
