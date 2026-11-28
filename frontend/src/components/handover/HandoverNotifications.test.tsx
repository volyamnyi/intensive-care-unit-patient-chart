import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { shiftHandoverApi } from '@/api/shiftHandover';
import { HandoverNotifications } from './HandoverNotifications';

vi.mock('@/api/shiftHandover', () => ({
  shiftHandoverApi: {
    notifications: vi.fn(),
    retryNotification: vi.fn(),
  },
}));

const api = vi.mocked(shiftHandoverApi);
const handoverId = '11111111-1111-4111-8111-111111111111';

beforeEach(() => {
  vi.clearAllMocks();
  api.notifications.mockResolvedValue([
    {
      eventId: 'event-failed', handoverId, status: 'FAILED', action: 'SUBMIT', reason: 'Synthetic reason',
      attempts: 2, lastAttemptAt: '2026-11-27T10:00:00Z', lastError: 'TRANSPORT_FAILED', deliveredAt: null,
    },
    {
      eventId: 'event-delivered', handoverId, status: 'DELIVERED', action: 'ACCEPT', reason: null,
      attempts: 1, lastAttemptAt: '2026-11-27T10:01:00Z', lastError: null, deliveredAt: '2026-11-27T10:01:01Z',
    },
    {
      eventId: 'event-pending', handoverId, status: 'PENDING', action: 'RETURN', reason: null,
      attempts: 0, lastAttemptAt: null, lastError: null, deliveredAt: null,
    },
  ]);
  api.retryNotification.mockResolvedValue(undefined);
});

describe('HandoverNotifications', () => {
  it('shows pending and failed delivery honestly and retries only a non-delivered event', async () => {
    const changed = vi.fn().mockResolvedValue(undefined);
    render(<HandoverNotifications handoverId={handoverId} onChanged={changed} />);
    await userEvent.click(screen.getByRole('button', { name: 'Завантажити стан доставки' }));

    expect((await screen.findAllByText('Доставка не вдалася')).length).toBeGreaterThan(0);
    expect(screen.getAllByText('Доставлено').length).toBeGreaterThan(0);
    expect(screen.getAllByText('Очікує доставки').length).toBeGreaterThan(0);
    expect(screen.getByText(/Причина помилки: Доставка не вдалася/)).toBeInTheDocument();
    const retry = screen.getAllByRole('button', { name: 'Повторити доставку' });
    expect(retry).toHaveLength(1);

    await userEvent.click(retry[0]);
    await waitFor(() => expect(api.retryNotification).toHaveBeenCalledWith(handoverId, 'event-failed'));
    expect(changed).toHaveBeenCalled();
  });

  it('does not claim delivery when the state cannot be loaded', async () => {
    api.notifications.mockRejectedValue(new Error('Synthetic outage'));
    render(<HandoverNotifications handoverId={handoverId} onChanged={vi.fn()} />);
    await userEvent.click(screen.getByRole('button', { name: 'Завантажити стан доставки' }));
    expect(await screen.findByText(/не означає, що повідомлення доставлено або не існує/)).toBeInTheDocument();
    expect(screen.getByText('Стан доставки не завантажено.')).toBeInTheDocument();
  });
});
