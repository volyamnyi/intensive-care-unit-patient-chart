import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { shiftHandoverApi, type CurrentHandover, type HandoverCalendar as CalendarResponse } from '@/api/shiftHandover';
import ShiftHandoverPage from '@/pages/shiftHandover/ShiftHandoverPage';

vi.mock('@/lib/printPdf', () => ({ printPdfBlob: vi.fn().mockResolvedValue(undefined) }));
vi.mock('@/services/AuthContext', () => ({
  useAuth: () => ({ user: { fullName: 'Test Doctor', role: 'DOCTOR' }, hasRole: () => false, hasPermission: () => false, isAuthenticated: true, loading: false }),
}));

vi.mock('@/api/shiftHandover', () => ({
  shiftHandoverApi: {
    current: vi.fn(), progress: vi.fn(), noShow: vi.fn(), reassignRecipient: vi.fn(),
    amendments: vi.fn(), createReport: vi.fn(), reportPdf: vi.fn(), reports: vi.fn(),
     draftReportPdf: vi.fn(), departments: vi.fn(), departmentDoctors: vi.fn(), departmentPrescriptionLists: vi.fn(),
     acceptanceBrief: vi.fn(), noShowEscalations: vi.fn(), acknowledgeNoShowEscalation: vi.fn(),
     calendar: vi.fn(), confirmDuty: vi.fn(), handoverPpr: vi.fn(), patientPprHistory: vi.fn(),
  },
}));

const api = vi.mocked(shiftHandoverApi);
const id = '11111111-1111-4111-8111-111111111111';
const departmentId = '22222222-2222-4222-8222-222222222222';

function emptyCalendar(): CalendarResponse {
  return {
    departmentId, zone: 'Europe/Kyiv', serverNow: '2026-12-01T07:00:00Z', currentDate: '2026-12-01',
    nextBoundary: '2026-12-02T07:00:00Z', from: '2026-11-30', to: '2026-12-08', days: [],
  };
}

function current(status = 'AWAITING_ACCEPTANCE'): CurrentHandover {
  return {
    handover: {
      handover: { id, version: 5, revision: 2, status },
      departmentId, incomingDate: '2026-11-27', outgoingDoctorId: 1, incomingDoctorId: 2,
      originalIncomingDoctorId: 2, assignmentEpoch: 0, noShow: false, summary: 'Synthetic confirmed summary', noIssues: false,
    },
    role: 'DOCTOR', shift: { date: '2026-11-27' }, noImplicitCreation: true,
    progress: {
      allowedActions: ['NO_SHOW'], blockingReasons: [], reviewProgress: { totalCards: 0, reviewedCards: 0, unreviewedCards: 0, sourceAcknowledged: false },
      dataFreshness: { status: 'MANUAL_ATTESTED', manual: true, sourceType: 'MANUAL_FALLBACK', contentVersion: 0, sourceRevision: 2, sourceAttestationId: id, attestedAt: null, frozenAt: null, note: 'Synthetic only' },
    },
  };
}

beforeEach(() => {
  vi.clearAllMocks();
  api.amendments.mockResolvedValue({ items: [], total: 0, page: 0, size: 100 });
  api.reports.mockResolvedValue({ items: [], total: 0, page: 0, size: 20 });
  api.noShow.mockResolvedValue({ id, version: 6, revision: 2, status: 'AWAITING_ACCEPTANCE' });
  api.draftReportPdf.mockResolvedValue(new Blob(['%PDF-1.7'], { type: 'application/pdf' }));
  api.departments.mockResolvedValue([{ id: departmentId, name: 'ICU (інтенсивна терапія)',
    parentName: 'Хірургія', misDepartmentId: null, member: true, managesAssignments: true,
    activeEpisodes: 3, lastHandoverDate: null }]);
  api.departmentDoctors.mockResolvedValue([{ userId: 2, login: 'incoming', fullName: 'Incoming Doctor',
    managesAssignments: false }]);
  api.departmentPrescriptionLists.mockResolvedValue([]);
  api.calendar.mockResolvedValue(emptyCalendar());
  api.handoverPpr.mockResolvedValue({
    handoverId: id, revision: 2, departmentId, frozen: false, frozenAt: null, patients: [],
  });
  api.acceptanceBrief.mockResolvedValue({
    specialAttentionPatients: [], unresolvedProblems: [], incompleteOrders: [],
    nextShiftTasks: [], monitoringPatients: [], plannedEvacuations: [],
  });
  api.noShowEscalations.mockResolvedValue([]);
  vi.stubGlobal('crypto', { randomUUID: () => '33333333-3333-4333-8333-333333333333' });
});

function renderPage(entry = '/shift-handover') {
  return render(<MemoryRouter initialEntries={[entry]}><ShiftHandoverPage /></MemoryRouter>);
}

