import { describe, it, expect, vi, beforeEach } from 'vitest';
import { act, render, screen, fireEvent, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Routes, Route } from 'react-router-dom';
import ProductionPage from '@/pages/prosthetics/ProductionPage';
import type { ProductionSummary, ProductionWorkItem } from '@/prosthetics/types';

const productionApiMock = vi.hoisted(() => ({
  list: vi.fn(),
  summary: vi.fn(),
  detail: vi.fn(),
  getNormative: vi.fn(),
  updateNormative: vi.fn(),
  team: vi.fn(),
  attention: vi.fn(),
}));

vi.mock('@/api/prosthetics', () => ({
  productionApi: productionApiMock,
}));

let mockCanViewAll = true;

vi.mock('@/services/AuthContext', () => ({
  useAuth: () => ({
    user: { id: 5, login: 'prosthetist1', fullName: 'Іваненко Іван', role: 'PROSTHETIST' },
    isAuthenticated: true,
    loading: false,
    hasRole: (role: string) => role === 'PROSTHETIST',
    hasPermission: (permission: string) =>
      permission === 'PROSTHETICS_PRODUCTION_VIEW'
      || (mockCanViewAll && permission === 'PROSTHETICS_PRODUCTION_VIEW_ALL'),
  }),
}));

const item = (overrides: Partial<ProductionWorkItem> = {}): ProductionWorkItem => ({
  instanceId: 'i1',
  orderId: 'o1',
  patientId: '900001',
  patientPib: 'Бондаренко Тарас',
  prosthetistUserId: 5,
  prosthetistFullName: 'Іваненко Іван',
  orderNumber: 'MIS-900001-55',
  productCode: '06 24 09',
  productType: 'LOWER_LIMB',
  prosthesisType: 'Модульний',
  prescriptionDate: '2026-09-01',
  templateName: 'TP-UL-01',
  currentStageName: 'Формування',
  currentStepName: 'Моделювання',
  status: 'IN_PROGRESS',
  startTime: '2026-09-05T08:00:00',
  endTime: null,
  lastActivityAt: '2026-09-09T08:00:00',
  createdAt: '2026-09-05T08:00:00',
  updatedAt: '2026-09-09T08:00:00',
  elapsedSeconds: 345600,
  activeSeconds: 13740,
  idleSeconds: 2100,
  expectedActiveSeconds: null,
  activeDeviationSeconds: null,
  brakCount: 1,
  reworkCount: 0,
  failed: false,
  attentionFlags: [],
  ...overrides,
});

const summary: ProductionSummary = {
  totalItems: 2,
  inWork: 2,
  active: 2,
  paused: 0,
  completed: 0,
  failed: 0,
  brakItems: 1,
  reworkItems: 0,
  avgElapsedSeconds: 172800,
  avgActiveSeconds: 9000,
};

function mockOk(items: ProductionWorkItem[] = [item()], total = items.length) {
  productionApiMock.list.mockResolvedValue({
    data: { content: items, totalElements: total, totalPages: 1, number: 0, size: 20 },
  });
  productionApiMock.summary.mockResolvedValue({ data: summary });
  productionApiMock.getNormative.mockResolvedValue({
    data: { overdueMultiplier: 1.5, staleDays: 7 },
  });
  productionApiMock.team.mockResolvedValue({ data: [] });
  productionApiMock.attention.mockResolvedValue({ data: [] });
}

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/prosthetics/production']}>
      <Routes>
        <Route path="/prosthetics/production" element={<ProductionPage />} />
        <Route path="/prosthetics/process/:id/wizard" element={<div>Wizard Page</div>} />
        <Route path="/prosthetics/process/:id/done" element={<div>Done Page</div>} />
        <Route path="/prosthetics/process/:id/failed" element={<div>Failed Page</div>} />
      </Routes>
    </MemoryRouter>,
  );
}

