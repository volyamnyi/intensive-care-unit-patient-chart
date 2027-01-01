import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ThemeModeProvider } from '../../styles/ThemeContext';
import PrescriptionPage from '../../pages/prescription/PrescriptionPage';

const mockNavigate = vi.fn();
const mockSearchByModule = vi.fn();
const mockGetByPatient = vi.fn();
const mockCreate = vi.fn();
const mockDepartments = vi.fn();
const mockPprRoster = vi.fn();
const mockChangePatientPpr = vi.fn();
let mockHasPermission: (code: string) => boolean = () => true;

vi.mock('react-router-dom', async () => {
  const actual = await vi.importActual('react-router-dom');
  return { ...actual, useNavigate: () => mockNavigate };
});

vi.mock('../../api/platform', () => ({
  patientApi: {
    searchByModule: (...args: unknown[]) => mockSearchByModule(...args),
    getById: vi.fn(),
  },
}));

vi.mock('../../api/medication', () => ({
  prescriptionApi: {
    getByPatient: (...args: unknown[]) => mockGetByPatient(...args),
    create: (...args: unknown[]) => mockCreate(...args),
  },
}));

vi.mock('../../api/shiftHandover', () => ({
  shiftHandoverApi: {
    departments: (...args: unknown[]) => mockDepartments(...args),
    pprRoster: (...args: unknown[]) => mockPprRoster(...args),
    changePatientPpr: (...args: unknown[]) => mockChangePatientPpr(...args),
  },
}));

vi.mock('../../services/AuthContext', () => ({
  useAuth: () => ({
    user: { id: 0, login: 'doctor1', fullName: 'Доктор', role: 'DOCTOR', email: 'd@test.com', app: null },
    token: 'mock-token',
    isAuthenticated: true,
    logout: vi.fn(),
    hasRole: (...roles: string[]) => roles.includes('DOCTOR'),
    hasPermission: (code: string) => mockHasPermission(code),
    permissions: ['PRESCRIPTION_CREATE'],
  }),
}));

function makePatient(over: Record<string, unknown> = {}) {
  return {
    id: 1001,
    fullName: 'Петренко Іван',
    birthDate: '1960-01-01T00:00:00',
    sexCode: 'MAL',
    address: '',
    phone: '',
    email: '',
    bloodGroup: '',
    rhFactor: '',
    departmentId: 19,
    room: '1',
    bed: '2',
    doctorName: '',
    ...over,
  };
}

function makeList(id: string) {
  return {
    id,
    patientId: 1001,
    hospitalizationId: null,
    departmentId: null,
    documentName: 'Листок',
    status: 'Active' as const,
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
  };
}

function renderPage() {
  return render(
    <ThemeModeProvider>
      <PrescriptionPage />
    </ThemeModeProvider>
  );
}

