import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { expect, it, vi } from 'vitest';
import { shiftHandoverApi } from '@/api/shiftHandover';
import { HandoverPpr } from './HandoverPpr';
vi.mock('@/api/shiftHandover', () => ({ shiftHandoverApi: {
  pprHistory: vi.fn(), capabilities: vi.fn(), changePpr: vi.fn(), departmentEpisodes: vi.fn(),
} }));
it('keeps absent evidence UNKNOWN and requires an explicit scoped doctor decision', async () => {
  vi.mocked(shiftHandoverApi.departmentEpisodes).mockResolvedValue([{
    episodeId: 'episode1', patientId: 900001, ward: null, bed: null, status: 'ACTIVE', version: 1,
  }]);
  vi.mocked(shiftHandoverApi.pprHistory).mockResolvedValue([]);
  vi.mocked(shiftHandoverApi.capabilities).mockResolvedValue({ departmentId: 'd1', canCreate: false, canChangePpr: true });
  vi.mocked(shiftHandoverApi.changePpr).mockResolvedValue({
    id: 'event1', episodeId: 'episode1', departmentId: 'd1', sourceVersion: 1, active: true,
    actorId: 1, reason: 'Explicit synthetic decision', recordedAt: '2026-11-27T06:00:00Z',
  });
  render(<HandoverPpr departmentId="d1" onChanged={vi.fn().mockResolvedValue(undefined)} />);
  expect(shiftHandoverApi.changePpr).not.toHaveBeenCalled();
  expect(screen.getByRole('status')).toHaveTextContent('UNKNOWN');
  await screen.findByRole('option', { name: /Пацієнт 900001/ });
  fireEvent.change(screen.getByLabelText('Епізод для ППР'), { target: { value: 'episode1' } });
  fireEvent.click(screen.getByRole('button', { name: 'Завантажити історію ППР' }));
  const activate = await screen.findByRole('button', { name: 'Явно встановити ППР' });
  expect(activate).toBeDisabled();
  fireEvent.change(screen.getByLabelText('Причина встановлення або зняття ППР'), { target: { value: 'Explicit synthetic decision' } });
  fireEvent.click(activate);
  await waitFor(() => expect(shiftHandoverApi.changePpr).toHaveBeenCalledWith('episode1', {
    departmentId: 'd1', requestKey: expect.any(String), expectedSourceVersion: 0, active: true, reason: 'Explicit synthetic decision',
  }));
});
