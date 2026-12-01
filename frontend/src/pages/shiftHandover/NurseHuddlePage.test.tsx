import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, expect, it, vi } from 'vitest';
import { shiftHandoverApi } from '@/api/shiftHandover';
import NurseHuddlePage from './NurseHuddlePage';

vi.mock('@/api/shiftHandover', () => ({
  shiftHandoverApi: {
    departments: vi.fn(), huddleCurrent: vi.fn(), statistics: vi.fn(), attestStatistic: vi.fn(),
  },
}));

const department = 'd1';

beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(shiftHandoverApi.departments).mockResolvedValue([{
    id: department, name: 'Хірургія', parentName: null, misDepartmentId: 19, member: true,
    managesAssignments: false, activeEpisodes: 1, lastHandoverDate: null,
  }]);
  vi.mocked(shiftHandoverApi.huddleCurrent).mockResolvedValue({
    handoverId: 'h1',
    summary: {
      departmentId: department, measuredAt: '2026-11-28T08:00:00Z',
      outgoingStart: '2026-11-27T06:00:00Z', outgoingEnd: '2026-11-28T06:00:00Z', metrics: [],
    },
  });
  vi.mocked(shiftHandoverApi.statistics).mockResolvedValue({
    departmentId: department, measuredAt: '2026-11-28T08:00:00Z',
    outgoingStart: '2026-11-27T06:00:00Z', outgoingEnd: '2026-11-28T06:00:00Z', metrics: [],
  });
});

it('lets a nurse open the current huddle without a handover confirmation action', async () => {
  render(<NurseHuddlePage />);
  await waitFor(() => expect(screen.getByLabelText('Відділення')).toHaveValue(department));
  expect(await screen.findByText('Щоденна 5-хвилинна нарада')).toBeInTheDocument();
  expect(shiftHandoverApi.huddleCurrent).toHaveBeenCalledWith(department);
  expect(screen.queryByRole('button', { name: 'Зміну прийняв' })).not.toBeInTheDocument();
  const button = await screen.findByRole('button', { name: 'Завантажити підсумок наради' });
  await userEvent.click(button);
  expect(shiftHandoverApi.statistics).toHaveBeenCalledWith('h1');
});