import { useState } from 'react';
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ThemeModeProvider } from '../../../styles/ThemeContext';
import PrescriptionGrid from '../../../components/prescription/PrescriptionGrid';
import type { PrescriptionItem, PrescriptionDayPart } from '../../../types/medication';

type GridProps = React.ComponentProps<typeof PrescriptionGrid>;

function makeDayPart(over: Partial<PrescriptionDayPart> = {}): PrescriptionDayPart {
  return {
    id: `dp-${Math.random().toString(36).slice(2)}`,
    dayId: 'day-1',
    dayDate: new Date().toISOString().slice(0, 10),
    period: 'morning',
    dose: '5mg',
    isPlanned: false,
    isPlannedFinished: false,
    isCompleted: false,
    isCompletedFinished: false,
    doctorName: null,
    nurseName: null,
    ...over,
  };
}

function makeItem(dayParts: PrescriptionDayPart[] = []): PrescriptionItem {
  return {
    id: 'item-1',
    listId: 'list-1',
    medicineName: 'Dopamine',
    medicineMethod: 'IV',
    regime: 'stat',
    status: 'Active',
    sortOrder: 0,
    medicineAtcCode: null,
    dayParts,
  };
}

const defaultItems: PrescriptionItem[] = [makeItem([makeDayPart()])];

function renderGrid(props: Partial<GridProps> = {}) {
  return render(
    <ThemeModeProvider>
      <PrescriptionGrid
        items={props.items ?? defaultItems}
        canEdit={props.canEdit ?? true}
        isDoctor={props.isDoctor ?? true}
        isNurse={props.isNurse ?? false}
        onPlan={props.onPlan ?? vi.fn()}
        onCancelMedication={props.onCancelMedication ?? vi.fn()}
        onRestoreToPlanned={props.onRestoreToPlanned ?? vi.fn()}
        onAddDay={props.onAddDay}
        onRemoveDay={props.onRemoveDay ?? vi.fn()}
        onCancelAssignment={props.onCancelAssignment ?? vi.fn()}
        onAddItem={props.onAddItem ?? vi.fn()}
        onRemoveItem={props.onRemoveItem ?? vi.fn()}
        onSearchMedicine={props.onSearchMedicine ?? vi.fn().mockResolvedValue([])}
        loading={props.loading}
        interactions={props.interactions}
        canCorrectActualTime={props.canCorrectActualTime}
        onActualTimeUpdated={props.onActualTimeUpdated}
      />
    </ThemeModeProvider>
  );
}

// The first dose-bearing cell of the item row (first visible date, morning slot).
async function firstDayCell(): Promise<HTMLElement> {
  const row = (await screen.findByText('Dopamine')).closest('tr');
  expect(row).not.toBeNull();
  const cells = row!.querySelectorAll('td');
  // cells[0] is the sticky anchor column; cells[1] is the morning cell of date 1
  return cells[1] as HTMLElement;
}