describe('ProductionPage', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockCanViewAll = true;
  });

  it('renders KPI cards and rows after load', async () => {
    mockOk();
    renderPage();
    await waitFor(() => {
      expect(screen.getByText('Бондаренко Тарас')).toBeInTheDocument();
    });
    expect(screen.getByText('Моніторинг виробництва')).toBeInTheDocument();
    expect(screen.getByText('В роботі')).toBeInTheDocument();
    expect(screen.getByText('06 24 09')).toBeInTheDocument();
  });

  it('renders the prosthetist column before the product column', async () => {
    mockOk();
    const { container } = renderPage();
    await waitFor(() => {
      expect(screen.getByText('Бондаренко Тарас')).toBeInTheDocument();
    });
    const headers = within(container.querySelector('table') as HTMLElement)
      .getAllByRole('columnheader')
      .map((h) => h.textContent);
    expect(headers.indexOf('Протезист')).toBeGreaterThanOrEqual(0);
    expect(headers.indexOf('Виріб')).toBeGreaterThan(headers.indexOf('Протезист'));
    expect(headers.indexOf('Пацієнт')).toBeGreaterThan(headers.indexOf('Виріб'));
  });

  it('shows skeletons while loading', async () => {
    productionApiMock.list.mockReturnValue(new Promise(() => {}));
    productionApiMock.summary.mockReturnValue(new Promise(() => {}));
    await act(async () => { renderPage(); });
    expect(document.querySelectorAll('[data-slot="skeleton"]').length).toBeGreaterThan(0);
  });

  it('shows an error with retry and reloads on retry', async () => {
    // Route by params: the trend chart fetches with size 1000 and must not
    // consume the page's rejection (two list consumers race on mount).
    productionApiMock.list.mockImplementation(async (params) => {
      if ((params as { size?: number })?.size === 1000) {
        return { data: { content: [], totalElements: 0 } };
      }
      throw new Error('boom');
    });
    productionApiMock.summary.mockResolvedValue({ data: summary });
    renderPage();
    await waitFor(() => {
      expect(screen.getByText('Помилка')).toBeInTheDocument();
    });
    productionApiMock.list.mockImplementation(async (params) => {
      if ((params as { size?: number })?.size === 1000) {
        return { data: { content: [], totalElements: 0 } };
      }
      return {
        data: { content: [item()], totalElements: 1, totalPages: 1, number: 0, size: 20 },
      };
    });
    fireEvent.click(screen.getByRole('button', { name: 'Спробувати знову' }));
    await waitFor(() => {
      expect(screen.getByText('Бондаренко Тарас')).toBeInTheDocument();
    });
  });

  it('shows an empty state when there are no rows', async () => {
    productionApiMock.list.mockResolvedValue({
      data: { content: [], totalElements: 0, totalPages: 0, number: 0, size: 20 },
    });
    productionApiMock.summary.mockResolvedValue({ data: { ...summary, totalItems: 0 } });
    renderPage();
    await waitFor(() => {
      expect(screen.getByText('Немає виробів за поточними фільтрами')).toBeInTheDocument();
    });
  });

  it('passes the quality filter to the API', async () => {
    const user = userEvent.setup();
    mockOk();
    renderPage();
    await waitFor(() => {
      expect(screen.getByText('Бондаренко Тарас')).toBeInTheDocument();
    });
    await user.click(screen.getByRole('combobox', { name: 'Якість' }));
    await user.click(await screen.findByRole('option', { name: 'Є брак' }));
    await waitFor(() => {
      const last = productionApiMock.list.mock.calls.at(-1)?.[0] as { quality: string };
      expect(last.quality).toBe('BRAK');
    });
  });

  it('hides the scope selector without VIEW_ALL and sends no assigneeId', async () => {
    mockCanViewAll = false;
    mockOk();
    renderPage();
    await waitFor(() => {
      expect(screen.getByText('Бондаренко Тарас')).toBeInTheDocument();
    });
    expect(screen.queryByRole('combobox', { name: 'Чиї вироби' })).not.toBeInTheDocument();
    const last = productionApiMock.list.mock.calls.at(-1)?.[0] as { assigneeId?: number };
    expect(last.assigneeId).toBeUndefined();
  });

  it('paginates forward', async () => {
    productionApiMock.list.mockImplementation(async (params) => {
      const page = (params as { page?: number })?.page ?? 0;
      if ((params as { size?: number })?.size === 1000) {
        return { data: { content: [], totalElements: 0 } };
      }
      return {
        data: {
          content: [item()],
          totalElements: 45,
          totalPages: 3,
          number: page,
          size: 20,
        },
      };
    });
    productionApiMock.summary.mockResolvedValue({ data: summary });
    renderPage();
    await waitFor(() => {
      expect(screen.getByText(/Сторінка 1 з 3/)).toBeInTheDocument();
    });
    fireEvent.click(screen.getByRole('button', { name: 'Далі' }));
    await waitFor(() => {
      const last = productionApiMock.list.mock.calls.at(-1)?.[0] as { page: number };
      expect(last.page).toBe(1);
    });
    expect(screen.getByText(/Сторінка 2 з 3/)).toBeInTheDocument();
  });

  it('shows normative settings with VIEW_ALL and hides without', async () => {
    mockOk();
    const { unmount } = renderPage();
    await waitFor(() => {
      expect(screen.getByText('Бондаренко Тарас')).toBeInTheDocument();
    });
    expect(screen.getByText('Нормативи уваги')).toBeInTheDocument();
    unmount();

    mockCanViewAll = false;
    renderPage();
    await waitFor(() => {
      expect(screen.getByText('Бондаренко Тарас')).toBeInTheDocument();
    });
    expect(screen.queryByText('Нормативи уваги')).not.toBeInTheDocument();
  });

    it('shows the analytics section with VIEW_ALL and hides without', async () => {
    mockOk();
    const { unmount } = renderPage();
    await waitFor(() => {
      expect(screen.getByText('Динаміка виробництва')).toBeInTheDocument();
    });
    unmount();

    mockCanViewAll = false;
    renderPage();
    await waitFor(() => {
      expect(screen.getByText('Бондаренко Тарас')).toBeInTheDocument();
    });
    expect(screen.queryByText('Динаміка виробництва')).not.toBeInTheDocument();
  });

  it('opens the detail drawer on open', async () => {    mockOk();
    renderPage();
    await waitFor(() => {
      expect(screen.getByText('Бондаренко Тарас')).toBeInTheDocument();
    });
    fireEvent.click(screen.getByRole('button', { name: 'Відкрити' }));
    await waitFor(() => {
      expect(productionApiMock.detail).toHaveBeenCalledWith('i1', expect.anything());
    });
  });
  it('shows team and attention tabs with VIEW_ALL and hides team without', async () => {
    mockOk();
    const { unmount } = renderPage();
    await waitFor(() => {
      expect(screen.getByText('Бондаренко Тарас')).toBeInTheDocument();
    });
    expect(screen.getByRole('tab', { name: /Команда/ })).toBeInTheDocument();
    expect(screen.getByRole('tab', { name: /Потребують уваги/ })).toBeInTheDocument();
    unmount();

    mockCanViewAll = false;
    renderPage();
    await waitFor(() => {
      expect(screen.getByText('Бондаренко Тарас')).toBeInTheDocument();
    });
    expect(screen.queryByRole('tab', { name: /Команда/ })).not.toBeInTheDocument();
    expect(screen.getByRole('tab', { name: /Потребують уваги/ })).toBeInTheDocument();
  });

  it('renders the team table and drills down to items', async () => {
    const user = userEvent.setup();
    mockOk();
    productionApiMock.team.mockResolvedValue({
      data: [
        {
          userId: 5,
          fullName: 'Іваненко Іван',
          inWork: 2,
          paused: 0,
          completed: 1,
          failed: 0,
          brakItems: 1,
          reworkItems: 0,
          overdueItems: 1,
          activeSeconds: 3600,
        },
      ],
    });
    renderPage();
    await waitFor(() => {
      expect(screen.getByText('Бондаренко Тарас')).toBeInTheDocument();
    });
    await user.click(screen.getByRole('tab', { name: /Команда/ }));
    await waitFor(() => {
      expect(productionApiMock.team).toHaveBeenCalled();
    });
    expect(screen.getByText('Іваненко Іван')).toBeInTheDocument();
    expect(screen.getByText('Прострочені')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Вироби' }));
    await waitFor(() => {
      const last = productionApiMock.list.mock.calls.at(-1)?.[0] as { assigneeId?: number };
      expect(last.assigneeId).toBe(5);
    });
    expect(screen.getByText(/Протезист: Іваненко Іван/)).toBeInTheDocument();
  });

  it('renders the attention queue with flag badges and opens the drawer', async () => {
    const user = userEvent.setup();
    const flagged = item({ instanceId: 'flag-1', attentionFlags: ['OVERDUE', 'REPEAT_BRAK'] });
    mockOk();
    productionApiMock.attention.mockResolvedValue({ data: [flagged] });
    productionApiMock.detail.mockResolvedValue({
      data: {
        workItem: flagged,
        timeline: [],
        brakEvents: [],
        branches: [],
        order: null,
        patient: { id: '900001', pib: 'Бондаренко Тарас' },
        patientDetailsVisible: false,
        documents: [],
        matchedDocument: null,
        documentsUnknown: false,
      },
    });
    renderPage();
    await waitFor(() => {
      expect(screen.getByText('Бондаренко Тарас')).toBeInTheDocument();
    });
    await user.click(screen.getByRole('tab', { name: /Потребують уваги/ }));
    await waitFor(() => {
      expect(productionApiMock.attention).toHaveBeenCalled();
    });
    expect(screen.getByText('Прострочено')).toBeInTheDocument();
    expect(screen.getByText('Повторний брак')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Відкрити' }));
    await waitFor(() => {
      expect(productionApiMock.detail).toHaveBeenCalledWith('flag-1', expect.anything());
    });
  });
});
