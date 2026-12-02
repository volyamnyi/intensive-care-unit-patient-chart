import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import {
  shiftHandoverApi,
  type HandoverPprView,
  type PatientPprEvent,
} from '@/api/shiftHandover';
import { HandoverPprSummary } from '@/components/handover/HandoverPprSummary';

vi.mock('@/api/shiftHandover', () => ({
  shiftHandoverApi: { handoverPpr: vi.fn(), patientPprHistory: vi.fn() },
}));

const api = vi.mocked(shiftHandoverApi);
const handoverId = '20000000-0000-4000-8000-000000000001';
const departmentId = '10000000-0000-4000-8000-000000000001';

function view(overrides: Partial<HandoverPprView> = {}): HandoverPprView {
  return {
    handoverId, revision: 2, departmentId, frozen: false, frozenAt: null,
    patients: [{
      patientId: 900001, patientName: 'Синтетичний Пацієнт', active: true, comment: 'Під наглядом',
      version: 1, changedAt: '2026-11-27T07:05:00Z', changedBy: 7, changedByRole: 'DOCTOR',
    }],
    ...overrides,
  };
}

function event(overrides: Partial<PatientPprEvent> = {}): PatientPprEvent {
  return {
    id: 'e-1', departmentId, patientId: 900001, version: 1, eventType: 'SET',
    oldActive: false, newActive: true, oldComment: null, newComment: 'Старий',
    actorId: 7, actorRole: 'DOCTOR', occurredAt: '2026-11-27T07:05:00Z',
    ...overrides,
  };
}

beforeEach(() => {
  vi.clearAllMocks();
  api.handoverPpr.mockResolvedValue(view());
  api.patientPprHistory.mockResolvedValue([
    event(),
    event({ id: 'e-2', version: 2, eventType: 'EDIT', oldComment: 'Старий', newComment: 'Новий' }),
  ]);
});

function renderSummary() {
  return render(<HandoverPprSummary handoverId={handoverId} revision={2} departmentId={departmentId} />);
}

describe('HandoverPprSummary', () => {
  it('renders the live projection with author and an honest empty state', async () => {
    renderSummary();
    expect(await screen.findByText('Синтетичний Пацієнт')).toBeInTheDocument();
    expect(screen.getByText('Поточний стан')).toBeInTheDocument();
    expect(screen.getByText('Під наглядом')).toBeInTheDocument();
    expect(screen.getByText(/Лікар № 7/)).toBeInTheDocument();

    api.handoverPpr.mockResolvedValue(view({ patients: [] }));
    render(<HandoverPprSummary handoverId={handoverId} revision={3} departmentId={departmentId} />);
    expect(await screen.findByText('Немає пацієнтів з ППР у цій редакції.')).toBeInTheDocument();
  });

  it('marks a frozen revision and shows old/new history in the dialog', async () => {
    api.handoverPpr.mockResolvedValue(view({ frozen: true, frozenAt: '2026-11-27T07:00:00Z' }));
    renderSummary();
    expect(await screen.findByText('Стан на момент передавання')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Історія' }));
    const dialog = await screen.findByTestId('ppr-history-dialog');
    expect(within(dialog).getByText('1. Встановлено')).toBeInTheDocument();
    expect(within(dialog).getByText('— → «Старий»')).toBeInTheDocument();
    expect(within(dialog).getByText('2. Редагування коментаря')).toBeInTheDocument();
    expect(within(dialog).getByText('«Старий» → «Новий»')).toBeInTheDocument();
    await userEvent.click(within(dialog).getByRole('button', { name: 'Закрити' }));
    await waitFor(() => expect(screen.queryByTestId('ppr-history-dialog')).not.toBeInTheDocument());
  });

  it('shows explicit unavailability instead of inventing states', async () => {
    api.handoverPpr.mockRejectedValue(new Error('synthetic outage'));
    renderSummary();
    expect(await screen.findByText('Стан ППР недоступний. Позначки не вигадуються.')).toBeInTheDocument();
    expect(screen.queryByText('Синтетичний Пацієнт')).not.toBeInTheDocument();
  });
});