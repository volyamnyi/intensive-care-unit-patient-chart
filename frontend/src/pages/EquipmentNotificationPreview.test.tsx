import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import EquipmentNotificationPreview from './EquipmentNotificationPreview';

const mockGet = vi.fn();
const mockPost = vi.fn();

vi.mock('../api/client', () => ({
  default: {
    get: (...args: unknown[]) => mockGet(...args),
    post: (...args: unknown[]) => mockPost(...args),
  },
}));

const letter = {
  subject: 'Несправність обладнання — Апарат',
  body: 'Тестова кімната 961 · Апарат\nПеревірку проведено 06.12.2026 09:00 (Київ)\nПеревіряв(-ла) Адміністратор',
};

const missed = {
  subject: 'Пропущена планова перевірка за 06.12.2026',
  body: 'Кабінети без планового чек-листа на час нагадування:\nТестова кімната 966\nТестова кімната 967',
};

const preview = {
  day: '2026-12-06',
  reminderAt: '06.12.2026 10:00',
  checkFor: '2026-12-06',
  faultRecipients: 'fault@example.org',
  missedRecipients: 'missed@example.org',
  faults: [letter],
  missed,
  applicable: true,
};

function httpError(status: number) {
  return Object.assign(new Error('request failed'), {
    isAxiosError: true,
    response: { status },
  });
}

function renderPreview(refreshKey = 0) {
  return render(<EquipmentNotificationPreview refreshKey={refreshKey} />);
}

async function openPreview() {
  renderPreview();
  await userEvent.click(screen.getByRole('button', { name: 'Переглянути сповіщення' }));
  await screen.findByText(letter.subject);
}

beforeEach(() => {
  vi.clearAllMocks();
  mockGet.mockResolvedValue({ data: preview });
  mockPost.mockResolvedValue({ status: 204 });
});

afterEach(() => {
  vi.restoreAllMocks();
});

