import { beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import EquipmentAccess from '../../pages/admin/EquipmentAccess';

const mockGet = vi.fn();
const mockPut = vi.fn();

vi.mock('../../api/client', () => ({
  default: {
    get: (...args: unknown[]) => mockGet(...args),
    put: (...args: unknown[]) => mockPut(...args),
  },
}));

const members = [
  { id: 11, name: 'Олександр Мельник', login: 'doctor1', level: 'NONE', revision: 0 },
  { id: 13, name: 'Олена Ткаченко', login: 'nurse1', level: 'WORKER', revision: 2 },
  { id: 17, name: 'Аудитор Системи', login: 'auditor1', level: 'NONE', revision: 0 },
];

function response(rows = members) {
  return Promise.resolve({ data: rows });
}

describe('EquipmentAccess', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockGet.mockImplementation(() => response());
    mockPut.mockResolvedValue({ status: 204 });
  });

  it('loads the list, searches by name/login and saves the selected level', async () => {
    render(<EquipmentAccess />);
    expect(await screen.findByRole('option', { name: /Олександр Мельник/ })).toBeInTheDocument();

    const search = screen.getByLabelText('Знайти працівника');
    await userEvent.type(search, 'ОЛЕКС');
    expect(screen.getByRole('option', { name: /Олександр Мельник/ })).toBeInTheDocument();
    expect(screen.queryByRole('option', { name: /Олена Ткаченко/ })).not.toBeInTheDocument();

    await userEvent.clear(search);
    const memberSelect = screen.getByLabelText('Працівник SuperCare');
    await userEvent.selectOptions(memberSelect, '11');
    const levelSelect = screen.getByLabelText('Персональний доступ');
    expect(levelSelect).toHaveValue('NONE');
    expect(screen.getByRole('button', { name: 'Зберегти доступ' })).toBeDisabled();

    await userEvent.selectOptions(levelSelect, 'MANAGER');
    await userEvent.click(screen.getByRole('button', { name: 'Зберегти доступ' }));

    await waitFor(() => expect(mockPut).toHaveBeenCalledWith(
      '/equipment-checks/access/11', { level: 'MANAGER', revision: 0 }));
    expect(await screen.findByText(/Доступ збережено/)).toBeInTheDocument();
    expect(mockGet).toHaveBeenCalledTimes(2);
  });

  it('clears the selection and reloads on a revision conflict without retrying the write', async () => {
    const conflict = Object.assign(new Error('conflict'), {
      isAxiosError: true,
      response: { status: 409 },
    });
    mockPut.mockRejectedValue(conflict);
    render(<EquipmentAccess />);
    expect(await screen.findByRole('option', { name: /Олександр Мельник/ })).toBeInTheDocument();

    const memberSelect = screen.getByLabelText('Працівник SuperCare');
    await userEvent.selectOptions(memberSelect, '11');
    await userEvent.selectOptions(screen.getByLabelText('Персональний доступ'), 'WORKER');
    await userEvent.click(screen.getByRole('button', { name: 'Зберегти доступ' }));

    expect(await screen.findByText(/Запис змінився іншим користувачем/)).toBeInTheDocument();
    expect(memberSelect).toHaveValue('');
    expect(mockPut).toHaveBeenCalledTimes(1);
    await waitFor(() => expect(mockGet).toHaveBeenCalledTimes(2));
  });

  it('shows a load error with a retry', async () => {
    mockGet.mockRejectedValueOnce(new Error('down'));
    render(<EquipmentAccess />);
    expect(await screen.findByText('Не вдалося завантажити працівників.')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Спробувати ще' }));
    await waitFor(() => expect(mockGet).toHaveBeenCalledTimes(2));
    expect(await screen.findByRole('option', { name: /Олександр Мельник/ })).toBeInTheDocument();
  });

  it('keeps the save disabled when the selected level is unchanged', async () => {
    render(<EquipmentAccess />);
    expect(await screen.findByRole('option', { name: /Олена Ткаченко/ })).toBeInTheDocument();
    await userEvent.selectOptions(screen.getByLabelText('Працівник SuperCare'), '13');

    const save = screen.getByRole('button', { name: 'Зберегти доступ' });
    expect(save).toBeDisabled();
    await userEvent.selectOptions(screen.getByLabelText('Персональний доступ'), 'NONE');
    expect(save).toBeEnabled();
  });
});