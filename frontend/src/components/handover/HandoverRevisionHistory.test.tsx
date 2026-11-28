import { fireEvent, render, screen } from '@testing-library/react';
import { expect, it, vi } from 'vitest';
import { shiftHandoverApi } from '@/api/shiftHandover';
import { HandoverRevisionHistory } from './HandoverRevisionHistory';
vi.mock('@/api/shiftHandover', () => ({ shiftHandoverApi: { revision: vi.fn(), patientCards: vi.fn() } }));
it('requests the exact historical revision without providing mutation controls', async () => {
  vi.mocked(shiftHandoverApi.revision).mockResolvedValue({
    revision: 1, summary: 'Original frozen summary', noIssues: false, frozenAt: '2026-11-27T06:00:00Z',
    confirmations: [{ side: 'OUTGOING', actorId: 1, actorRole: 'DOCTOR', replacedDoctorId: 1,
      administrative: false, reason: null, confirmedAt: '2026-11-27T06:00:00Z' }],
  });
  vi.mocked(shiftHandoverApi.patientCards).mockResolvedValue([]);
  render(<HandoverRevisionHistory id="h1" latest={3} />);
  fireEvent.change(screen.getByLabelText('Номер редакції для історичного перегляду'), { target: { value: '1' } });
  fireEvent.click(screen.getByRole('button', { name: 'Відкрити історичну редакцію' }));
  await screen.findByText('Original frozen summary');
  expect(shiftHandoverApi.revision).toHaveBeenCalledWith('h1', 1);
  expect(shiftHandoverApi.patientCards).toHaveBeenCalledWith('h1', 1);
  expect(screen.getByText(/Приймаюча сторона: очікується/)).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: 'Зміну прийняв' })).not.toBeInTheDocument();
});
