import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { expect, it, vi } from 'vitest';
import { shiftHandoverApi, type HandoverView } from '@/api/shiftHandover';
import { HandoverActions } from './HandoverActions';
vi.mock('@/api/shiftHandover', () => ({ shiftHandoverApi: { command: vi.fn() } }));
const view: HandoverView = {
  handover: { id: 'h1', version: 3, revision: 2, status: 'AWAITING_ACCEPTANCE' },
  departmentId: 'd1', incomingDate: '2026-11-27', outgoingDoctorId: 1, incomingDoctorId: 2,
  originalIncomingDoctorId: 2, assignmentEpoch: 0, noShow: false, summary: 'Summary', noIssues: false,
};
it('requires an explicit checklist and submits exact aggregate revision', async () => {
  vi.mocked(shiftHandoverApi.command).mockResolvedValue({ ...view.handover, version: 4, status: 'COMPLETED' });
  const onChanged = vi.fn().mockResolvedValue(undefined);
  render(<HandoverActions view={view} allowed={['ACCEPT']} onChanged={onChanged} />);
  const button = screen.getByRole('button', { name: 'Зміну прийняв' });
  expect(button).toBeDisabled();
  fireEvent.click(screen.getByLabelText(/Підтверджую контрольний перелік/));
  fireEvent.click(button);
  await waitFor(() => expect(onChanged).toHaveBeenCalledOnce());
  expect(shiftHandoverApi.command).toHaveBeenCalledWith('h1',
    { requestKey: expect.any(String), expectedVersion: 3, revision: 2 }, 'ACCEPT',
    { summary: 'Summary', noIssues: false, checklist: true, administrative: false, reason: '' });
});
it('blocks transition while summary edits remain unsaved', () => {
  render(<HandoverActions view={view} allowed={['EDIT', 'READY']} onChanged={vi.fn()} />);
  fireEvent.change(screen.getByLabelText('Підсумок зміни / наради'), { target: { value: 'Changed' } });
  expect(screen.getByRole('button', { name: 'Позначити готовність' })).toBeDisabled();
  expect(screen.getByRole('button', { name: 'Зберегти підсумок' })).toBeEnabled();
});
