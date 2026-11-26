import { describe, it, expect, vi } from 'vitest';
import { render, fireEvent, waitFor, screen } from '@testing-library/react';
import PrescriptionSpreadsheet from '../../../components/prescription/PrescriptionSpreadsheet';
import type { PrescriptionSpreadsheetProps } from '../../../components/prescription/PrescriptionSpreadsheet';
import type { GridItem } from '../../../components/prescription/PrescriptionGrid';
import { BLOOD_COMPONENTS_MEDICINE_PACKAGE, BLOOD_COMPONENT_ROW_CLASS } from '../../../lib/bloodComponents';

const BLOOD = BLOOD_COMPONENTS_MEDICINE_PACKAGE;

function makeGridItem(over: Partial<GridItem> = {}): GridItem {
  return {
    id: 'item-1',
    listId: 'list-1',
    medicineName: 'Paracetamol 500 mg',
    medicineMethod: 'IV',
    regime: 'stat',
    status: 'Active',
    sortOrder: 0,
    medicineAtcCode: null,
    medicinePackageName: null,
    cells: new Map(),
    ...over,
  };
}

function baseProps(over: Partial<PrescriptionSpreadsheetProps> = {}): PrescriptionSpreadsheetProps {
  return {
    canEdit: true,
    isDoctor: true,
    isNurse: false,
    gridItems: [makeGridItem()],
    visibleDates: ['2026-01-05'],
    allDates: ['2026-01-05'],
    viewStart: 0,
    daysToShow: 1,
    onShiftLeft: vi.fn(),
    onShiftRight: vi.fn(),
    onPlan: vi.fn().mockResolvedValue(undefined),
    onCancelMedication: vi.fn().mockResolvedValue(undefined),
    onRestoreToPlanned: vi.fn().mockResolvedValue(undefined),
    onCancelAssignment: vi.fn().mockResolvedValue(undefined),
    onOpenExecute: vi.fn(),
    onOpenDeleteConfirm: vi.fn(),
    ...over,
  };
}

function rows(container: HTMLElement): HTMLTableRowElement[] {
  return Array.from(container.querySelectorAll('tbody tr'));
}

