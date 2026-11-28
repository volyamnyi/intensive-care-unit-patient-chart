import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { shiftHandoverApi, type CurrentHandover } from '@/api/shiftHandover';
import ShiftHandoverPage from '@/pages/shiftHandover/ShiftHandoverPage';

vi.mock('@/lib/printPdf', () => ({ printPdfBlob: vi.fn().mockResolvedValue(undefined) }));

vi.mock('@/api/shiftHandover', () => ({
  shiftHandoverApi: {
    current: vi.fn(), list: vi.fn(), progress: vi.fn(), noShow: vi.fn(), reassignRecipient: vi.fn(),
    amendments: vi.fn(), createReport: vi.fn(), reportPdf: vi.fn(), reports: vi.fn(),
     draftReportPdf: vi.fn(),
  },
}));

const api = vi.mocked(shiftHandoverApi);
const id = '11111111-1111-4111-8111-111111111111';
const departmentId = '22222222-2222-4222-8222-222222222222';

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
  api.list.mockResolvedValue({ items: [], total: 0, page: 0, size: 20 });
  api.amendments.mockResolvedValue({ items: [], total: 0, page: 0, size: 100 });
  api.reports.mockResolvedValue({ items: [], total: 0, page: 0, size: 20 });
  api.noShow.mockResolvedValue({ id, version: 6, revision: 2, status: 'AWAITING_ACCEPTANCE' });
  api.draftReportPdf.mockResolvedValue(new Blob(['%PDF-1.7'], { type: 'application/pdf' }));
  vi.stubGlobal('crypto', { randomUUID: () => '33333333-3333-4333-8333-333333333333' });
});

describe('ShiftHandoverPage', () => {
  it('does not implicitly create or fetch a handover and does not invent an empty-state zero', async () => {
    api.current.mockResolvedValue(null);
    render(<ShiftHandoverPage />);
    expect(api.current).not.toHaveBeenCalled();
    await userEvent.type(screen.getByLabelText(/Department ID/), departmentId);
    await userEvent.click(screen.getByRole('button', { name: 'Завантажити' }));
    expect(await screen.findByText('Немає поточної передачі')).toBeInTheDocument();
    expect(api.current).toHaveBeenCalledWith(departmentId);
    expect(screen.getByText(/Немає даних ≠ нуль клінічних подій/)).toBeInTheDocument();
    expect(api.noShow).not.toHaveBeenCalled();
  });

  it('renders server progress and manual unavailable source honestly', async () => {
    api.current.mockResolvedValue(current());
    render(<ShiftHandoverPage />);
    await userEvent.type(screen.getByLabelText(/Department ID/), departmentId);
    await userEvent.click(screen.getByRole('button', { name: 'Завантажити' }));
    expect(await screen.findByText('Synthetic confirmed summary')).toBeInTheDocument();
    expect(screen.getByText(/MANUAL_FALLBACK/)).toBeInTheDocument();
    expect(screen.getByText(/MANUAL_ATTESTED/)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /Відкрити оригінальну пам’ятку окремо/ })).toHaveAttribute('href', '/handover/algorithm.png');
  });

  it('submits NO_SHOW with actual server version/revision and a nonblank reason, then reloads', async () => {
    api.current.mockResolvedValue(current());
    render(<ShiftHandoverPage />);
    await userEvent.type(screen.getByLabelText(/Department ID/), departmentId);
    await userEvent.click(screen.getByRole('button', { name: 'Завантажити' }));
    await screen.findByRole('button', { name: 'Зафіксувати NO_SHOW' });
    await userEvent.type(screen.getByLabelText('Причина неприбуття'), 'Synthetic no-show');
    await userEvent.click(screen.getByRole('button', { name: 'Зафіксувати NO_SHOW' }));
    await waitFor(() => expect(api.noShow).toHaveBeenCalledWith(id, {
      requestKey: '33333333-3333-4333-8333-333333333333', expectedVersion: 5, revision: 2,
    }, 'Synthetic no-show'));
    expect(await screen.findByText(/Прийняття заблоковано/)).toBeInTheDocument();
  });

  it('prints a draft before acceptance with an explicit not-accepted notice', async () => {
    api.current.mockResolvedValue(current());
    render(<ShiftHandoverPage />);
    await userEvent.type(screen.getByLabelText(/Department ID/), departmentId);
    await userEvent.click(screen.getByRole('button', { name: 'Завантажити' }));
    const draft = await screen.findByRole('button', { name: 'Друкувати чернетку (не прийнято)' });
    expect(screen.queryByRole('button', { name: 'Створити незмінний PDF' })).toBeDisabled();
    await userEvent.click(draft);
    await waitFor(() => expect(api.draftReportPdf).toHaveBeenCalledWith(id, 2));
    expect(await screen.findByText(/Чернетку передано діалогу друку.*НЕ ПРИЙНЯТО/)).toBeInTheDocument();
    expect(api.createReport).not.toHaveBeenCalled();
  });

  it('keeps server errors visible instead of rendering a false empty success', async () => {
    api.current.mockRejectedValue(new Error('synthetic backend failure'));
    render(<ShiftHandoverPage />);
    await userEvent.type(screen.getByLabelText(/Department ID/), departmentId);
    await userEvent.click(screen.getByRole('button', { name: 'Завантажити' }));
    expect(await screen.findByText(/synthetic backend failure/)).toBeInTheDocument();
  });
});
