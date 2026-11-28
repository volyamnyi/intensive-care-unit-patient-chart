import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { beforeEach, expect, it, vi } from 'vitest';
import { shiftHandoverApi } from '@/api/shiftHandover';
import { HandoverTasks } from './HandoverTasks';

vi.mock('@/api/shiftHandover', () => ({
  shiftHandoverApi: { tasks: vi.fn(), taskSnapshots: vi.fn(), updateTask: vi.fn(), departmentPrescriptionLists: vi.fn() },
}));
vi.mocked(shiftHandoverApi.departmentPrescriptionLists).mockResolvedValue([]);
const task = { taskId: 't1', handoverId: 'h1', episodeId: null, patientId: null, source: 'MANUAL',
  action: 'Перевірити результат', dueAt: null, dueCondition: null, responsible: 'DOCTOR',
  status: 'SCHEDULED', overdue: false, reason: null, version: 3 };
beforeEach(() => vi.clearAllMocks());

it('keeps live and frozen task states distinct and requires explicit reason', async () => {
  vi.mocked(shiftHandoverApi.tasks).mockResolvedValue([task]);
  vi.mocked(shiftHandoverApi.taskSnapshots).mockResolvedValue([{
    taskId: 't1', revision: 2, action: 'Початкове завдання', status: 'UNKNOWN',
    responsible: null, dueAt: null, dueCondition: null, taskVersion: 1,
  }]);
  vi.mocked(shiftHandoverApi.updateTask).mockResolvedValue({ ...task, status: 'COMPLETED', version: 4 });
  const onChanged = vi.fn().mockResolvedValue(undefined);
  render(<HandoverTasks id="h1" revision={2} departmentId="d1" canEdit onChanged={onChanged} />);
  fireEvent.click(screen.getByRole('button', { name: 'Завантажити завдання' }));
  const complete = await screen.findByRole('button', { name: 'Підтвердити виконання' });
  expect(complete).toBeDisabled();
  expect(screen.getByText(/Початкове завдання/)).toHaveTextContent('Невідомо');
  expect(shiftHandoverApi.updateTask).not.toHaveBeenCalled();
  fireEvent.change(screen.getByLabelText('Підстава зміни завдання'), { target: { value: 'Результат перевірено' } });
  fireEvent.click(complete);
  await waitFor(() => expect(onChanged).toHaveBeenCalledOnce());
  expect(shiftHandoverApi.updateTask).toHaveBeenCalledWith(task, 'COMPLETED', 'Результат перевірено');
});

it('does not offer writes without server permission', async () => {
  vi.mocked(shiftHandoverApi.tasks).mockResolvedValue([task]);
  vi.mocked(shiftHandoverApi.taskSnapshots).mockResolvedValue([]);
  render(<HandoverTasks id="h1" revision={2} departmentId="d1" canEdit={false} onChanged={vi.fn()} />);
  fireEvent.click(screen.getByRole('button', { name: 'Завантажити завдання' }));
  await screen.findByText('Перевірити результат');
  expect(screen.queryByRole('button', { name: 'Підтвердити виконання' })).not.toBeInTheDocument();
});
