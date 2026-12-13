import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import EquipmentRecipients from './EquipmentRecipients';

const mockGet = vi.fn();
const mockPut = vi.fn();

vi.mock('../api/client', () => ({
  default: {
    get: (...args: unknown[]) => mockGet(...args),
    put: (...args: unknown[]) => mockPut(...args),
  },
}));

const saved = {
  faults: 'A@example.org; B@example.org',
  missed: 'C@example.org',
  revision: 0,
};

function renderRecipients(onChanged = vi.fn()) {
  const rendered = render(<EquipmentRecipients onChanged={onChanged} />);
  return { onChanged, ...rendered };
}

beforeEach(() => {
  vi.clearAllMocks();
  mockGet.mockResolvedValue({ data: saved });
  mockPut.mockResolvedValue({
    data: {
      faults: 'A@example.org; New@example.org',
      missed: 'C@example.org',
      revision: 1,
    },
  });
});

afterEach(() => {
  vi.restoreAllMocks();
});

describe('EquipmentRecipients', () => {
  it('sends both lists with the revision and keeps the form disabled when unchanged', async () => {
    const { onChanged } = renderRecipients();
    expect(await screen.findByDisplayValue(saved.faults)).toBeInTheDocument();
    expect(screen.getByDisplayValue(saved.missed)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Зберегти отримувачів' })).toBeDisabled();

    fireEvent.change(screen.getByLabelText('Несправності обладнання'), {
      target: { value: 'A@example.org; a@example.org\nNew@example.org' },
    });
    expect(screen.getByRole('button', { name: 'Зберегти отримувачів' })).toBeEnabled();
    await userEvent.click(screen.getByRole('button', { name: 'Зберегти отримувачів' }));

    await waitFor(() => expect(mockPut).toHaveBeenCalledTimes(1));
    expect(mockPut).toHaveBeenCalledWith('/equipment-checks/schedule/recipients', {
      faults: 'A@example.org; a@example.org\nNew@example.org',
      missed: 'C@example.org',
      revision: 0,
    });
    expect(onChanged).toHaveBeenCalledTimes(1);
    expect(await screen.findByText('Списки отримувачів збережено.')).toBeInTheDocument();
    expect(screen.getByDisplayValue('A@example.org; New@example.org')).toBeInTheDocument();
  });

  it('marks only the failing field and keeps the other list untouched', async () => {
    mockPut.mockRejectedValueOnce(Object.assign(new Error('invalid'), {
      isAxiosError: true,
      response: {
        status: 400,
        data: { code: 'EQUIPMENT_RECIPIENTS_INVALID', field: 'missed' },
      },
    }));
    renderRecipients();
    await screen.findByDisplayValue(saved.faults);
    await userEvent.clear(screen.getByLabelText('Несправності обладнання'));
    await userEvent.type(screen.getByLabelText('Несправності обладнання'), 'new@example.org');
    await userEvent.clear(screen.getByLabelText('Пропущені планові перевірки'));
    await userEvent.type(screen.getByLabelText('Пропущені планові перевірки'), 'bad address');

    await userEvent.click(screen.getByRole('button', { name: 'Зберегти отримувачів' }));
    expect(
      await screen.findByText(/Перевірте адреси в цьому полі/),
    ).toBeInTheDocument();
    expect(screen.getByLabelText('Пропущені планові перевірки'))
      .toHaveAttribute('aria-invalid', 'true');
    expect(screen.getByLabelText('Несправності обладнання'))
      .not.toHaveAttribute('aria-invalid');
    expect(screen.getByDisplayValue('new@example.org')).toBeInTheDocument();
  });

  it('explains a revision conflict and reloads both lists', async () => {
    mockPut.mockRejectedValueOnce(Object.assign(new Error('conflict'), {
      isAxiosError: true,
      response: { status: 409 },
    }));
    renderRecipients();
    await screen.findByDisplayValue(saved.faults);
    await userEvent.clear(screen.getByLabelText('Несправності обладнання'));
    await userEvent.type(screen.getByLabelText('Несправності обладнання'), 'new@example.org');

    await userEvent.click(screen.getByRole('button', { name: 'Зберегти отримувачів' }));
    expect(
      await screen.findByText('Списки вже змінили. Оновіть їх перед редагуванням.'),
    ).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Оновити списки' }));
    await waitFor(() => expect(mockGet).toHaveBeenCalledTimes(2));
    expect(await screen.findByDisplayValue(saved.faults)).toBeInTheDocument();
  });

  it('allows clearing both lists and shows a load error with retry', async () => {
    mockGet.mockRejectedValueOnce(new Error('down'));
    renderRecipients();
    expect(await screen.findByText(/Не вдалося завантажити списки отримувачів/))
      .toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Оновити' }));
    await screen.findByDisplayValue(saved.faults);

    await userEvent.clear(screen.getByLabelText('Несправності обладнання'));
    await userEvent.clear(screen.getByLabelText('Пропущені планові перевірки'));
    mockPut.mockResolvedValueOnce({ data: { faults: '', missed: '', revision: 2 } });
    await userEvent.click(screen.getByRole('button', { name: 'Зберегти отримувачів' }));
    await waitFor(() => expect(mockPut).toHaveBeenCalledTimes(1));
    expect(mockPut.mock.calls[0][1]).toEqual({
      faults: '',
      missed: '',
      revision: 0,
    });
    expect(await screen.findByText('Списки отримувачів збережено.')).toBeInTheDocument();
  });
});