import { describe, it, expect, vi, beforeEach } from 'vitest';
import { act, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ThemeModeProvider } from '../../styles/ThemeContext';
import AdminPage from '../../pages/admin/AdminPage';

const equipmentGate = vi.hoisted(() => ({ EQUIPMENT_ENABLED: true }));
vi.mock('../../equipment/featureGate', () => equipmentGate);

const mockNavigate = vi.fn();
const mockLogout = vi.fn();
const mockGetUsers = vi.fn();
const mockGetStats = vi.fn();
const mockGetPermissions = vi.fn();
const mockGetCatalog = vi.fn();
const mockImportDataset = vi.fn();
const mockRunBackfill = vi.fn();
const mockRunRetention = vi.fn();
const mockUpdateRolePermission = vi.fn();
const mockClientGet = vi.fn();
const mockClientPut = vi.fn();
const authRole = vi.hoisted(() => ({ value: 'ADMINISTRATOR' }));

const emptyCatalog = {
  summary: { drugs: 0, interactions: 0, bySeverity: { low: 0, medium: 0, high: 0, critical: 0 }, lastImportAt: null },
  drugs: [],
  page: { content: [], totalElements: 0, totalPages: 0 },
};

vi.mock('react-router-dom', async () => {
  const actual = await vi.importActual('react-router-dom');
  return { ...actual, useNavigate: () => mockNavigate };
});

vi.mock('../../api/client', () => ({
  default: {
    get: (...args: unknown[]) => mockClientGet(...args),
    put: (...args: unknown[]) => mockClientPut(...args),
  },
}));

vi.mock('../../api/platform', () => ({
  adminApi: {
    getUsers: (...args: unknown[]) => mockGetUsers(...args),
    getStats: (...args: unknown[]) => mockGetStats(...args),
    getPermissions: (...args: unknown[]) => mockGetPermissions(...args),
    updateRolePermission: (...args: unknown[]) => mockUpdateRolePermission(...args),
    runLegacyBackfill: (...args: unknown[]) => mockRunBackfill(...args),
    runRetention: (...args: unknown[]) => mockRunRetention(...args),
  },
  auditApi: {
    list: vi.fn().mockResolvedValue({ data: { content: [] } }),
  },
  auditEventsApi: {
    search: vi.fn().mockResolvedValue({ data: { content: [], totalElements: 0, totalPages: 0, number: 0, size: 20 } }),
    detail: vi.fn(),
    objectHistory: vi.fn(),
  },
}));

vi.mock('../../api/medication', () => ({
  drugInteractionAdminApi: {
    getCatalog: (...args: unknown[]) => mockGetCatalog(...args),
    importDataset: (...args: unknown[]) => mockImportDataset(...args),
  },
}));

vi.mock('../../services/AuthContext', () => ({
  useAuth: () => ({
    user: { id: 0, login: 'admin', fullName: 'Адмін', role: authRole.value, email: 'admin@test.com', app: null },
    token: 'mock-token',
    isAuthenticated: true,
    logout: mockLogout,
    hasRole: (...roles: string[]) => roles.includes(authRole.value),
    hasPermission: () => true,
    permissions: ['AUDIT_ACCESS', 'PATIENT_VIEW'],
  }),
}));

const mockUsers = [
  { id: 1, login: 'doctor1', fullName: 'Доктор Іван', role: 'DOCTOR', email: 'doctor1@test.com', specialityCode: '', specialityName: '', phone: '', app: null },
  { id: 2, login: 'nurse1', fullName: 'Медсестра Олена', role: 'NURSE', email: 'nurse1@test.com', specialityCode: '', specialityName: '', phone: '', app: null },
];

const mockMatrix = {
  roles: ['DOCTOR', 'NURSE', 'HEAD_OF_DEPARTMENT', 'ADMINISTRATOR', 'PROSTHETIST', 'PROSTHETICS_ADMINISTRATOR'],
  permissions: [
    { code: 'EPISODE_CREATE', label: 'Створення епізоду', description: '', category: 'Клінічні операції' },
    { code: 'AUDIT_ACCESS', label: 'Журнал аудиту', description: '', category: 'Адміністрування' },
  ],
  grants: {
    DOCTOR: ['EPISODE_CREATE'],
    NURSE: [],
    HEAD_OF_DEPARTMENT: ['EPISODE_CREATE'],
    ADMINISTRATOR: ['AUDIT_ACCESS'],
    PROSTHETIST: [],
    PROSTHETICS_ADMINISTRATOR: [],
  },
};

function renderPage() {
  return act(async () => {
  render(
      <ThemeModeProvider>
          <AdminPage />
      </ThemeModeProvider>
    );
  });
}

