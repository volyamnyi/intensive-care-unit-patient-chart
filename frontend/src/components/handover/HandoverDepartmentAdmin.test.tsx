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
      { id: 'd1', name: 'Хірургія', parentName: 'Хірургія', member: true, managesAssignments: true, activeEpisodes: 3, lastHandoverDate: null },
    ]);
    platform.getDoctors.mockResolvedValue({
      data: [{ id: 1, login: 'doc1', fullName: 'Лікар Перший', role: 'DOCTOR', email: '', specialityCode: '', specialityName: '', phone: '', app: null }],
    } as any);
    api.departmentMembers.mockResolvedValue([]);
    api.registerDepartment.mockResolvedValue({ departmentId: 'd2', name: 'Реабілітація', parentName: null, misDepartmentId: 37 });
    api.assignDepartmentMember.mockResolvedValue({ id: 'd1', version: 1 });
  });

  it('registers a fixed department without typing its name or MIS id', async () => {
    render(<HandoverDepartmentAdmin />);
    expect(await screen.findByText('Хірургія')).toBeInTheDocument();
    expect(screen.queryByLabelText('Назва відділення')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('Батьківська назва')).not.toBeInTheDocument();
    expect(screen.queryByLabelText('MIS-id відділення')).not.toBeInTheDocument();

    const select = screen.getByLabelText('Відділення');
    expect(select).toHaveValue('37');
    expect(screen.getByRole('option', { name: 'Хірургія (MIS 19) — вже зареєстровано' })).toBeDisabled();

    await userEvent.selectOptions(select, '37');
    await userEvent.click(screen.getByRole('button', { name: 'Зареєструвати відділення' }));
    await waitFor(() => expect(api.registerDepartment).toHaveBeenCalled());
    const call = api.registerDepartment.mock.calls[0];
    expect(call[1]).toEqual({ name: 'Реабілітація', parentName: null, misDepartmentId: 37 });
  });

  it('does not offer to register a department that already exists', async () => {
    api.departments.mockResolvedValue([
      { id: 'd1', name: 'Хірургія', parentName: null, member: true, managesAssignments: true, activeEpisodes: 3, lastHandoverDate: null },
      { id: 'd2', name: 'Реабілітація', parentName: null, member: true, managesAssignments: true, activeEpisodes: 0, lastHandoverDate: null },
    ]);
    render(<HandoverDepartmentAdmin />);
    expect(await screen.findByText('Реабілітація')).toBeInTheDocument();
    expect(screen.getByRole('option', { name: 'Усі відділення вже зареєстровані' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Зареєструвати відділення' })).toBeDisabled();
    expect(api.registerDepartment).not.toHaveBeenCalled();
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