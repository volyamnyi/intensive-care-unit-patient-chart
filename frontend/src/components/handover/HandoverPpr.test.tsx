import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { expect, it, vi } from 'vitest';
import { shiftHandoverApi } from '@/api/shiftHandover';
import { HandoverPpr } from './HandoverPpr';

vi.mock('@/api/shiftHandover', () => ({ shiftHandoverApi: {
  listPprHistory: vi.fn(), capabilities: vi.fn(), changeListPpr: vi.fn(), departmentPrescriptionLists: vi.fn(),
} }));

it('keeps absent evidence UNKNOWN and requires an explicit list-scoped doctor decision', async () => {
  vi.mocked(shiftHandoverApi.departmentPrescriptionLists).mockResolvedValue([{
    listId: 'list1', patientId: 900001, patientName: 'Петренко Іван', departmentId: 19,
    hospitalizationId: null, documentName: 'Листок', status: 'Saved', version: 1, itemCount: 1,
  }]);
  vi.mocked(shiftHandoverApi.listPprHistory).mockResolvedValue([]);
  vi.mocked(shiftHandoverApi.capabilities).mockResolvedValue({ departmentId: 'd1', canCreate: false, canChangePpr: true });
  vi.mocked(shiftHandoverApi.changeListPpr).mockResolvedValue({
    id: 'event1', prescriptionListId: 'list1', departmentId: 'd1', sourceVersion: 1, active: true,
    reason: 'Explicit synthetic decision', actorId: 1, recordedAt: '2026-11-27T06:00:00Z',
  });
  render(<HandoverPpr departmentId="d1" onChanged={vi.fn().mockResolvedValue(undefined)} />);
  expect(shiftHandoverApi.changeListPpr).not.toHaveBeenCalled();
  expect(screen.getByRole('status')).toHaveTextContent('Невідомо');
  await screen.findByRole('option', { name: /Пацієнт № 900001 — Петренко Іван/ });
  fireEvent.change(screen.getByLabelText('Листок для ППР'), { target: { value: 'list1' } });
  fireEvent.click(screen.getByRole('button', { name: 'Завантажити історію ППР' }));
  const activate = await screen.findByRole('button', { name: 'Явно встановити ППР' });
  expect(activate).toBeDisabled();
  fireEvent.change(screen.getByLabelText('Причина встановлення або зняття ППР'), { target: { value: 'Explicit synthetic decision' } });
  fireEvent.click(activate);
  await waitFor(() => expect(shiftHandoverApi.changeListPpr).toHaveBeenCalledWith('list1', {
    departmentId: 'd1', requestKey: expect.any(String), expectedSourceVersion: 0, active: true, reason: 'Explicit synthetic decision',
  }));
});