import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import EquipmentSchedule from './EquipmentSchedule';

const mockGet = vi.fn();
const mockPut = vi.fn();

vi.mock('../api/client', () => ({
  default: {
    get: (...args: unknown[]) => mockGet(...args),
    put: (...args: unknown[]) => mockPut(...args),
  },
}));

const schedule = {
  reminderTime: '09:00',
  revision: 0,
  checkDay: 1,
  reminderDay: 2,
  nextCheck: '2026-12-14',
  reminderFor: '2026-12-14',
  nextReminder: '2026-12-15T09:00+02:00',
};

function deferred<T>() {
  let resolve!: (value: T) => void;
  let reject!: (reason?: unknown) => void;
  const promise = new Promise<T>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

function renderSchedule(canEdit = true) {
  return render(<EquipmentSchedule canEdit={canEdit} />);
}

beforeEach(() => {
  vi.clearAllMocks();
  mockGet.mockImplementation((path: string) => {
    if (path.endsWith('/recipients')) {
      return Promise.resolve({ data: { faults: '', missed: '', revision: 0 } });
    }
    if (path.endsWith('/preview')) {
      return Promise.resolve({
        data: {
          ...schedule,
          checkDay: 3,
          nextCheck: '2026-12-16',
          reminderFor: '2026-12-15',
          nextReminder: '2026-12-17T09:00+02:00',
        },
      });
    }
    return Promise.resolve({ data: schedule });
  });
  mockPut.mockResolvedValue({
    data: {
      ...schedule,
      revision: 1,
      checkDay: 3,
      reminderDay: 4,
      reminderTime: '10:30',
      nextCheck: '2026-12-16',
      reminderFor: '2026-12-15',
      nextReminder: '2026-12-17T10:30+02:00',
    },
  });
});

afterEach(() => {
  vi.restoreAllMocks();
});

describe('EquipmentSchedule', () => {
  it('shows saved Kyiv dates and the disabled mailing note without an editor for a reader', async () => {
    renderSchedule(false);
    expect(await screen.findByText('Планова перевірка — Понеділок')).toBeInTheDocument();
    expect(screen.getByText(/Найближчий день перевірки:/)).toHaveTextContent('14.12.2026');
    expect(screen.getByText('Нагадування — Вівторок о 09:00')).toBeInTheDocument();
    expect(screen.getByText(/вимкнено/)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Зберегти графік' })).not.toBeInTheDocument();
    expect(screen.getByText(/Редагування графіка доступне з правом керування/))
      .toBeInTheDocument();
    expect(screen.queryByText('Отримувачі сповіщень')).not.toBeInTheDocument();
  });

  it('previews the draft separately and saves the current revision', async () => {
    renderSchedule(true);
    await screen.findByText('Планова перевірка — Понеділок');
    expect(await screen.findByText('Отримувачі сповіщень')).toBeInTheDocument();

    await userEvent.selectOptions(screen.getByLabelText('День планової перевірки'), '3');
    await waitFor(() =>
      expect(mockGet).toHaveBeenCalledWith('/equipment-checks/schedule/preview', {
        params: { checkDay: 3, reminderDay: 2, time: '09:00' },
      }),
    );
    expect(await screen.findByText(/За новим графіком: найближча перевірка 16\.12\.2026/))
      .toBeInTheDocument();

    await userEvent.clear(screen.getByLabelText('Час нагадування (Київ)'));
    await userEvent.type(screen.getByLabelText('Час нагадування (Київ)'), '10:30');
    await userEvent.click(screen.getByRole('button', { name: 'Зберегти графік' }));

    await waitFor(() => expect(mockPut).toHaveBeenCalledTimes(1));
    expect(mockPut).toHaveBeenCalledWith('/equipment-checks/schedule', {
      checkDay: 3,
      reminderDay: 2,
      reminderTime: '10:30',
      revision: 0,
    });
    expect(await screen.findByText('Графік збережено.')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Зберегти графік' })).toBeDisabled();
  });

  it('reloads the saved schedule after 409 and explains the conflict', async () => {
    mockPut.mockRejectedValueOnce(
      Object.assign(new Error('conflict'), { isAxiosError: true, response: { status: 409 } }),
    );
    renderSchedule(true);
    await screen.findByText('Планова перевірка — Понеділок');
    await userEvent.selectOptions(screen.getByLabelText('День планової перевірки'), '3');

    await userEvent.click(screen.getByRole('button', { name: 'Зберегти графік' }));
    expect(
      await screen.findByText('Графік уже змінено. Перегляньте актуальні налаштування.'),
    ).toBeInTheDocument();
    await waitFor(() =>
      expect(mockGet.mock.calls.filter(([path]) => path === '/equipment-checks/schedule').length)
        .toBeGreaterThanOrEqual(2),
    );
    expect(screen.getByText('Планова перевірка — Понеділок')).toBeInTheDocument();
  });

  it('ignores a late preview from an older draft', async () => {
    const first = deferred<{ data: typeof schedule }>();
    const second = deferred<{ data: typeof schedule }>();
    let previewCalls = 0;
    mockGet.mockImplementation((path: string) => {
      if (path.endsWith('/recipients')) {
        return Promise.resolve({ data: { faults: '', missed: '', revision: 0 } });
      }
      if (path.endsWith('/preview')) {
        previewCalls += 1;
        return previewCalls === 1 ? first.promise : second.promise;
      }
      return Promise.resolve({ data: schedule });
    });
    renderSchedule(true);
    await screen.findByText('Планова перевірка — Понеділок');

    await userEvent.selectOptions(screen.getByLabelText('День планової перевірки'), '3');
    await userEvent.selectOptions(screen.getByLabelText('День планової перевірки'), '4');
    await waitFor(() => expect(previewCalls).toBe(2));

    first.resolve({
      data: {
        ...schedule,
        checkDay: 3,
        nextCheck: '2026-12-16',
        reminderFor: '2026-12-15',
        nextReminder: '2026-12-17T09:00+02:00',
      },
    });
    second.resolve({
      data: {
        ...schedule,
        checkDay: 4,
        nextCheck: '2026-12-17',
        reminderFor: '2026-12-16',
        nextReminder: '2026-12-18T09:00+02:00',
      },
    });

    expect(await screen.findByText(/найближча перевірка 17\.12\.2026/)).toBeInTheDocument();
    expect(screen.queryByText(/найближча перевірка 16\.12\.2026/)).not.toBeInTheDocument();
  });

  it('shows a load error with retry', async () => {
    mockGet.mockRejectedValueOnce(new Error('down'));
    renderSchedule(false);
    expect(await screen.findByText(/Не вдалося завантажити графік/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Оновити' }));
    expect(await screen.findByText('Планова перевірка — Понеділок')).toBeInTheDocument();
  });
});