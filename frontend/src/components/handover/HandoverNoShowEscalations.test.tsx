import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, expect, it, vi } from 'vitest';
import { shiftHandoverApi } from '@/api/shiftHandover';
import { HandoverNoShowEscalations } from './HandoverNoShowEscalations';

vi.mock('@/api/shiftHandover', () => ({
  shiftHandoverApi: { noShowEscalations: vi.fn(), acknowledgeNoShowEscalation: vi.fn() },
}));

const item = {
  id: 'e1', revision: 1, expectedDoctorId: 2, authorId: 1, recipientUserId: 9,
  status: 'PENDING' as const, reason: 'Не прибув', createdAt: '2026-11-28T08:00:00Z',
  acknowledgedAt: null, acknowledgedBy: null,
};

beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(shiftHandoverApi.noShowEscalations).mockResolvedValue([item]);
  vi.mocked(shiftHandoverApi.acknowledgeNoShowEscalation).mockResolvedValue({
    ...item, status: 'ACKNOWLEDGED', acknowledgedAt: '2026-11-28T08:05:00Z', acknowledgedBy: 9,
  });
});

it('shows the real in-app escalation and lets the head acknowledge it', async () => {
  const onChanged = vi.fn().mockResolvedValue(undefined);
  render(<HandoverNoShowEscalations handoverId="h1" canAcknowledge onChanged={onChanged} />);
  expect(await screen.findByText(/Очікує підтвердження завідувача/)).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: 'Підтвердити ознайомлення' }));
  await waitFor(() => expect(shiftHandoverApi.acknowledgeNoShowEscalation).toHaveBeenCalledWith('h1', 'e1'));
  expect(onChanged).toHaveBeenCalled();
});

it('does not offer acknowledgement to a non-head reader', async () => {
  render(<HandoverNoShowEscalations handoverId="h1" canAcknowledge={false} onChanged={vi.fn()} />);
  await screen.findByText(/Очікує підтвердження завідувача/);
  expect(screen.queryByRole('button', { name: 'Підтвердити ознайомлення' })).not.toBeInTheDocument();
});