describe('ShiftHandoverPage', () => {
  it('loads the only department automatically and does not invent an empty-state zero', async () => {
    api.current.mockResolvedValue(null);
    renderPage();
    await waitFor(() => expect(screen.getByLabelText('Відділення')).toHaveValue(departmentId));
    expect(screen.getByRole('option', { name: /Хірургія → ICU/ })).toBeInTheDocument();
    expect(screen.queryByText(/ви член/)).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^Завантажити$/ })).not.toBeInTheDocument();
    await waitFor(() => expect(api.current).toHaveBeenCalledWith(departmentId));
    await waitFor(() => expect(screen.queryByText('Завантаження…')).not.toBeInTheDocument());
    expect(screen.queryByText('Немає поточної передачі')).not.toBeInTheDocument();
    expect(screen.queryByText(/Немає даних ≠ нуль клінічних подій/)).not.toBeInTheDocument();
    expect(screen.queryByText('Архів відділення')).not.toBeInTheDocument();
    expect(api.noShow).not.toHaveBeenCalled();
  });

  it('opens the department from a prescription-list deep link without an extra click', async () => {
    api.current.mockResolvedValue(current());
    renderPage(`/shift-handover?department=${departmentId}`);

    await waitFor(() => expect(api.current).toHaveBeenCalledWith(departmentId));
    expect(await screen.findByText('Synthetic confirmed summary')).toBeInTheDocument();
    expect(screen.getByLabelText('Відділення')).toHaveValue(departmentId);
  });

  it('renders server progress and manual unavailable source honestly', async () => {
    api.current.mockResolvedValue(current());
    renderPage();
    await waitFor(() => expect(screen.getByLabelText('Відділення')).toHaveValue(departmentId));
    expect(await screen.findByText('Synthetic confirmed summary')).toBeInTheDocument();
    expect(screen.getAllByText(/Ручний резерв/).length).toBeGreaterThan(0);
    expect(screen.getByText(/Ручний резерв засвідчено/)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /Відкрити оригінальну пам’ятку окремо/ })).toHaveAttribute('href', '/handover/algorithm.png');
  });

  it('submits NO_SHOW with actual server version/revision and a nonblank reason, then reloads', async () => {
    api.current.mockResolvedValue(current());
    renderPage();
    await waitFor(() => expect(screen.getByLabelText('Відділення')).toHaveValue(departmentId));
    await screen.findByRole('button', { name: 'Зафіксувати неприбуття' });
    await userEvent.type(screen.getByLabelText('Причина неприбуття'), 'Synthetic no-show');
    await userEvent.click(screen.getByRole('button', { name: 'Зафіксувати неприбуття' }));
    await waitFor(() => expect(api.noShow).toHaveBeenCalledWith(id, {
      requestKey: '33333333-3333-4333-8333-333333333333', expectedVersion: 5, revision: 2,
    }, 'Synthetic no-show'));
    expect(await screen.findByText(/Прийняття заблоковано/)).toBeInTheDocument();
  });

  it('prints a draft before acceptance with an explicit not-accepted notice', async () => {
    api.current.mockResolvedValue(current());
    renderPage();
    await waitFor(() => expect(screen.getByLabelText('Відділення')).toHaveValue(departmentId));
    const draft = await screen.findByRole('button', { name: 'Друкувати чернетку (не прийнято)' });
    expect(screen.queryByRole('button', { name: 'Створити незмінний PDF' })).toBeDisabled();
    await userEvent.click(draft);
    await waitFor(() => expect(api.draftReportPdf).toHaveBeenCalledWith(id, 2));
    expect(await screen.findByText(/Чернетку передано діалогу друку.*НЕ ПРИЙНЯТО/)).toBeInTheDocument();
    expect(api.createReport).not.toHaveBeenCalled();
  });

  it('loads a selected department when several exist and needs no manual confirmation', async () => {
    const other = '44444444-4444-4444-8444-444444444444';
    api.departments.mockResolvedValue([
      { id: departmentId, name: 'ICU (інтенсивна терапія)', parentName: 'Хірургія',
        misDepartmentId: null, member: true, managesAssignments: true, activeEpisodes: 3, lastHandoverDate: null },
      { id: other, name: 'Реабілітація', parentName: null,
        misDepartmentId: 37, member: true, managesAssignments: false, activeEpisodes: null, lastHandoverDate: '2026-11-26' },
    ]);
    api.current.mockResolvedValue(current());
    renderPage();
    const select = await screen.findByLabelText('Відділення');
    await waitFor(() => expect(select).toHaveValue(''));
    expect(screen.queryByRole('button', { name: /^Завантажити$/ })).not.toBeInTheDocument();
    expect(api.current).not.toHaveBeenCalled();
    await userEvent.selectOptions(select, departmentId);
    await waitFor(() => expect(api.current).toHaveBeenCalledWith(departmentId));
  });

  it('does not offer a manual UUID field when no departments are available', async () => {
    api.departments.mockResolvedValue([]);
    renderPage();
    expect(await screen.findByText(/Немає відділень, доступних цьому користувачу/)).toBeInTheDocument();
    expect(screen.queryByPlaceholderText('00000000-0000-0000-0000-000000000000')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^Завантажити$/ })).not.toBeInTheDocument();
    expect(screen.getByLabelText('Відділення')).toHaveValue('');
  });

  it('keeps server errors visible and lets the user retry the automatic load', async () => {
    api.current.mockRejectedValueOnce(new Error('synthetic backend failure')).mockResolvedValue(current());
    renderPage();
    expect(await screen.findByText(/synthetic backend failure/)).toBeInTheDocument();
    expect(screen.getByText('Помилка')).toBeInTheDocument();
    expect(screen.queryByText('Немає поточної передачі')).not.toBeInTheDocument();
    const retry = screen.getByRole('button', { name: 'Спробувати ще раз' });
    expect(retry).toBeEnabled();
    await userEvent.click(retry);
    expect(await screen.findByText('Synthetic confirmed summary')).toBeInTheDocument();
    expect(api.current).toHaveBeenCalledTimes(2);
  });
});