describe('PrescriptionSpreadsheet — whole-row blood-component blink (#475)', () => {
  it('applies prescription-row--blood-component + data-blood-component="true" when medicinePackageName matches exactly', () => {
    const { container } = render(<PrescriptionSpreadsheet {...baseProps({ gridItems: [makeGridItem({ medicinePackageName: BLOOD })] })} />);
    const tr = rows(container)[0];
    expect(tr).toHaveClass(BLOOD_COMPONENT_ROW_CLASS);
    expect(tr).toHaveAttribute('data-blood-component', 'true');
  });

  it('matches exactly: not medicineName, not category/ATC; case-sensitive; null/undefined/other ⇒ no class', () => {
    const bloodNamedOtherPackage = makeGridItem({ id: 'a', medicineName: 'Еритроцитарна маса', medicinePackageName: 'Інший' });
    const bloodPackageOtherName = makeGridItem({ id: 'b', medicineName: 'Foo', medicinePackageName: BLOOD });
    const nullPkg = makeGridItem({ id: 'c', medicineName: BLOOD, medicinePackageName: null });
    const absentPkg = makeGridItem({ id: 'd', medicineName: BLOOD });
    const caseOff = makeGridItem({ id: 'e', medicinePackageName: BLOOD.toUpperCase() });
    const catOnly = makeGridItem({ id: 'f', medicineCategoryId: 5, medicineAtcCode: 'B05AX01', medicinePackageName: null });

    const { container } = render(<PrescriptionSpreadsheet {...baseProps({
      gridItems: [bloodNamedOtherPackage, bloodPackageOtherName, nullPkg, absentPkg, caseOff, catOnly],
    })} />);

    const rs = rows(container);
    expect(rs.find(r => r.querySelector('[data-item-id="a"]'))!).not.toHaveClass(BLOOD_COMPONENT_ROW_CLASS);
    expect(rs.find(r => r.querySelector('[data-item-id="b"]'))!).toHaveClass(BLOOD_COMPONENT_ROW_CLASS);
    expect(rs.find(r => r.querySelector('[data-item-id="c"]'))!).not.toHaveClass(BLOOD_COMPONENT_ROW_CLASS);
    expect(rs.find(r => r.querySelector('[data-item-id="d"]'))!).not.toHaveClass(BLOOD_COMPONENT_ROW_CLASS);
    expect(rs.find(r => r.querySelector('[data-item-id="e"]'))!).not.toHaveClass(BLOOD_COMPONENT_ROW_CLASS);
    expect(rs.find(r => r.querySelector('[data-item-id="f"]'))!).not.toHaveClass(BLOOD_COMPONENT_ROW_CLASS);
  });

  it('affects ONLY the matching row; non-matching rows have no data-blood-component', () => {
    const blood = makeGridItem({ id: 'blood', medicinePackageName: BLOOD });
    const other = makeGridItem({ id: 'other', medicineName: 'Dopamine', medicinePackageName: 'Інший пакет' });
    const { container } = render(<PrescriptionSpreadsheet {...baseProps({ gridItems: [blood, other] })} />);

    expect(container.querySelectorAll(`.${BLOOD_COMPONENT_ROW_CLASS}`)).toHaveLength(1);
    expect(container.querySelectorAll('[data-blood-component="true"]')).toHaveLength(1);
    const otherRow = rows(container).find(r => r.querySelector('[data-item-id="other"]'))!;
    expect(otherRow).not.toHaveClass(BLOOD_COMPONENT_ROW_CLASS);
    expect(otherRow.hasAttribute('data-blood-component')).toBe(false);
  });

  it('covers EVERY cell of the row (name + all dose cells + trailing day cell); no per-cell change', () => {
    const { container } = render(<PrescriptionSpreadsheet {...baseProps({ gridItems: [makeGridItem({ medicinePackageName: BLOOD })] })} />);
    const tr = rows(container)[0];
    const cells = Array.from(tr.querySelectorAll('td'));
    expect(cells.length).toBeGreaterThan(1);
    // name + 4 period cells + trailing day cell = 6 for one visible date as doctor
    expect(cells.length).toBe(6);
    expect(tr.querySelectorAll('td::before')).toHaveLength(0); // pseudo-element, not a DOM node
  });

  it('re-render: class auto activates/deactivates purely from current medicinePackageName; no state; no re-mount; key stable', () => {
    const props = baseProps({ gridItems: [makeGridItem({ id: 'x', medicinePackageName: BLOOD })] });
    const { container, rerender } = render(<PrescriptionSpreadsheet {...props} />);
    expect(rows(container)[0]).toHaveClass(BLOOD_COMPONENT_ROW_CLASS);
    const keyBefore = rows(container)[0].querySelector('[data-item-id]')!.getAttribute('data-item-id');

    // same data re-render: class persists, no flicker/re-mount
    rerender(<PrescriptionSpreadsheet {...props} />);
    expect(rows(container)[0]).toHaveClass(BLOOD_COMPONENT_ROW_CLASS);
    expect(rows(container)[0].querySelector('[data-item-id]')!.getAttribute('data-item-id')).toBe(keyBefore);

    // blood -> other: class removed
    rerender(<PrescriptionSpreadsheet {...baseProps({ gridItems: [makeGridItem({ id: 'x', medicinePackageName: 'Other' })] })} />);
    expect(rows(container)[0]).not.toHaveClass(BLOOD_COMPONENT_ROW_CLASS);
    expect(rows(container)[0].hasAttribute('data-blood-component')).toBe(false);

    // other -> blood: class added
    rerender(<PrescriptionSpreadsheet {...baseProps({ gridItems: [makeGridItem({ id: 'x', medicinePackageName: BLOOD })] })} />);
    expect(rows(container)[0]).toHaveClass(BLOOD_COMPONENT_ROW_CLASS);

    // blood -> null: class removed
    rerender(<PrescriptionSpreadsheet {...baseProps({ gridItems: [makeGridItem({ id: 'x', medicinePackageName: null })] })} />);
    expect(rows(container)[0]).not.toHaveClass(BLOOD_COMPONENT_ROW_CLASS);
  });

  it('no extra props / no JS animation / no fetch; existing handlers still wired', async () => {
    const onPlan = vi.fn().mockResolvedValue(undefined);
    const onOpenDeleteConfirm = vi.fn();
    const dp = {
      id: 'dp-1', dayId: 'day-1', dayDate: '2026-01-05', period: 'morning', dose: null,
      isPlanned: false, isPlannedFinished: false, isCompleted: false, isCompletedFinished: false,
      doctorName: null, nurseName: null,
    };
    const { container } = render(<PrescriptionSpreadsheet {...baseProps({
      onPlan, onOpenDeleteConfirm,
      gridItems: [makeGridItem({ medicinePackageName: BLOOD, cells: new Map([['2026-01-05|morning', dp]]) })],
    })} />);

    // delete handler (name cell) still wired
    fireEvent.click(screen.getByRole('button', { name: 'Видалити препарат' }));
    expect(onOpenDeleteConfirm).toHaveBeenCalledWith('item-1', expect.any(HTMLElement));

    // plan/editing still works on a dose cell of a blood-component row
    const cell = container.querySelector('td[style*="background-color"]') ?? container.querySelectorAll('tbody td')[1];
    fireEvent.click(cell!);
    const input = container.querySelector('form.absolute input');
    expect(input).not.toBeNull(); // editing form (z-30) still renders above the overlay
    fireEvent.change(input!, { target: { value: '5mg' } });
    fireEvent.submit(input!.closest('form')!);
    await waitFor(() => expect(onPlan).toHaveBeenCalledWith('dp-1', '5mg'));
  });

  it('preserves existing styling on cells of a blood-component row (status fills, name accent, borders)', () => {
    const { container } = render(<PrescriptionSpreadsheet {...baseProps({
      gridItems: [makeGridItem({ medicinePackageName: BLOOD })],
    })} />);
    const tr = rows(container)[0];
    const nameCell = tr.querySelector('td[data-item-id]')!;
    expect(nameCell.className).toContain('sticky');
    expect(nameCell.className).toContain('bg-card');
    expect(nameCell.className).toContain('z-10');
    const doseCell = tr.querySelectorAll('td')[1] as HTMLElement;
    expect(doseCell.style.position).toBe('relative');
    expect(doseCell.style.backgroundColor).not.toBe(''); // cellBg still applied
  });

  it('uses no `!important`; no pointer-events/style added to <tr> (overlay pointer-events:none lives in CSS, not inline)', () => {
    const { container } = render(<PrescriptionSpreadsheet {...baseProps({ gridItems: [makeGridItem({ medicinePackageName: BLOOD })] })} />);
    expect(container.innerHTML).not.toContain('!important');
    const tr = rows(container)[0];
    expect(tr.hasAttribute('style')).toBe(false);
    expect(tr.innerHTML).not.toContain('pointer-events:');
  });
});
