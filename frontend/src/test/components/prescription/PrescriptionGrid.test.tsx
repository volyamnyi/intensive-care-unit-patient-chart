import { describe, it, expect, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ThemeModeProvider } from '../../../styles/ThemeContext';
import PrescriptionGrid from '../../../components/prescription/PrescriptionGrid';
import type { PrescriptionItem, PrescriptionDayPart } from '../../../types/medication';

const mockItems: PrescriptionItem[] = [
  {
    id: 'item-1',
    listId: 'list-1',
    medicineName: 'Dopamine',
    medicineMethod: 'IV',
    regime: 'stat',
    status: 'Active',
    sortOrder: 0,
    medicineAtcCode: null,
    dayParts: [
      {
        id: 'dp-1',
        dayId: 'day-1',
        itemId: 'item-1',
        period: 'morning',
        dose: '5mg',
        isPlanned: true,
        isPlannedFinished: false,
        isCompleted: false,
        isCompletedFinished: false,
        dayDate: '2026-07-29',
        doctorName: null,
        nurseName: null,
      } as PrescriptionDayPart,
    ],
  },
];

function renderGrid(props: Partial<React.ComponentProps<typeof PrescriptionGrid>> = {}) {
  return render(
    <ThemeModeProvider>
      <PrescriptionGrid
        items={props.items ?? mockItems}
        canEdit={props.canEdit ?? true}
        isDoctor={props.isDoctor ?? true}
        isNurse={props.isNurse ?? false}
        onPlan={props.onPlan ?? vi.fn()}
        onCancelMedication={props.onCancelMedication ?? vi.fn()}
        onRestoreToPlanned={props.onRestoreToPlanned ?? vi.fn()}
        onCancelAssignment={props.onCancelAssignment ?? vi.fn()}
        onExecute={props.onExecute}
        onAddItem={props.onAddItem ?? vi.fn()}
        onRemoveItem={props.onRemoveItem ?? vi.fn()}
        onSearchMedicine={props.onSearchMedicine ?? vi.fn().mockResolvedValue([])}
        loading={props.loading}
      />
    </ThemeModeProvider>
  );
}

describe('PrescriptionGrid', () => {
  it('renders medicine name', () => {
    renderGrid();
    expect(screen.getByText('Dopamine')).toBeInTheDocument();
  });

  it('renders dose cell', () => {
    renderGrid();
    expect(screen.getByText('5mg')).toBeInTheDocument();
  });

  it('renders add medicine input', () => {
    renderGrid();
    expect(screen.getByPlaceholderText('Препарат')).toBeInTheDocument();
  });

  it('renders in loading state', () => {
    renderGrid({ loading: true });
    expect(document.querySelector('.animate-spin')).toBeInTheDocument();
  });
});

/**
 * #467: the second-nurse confirmation is asked for ONLY for MIS medicine
 * category 7 (and for an unknown category - fail closed). Every other known
 * category executes with a single nurse.
 */