describe('PrescriptionSpreadsheet — date navigation and interactions', () => {
  it('names each direction and disables both for a single date', () => {
    renderGrid();
    expect(screen.getByRole('button', { name: 'Попередні дні призначень' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Наступні дні призначень' })).toBeDisabled();
  });

  it.each(['2026-03-29', '2026-10-25'])('marks both inclusive dates across the Kyiv clock change on %s', start => {
    const dates = [0, 1, 2].map(i => new Date(Date.parse(start) + i * 86400000).toISOString().slice(0, 10));
    const { container } = renderGrid({
      items: [makeItem(dates.map(dayDate => makeDayPart({ dayDate, id: dayDate, isPlanned: true })))],
      interactions: {
        missingAtc: null,
        warnings: [{ itemId: 'item-1', nameUk: 'Dopamine', interactions: [{
          otherItemId: 'item-2', otherNameUk: 'Other', severity: 'high',
          interactionText: 'Warning', overlapStart: start, overlapEnd: dates[1], interactionIds: ['pair'],
        }] }],
      },
    });
    const cells = container.querySelectorAll('td[data-interaction-warn="true"]');
    expect(cells).toHaveLength(2);
    for (const cell of cells) expect(cell).toHaveAttribute('data-interaction-severity', 'high');
  });
});

describe('PrescriptionSpreadsheet — per-item day actions', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('renders the «Видалити день» row button for a doctor', () => {
    renderGrid({ onAddDay: vi.fn(), onRemoveDay: vi.fn() });
    expect(screen.getAllByRole('button', { name: 'Видалити день' })).toHaveLength(1);
  });

  it('does not render the «Видалити день» row button for a nurse', () => {
    renderGrid({ isNurse: true, isDoctor: false, onAddDay: vi.fn(), onRemoveDay: vi.fn() });
    expect(screen.queryAllByRole('button', { name: 'Видалити день' })).toHaveLength(0);
  });

  it('clicking «−» calls onRemoveDay(itemId, lastDayId) with the max-date day', async () => {
    const onRemoveDay = vi.fn().mockResolvedValue(undefined);
    const today = new Date().toISOString().slice(0, 10);
    const mk = (id: string, dayId: string, dayDate: string): PrescriptionDayPart => ({
      ...makeDayPart({ id }),
      dayId,
      dayDate,
    });
    renderGrid({
      items: [makeItem([
        mk('dp-early', 'day-early', '2026-01-01'),
        mk('dp-late', 'day-late', '2026-02-01'),
        mk('dp-today', 'day-today', today),
      ])],
      onRemoveDay,
    });
    await userEvent.click(screen.getAllByRole('button', { name: 'Видалити день' })[0]);
    await waitFor(() => expect(onRemoveDay).toHaveBeenCalledTimes(1));
    expect(onRemoveDay).toHaveBeenCalledWith('item-1', 'day-today');
  });

  it('«−» is disabled when the row has a single day', () => {
    renderGrid({ onAddDay: vi.fn(), onRemoveDay: vi.fn() });
    expect(screen.getByRole('button', { name: 'Видалити день' })).toBeDisabled();
  });

  it('does not render the «Додати день» row button for a nurse', () => {
    renderGrid({ isNurse: true, isDoctor: false, onAddDay: vi.fn() });
    expect(screen.queryAllByRole('button', { name: 'Додати день' })).toHaveLength(0);
  });

  it('clicking «+ День» calls onAddDay(itemId) exactly once', async () => {
    const onAddDay = vi.fn().mockResolvedValue(undefined);
    renderGrid({ onAddDay });
    const btn = screen.getAllByRole('button', { name: 'Додати день' })[0];
    await userEvent.click(btn);
    await waitFor(() => expect(onAddDay).toHaveBeenCalledTimes(1));
    expect(onAddDay).toHaveBeenCalledWith('item-1', 1, defaultItems[0].dayParts![0].dayDate);
  });

  it('contextmenu on a planned cell opens the menu with «Відмінити це призначення» and triggers onCancelAssignment', async () => {
    const onCancelAssignment = vi.fn().mockResolvedValue(undefined);
    const planned = makeDayPart({ id: 'dp-planned', isPlanned: true, dose: '5mg' });
    renderGrid({ items: [makeItem([planned])], onCancelAssignment });
    const cell = screen.getAllByText('5mg')[0].closest('td');
    expect(cell).not.toBeNull();
    fireEvent.contextMenu(cell!);

    const menu = await screen.findByRole('menu', { name: 'Контекстне меню дня' });
    expect(menu).toBeInTheDocument();

    await userEvent.click(screen.getByRole('menuitem', { name: /Відмінити це призначення/ }));

    await waitFor(() => expect(onCancelAssignment).toHaveBeenCalledTimes(1));
    expect(onCancelAssignment).toHaveBeenCalledWith('dp-planned');
    expect(screen.queryByRole('menu', { name: 'Контекстне меню дня' })).not.toBeInTheDocument();
  });

  it('«Відмінити це призначення» appears for a cancelled cell and triggers onCancelAssignment', async () => {
    const onCancelAssignment = vi.fn().mockResolvedValue(undefined);
    const cancelled = makeDayPart({ id: 'dp-cancelled', isPlanned: true, isPlannedFinished: true, dose: '5mg' });
    renderGrid({ items: [makeItem([cancelled])], onCancelAssignment });
    const cell = screen.getAllByText('✕')[0].closest('td');
    expect(cell).not.toBeNull();
    fireEvent.contextMenu(cell!);

    await userEvent.click(await screen.findByRole('menuitem', { name: /Відмінити це призначення/ }));

    await waitFor(() => expect(onCancelAssignment).toHaveBeenCalledTimes(1));
    expect(onCancelAssignment).toHaveBeenCalledWith('dp-cancelled');
  });

  it('«Відмінити це призначення» is hidden for unplanned and completed cells', async () => {
    const completed = makeDayPart({ id: 'dp-completed', isPlanned: true, isCompleted: true, dose: '5mg' });
    renderGrid({ items: [makeItem([completed])] });
    const completedCell = screen.getAllByText('✓')[0].closest('td');
    fireEvent.contextMenu(completedCell!);
    await screen.findByRole('menu', { name: 'Контекстне меню дня' });
    expect(screen.queryByRole('menuitem', { name: /Відмінити це призначення/ })).not.toBeInTheDocument();
    fireEvent.keyDown(document.body, { key: 'Escape' });
    await waitFor(() => expect(screen.queryByRole('menu', { name: 'Контекстне меню дня' })).not.toBeInTheDocument());

    fireEvent.contextMenu(await firstDayCell());
    await screen.findByRole('menu', { name: 'Контекстне меню дня' });
    expect(screen.queryByRole('menuitem', { name: /Відмінити це призначення/ })).not.toBeInTheDocument();
  });

  it('«Відмінити препарат» appears for planned not-completed doses and calls onCancelMedication', async () => {
    const onCancelMedication = vi.fn().mockResolvedValue(undefined);
    const planned = makeDayPart({ id: 'dp-planned', isPlanned: true, dose: '7.5mg' });
    renderGrid({ items: [makeItem([planned])], onCancelMedication });

    const cell = screen.getAllByText('7.5mg')[0].closest('td');
    expect(cell).not.toBeNull();
    fireEvent.contextMenu(cell!);

    await userEvent.click(await screen.findByRole('menuitem', { name: /Відмінити препарат/ }));

    await waitFor(() => expect(onCancelMedication).toHaveBeenCalledTimes(1));
    expect(onCancelMedication).toHaveBeenCalledWith(planned.id);
  });

  it('«Відмінити препарат» is hidden for an unplanned cell', async () => {
    renderGrid();
    fireEvent.contextMenu(await firstDayCell());
    await screen.findByRole('menu', { name: 'Контекстне меню дня' });
    expect(screen.queryByRole('menuitem', { name: /Відмінити препарат/ })).not.toBeInTheDocument();
  });

  it('«Відмінити препарат» is hidden for an already-cancelled cell', async () => {
    const cancelled = makeDayPart({ id: 'dp-cancelled', isPlanned: true, isPlannedFinished: true, dose: '7.5mg' });
    renderGrid({ items: [makeItem([cancelled])] });
    const cell = screen.getAllByText('✕')[0].closest('td');
    expect(cell).not.toBeNull();
    fireEvent.contextMenu(cell!);
    await screen.findByRole('menu', { name: 'Контекстне меню дня' });
    expect(screen.queryByRole('menuitem', { name: /Відмінити препарат/ })).not.toBeInTheDocument();
  });

  it('«Повернути у Заплановано» appears only for cancelled cells and calls onRestoreToPlanned', async () => {
    const onRestoreToPlanned = vi.fn().mockResolvedValue(undefined);
    const cancelled = makeDayPart({ id: 'dp-cancelled', isPlanned: true, isPlannedFinished: true, dose: '7.5mg' });
    renderGrid({ items: [makeItem([cancelled])], onRestoreToPlanned });

    const cell = screen.getAllByText('✕')[0].closest('td');
    expect(cell).not.toBeNull();
    fireEvent.contextMenu(cell!);

    await userEvent.click(await screen.findByRole('menuitem', { name: /Повернути у Заплановано/ }));

    await waitFor(() => expect(onRestoreToPlanned).toHaveBeenCalledTimes(1));
    expect(onRestoreToPlanned).toHaveBeenCalledWith(cancelled.id);
  });

  it('«Повернути у Заплановано» is hidden for planned, unplanned and completed cells', async () => {
    const planned = makeDayPart({ id: 'dp-planned', isPlanned: true, dose: '7.5mg' });
    renderGrid({ items: [makeItem([planned])] });
    const plannedCell = screen.getAllByText('7.5mg')[0].closest('td');
    fireEvent.contextMenu(plannedCell!);
    await screen.findByRole('menu', { name: 'Контекстне меню дня' });
    expect(screen.queryByRole('menuitem', { name: /Повернути у Заплановано/ })).not.toBeInTheDocument();
    fireEvent.keyDown(document.body, { key: 'Escape' });
    await waitFor(() => expect(screen.queryByRole('menu', { name: 'Контекстне меню дня' })).not.toBeInTheDocument());

    fireEvent.contextMenu(await firstDayCell());
    await screen.findByRole('menu', { name: 'Контекстне меню дня' });
    expect(screen.queryByRole('menuitem', { name: /Повернути у Заплановано/ })).not.toBeInTheDocument();
  });

  it('neither «Відмінити препарат» nor «Повернути у Заплановано» appears for a completed cell', async () => {
    const completed = makeDayPart({ id: 'dp-completed', isPlanned: true, isCompleted: true, dose: '7.5mg' });
    renderGrid({ items: [makeItem([completed])] });
    const cell = screen.getAllByText('✓')[0].closest('td');
    expect(cell).not.toBeNull();
    fireEvent.contextMenu(cell!);
    await screen.findByRole('menu', { name: 'Контекстне меню дня' });
    expect(screen.queryByRole('menuitem', { name: /Відмінити препарат/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('menuitem', { name: /Повернути у Заплановано/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('menuitem', { name: /Відмінити це призначення/ })).not.toBeInTheDocument();
  });

// Sparse fixture: Jun 15 lies beyond Jan 5 + 20 days, so it counts as added
// yet still renders inside the same 7-day window (the union has few dates).
function fullDay(dayId: string, dayDate: string): PrescriptionDayPart[] {
  return (['morning', 'day', 'evening', 'night'] as const).map((period) => makeDayPart({
    id: `dp-${dayId}-${period}`,
    dayId,
    dayDate,
    period,
    dose: null,
    isPlanned: false,
  }));
}

describe('PrescriptionSpreadsheet — added/removed day markers', () => {
  it('offers only the immediate next date in the grid and skips internal gaps', async () => {
    const onAddDay = vi.fn();
    renderGrid({ onAddDay, items: [
      makeItem([...fullDay('a', '2026-12-29'), ...fullDay('b', '2026-12-31')]),
      { ...makeItem([...fullDay('c', '2026-12-30'), ...fullDay('d', '2027-01-01')]), id: 'other', medicineName: 'Other' },
    ] });
    const row = screen.getByText('Dopamine').closest('tr')!;
    const inline = row.querySelectorAll('td[colspan="4"] button');
    expect(inline).toHaveLength(1);
    expect(inline[0]).toHaveTextContent('01 січ.');
    await userEvent.click(inline[0]);
    expect(onAddDay).toHaveBeenCalledWith('item-1', 1, '2026-12-31');
  });

  it('previews the new end and submits one three-day extension', async () => {
    const onAddDay = vi.fn();
    renderGrid({ onAddDay, items: [makeItem(fullDay('a', '2026-12-31'))] });
    await userEvent.click(screen.getByRole('button', { name: 'Продовжити…' }));
    await userEvent.click(await screen.findByRole('button', { name: '+3' }));
    expect(screen.getByText(/01 січ. до 03 січ. включно/)).toBeVisible();
    expect(onAddDay).not.toHaveBeenCalled();
    await userEvent.click(screen.getByRole('button', { name: 'Додати 3 дні' }));
    expect(onAddDay).toHaveBeenCalledExactlyOnceWith('item-1', 3, '2026-12-31');
  });

  it('disables extensions exceeding the remaining capacity', async () => {
    const parts = Array.from({ length: 40 }, (_, i) =>
      fullDay('day' + i, new Date(Date.UTC(2026, 0, i + 1)).toISOString().slice(0, 10))).flat();
    renderGrid({ onAddDay: vi.fn(), items: [makeItem(parts)] });
    await userEvent.click(screen.getByRole('button', { name: 'Продовжити…' }));
    expect(await screen.findByRole('button', { name: '+3' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '+7' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '+1' })).toBeEnabled();
  });

  it('reveals the first added date beyond the visible week after a successful save', async () => {
    const parts = Array.from({ length: 7 }, (_, i) =>
      fullDay('day' + i, '2020-01-0' + (i + 1))).flat();
    function Example() {
      const [items, setItems] = useState([makeItem(parts)]);
      return <PrescriptionGrid items={items} isDoctor isNurse={false} canEdit
        onPlan={vi.fn()} onCancelMedication={vi.fn()} onRestoreToPlanned={vi.fn()}
        onCancelAssignment={vi.fn()} onAddItem={vi.fn()} onRemoveItem={vi.fn()} onSearchMedicine={vi.fn()}
        onAddDay={async () => {
          setItems([makeItem([...parts, ...fullDay('new', '2020-01-08')])]);
          return true;
        }} />;
    }
    render(<ThemeModeProvider><Example /></ThemeModeProvider>);
    await userEvent.click(screen.getByRole('button', { name: 'Додати день' }));
    expect(await screen.findByText('08 січ.')).toBeVisible();
  });

  it('marks added-day headers and white cells, leaves base dates clean', () => {
    renderGrid({ items: [makeItem([...fullDay('day-base', '2026-01-05'), ...fullDay('day-added', '2026-06-15')])] });

    const addedHeader = screen.getByText('15 черв.').closest('th');
    expect(addedHeader).not.toBeNull();
    expect(addedHeader).toHaveAttribute('data-added-day', 'true');
    expect(addedHeader!.getAttribute('title')).toContain('Dopamine');

    const baseHeader = screen.getByText('05 січ.').closest('th');
    expect(baseHeader).not.toBeNull();
    expect(baseHeader!.hasAttribute('data-added-day')).toBe(false);

    // All four white slots of the added day are marked; base cells are not.
    expect(document.querySelectorAll('td[data-added-day="true"]')).toHaveLength(4);
    for (const cell of document.querySelectorAll('td[data-added-day="true"]')) {
      expect(cell).not.toHaveClass('bg-muted');
      expect(cell).toHaveStyle({ backgroundColor: 'rgb(255, 255, 255)' });
    }
  });

  it('mutes only missing dates when one prescription is extended by two days', () => {
    renderGrid({ items: [
      makeItem([...fullDay('base', '2026-01-05'), ...fullDay('extra1', '2026-01-26'), ...fullDay('extra2', '2026-01-27')]),
      { ...makeItem(fullDay('other', '2026-01-05')), id: 'item-2', medicineName: 'Other' },
    ] });

    const extended = screen.getByText('Dopamine').closest('tr')!;
    const other = screen.getByText('Other').closest('tr')!;
    expect(extended.querySelectorAll('td[data-added-day]')).toHaveLength(8);
    const backgrounds = (row: HTMLTableRowElement) =>
      Array.from(row.cells).slice(1, 13).map(cell => cell.style.backgroundColor);
    const white = 'rgb(255, 255, 255)';
    expect(backgrounds(extended)).toEqual(Array(12).fill(white));
    expect(backgrounds(other)).toEqual([...Array(4).fill(white), ...Array(8).fill('var(--color-muted)')]);
  });

  it('planned cell on an added day keeps its status color and stays marker-free', () => {
    const addedDay = fullDay('day-added', '2026-06-15').map((p) =>
      p.period === 'morning' ? { ...p, dose: '5mg', isPlanned: true } : p,
    );
    renderGrid({ items: [makeItem([...fullDay('day-base', '2026-01-05'), ...addedDay])] });

    const cell = screen.getByText('5mg').closest('td');
    expect(cell).not.toBeNull();
    expect(cell!.hasAttribute('data-added-day')).toBe(false);
    expect(cell!.style.backgroundColor).toBe('rgb(187, 222, 251)');

    // The date itself is still marked at the header level.
    const addedHeader = screen.getByText('15 черв.').closest('th');
    expect(addedHeader).toHaveAttribute('data-added-day', 'true');
    expect(document.querySelectorAll('td[data-added-day="true"]')).toHaveLength(3);
  });

  it('marks the header following a removed gap', () => {
    const d1 = makeDayPart({ id: 'dp-1', dayId: 'day-1', dayDate: '2026-01-05', period: 'morning', dose: null, isPlanned: false });
    const d2 = makeDayPart({ id: 'dp-2', dayId: 'day-2', dayDate: '2026-01-07', period: 'morning', dose: null, isPlanned: false });
    renderGrid({ items: [makeItem([d1, d2])] });

    const gapHeader = screen.getByText('07 січ.').closest('th');
    expect(gapHeader).not.toBeNull();
    expect(gapHeader).toHaveAttribute('data-removed-gap', 'true');
    expect(gapHeader!.getAttribute('title')).toContain('07 січ.');

    const baseHeader = screen.getByText('05 січ.').closest('th');
    expect(baseHeader).not.toBeNull();
    expect(baseHeader!.hasAttribute('data-removed-gap')).toBe(false);
    expect(baseHeader!.hasAttribute('data-added-day')).toBe(false);
  });

  it('legend explains added and removed days', () => {
    renderGrid();
    expect(screen.getByText('Заплановано')).toBeInTheDocument();
    expect(screen.getByText('Доданий день')).toBeInTheDocument();
    expect(screen.getByText('День відсутній у призначенні')).toBeInTheDocument();
    expect(screen.getByText('Пропущений день')).toBeInTheDocument();
  });
});

  it('does not open the context menu for a nurse', async () => {
    renderGrid({ isNurse: true, isDoctor: false });
    fireEvent.contextMenu(await firstDayCell());
    expect(screen.queryByRole('menu', { name: 'Контекстне меню дня' })).not.toBeInTheDocument();
  });

  it('closes the menu on Escape', async () => {
    renderGrid();
    fireEvent.contextMenu(await firstDayCell());
    await screen.findByRole('menu', { name: 'Контекстне меню дня' });
    fireEvent.keyDown(document.body, { key: 'Escape' });
    await waitFor(() => expect(screen.queryByRole('menu', { name: 'Контекстне меню дня' })).not.toBeInTheDocument());
  });
});

// Actual-time facts of an executed dose (#446): the grid shows them in the
// cell tooltip and offers a correction dialog behind a dedicated permission.
describe('PrescriptionSpreadsheet — actual time (#446)', () => {
  function executedPart(over: Partial<PrescriptionDayPart> = {}): PrescriptionDayPart {
    return makeDayPart({
      id: 'dp-executed',
      isPlanned: true,
      isCompleted: true,
      dose: '5mg',
      executionId: 'exec-1',
      administeredAt: '2020-01-02T10:30:00',
      dispensedAt: '2020-01-02T10:29:00',
      administeredAtManual: true,
      executionVersion: 3,
      ...over,
    });
  }

  it('shows the actual times in the cell tooltip', async () => {
    renderGrid({ items: [makeItem([executedPart()])] });
    const label = screen.getAllByText('✓')[0];
    await userEvent.hover(label);
    expect(await screen.findByText('Введено: 02.01.2020 10:30:00')).toBeInTheDocument();
    expect(screen.getByText('Видано: 02.01.2020 10:29:00')).toBeInTheDocument();
    expect(screen.getByText('(уточнено вручну)')).toBeInTheDocument();
  });

  it('marks a manually adjusted time with a clock indicator', () => {
    renderGrid({ items: [makeItem([executedPart()])] });
    expect(screen.getByRole('img', { name: 'Фактичний час уточнено вручну' })).toBeInTheDocument();
  });

  it('does not mark an automatically recorded time', () => {
    renderGrid({ items: [makeItem([executedPart({ administeredAtManual: false })])] });
    expect(screen.queryByRole('img', { name: 'Фактичний час уточнено вручну' })).not.toBeInTheDocument();
  });

  it('opens the correction dialog when a completed cell is clicked and the permission is held', async () => {
    renderGrid({ items: [makeItem([executedPart()])], canCorrectActualTime: true });
    const cell = screen.getAllByText('✓')[0].closest('td');
    await userEvent.click(cell!);
    expect(await screen.findByText('Коригування фактичного часу')).toBeInTheDocument();
  });

  it('does not open the correction dialog without the permission', async () => {
    renderGrid({ items: [makeItem([executedPart()])], canCorrectActualTime: false });
    const cell = screen.getAllByText('✓')[0].closest('td');
    await userEvent.click(cell!);
    await waitFor(() => expect(screen.queryByText('Коригування фактичного часу')).not.toBeInTheDocument());
  });
});
