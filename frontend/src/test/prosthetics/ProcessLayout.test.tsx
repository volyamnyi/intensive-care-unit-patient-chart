import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Routes, Route } from 'react-router-dom';
import ProcessLayout from '@/pages/prosthetics/process/ProcessLayout';
import { flowInstanceApi, prostheticsOrderApi } from '@/api/prosthetics';
import ProcessDetail from '@/pages/prosthetics/process/ProcessDetail';

vi.mock('@/services/AuthContext', () => ({
  useAuth: () => ({
    user: { fullName: 'Test User', role: 'PROSTHETIST' },
    selectApp: vi.fn(),
    hasRole: vi.fn(),
    isAuthenticated: true,
    loading: false,
  }),
}));

vi.mock('@/prosthetics/ProstheticsContext', () => ({
  ProstheticsProvider: ({ children }: { children: React.ReactNode }) => <>{children}</>,
  useProsthetics: () => ({
    draft: { patientId: null, orderId: null, templateId: null },
    setDraftField: vi.fn(),
    resetDraft: vi.fn(),
    patient: null,
    orders: [],
    templates: [],
    loadingOrders: false,
    loadingTemplates: false,
    loadOrders: vi.fn(),
    loadTemplates: vi.fn(),
  }),
}));

describe('ProcessLayout', () => {
  it('renders navigation items', () => {
    render(
      <MemoryRouter initialEntries={['/prosthetics/process/proc-123']}>
        <Routes>
          <Route path="/prosthetics/process/:id" element={<ProcessLayout />}>
            <Route index element={<div>Detail Content</div>} />
          </Route>
        </Routes>
      </MemoryRouter>
    );

    expect(screen.getByText('Огляд')).toBeInTheDocument();
    expect(screen.getByText('Історія')).toBeInTheDocument();
    expect(screen.queryByText('Документи')).not.toBeInTheDocument();
    expect(screen.queryByText('Статистика')).not.toBeInTheDocument();
    expect(screen.getByText('Процес #proc-123')).toBeInTheDocument();
    expect(screen.getByText('Detail Content')).toBeInTheDocument();
  });
});

describe('ProcessDetail', () => {
  beforeEach(() => {
    global.fetch = vi.fn(() =>
      Promise.resolve({ ok: false, json: () => Promise.resolve({}) })
    ) as unknown as typeof fetch;
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it.each([
    ['TP-UL-01', 120, 'ПВ-26-13373-275', 'ПВ-26-13373-275'],
    ['TP-UL-02', 120, '??-26-13373-275', 'ПВ-26-13373-275'],
    ['TP-LL-02', 121, '??-26-13373-2401', 'ПН-26-13373-2401'],
  ] as const)('shows the MIS number for %s', async (templateName, documentTemplateId, orderNumber, expected) => {
    vi.spyOn(flowInstanceApi, 'getById').mockResolvedValue({
      data: { id: 'proc-123', templateName, patientId: '13373', orderId: 'local-id', orderNumber: 'MIS-13373-2401', status: 'NEW' },
    } as Awaited<ReturnType<typeof flowInstanceApi.getById>>);
    const lookup = vi.spyOn(prostheticsOrderApi, 'listMisDocuments').mockResolvedValue({
      data: [
        { documentId: 275, orderNumber: 'other' },
        { documentId: 2401, patientId: 42, orderNumber: 'wrong patient' },
        { documentId: 2401, patientId: 13373, documentTemplateId, orderNumber },
      ],
    } as Awaited<ReturnType<typeof prostheticsOrderApi.listMisDocuments>>);
    render(
      <MemoryRouter initialEntries={['/prosthetics/process/proc-123']}>
        <Routes>
          <Route path="/prosthetics/process/:id" element={<ProcessDetail />} />
        </Routes>
      </MemoryRouter>
    );
    expect(await screen.findByText(expected)).toBeInTheDocument();
    expect(lookup).toHaveBeenCalledWith('13373', expect.any(AbortSignal));
    expect(screen.queryByText(/MIS-13373-2401|local-id/)).not.toBeInTheDocument();
  });

  it('renders "Процес не знайдено" when instance is null', async () => {
    render(
      <MemoryRouter initialEntries={['/prosthetics/process/proc-123']}>
        <Routes>
          <Route path="/prosthetics/process/:id" element={<ProcessDetail />} />
        </Routes>
      </MemoryRouter>
    );

    await waitFor(() => {
      expect(screen.getByText('Процес не знайдено.')).toBeInTheDocument();
    });
  });
});