describe('PrescriptionGrid — second-nurse gating (#467)', () => {
  /** Local calendar date (the grid works with naive-local dates). */
  function localToday(): string {
    const d = new Date();
    return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
  }

  function itemsWithCategory(medicineCategoryId: number | null | undefined): PrescriptionItem[] {
    return [{
      id: 'item-cat',
      listId: 'list-1',
      medicineName: 'Dopamine',
      medicineMethod: 'IV',
      regime: 'stat',
      status: 'Active',
      sortOrder: 0,
      medicineAtcCode: null,
      medicineCategoryId,
      dayParts: [
        {
          id: 'dp-cat',
          dayId: 'day-1',
          itemId: 'item-cat',
          period: 'morning',
          dose: '5mg',
          isPlanned: true,
          isPlannedFinished: false,
          isCompleted: false,
          isCompletedFinished: false,
          dayDate: localToday(),
          doctorName: null,
          nurseName: null,
        } as PrescriptionDayPart,
      ],
    }];
  }

  function renderNurseGrid(items: PrescriptionItem[], onExecute: GridExecute) {
    return render(
      <ThemeModeProvider>
        <PrescriptionGrid
          items={items}
          canEdit
          isDoctor={false}
          isNurse
          onPlan={vi.fn()}
          onCancelMedication={vi.fn()}
          onRestoreToPlanned={vi.fn()}
          onCancelAssignment={vi.fn()}
          onExecute={onExecute}
          onAddItem={vi.fn()}
          onRemoveItem={vi.fn()}
          onSearchMedicine={vi.fn().mockResolvedValue([])}
        />
      </ThemeModeProvider>
    );
  }

  type GridExecute = NonNullable<React.ComponentProps<typeof PrescriptionGrid>['onExecute']>;

  async function openExecutePopover() {
    await userEvent.click(screen.getByText('5mg'));
    return screen.findByRole('button', { name: /Продовжити|Виконати/ });
  }

  it('asks for the second nurse when the medicine category is 7', async () => {
    const onExecute = vi.fn().mockResolvedValue(undefined);
    renderNurseGrid(itemsWithCategory(7), onExecute);

    const cta = await openExecutePopover();
    expect(cta).toHaveTextContent('Продовжити');
    await userEvent.click(cta);

    expect(await screen.findByText('2-факторна авторизація')).toBeInTheDocument();
    expect(screen.getByRole('dialog')).toHaveTextContent('Dopamine');
    expect(screen.getByRole('dialog')).toHaveTextContent('Спосіб введенняIV');
    expect(screen.getByPlaceholderText('Логін другої особи')).toBeInTheDocument();
    expect(onExecute).not.toHaveBeenCalled();
  });

  it('warns in the row and execution popover when a historical method is missing', async () => {
    const items = itemsWithCategory(5);
    items[0].medicineMethod = '';
    renderNurseGrid(items, vi.fn());
    await openExecutePopover();
    expect(screen.getAllByText('Спосіб введення не вказано')).toHaveLength(2);
  });

  it('executes with a single nurse when the medicine category is not 7', async () => {
    const onExecute = vi.fn().mockResolvedValue(undefined);
    renderNurseGrid(itemsWithCategory(5), onExecute);

    const cta = await openExecutePopover();
    expect(cta).toHaveTextContent('Виконати');
    expect(screen.getAllByText('Спосіб введення')).toHaveLength(2);
    expect(screen.getAllByText('IV')).toHaveLength(2);
    await userEvent.click(cta);

    await waitFor(() => expect(onExecute).toHaveBeenCalledTimes(1));
    const [dayPartId, actualDose, login, password] = onExecute.mock.calls[0];
    expect(dayPartId).toBe('dp-cat');
    expect(actualDose).toBe('5mg');
    expect(login).toBe('');
    expect(password).toBe('');
    expect(screen.queryByText('2-факторна авторизація')).not.toBeInTheDocument();
  });

  it('fails closed and asks for the second nurse when the category is unknown', async () => {
    const onExecute = vi.fn().mockResolvedValue(undefined);
    renderNurseGrid(itemsWithCategory(null), onExecute);

    const cta = await openExecutePopover();
    expect(cta).toHaveTextContent('Продовжити');
    await userEvent.click(cta);

    expect(await screen.findByText('2-факторна авторизація')).toBeInTheDocument();
    expect(onExecute).not.toHaveBeenCalled();
  });

  it('fails closed and asks for the second nurse for a non-positive category', async () => {
    const onExecute = vi.fn().mockResolvedValue(undefined);
    renderNurseGrid(itemsWithCategory(0), onExecute);

    const cta = await openExecutePopover();
    expect(cta).toHaveTextContent('Продовжити');
    await userEvent.click(cta);

    expect(await screen.findByText('2-факторна авторизація')).toBeInTheDocument();
    expect(onExecute).not.toHaveBeenCalled();
  });

  it('shows a failed single-nurse execution in the popover', async () => {
    const onExecute = vi.fn().mockRejectedValue({ response: { data: { message: 'Дозу вже виконано' } } });
    renderNurseGrid(itemsWithCategory(5), onExecute);

    const cta = await openExecutePopover();
    await userEvent.click(cta);

    expect(await screen.findByText('Дозу вже виконано')).toBeInTheDocument();
    expect(screen.queryByText('2-факторна авторизація')).not.toBeInTheDocument();
  });
});
