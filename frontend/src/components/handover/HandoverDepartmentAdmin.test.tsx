import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { shiftHandoverApi } from '@/api/shiftHandover';
import { userApi } from '@/api/platform';
import { HandoverDepartmentAdmin } from './HandoverDepartmentAdmin';

vi.mock('@/services/AuthContext', () => ({
  useAuth: () => ({ user: { fullName: 'Admin', role: 'ADMINISTRATOR' }, hasRole: () => true, hasPermission: () => true, isAuthenticated: true, loading: false }),
}));

vi.mock('@/api/shiftHandover', () => ({
  shiftHandoverApi: {
    departments: vi.fn(),
    registerDepartment: vi.fn(),
    departmentMembers: vi.fn(),
    assignDepartmentMember: vi.fn(),
  },
}));
vi.mock('@/api/platform', () => ({
  userApi: { getDoctors: vi.fn() },
}));

const api = vi.mocked(shiftHandoverApi);
const platform = vi.mocked(userApi);

describe('HandoverDepartmentAdmin', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    api.departments.mockResolvedValue([
      { id: 'd1', name: 'Хірургія', parentName: null, member: true, managesAssignments: true, activeEpisodes: 3, lastHandoverDate: null },
    ]);
    platform.getDoctors.mockResolvedValue({
      data: [{ id: 1, login: 'doc1', fullName: 'Лікар Перший', role: 'DOCTOR', email: '', specialityCode: '', specialityName: '', phone: '', app: null }],
    } as any);
    api.departmentMembers.mockResolvedValue([]);
    api.registerDepartment.mockResolvedValue({ departmentId: 'd2', name: 'Реабілітація', parentName: null, misDepartmentId: 37 });
    api.assignDepartmentMember.mockResolvedValue({ id: 'd1', version: 1 });
  });

  it('renders registered departments and registers a new one', async () => {
    render(<HandoverDepartmentAdmin />);
    expect(await screen.findByText('Хірургія')).toBeInTheDocument();
    await userEvent.type(screen.getByLabelText('Назва відділення'), 'Реабілітація');
    await userEvent.clear(screen.getByLabelText('MIS-id відділення'));
    await userEvent.type(screen.getByLabelText('MIS-id відділення'), '37');
    await userEvent.click(screen.getByRole('button', { name: 'Зареєструвати відділення' }));
    await waitFor(() => expect(api.registerDepartment).toHaveBeenCalled());
    const call = api.registerDepartment.mock.calls[0];
    expect(call[1]).toMatchObject({ name: 'Реабілітація', misDepartmentId: 37 });
  });

  it('assigns a doctor to a department', async () => {
    render(<HandoverDepartmentAdmin />);
    await screen.findByText('Хірургія');
    await userEvent.click(screen.getByRole('button', { name: 'Призначити лікарів' }));
    await screen.findByText('Лікар Перший');
    await userEvent.click(screen.getByRole('checkbox', { name: /активний/ }));
    await userEvent.click(screen.getByRole('button', { name: 'Зберегти' }));
    await waitFor(() => expect(api.assignDepartmentMember).toHaveBeenCalledWith(
      'd1', 1, expect.objectContaining({ active: true, managesAssignments: false }),
    ));
  });
});