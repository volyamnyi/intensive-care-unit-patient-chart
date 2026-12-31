import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import RouteReview from '../../../components/prescription/RouteReview';

const items = [
  { id: 'a', medicineName: 'Тест 1', medicineMethod: 'Потребує уточнення', regime: '', sortOrder: 0 },
  { id: 'b', medicineName: 'Тест 2', medicineMethod: 'Підшкірний', regime: '', sortOrder: 1 },
];

describe('RouteReview', () => {
  it('requires an explicit selection for the pending row', async () => {
    const user = userEvent.setup();
    const confirm = vi.fn().mockResolvedValue(undefined);
    render(<RouteReview items={items} finished={false} onConfirm={confirm} />);
    expect(screen.queryByText(/Тест 2/)).toBeNull();
    const button = screen.getByRole('button', { name: 'Підтвердити спосіб' });
    expect(button).toBeDisabled();
    await user.selectOptions(screen.getByRole('combobox'), 'Внутрішньовенний');
    await user.click(button);
    expect(confirm).toHaveBeenCalledWith('a','Внутрішньовенний');
  });

  it('shows a warning without controls for nurses and closed lists', () => {
    const view = render(<RouteReview items={items} finished={false} />);
    expect(screen.getByText(/заблоковано/)).toBeInTheDocument();
    expect(screen.queryByRole('combobox')).toBeNull();
    view.rerender(<RouteReview items={items} finished onConfirm={vi.fn()} />);
    expect(screen.getByText(/Листок завершено/)).toBeInTheDocument();
    expect(screen.queryByRole('combobox')).toBeNull();
  });
});