describe('AdminPage', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    authRole.value = 'ADMINISTRATOR';
    mockGetUsers.mockResolvedValue({ data: mockUsers });
    mockGetStats.mockResolvedValue({ data: { totalUsers: 2, doctors: 1, nurses: 1, headsOfDepartment: 0, administrators: 1 } });
    mockGetPermissions.mockResolvedValue({ data: mockMatrix });
    mockGetCatalog.mockResolvedValue({ data: emptyCatalog });
  });

  it('sets document title on mount', async () => {
    await renderPage();
    expect(document.title).toBe('Адмін — Superhumans Lviv');
  });

  it('opens the global prescription archive from administration', async () => {
    await renderPage();
    await userEvent.click(screen.getByRole('button', { name: 'Архів листків призначень' }));
    expect(mockNavigate).toHaveBeenCalledWith('/prescriptions/archive');
  });

  it('renders the page title', async () => {
    await renderPage();
    expect(screen.getByText('Адміністративна панель')).toBeInTheDocument();
  });

  it('renders user rows after load', async () => {
    await renderPage();
    await waitFor(() => {
      expect(screen.getByText('Доктор Іван')).toBeInTheDocument();
      expect(screen.getByText('Медсестра Олена')).toBeInTheDocument();
    });
  });

  it('hides legacy import from auditors', async () => {
    authRole.value = 'AUDITOR';
    await renderPage();
    expect(screen.queryByText('Імпорт ЛЛП')).not.toBeInTheDocument();
  });

  it('opens legacy import from the administrator tab', async () => {
    mockClientGet.mockResolvedValueOnce({ data: [] });
    await renderPage();
    await userEvent.click(screen.getByRole('tab', { name: 'Імпорт ЛЛП' }));
    expect(await screen.findByText('Імпорт листків лікарських призначень')).toBeInTheDocument();
    expect(mockClientGet).toHaveBeenCalledWith('/admin/legacy-prescriptions/history');
  });

  it('renders tabs', async () => {
    await renderPage();
    expect(screen.getByText('Користувачі')).toBeInTheDocument();
    expect(screen.getByText('Доступи та ролі')).toBeInTheDocument();
    expect(screen.getByText('Журнал аудиту')).toBeInTheDocument();
    expect(screen.getByText('Статистика')).toBeInTheDocument();
  });

  it.each([true, false])('gates the administrator equipment tab (enabled=%s)', async (enabled) => {
    equipmentGate.EQUIPMENT_ENABLED = enabled;
    await renderPage();
    expect(screen.queryAllByRole('tab', { name: 'Доступ до обладнання' })).toHaveLength(enabled ? 1 : 0);
    expect(mockClientGet).not.toHaveBeenCalledWith('/equipment-checks/access');
  });

  it('hides the equipment access tab for a non-administrator', async () => {
    equipmentGate.EQUIPMENT_ENABLED = true;
    authRole.value = 'HEAD_OF_DEPARTMENT';
    await renderPage();
    expect(screen.queryByRole('tab', { name: 'Доступ до обладнання' })).not.toBeInTheDocument();
    expect(mockClientGet).not.toHaveBeenCalledWith('/equipment-checks/access');
  });

  it('renders the interaction catalog summary and pair rows for admin (#305)', async () => {
    mockGetCatalog.mockResolvedValue({ data: {
      summary: { drugs: 2, interactions: 1, bySeverity: { low: 0, medium: 0, high: 1, critical: 0 }, lastImportAt: '2026-09-23T10:00:00' },
      drugs: [
        { atcCode: 'M01AE01', ukrainianRaw: 'Ібупрофен 200 мг', genericEn: 'Ibuprofen' },
        { atcCode: 'N02BE01', ukrainianRaw: 'Парацетамол 500 мг', genericEn: 'Paracetamol' },
      ],
      page: { content: [{ drugAAtc: 'M01AE01', drugBAtc: 'N02BE01', severity: 'high', interaction: 'текст взаємодії', interactionId: 'DI-0001' }], totalElements: 1, totalPages: 1 },
    }});
    await renderPage();
    await userEvent.click(screen.getByRole('tab', { name: 'База взаємодій' }));
    await waitFor(() => {
      expect(screen.getByText('Парацетамол 500 мг')).toBeInTheDocument();
    });
    expect(screen.getByText('високо')).toBeInTheDocument();
    expect(screen.getByText(/Ст\. 1 із 1/)).toBeInTheDocument();
    expect(mockGetCatalog).toHaveBeenCalledWith({ severity: undefined, query: undefined, page: 0, size: 50 });
  });

  it('passes the severity filter into the catalog request (#305)', async () => {
    await renderPage();
    await userEvent.click(screen.getByRole('tab', { name: 'База взаємодій' }));
    await waitFor(() => expect(mockGetCatalog).toHaveBeenCalled());
    await userEvent.click(screen.getByRole('combobox', { name: 'Рівень взаємодії' }));
    await userEvent.click(await screen.findByRole('option', { name: 'високо' }));
    await waitFor(() => {
      expect(mockGetCatalog).toHaveBeenLastCalledWith({ severity: 'high', query: undefined, page: 0, size: 50 });
    });
  });
  it('renders the permission matrix with role columns and grants', async () => {
    await renderPage();
    await userEvent.click(screen.getByRole('tab', { name: 'Доступи та ролі' }));
    await waitFor(() => {
      expect(screen.getByText('Матриця доступів')).toBeInTheDocument();
    });
    expect(screen.getByText('Створення епізоду')).toBeInTheDocument();
    // DOCTOR holds EPISODE_CREATE, NURSE does not
    expect(screen.getByRole('checkbox', { name: 'Створення епізоду — Лікар' })).toBeChecked();
    expect(screen.getByRole('checkbox', { name: 'Створення епізоду — Медсестра' })).not.toBeChecked();
  });

  it('renders the Audit v2 console beside the legacy log in the audit tab', async () => {
    await renderPage();
    await userEvent.click(screen.getByRole('tab', { name: 'Журнал аудиту' }));
    await userEvent.click(screen.getByRole('button', { name: 'Переглянути' }));
    expect(await screen.findByTestId('audit-event-console')).toBeInTheDocument();
    expect(screen.getByText('Події (Audit v2)')).toBeInTheDocument();
  });

  it('runs the legacy backfill and shows the verification report', async () => {
    mockRunBackfill.mockResolvedValue({ data: {
      scanned: 10, inserted: 4, skippedExisting: 6, skippedInvalid: 0,
      httpRequestKind: 1, auditActionKind: 3,
      legacySourceCount: 10, backfilledCount: 10,
      checksumMismatches: [], verified: true,
    } });
    await renderPage();
    await userEvent.click(screen.getByRole('tab', { name: 'Журнал аудиту' }));
    await userEvent.click(screen.getByRole('button', { name: 'Запустити backfill' }));
    expect(mockRunBackfill).toHaveBeenCalledTimes(1);
    expect(await screen.findByTestId('backfill-report')).toBeInTheDocument();
    expect(screen.getByText('OK')).toBeInTheDocument();
  });

  it('mints a fresh intent ID per matrix save (#397)', async () => {
    mockUpdateRolePermission.mockResolvedValue({ data: {} });
    await renderPage();
    await userEvent.click(screen.getByRole('tab', { name: 'Доступи та ролі' }));
    await waitFor(() => {
      expect(screen.getByText('Матриця доступів')).toBeInTheDocument();
    });

    const intentOf = (calls: unknown[][]) =>
      (calls[0][3] as { auditActionId?: string }).auditActionId;

    await userEvent.click(screen.getByRole('checkbox', { name: 'Створення епізоду — Медсестра' }));
    await userEvent.click(screen.getByRole('button', { name: 'Зберегти зміни' }));
    await waitFor(() => {
      expect(mockUpdateRolePermission).toHaveBeenCalledTimes(1);
    });
    const firstId = intentOf(mockUpdateRolePermission.mock.calls);

    await userEvent.click(screen.getByRole('checkbox', { name: 'Створення епізоду — Медсестра' }));
    await userEvent.click(screen.getByRole('button', { name: 'Зберегти зміни' }));
    await waitFor(() => {
      expect(mockUpdateRolePermission).toHaveBeenCalledTimes(2);
    });
    const secondId = intentOf(mockUpdateRolePermission.mock.calls.slice(1));

    expect(firstId).toMatch(/^[0-9a-f-]{36}$/);
    expect(secondId).toMatch(/^[0-9a-f-]{36}$/);
    expect(secondId).not.toBe(firstId);
  });

  it('runs retention on demand and shows the archive report', async () => {
    mockRunRetention.mockResolvedValue({ data: {
      enabled: false, cutoff: '2026-10-03T00:00:00Z',
      archivedEvents: 0, archivedTargets: 0, archivedLegacy: 0,
      deletedOutboxByModule: {},
    } });
    await renderPage();
    await userEvent.click(screen.getByRole('tab', { name: 'Журнал аудиту' }));
    await userEvent.click(screen.getByRole('button', { name: 'Запустити retention' }));
    expect(mockRunRetention).toHaveBeenCalledTimes(1);
    expect(await screen.findByTestId('retention-report')).toBeInTheDocument();
    expect(screen.getByText('вимкнено (dry-run)')).toBeInTheDocument();
  });
});