describe('PrescriptionPage', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockHasPermission = () => true;
    localStorage.clear();
    mockDepartments.mockResolvedValue([{
      id: 'hd-surgery', name: 'Хірургія', parentName: null, misDepartmentId: 19,
      member: true, managesAssignments: false, activeEpisodes: 0, lastHandoverDate: null,
    }]);
    mockPprRoster.mockResolvedValue({
      departmentId: 'hd-surgery', canChangePpr: true, blockedReason: null, states: [],
    });
    // surgery department (id 19) is the default; both patients are in surgery
    mockSearchByModule.mockResolvedValue({ data: [makePatient({ id: 1001 }), makePatient({ id: 1002, fullName: 'Коваленко Олена' })] });
  });

  it('fetches the medication roster once via searchByModule', async () => {
    mockGetByPatient.mockResolvedValue({ data: [] });
    renderPage();

    await screen.findByText('Петренко Іван');
    expect(mockSearchByModule).toHaveBeenCalledTimes(1);
    expect(mockSearchByModule).toHaveBeenCalledWith(
      'medication',
      '',
      expect.any(AbortSignal),
    );
  });

  it('renders the ППР column left of Номер and batch-loads patient states', async () => {
    mockGetByPatient.mockResolvedValue({ data: [] });
    mockPprRoster.mockResolvedValue({
      departmentId: 'hd-surgery', canChangePpr: true, blockedReason: null,
      states: [{
        departmentId: 'hd-surgery', patientId: 1001, active: true, comment: 'Під наглядом',
        version: 1, lastActorId: 2, lastActorRole: 'DOCTOR', lastChangedAt: '2026-12-01T07:05:00Z',
      }],
    });
    renderPage();

    await screen.findByText('Петренко Іван');
    const headers = screen.getAllByRole('columnheader').map(header => header.textContent?.trim());
    expect(headers[0]).toBe('ППР');
    expect(headers[1]).toBe('Номер');
    await waitFor(() => expect(mockPprRoster).toHaveBeenCalledWith('hd-surgery', [1001, 1002]));
    expect(screen.getByRole('button', { name: 'ППР: Петренко Іван' })).toHaveTextContent('ППР');
    expect(screen.getByRole('button', { name: 'ППР: Коваленко Олена' })).toHaveTextContent('—');
  });

  it('passes an abort signal to per-patient list requests', async () => {
    mockGetByPatient.mockResolvedValue({ data: [] });
    renderPage();

    await screen.findByText('Петренко Іван');
    expect(mockGetByPatient).toHaveBeenCalled();
    for (const call of mockGetByPatient.mock.calls) {
      expect(call[1]).toBeInstanceOf(AbortSignal);
    }
  });

  it('keeps imports out of the working drawer and links to the patient archive', async () => {
    mockGetByPatient.mockResolvedValue({ data: [
      { ...makeList('old'), imported: true, status: 'Finished', documentName: 'Зі старої системи' },
      { ...makeList('reopened'), imported: true, status: 'Saved', documentName: 'Повернуто з архіву' },
      { ...makeList('here'), imported: false, status: 'Finished', documentName: 'Створено тут' },
    ] });
    renderPage();
    const row = (await screen.findByText('Петренко Іван')).closest('tr')!;
    await userEvent.click(within(row).getByRole('button', { name: /Відкрити/ }));
    expect(await screen.findByText('Створено тут')).toBeInTheDocument();
    expect(screen.queryByText('Зі старої системи')).not.toBeInTheDocument();
    expect(screen.getByText('Повернуто з архіву')).toBeInTheDocument();
    expect(screen.getByText('(Імпортований)')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Архів листків пацієнта' }));
    expect(mockNavigate).toHaveBeenCalledWith('/prescriptions/archive?patientId=1001');
  });

  it('shows Відкрити for every patient, creation lives inside the drawer', async () => {
    // 1001 has no list, 1002 has one
    mockGetByPatient.mockImplementation((patientId: number) =>
      Promise.resolve({ data: patientId === 1002 ? [makeList('L-1002')] : [] })
    );

    renderPage();

    expect(await screen.findByText('Петренко Іван')).toBeInTheDocument();
    expect(screen.getByText('Коваленко Олена')).toBeInTheDocument();

    // the Дії column offers only «Відкрити» for every patient
    expect(screen.getAllByRole('button', { name: /Відкрити/ })).toHaveLength(2);
    expect(screen.queryByRole('button', { name: /Створити/ })).not.toBeInTheDocument();
  });

  it('toggle splits surgery (19) and rehab (37) and persists the choice', async () => {
    mockGetByPatient.mockResolvedValue({ data: [] });
    mockSearchByModule.mockResolvedValue({
      data: [
        makePatient({ id: 1001, departmentId: 19 }),
        makePatient({ id: 1002, fullName: 'Коваленко Олена', departmentId: 37 }),
      ],
    });

    renderPage();

    // default toggle is surgery → only the 19-patient is listed
    expect(await screen.findByText('Петренко Іван')).toBeInTheDocument();
    expect(screen.queryByText('Коваленко Олена')).not.toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Реабілітація' }));

    expect(await screen.findByText('Коваленко Олена')).toBeInTheDocument();
    expect(screen.queryByText('Петренко Іван')).not.toBeInTheDocument();
    expect(localStorage.getItem('prescDept')).toBe('rehab');
  });

  it('shows skeleton rows while loading', async () => {
    let resolveRoster!: (value: unknown) => void;
    mockSearchByModule.mockReturnValueOnce(new Promise(resolve => { resolveRoster = resolve; }));

    renderPage();

    expect(await screen.findByTestId('patients-loading')).toBeInTheDocument();

    resolveRoster!({ data: [] });
    await screen.findByText('Немає пацієнтів у відділенні');
  });

  it('shows an error with retry that refetches the roster', async () => {
    mockGetByPatient.mockResolvedValue({ data: [] });
    mockSearchByModule
      .mockRejectedValueOnce({ response: { data: { message: 'MIS недоступна' } } })
      .mockResolvedValueOnce({ data: [makePatient({ id: 1001 })] });

    renderPage();

    expect(await screen.findByText('MIS недоступна')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: /Спробувати ще/ }));

    expect(await screen.findByText('Петренко Іван')).toBeInTheDocument();
    expect(mockSearchByModule).toHaveBeenCalledTimes(2);
  });

  it('shows the empty state when the department has no patients', async () => {
    mockSearchByModule.mockResolvedValue({ data: [] });

    renderPage();

    expect(await screen.findByText('Немає пацієнтів у відділенні')).toBeInTheDocument();
  });

  it('creates a list from the drawer and navigates to the detail page', async () => {
    mockGetByPatient.mockImplementation((patientId: number) =>
      Promise.resolve({ data: patientId === 1001 ? [makeList('L-1001')] : [] })
    );
    mockCreate.mockResolvedValue({ data: makeList('NEW-1') });

    renderPage();

    // open the drawer for Коваленко (1002) via her row's «Відкрити» button
    const kovalenkoCell = await screen.findByText('Коваленко Олена');
    const row = kovalenkoCell.closest('tr');
    expect(row).not.toBeNull();
    const openBtn = within(row!).getByRole('button', { name: /Відкрити/ });
    expect(openBtn).not.toBeNull();
    await userEvent.click(openBtn);

    // the drawer offers «Створити листок» at the top of the lists section
    const createBtn = await screen.findByRole('button', { name: /Створити листок/ });
    await userEvent.click(createBtn);

    await waitFor(() => {
      expect(mockCreate).toHaveBeenCalledTimes(1);
      expect(mockCreate).toHaveBeenCalledWith({ patientId: '1002' });
    });
    await waitFor(() => {
      expect(mockNavigate).toHaveBeenCalledWith('/prescriptions/doctor/NEW-1');
    });
  });

  it('shows an error message when creation fails', async () => {
    mockGetByPatient.mockResolvedValue({ data: [] });
    mockCreate.mockRejectedValue({ response: { data: { message: 'Створення заборонено' } } });

    renderPage();

    // open the drawer for the first patient, then create from inside it
    const openButtons = await screen.findAllByRole('button', { name: /Відкрити/ });
    await userEvent.click(openButtons[0]);

    const createBtn = await screen.findByRole('button', { name: /Створити листок/ });
    await userEvent.click(createBtn);

    await waitFor(() => {
      expect(screen.getByText('Створення заборонено')).toBeInTheDocument();
    });
  });

  it('hides Створити листок without the PRESCRIPTION_LIST_CREATE permission', async () => {
    mockGetByPatient.mockResolvedValue({ data: [] });
    mockHasPermission = (code: string) => code !== 'PRESCRIPTION_LIST_CREATE';

    renderPage();

    const openButtons = await screen.findAllByRole('button', { name: /Відкрити/ });
    await userEvent.click(openButtons[0]);

    // the drawer opens but offers no creation entry point
    expect(await screen.findByText('Немає листків призначень')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Створити листок/ })).not.toBeInTheDocument();
    expect(mockCreate).not.toHaveBeenCalled();
  });

  it('row status: empty and open lists show «В ході», finished-only shows «Завершено»', async () => {
    // roster rows are patients under treatment by construction: even a row
    // without lists is «В ході», never «Заплановано»
    mockSearchByModule.mockResolvedValue({ data: [
      makePatient({ id: 1001 }),
      makePatient({ id: 1002, fullName: 'Коваленко Олена' }),
      makePatient({ id: 1003, fullName: 'Сидоренко Василь' }),
      makePatient({ id: 1004, fullName: 'Тест Виписаний', patientStatus: 'CMP' }),
    ]});
    mockGetByPatient.mockImplementation((patientId: number) => {
      if (patientId === 1002) return Promise.resolve({ data: [makeList('L-1002')] });
      if (patientId === 1003) {
        return Promise.resolve({ data: [{ ...makeList('L-1003'), status: 'Finished' as const }] });
      }
      if (patientId === 1004) return Promise.resolve({ data: [makeList('L-1004')] });
      return Promise.resolve({ data: [] });
    });

    renderPage();
    await screen.findByText('Сидоренко Василь');

    const rowOf = (name: string) => screen.getByText(name).closest('tr') as HTMLElement;
    expect(within(rowOf('Петренко Іван')).getByText('В ході')).toBeInTheDocument();
    expect(within(rowOf('Коваленко Олена')).getByText('В ході')).toBeInTheDocument();
    expect(within(rowOf('Сидоренко Василь')).getByText('Завершено')).toBeInTheDocument();
    // MIS stay state wins over the open list
    expect(within(rowOf('Тест Виписаний')).getByText('Виписано')).toBeInTheDocument();
    expect(screen.queryByText('Заплановано')).not.toBeInTheDocument();
  });
});
