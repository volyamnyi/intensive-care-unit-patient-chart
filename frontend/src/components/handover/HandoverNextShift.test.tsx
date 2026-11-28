import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { expect, it, vi } from 'vitest';
import { shiftHandoverApi, type HandoverView } from '@/api/shiftHandover';
import { HandoverNextShift } from './HandoverNextShift';
vi.mock('@/api/shiftHandover', () => ({ shiftHandoverApi: {
  tasks: vi.fn(), nextShift: vi.fn(), departmentDoctors: vi.fn(),
} }));
const view: HandoverView = { handover: { id: 'h1', version: 5, revision: 2, status: 'COMPLETED' },
  departmentId: 'd1', incomingDate: '2026-11-27', outgoingDoctorId: 1, incomingDoctorId: 2,
  originalIncomingDoctorId: 2, assignmentEpoch: 3, noShow: false, summary: '', noIssues: false };
it('requires a verified task list and carries only explicitly selected task IDs', async () => {
  vi.mocked(shiftHandoverApi.departmentDoctors).mockResolvedValue([
    { userId: 2, login: 'outgoing2', fullName: 'Outgoing Two', managesAssignments: true },
    { userId: 3, login: 'incoming3', fullName: 'Incoming Three', managesAssignments: false },
  ]);
  vi.mocked(shiftHandoverApi.tasks).mockResolvedValue([{
    taskId: 't1', handoverId: 'h1', episodeId: null, patientId: null, source: 'MANUAL', action: 'Synthetic task',
    dueAt: null, dueCondition: null, responsible: null, status: 'UNKNOWN', overdue: false, reason: null, version: 1,
  }]);
  vi.mocked(shiftHandoverApi.nextShift).mockResolvedValue({ nextHandoverId: 'h2', originalHandoverId: 'h1', taskIds: ['t1'] });
  render(<HandoverNextShift view={view} onChanged={vi.fn().mockResolvedValue(undefined)} />);
  expect(screen.getByRole('button', { name: 'Створити наступну зміну з обраними завданнями' })).toBeDisabled();
  fireEvent.click(screen.getByRole('button', { name: 'Перевірити завдання для наступної зміни' }));
  expect(await screen.findByRole('checkbox')).toBeChecked();
  fireEvent.change(screen.getByLabelText('Дата наступної зміни'), { target: { value: '2026-11-28' } });
  fireEvent.change(screen.getByLabelText('Здаючий наступної зміни'), { target: { value: '2' } });
  fireEvent.change(screen.getByLabelText('Приймач наступної зміни'), { target: { value: '3' } });
  fireEvent.change(screen.getByLabelText('Причина передачі на наступну зміну'), { target: { value: 'Продовження контролю' } });
  fireEvent.click(screen.getByRole('button', { name: 'Створити наступну зміну з обраними завданнями' }));
  await waitFor(() => expect(shiftHandoverApi.nextShift).toHaveBeenCalledWith('h1', {
    requestKey: expect.any(String), originalRevision: 2, assignmentEpoch: 3, incomingDate: '2026-11-28',
    outgoingDoctorId: 2, incomingDoctorId: 3, reason: 'Продовження контролю', taskIds: ['t1'],
  }));
});
