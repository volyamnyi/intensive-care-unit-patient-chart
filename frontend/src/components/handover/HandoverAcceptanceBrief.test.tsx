import { render, screen } from '@testing-library/react';
import { beforeEach, expect, it, vi } from 'vitest';
import { shiftHandoverApi } from '@/api/shiftHandover';
import { HandoverAcceptanceBrief } from './HandoverAcceptanceBrief';

vi.mock('@/api/shiftHandover', () => ({ shiftHandoverApi: { acceptanceBrief: vi.fn() } }));

beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(shiftHandoverApi.acceptanceBrief).mockResolvedValue({
    specialAttentionPatients: ['Пацієнт № 101'],
    unresolvedProblems: ['Пацієнт № 101: невирішене питання'],
    incompleteOrders: ['Пацієнт № 101: контроль ефекту'],
    nextShiftTasks: ['Перевірити результат'],
    monitoringPatients: ['Пацієнт № 101'],
    plannedEvacuations: ['Пацієнт № 102 · 2026-11-29'],
  });
});

it('shows all six acceptance focus lists from the memo', async () => {
  render(<HandoverAcceptanceBrief handoverId="h1" />);
  expect(await screen.findByText('Пацієнти особливої уваги')).toBeInTheDocument();
  expect(screen.getByText('Невирішені клінічні питання')).toBeInTheDocument();
  expect(screen.getByText('Незавершені призначення та контроль')).toBeInTheDocument();
  expect(screen.getByText('Завдання наступній зміні')).toBeInTheDocument();
  expect(screen.getByText('Пацієнти спеціального моніторингу')).toBeInTheDocument();
  expect(screen.getByText('Заплановані евакуації')).toBeInTheDocument();
  expect(screen.getByText('Перевірити результат')).toBeInTheDocument();
  expect(shiftHandoverApi.acceptanceBrief).toHaveBeenCalledWith('h1');
});