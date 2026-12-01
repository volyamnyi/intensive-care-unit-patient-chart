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
    registryDepartments: vi.fn(),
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
    api.registryDepartments.mockResolvedValue([
      { id: 'd1', name: 'Хірургія', parentName: 'Хірургія', misDepartmentId: 19, member: true,
        managesAssignments: true, activeEpisodes: 3, lastHandoverDate: null },
    ]);
    platform.getDoctors.mockResolvedValue({
      data: [{ id: 1, login: 'doc1', fullName: 'Лікар Перший', role: 'DOCTOR', email: '', specialityCode: '', specialityName: '', phone: '', app: null }],
    } as any);
    api.departmentMembers.mockResolvedValue([]);
    api.registerDepartment.mockResolvedValue({
      departmentId: 'd2', name: 'Реабілітація', parentName: null, misDepartmentId: 37, created: true,
    });
    api.assignDepartmentMember.mockResolvedValue({ id: 'd1', version: 1 });
  });

  it('registers a fixed department without typing its name or MIS id', async () => {
    const onChanged = vi.fn();
    render(<HandoverDepartmentAdmin onChanged={onChanged} />);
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
    expect(await screen.findByText(/зареєстровано\. Протилежна роль/)).toBeInTheDocument();
    expect(onChanged).toHaveBeenCalled();
  });

  it('does not offer to register a department that already exists', async () => {
    api.registryDepartments.mockResolvedValue([
      { id: 'd1', name: 'Хірургія', parentName: null, misDepartmentId: 19, member: true,
        managesAssignments: true, activeEpisodes: 3, lastHandoverDate: null },
      { id: 'd2', name: 'Реабілітація', parentName: null, misDepartmentId: 37, member: true,
        managesAssignments: true, activeEpisodes: 0, lastHandoverDate: null },
    ]);
    render(<HandoverDepartmentAdmin />);
    expect(await screen.findByText('Реабілітація')).toBeInTheDocument();
    expect(screen.getByRole('option', { name: 'Усі відділення вже зареєстровані' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Зареєструвати відділення' })).toBeDisabled();
    expect(api.registerDepartment).not.toHaveBeenCalled();
  });

  it('matches a registered department by MIS id even when its stored label differs', async () => {
    api.registryDepartments.mockResolvedValue([
      { id: 'd1', name: 'Хірургічне відділення', parentName: null, misDepartmentId: 19, member: true,
        managesAssignments: true, activeEpisodes: 3, lastHandoverDate: null },
    ]);
    render(<HandoverDepartmentAdmin />);
    expect(await screen.findByText('Хірургічне відділення')).toBeInTheDocument();
    const select = screen.getByLabelText('Відділення');
    expect(screen.getByRole('option', { name: 'Хірургія (MIS 19) — вже зареєстровано' })).toBeDisabled();
    expect(select).toHaveValue('37');
  });

  it('reports a repeated registration as an update instead of a duplicate', async () => {
    api.registerDepartment.mockResolvedValue({
      departmentId: 'd1', name: 'Реабілітація', parentName: null, misDepartmentId: 37, created: false,
    });
    render(<HandoverDepartmentAdmin />);
    await screen.findByText('Хірургія');
    await userEvent.click(screen.getByRole('button', { name: 'Зареєструвати відділення' }));
    expect(await screen.findByText(/уже було зареєстроване — дані оновлено/)).toBeInTheDocument();
  });

  it('refreshes the registry and explains a conflict instead of showing the raw 409', async () => {
    api.registerDepartment.mockRejectedValue({
      response: { status: 409, data: { message: 'Паралельна операція вже створила цей запис.' } },
    });
    render(<HandoverDepartmentAdmin />);
    await screen.findByText('Хірургія');
    await userEvent.click(screen.getByRole('button', { name: 'Зареєструвати відділення' }));
    expect(await screen.findByText(/Відділення вже зареєстроване — список оновлено/)).toBeInTheDocument();
    await waitFor(() => expect(api.registryDepartments).toHaveBeenCalledTimes(2));
    expect(screen.queryByText('Паралельна операція вже створила цей запис.')).not.toBeInTheDocument();
  });

  it('shows the MIS id of a department instead of its raw UUID', async () => {
    render(<HandoverDepartmentAdmin />);
    await screen.findByText('Хірургія');
    expect(screen.getByText('MIS 19 · активних листків: 3')).toBeInTheDocument();
    expect(screen.queryByText(/id: d1/)).not.toBeInTheDocument();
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