describe('EquipmentNotificationPreview', () => {
  it('shows the saved schedule and offers a manual test send for both letter kinds', async () => {
    await openPreview();

    expect(screen.getByText(/Перегляд за збереженим графіком/)).toBeInTheDocument();
    expect(screen.getByText(/Автоматичну розсилку вимкнено/)).toBeInTheDocument();
    expect(screen.getByText('Дата перегляду: 06.12.2026.')).toBeInTheDocument();
    expect(screen.getByText(/Час нагадування за графіком — 06\.12\.2026 10:00/))
      .toBeInTheDocument();
    expect(screen.getByText(/Планова перевірка за 06\.12\.2026/)).toBeInTheDocument();
    expect(screen.getByText('Кому: fault@example.org')).toBeInTheDocument();
    expect(screen.getByText('Кому: missed@example.org')).toBeInTheDocument();
    expect(screen.getByText(missed.subject)).toBeInTheDocument();
    expect(screen.getAllByRole('button', { name: 'Надіслати тестовий лист' }))
      .toHaveLength(2);
    expect(screen.queryByLabelText('Тестова електронна адреса')).not.toBeInTheDocument();
    expect(mockPost).not.toHaveBeenCalled();
    expect(mockGet).toHaveBeenCalledWith('/equipment-checks/schedule/notifications', {
      params: undefined,
    });
  });

  it('sends only after explicit confirmation and reports server acceptance', async () => {
    await openPreview();

    await userEvent.click(
      screen.getAllByRole('button', { name: 'Надіслати тестовий лист' })[0],
    );
    const recipient = screen.getByLabelText('Тестова електронна адреса');
    expect(recipient).toHaveValue('');
    await userEvent.type(recipient, 'recipient@example.org');
    expect(mockPost).not.toHaveBeenCalled();

    await userEvent.click(screen.getByRole('button', { name: 'Підтвердити надсилання' }));

    expect(await screen.findByText(/Поштовий сервер прийняв тестовий лист/))
      .toBeInTheDocument();
    expect(screen.getByText(/Отримання адресатом перевіряється окремо/))
      .toBeInTheDocument();
    expect(mockPost).toHaveBeenCalledTimes(1);
    expect(mockPost).toHaveBeenCalledWith('/equipment-checks/schedule/notifications/test', {
      day: '2026-12-06',
      recipient: 'recipient@example.org',
      letter,
    });
    expect(screen.queryByLabelText('Тестова електронна адреса')).not.toBeInTheDocument();

    // The address is not carried into the next letter's form.
    const sendButtons = screen.getAllByRole('button', { name: 'Надіслати тестовий лист' });
    await userEvent.click(sendButtons[1]);
    expect(screen.getByLabelText('Тестова електронна адреса')).toHaveValue('');
    await userEvent.click(screen.getByRole('button', { name: 'Скасувати' }));
    expect(mockPost).toHaveBeenCalledTimes(1);
  });

  it('cancelling never sends and clears the form', async () => {
    await openPreview();

    await userEvent.click(
      screen.getAllByRole('button', { name: 'Надіслати тестовий лист' })[0],
    );
    await userEvent.type(
      screen.getByLabelText('Тестова електронна адреса'),
      'recipient@example.org',
    );
    await userEvent.click(screen.getByRole('button', { name: 'Скасувати' }));

    expect(mockPost).not.toHaveBeenCalled();
    expect(screen.queryByLabelText('Тестова електронна адреса')).not.toBeInTheDocument();
    expect(screen.queryByText(/Поштовий сервер прийняв тестовий лист/))
      .not.toBeInTheDocument();
  });

  it('blocks repeated confirmation while the request is pending', async () => {
    let resolvePost: ((value: unknown) => void) | undefined;
    mockPost.mockImplementationOnce(() => new Promise((resolve) => {
      resolvePost = resolve;
    }));
    await openPreview();

    await userEvent.click(
      screen.getAllByRole('button', { name: 'Надіслати тестовий лист' })[0],
    );
    await userEvent.type(
      screen.getByLabelText('Тестова електронна адреса'),
      'recipient@example.org',
    );
    const confirm = screen.getByRole('button', { name: 'Підтвердити надсилання' });
    fireEvent.click(confirm);
    fireEvent.click(confirm);

    expect(mockPost).toHaveBeenCalledTimes(1);
    resolvePost?.({ status: 204 });
    expect(await screen.findByText(/Поштовий сервер прийняв тестовий лист/))
      .toBeInTheDocument();
  });

  it('clears the bound letter and entered address when the date changes', async () => {
    let resolveSecond: ((value: unknown) => void) | undefined;
    mockGet
      .mockResolvedValueOnce({ data: preview })
      .mockImplementationOnce(() => new Promise((resolve) => {
        resolveSecond = resolve;
      }));
    renderPreview();
    await userEvent.click(screen.getByRole('button', { name: 'Переглянути сповіщення' }));
    await screen.findByText(letter.subject);
    await userEvent.click(
      screen.getAllByRole('button', { name: 'Надіслати тестовий лист' })[0],
    );
    await userEvent.type(
      screen.getByLabelText('Тестова електронна адреса'),
      'recipient@example.org',
    );

    fireEvent.change(screen.getByLabelText('Дата перегляду'), {
      target: { value: '2026-12-07' },
    });
    await waitFor(() => expect(mockGet).toHaveBeenCalledTimes(2));
    expect(screen.queryByLabelText('Тестова електронна адреса')).not.toBeInTheDocument();
    expect(screen.queryByText(letter.subject)).not.toBeInTheDocument();

    resolveSecond?.({
      data: {
        ...preview,
        day: '2026-12-07',
        checkFor: '2026-12-07',
        faults: [{ ...letter, subject: 'Новий лист' }],
      },
    });
    expect(await screen.findByText('Новий лист')).toBeInTheDocument();
    expect(mockPost).not.toHaveBeenCalled();
  });

  it('explains invalid, unconfigured, transport and stale outcomes', async () => {
    await openPreview();
    await userEvent.click(
      screen.getAllByRole('button', { name: 'Надіслати тестовий лист' })[0],
    );
    await userEvent.type(
      screen.getByLabelText('Тестова електронна адреса'),
      'recipient@example.org',
    );
    const confirm = screen.getByRole('button', { name: 'Підтвердити надсилання' });

    mockPost.mockRejectedValueOnce(httpError(400));
    await userEvent.click(confirm);
    expect(await screen.findByText('Потрібна одна електронна адреса.')).toBeInTheDocument();
    expect(screen.getByLabelText('Тестова електронна адреса')).toBeInTheDocument();

    mockPost.mockRejectedValueOnce(httpError(503));
    await userEvent.click(confirm);
    expect(await screen.findByText(/Відправника не налаштовано/)).toBeInTheDocument();

    mockPost.mockRejectedValueOnce(httpError(502));
    await userEvent.click(confirm);
    expect(await screen.findByText(/Поштовий сервер повернув помилку/)).toBeInTheDocument();
    expect(screen.getByText(/автоматичного повтору немає/)).toBeInTheDocument();

    mockPost.mockRejectedValueOnce(httpError(409));
    await userEvent.click(confirm);
    expect(await screen.findByText(/Лист уже не актуальний/)).toBeInTheDocument();
    expect(screen.queryByLabelText('Тестова електронна адреса')).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Оновити перегляд' })).toBeInTheDocument();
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

  it('marks an open preview stale and resets the form after a schedule or recipients change', async () => {
    const { rerender } = renderPreview();
    await userEvent.click(screen.getByRole('button', { name: 'Переглянути сповіщення' }));
    await screen.findByText(letter.subject);
    await userEvent.click(
      screen.getAllByRole('button', { name: 'Надіслати тестовий лист' })[0],
    );
    await userEvent.type(
      screen.getByLabelText('Тестова електронна адреса'),
      'recipient@example.org',
    );

    rerender(<EquipmentNotificationPreview refreshKey={1} />);
    expect(await screen.findByText(/Налаштування графіка або отримувачів змінилися/))
      .toBeInTheDocument();
    expect(screen.queryByLabelText('Тестова електронна адреса')).not.toBeInTheDocument();
    expect(screen.getAllByRole('button', { name: 'Надіслати тестовий лист' })[0])
      .toBeDisabled();
    expect(mockPost).not.toHaveBeenCalled();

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
    expect(screen.queryByRole('button', { name: 'Надіслати тестовий лист' }))
      .not.toBeInTheDocument();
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