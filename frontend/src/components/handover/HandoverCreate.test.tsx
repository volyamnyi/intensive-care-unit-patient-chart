import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { expect, it, vi } from 'vitest';
import { shiftHandoverApi } from '@/api/shiftHandover';
import { HandoverCreate } from './HandoverCreate';
vi.mock('@/api/shiftHandover', () => ({ shiftHandoverApi: {
  capabilities: vi.fn(), create: vi.fn(), departmentDoctors: vi.fn(),
} }));
it('never creates implicitly and requires confirmed assignment authority', async () => {
  vi.mocked(shiftHandoverApi.departmentDoctors).mockResolvedValue([
    { userId: 1, login: 'outgoing', fullName: 'Outgoing Doctor', managesAssignments: true },
    { userId: 2, login: 'incoming', fullName: 'Incoming Doctor', managesAssignments: false },
  ]);
  vi.mocked(shiftHandoverApi.capabilities).mockResolvedValue({ departmentId: 'd1', canCreate: true });
  vi.mocked(shiftHandoverApi.create).mockResolvedValue({ id: 'h1', revision: 1, version: 0, status: 'DRAFT' });
  const onCreated = vi.fn().mockResolvedValue(undefined);
  render(<HandoverCreate departmentId="d1" onCreated={onCreated} />);
  expect(shiftHandoverApi.capabilities).not.toHaveBeenCalled();
  expect(shiftHandoverApi.create).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole('button', { name: 'Перевірити повноваження створення' }));
  fireEvent.change(await screen.findByLabelText('Дата вхідної зміни для створення'), { target: { value: '2026-11-28' } });
  fireEvent.change(screen.getByLabelText('Здаючий лікар'), { target: { value: '1' } });
  fireEvent.change(screen.getByLabelText('Приймач'), { target: { value: '2' } });
  fireEvent.click(screen.getByRole('button', { name: 'Створити передачу явно' }));
  await waitFor(() => expect(onCreated).toHaveBeenCalledWith('h1'));
  expect(shiftHandoverApi.create).toHaveBeenCalledWith('d1', '2026-11-28', 1, 2);
});
