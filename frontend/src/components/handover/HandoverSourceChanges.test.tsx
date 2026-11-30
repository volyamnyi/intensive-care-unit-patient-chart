import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { shiftHandoverApi } from '@/api/shiftHandover';
import { HandoverSourceChanges } from './HandoverSourceChanges';

vi.mock('@/api/shiftHandover', () => ({
  shiftHandoverApi: { sourceChanges: vi.fn(), resolveSourceChange: vi.fn() },
}));
const handover = { id: 'handover-1', revision: 2, version: 7, status: 'RETURNED' };
const change = { id: 'change-1', handoverId: handover.id, revision: 2, sourceEventId: 'source-1',
  prescriptionListId: 'list-1', changeType: 'EPISODE_CHANGED', status: 'PENDING' as const,
  createdAt: '2026-11-27T06:00:00Z', resolvedAt: null, resolvedBy: null, reason: null };

describe('HandoverSourceChanges', () => {
  beforeEach(() => vi.clearAllMocks());

  it('requires a reason and submits exact version/revision before refreshing', async () => {
    vi.mocked(shiftHandoverApi.sourceChanges).mockResolvedValue([change]);
    vi.mocked(shiftHandoverApi.resolveSourceChange).mockResolvedValue({ ...handover, version: 8 });
    const refresh = vi.fn().mockResolvedValue(undefined);
    render(<HandoverSourceChanges handover={handover} canResolve onResolved={refresh} />);
    fireEvent.click(screen.getByRole('button', { name: 'Завантажити зміни джерел' }));
    const apply = await screen.findByRole('button', { name: 'Застосовано після перевірки' });
    expect(apply).toBeDisabled();
    fireEvent.change(screen.getByLabelText('Причина рішення'), { target: { value: 'Картку перевірено та оновлено' } });
    fireEvent.click(apply);
    await waitFor(() => expect(refresh).toHaveBeenCalledOnce());
    expect(shiftHandoverApi.resolveSourceChange).toHaveBeenCalledWith('handover-1', 'change-1',
      { requestKey: expect.any(String), expectedVersion: 7, revision: 2 }, 'APPLIED', 'Картку перевірено та оновлено');
  });

  it('never exposes mutation controls without server permission', async () => {
    vi.mocked(shiftHandoverApi.sourceChanges).mockResolvedValue([change]);
    render(<HandoverSourceChanges handover={handover} canResolve={false} onResolved={vi.fn()} />);
    fireEvent.click(screen.getByRole('button', { name: 'Завантажити зміни джерел' }));
    await screen.findByText(/Змінено листок/);
    expect(screen.queryByLabelText('Причина рішення')).not.toBeInTheDocument();
    expect(shiftHandoverApi.resolveSourceChange).not.toHaveBeenCalled();
  });

  it('does not turn an unavailable source into an empty all-clear', async () => {
    vi.mocked(shiftHandoverApi.sourceChanges).mockRejectedValue(new Error('offline'));
    render(<HandoverSourceChanges handover={handover} canResolve onResolved={vi.fn()} />);
    fireEvent.click(screen.getByRole('button', { name: 'Завантажити зміни джерел' }));
    await screen.findByText(/Їх відсутність не підтверджена/);
    expect(screen.queryByText(/Немає записаних змін/)).not.toBeInTheDocument();
  });
});

