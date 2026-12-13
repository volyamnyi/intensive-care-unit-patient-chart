import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import EquipmentNotificationPreview from './EquipmentNotificationPreview';

const mockGet = vi.fn();

vi.mock('../api/client', () => ({
  default: {
    get: (...args: unknown[]) => mockGet(...args),
  },
}));

const letter = {
  subject: 'Несправність обладнання — Апарат',
  body: 'Тестова кімната 961 · Апарат\nПеревірку проведено 06.12.2026 09:00 (Київ)\nПеревіряв(-ла) Адміністратор',
};

const preview = {
  day: '2026-12-06',
  reminderAt: '06.12.2026 10:00',
  checkFor: '2026-12-06',
  faultRecipients: 'fault@example.org',
  missedRecipients: 'missed@example.org',
  faults: [letter],
  missed: {
    subject: 'Пропущена планова перевірка за 06.12.2026',
    body: 'Кабінети без планового чек-листа на час нагадування:\nТестова кімната 966\nТестова кімната 967',
  },
  applicable: true,
};

function renderPreview(refreshKey = 0) {
  return render(<EquipmentNotificationPreview refreshKey={refreshKey} />);
}

beforeEach(() => {
  vi.clearAllMocks();
  mockGet.mockResolvedValue({ data: preview });
});

afterEach(() => {
  vi.restoreAllMocks();
});

describe('EquipmentNotificationPreview', () => {
  it('shows the saved schedule, both recipient lists and letters without a send action', async () => {
    renderPreview();
    await userEvent.click(screen.getByRole('button', { name: 'Переглянути сповіщення' }));

    expect(await screen.findByText(letter.subject)).toBeInTheDocument();
    expect(screen.getByText(/Перегляд за збереженим графіком/)).toBeInTheDocument();
    expect(screen.getByText(/Автоматичну розсилку вимкнено/)).toBeInTheDocument();
    expect(screen.getByText('Дата перегляду: 06.12.2026.')).toBeInTheDocument();
    expect(screen.getByText(/Час нагадування за графіком — 06\.12\.2026 10:00/))
      .toBeInTheDocument();
    expect(screen.getByText(/Планова перевірка за 06\.12\.2026/)).toBeInTheDocument();
    expect(screen.getByText('Кому: fault@example.org')).toBeInTheDocument();
    expect(screen.getByText('Кому: missed@example.org')).toBeInTheDocument();
    expect(screen.getByText(/Тестова кімната 966/)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Надіслати тестовий лист/ }))
      .not.toBeInTheDocument();
    expect(mockGet).toHaveBeenCalledWith('/equipment-checks/schedule/notifications', {
      params: undefined,
    });
  });

  it('clears old letters when the date changes and ignores a stale response', async () => {
    let resolveFirst: ((value: unknown) => void) | undefined;
    let resolveSecond: ((value: unknown) => void) | undefined;
    mockGet
      .mockImplementationOnce(() => new Promise((resolve) => { resolveFirst = resolve; }))
      .mockImplementationOnce(() => new Promise((resolve) => { resolveSecond = resolve; }));
    renderPreview();
    await userEvent.click(screen.getByRole('button', { name: 'Переглянути сповіщення' }));
    expect(screen.getByText('Завантаження попереднього перегляду…')).toBeInTheDocument();

    // The date field only exists after the first response; resolve the first preview,
    // then change the date and resolve the second one.
    resolveFirst?.({ data: preview });
    await screen.findByText(letter.subject);
    fireEvent.change(screen.getByLabelText('Дата перегляду'), {
      target: { value: '2026-12-07' },
    });
    await waitFor(() => expect(mockGet).toHaveBeenCalledTimes(2));
    resolveSecond?.({
      data: {
        ...preview,
        day: '2026-12-07',
        checkFor: '2026-12-07',
        faults: [{ ...letter, subject: 'Новий лист' }],
      },
    });
    expect(await screen.findByText('Новий лист')).toBeInTheDocument();
    expect(screen.queryByText(letter.subject)).not.toBeInTheDocument();
  });

  it('shows a load error with retry', async () => {
    mockGet.mockRejectedValueOnce(new Error('down'));
    renderPreview();
    await userEvent.click(screen.getByRole('button', { name: 'Переглянути сповіщення' }));
    expect(await screen.findByText(/Не вдалося завантажити попередній перегляд/))
      .toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Спробувати ще раз' }));
    expect(await screen.findByText(letter.subject)).toBeInTheDocument();
  });

  it('marks an open preview stale after a schedule or recipients change', async () => {
    const { rerender } = renderPreview();
    await userEvent.click(screen.getByRole('button', { name: 'Переглянути сповіщення' }));
    await screen.findByText(letter.subject);
    rerender(<EquipmentNotificationPreview refreshKey={1} />);
    expect(screen.getByText(/Налаштування графіка або отримувачів змінилися/))
      .toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Оновити перегляд' }));
    await waitFor(() => expect(mockGet).toHaveBeenCalledTimes(2));
  });

  it('distinguishes empty faults, all rooms checked and a not-yet-effective schedule', async () => {
    mockGet.mockResolvedValueOnce({
      data: {
        ...preview,
        faults: [],
        missed: null,
        faultRecipients: '',
        missedRecipients: '',
      },
    });
    const first = renderPreview();
    await userEvent.click(screen.getByRole('button', { name: 'Переглянути сповіщення' }));
    expect(await screen.findByText('Нових несправностей не зафіксовано.')).toBeInTheDocument();
    expect(screen.getByText('Усі кабінети перевірено. Нагадування не потрібне.'))
      .toBeInTheDocument();
    expect(screen.getAllByText(/отримувачів не вказано/)).toHaveLength(2);
    first.unmount();

    mockGet.mockResolvedValueOnce({
      data: { ...preview, faults: [], missed: null, applicable: false },
    });
    renderPreview();
    await userEvent.click(screen.getByRole('button', { name: 'Переглянути сповіщення' }));
    expect(await screen.findByText('На дату перевірки цей графік ще не діяв.'))
      .toBeInTheDocument();
  });
});