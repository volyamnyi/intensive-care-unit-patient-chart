import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import {
  shiftHandoverApi,
  type HandoverCalendar as CalendarData,
  type HandoverCalendarDay,
  type HandoverCalendarSide,
  type HandoverDutyConfirmation,
} from '@/api/shiftHandover';
import { HandoverCalendar } from '@/components/handover/HandoverCalendar';

vi.mock('@/api/shiftHandover', () => ({
  shiftHandoverApi: { calendar: vi.fn(), confirmDuty: vi.fn(), correctDuty: vi.fn() },
}));

const api = vi.mocked(shiftHandoverApi);
const departmentId = '22222222-2222-4222-8222-222222222222';
const DATE = '2026-12-01';

function side(overrides: Partial<HandoverCalendarSide> = {}): HandoverCalendarSide {
  return {
    assignedDoctorId: 1,
    assignedDoctorName: 'Лікар А',
    confirmedActorId: null,
    confirmedActorName: null,
    confirmedAt: null,
    active: false,
    version: 0,
    canConfirm: true,
    blockedReason: null,
    ...overrides,
  };
}

function day(overrides: Partial<HandoverCalendarDay> = {}): HandoverCalendarDay {
  return {
    date: DATE,
    startAt: '2026-12-01T07:00:00Z',
    endAt: '2026-12-02T07:00:00Z',
    handoverId: 'h-1',
    revision: 1,
    version: 0,
    assignmentEpoch: 0,
    status: 'DRAFT',
    outgoing: side({ assignedDoctorId: 1, assignedDoctorName: 'Лікар А' }),
    incoming: side({ assignedDoctorId: 2, assignedDoctorName: 'Лікар Б', canConfirm: false,
      blockedReason: 'AWAITING_OUTGOING' }),
    allowedActions: [],
    blockingReasons: [],
    ...overrides,
  };
}

function calendar(days: HandoverCalendarDay[]): CalendarData {
  return {
    departmentId,
    zone: 'Europe/Kyiv',
    serverNow: '2026-12-01T07:00:00Z',
    currentDate: DATE,
    nextBoundary: '2026-12-02T07:00:00Z',
    from: '2026-11-30',
    to: '2026-12-08',
    days,
  };
}

function confirmation(sideName: 'OUTGOING' | 'INCOMING'): HandoverDutyConfirmation {
  return {
    departmentId, date: DATE, side: sideName, actorId: 2, actorRole: 'DOCTOR',
    confirmedAt: '2026-12-01T07:05:00Z', version: 1, active: true,
    correctedBy: null, correctedAt: null, correctionReason: null,
  };
}

beforeEach(() => {
  vi.clearAllMocks();
  vi.stubGlobal('crypto', { randomUUID: () => 'request-key' });
  api.confirmDuty.mockResolvedValue(confirmation('INCOMING'));
});

describe('HandoverCalendar', () => {
  it('renders one horizontal pair per date and never invents a signature', async () => {
    api.calendar.mockResolvedValue(calendar([day({ handoverId: null, outgoing: null, incoming: null })]));
    render(<HandoverCalendar departmentId={departmentId} />);

    expect(await screen.findAllByRole('columnheader', { name: 'Зміну здав' })).toHaveLength(1);
    expect(screen.getAllByRole('columnheader', { name: 'Зміну прийняв' })).toHaveLength(1);
    expect(screen.getByTestId(`duty-cell-OUTGOING-${DATE}`)).toHaveTextContent('Немає призначення');
    expect(screen.getByTestId(`duty-cell-INCOMING-${DATE}`)).toHaveTextContent('Немає призначення');
    expect(api.confirmDuty).not.toHaveBeenCalled();
  });

  it('marks a server-confirmed side with its author and time', async () => {
    api.calendar.mockResolvedValue(calendar([day({
      outgoing: side({
        assignedDoctorId: 1, assignedDoctorName: 'Лікар А', confirmedActorId: 1,
        confirmedActorName: 'Лікар А', confirmedAt: '2026-12-01T07:05:00Z', active: true,
        version: 1, canConfirm: false, blockedReason: 'ALREADY_CONFIRMED',
      }),
    })]));
    render(<HandoverCalendar departmentId={departmentId} />);

    const cell = await screen.findByTestId(`duty-cell-OUTGOING-${DATE}`);
    expect(cell).toHaveAttribute('data-state', 'confirmed');
    expect(within(cell).getByText('Лікар А')).toBeInTheDocument();
    expect(within(cell).getByText('Підтверджено сервером')).toBeInTheDocument();
    expect(cell).toHaveClass('bg-emerald-50');
  });

  it('uses the screenshot palette: green for the giver, blue for the receiver', async () => {
    api.calendar.mockResolvedValue(calendar([day({
      outgoing: side({ confirmedActorId: 1, confirmedActorName: 'Мельник Олександр',
        confirmedAt: '2026-12-01T07:05:00Z', active: true, version: 1, canConfirm: false }),
      incoming: side({ assignedDoctorId: 2, assignedDoctorName: 'Бойко Наталія', confirmedActorId: 2,
        confirmedActorName: 'Бойко Наталія', confirmedAt: '2026-12-01T07:06:00Z', active: true,
        version: 1, canConfirm: false }),
    })]));
    render(<HandoverCalendar departmentId={departmentId} />);

    const outgoing = await screen.findByTestId(`duty-cell-OUTGOING-${DATE}`);
    const incoming = await screen.findByTestId(`duty-cell-INCOMING-${DATE}`);
    expect(within(outgoing).getByText('Мельник Олександр')).toBeInTheDocument();
    expect(within(incoming).getByText('Бойко Наталія')).toBeInTheDocument();
    expect(outgoing).toHaveClass('bg-emerald-50');
    expect(incoming).toHaveClass('bg-sky-50');
  });

  it('offers a clickable cell even when no handover assignment exists yet', async () => {
    api.calendar.mockResolvedValue(calendar([day({
      handoverId: null,
      outgoing: side({ assignedDoctorId: 0, assignedDoctorName: null }),
      incoming: side({ assignedDoctorId: 0, assignedDoctorName: null, canConfirm: false,
        blockedReason: 'AWAITING_OUTGOING' }),
    })]));
    render(<HandoverCalendar departmentId={departmentId} />);

    const cell = await screen.findByTestId(`duty-cell-OUTGOING-${DATE}`);
    expect(within(cell).getByText('Здати зміну')).toBeInTheDocument();
    await userEvent.click(within(cell).getByRole('button', { name: 'Підтвердити здачу' }));
    await waitFor(() => expect(api.confirmDuty).toHaveBeenCalledWith(departmentId, DATE, 'OUTGOING', {
      requestKey: 'request-key', expectedVersion: 0,
    }));
  });

  it('shows a blocked reason instead of an action outside the window', async () => {
    api.calendar.mockResolvedValue(calendar([day({
      incoming: side({ assignedDoctorId: 2, assignedDoctorName: 'Лікар Б', canConfirm: false,
        blockedReason: 'WINDOW_CLOSED' }),
    })]));
    render(<HandoverCalendar departmentId={departmentId} />);

    expect(await screen.findByText('Поза вікном дії (08:30–09:30)')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Підтвердити приймання' })).not.toBeInTheDocument();
  });

  it('closes the blocking question with «Ні» without a request and confirms only on «Так»', async () => {
    api.calendar.mockResolvedValue(calendar([day({
      incoming: side({ assignedDoctorId: 2, assignedDoctorName: 'Лікар Б', canConfirm: true }),
    })]));
    render(<HandoverCalendar departmentId={departmentId} />);

    await userEvent.click(await screen.findByRole('button', { name: 'Підтвердити приймання' }));
    expect(screen.getByText('Чи сьогодні точно Ви чергуєте?')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Ні' }));
    expect(api.confirmDuty).not.toHaveBeenCalled();

    await userEvent.click(screen.getByRole('button', { name: 'Підтвердити приймання' }));
    await userEvent.click(screen.getByRole('button', { name: 'Так' }));
    await waitFor(() => expect(api.confirmDuty).toHaveBeenCalledWith(departmentId, DATE, 'INCOMING', {
      requestKey: 'request-key', expectedVersion: 0,
    }));
    await waitFor(() => expect(api.calendar).toHaveBeenCalledTimes(2));
    expect(await screen.findByText('Приймання зміни підтверджено сервером.')).toBeInTheDocument();
  });

  it('lets a head of department cancel an active confirmation with a reason', async () => {
    api.calendar.mockResolvedValue(calendar([day({
      outgoing: side({ assignedDoctorId: 1, confirmedActorId: 1, confirmedActorName: 'Лікар А',
        confirmedAt: '2026-12-01T07:05:00Z', active: true, version: 1, canConfirm: false }),
    })]));
    api.correctDuty.mockResolvedValue(confirmation('OUTGOING'));
    render(<HandoverCalendar departmentId={departmentId} canCorrect />);

    await userEvent.click(await screen.findByRole('button', { name: 'Скасувати' }));
    const dialog = await screen.findByTestId('duty-cancel-dialog');
    const submit = within(dialog).getByRole('button', { name: 'Скасувати підтвердження' });
    expect(submit).toBeDisabled();
    await userEvent.type(within(dialog).getByLabelText('Причина скасування'), 'Помилковий підпис');
    await userEvent.click(submit);
    await waitFor(() => expect(api.correctDuty).toHaveBeenCalledWith(departmentId, DATE, 'OUTGOING', {
      requestKey: 'request-key', expectedVersion: 1, reason: 'Помилковий підпис',
    }));
  });

  it('does not offer cancellation to a doctor without the HOD role', async () => {
    api.calendar.mockResolvedValue(calendar([day({
      outgoing: side({ confirmedActorId: 1, confirmedActorName: 'Лікар А',
        confirmedAt: '2026-12-01T07:05:00Z', active: true, version: 1, canConfirm: false }),
    })]));
    render(<HandoverCalendar departmentId={departmentId} />);
    await screen.findByTestId(`duty-cell-OUTGOING-${DATE}`);
    expect(screen.queryByRole('button', { name: 'Скасувати' })).not.toBeInTheDocument();
  });

  it('confirms the outgoing side directly, without the acceptance dialog', async () => {
    api.calendar.mockResolvedValue(calendar([day()]));
    api.confirmDuty.mockResolvedValue(confirmation('OUTGOING'));
    render(<HandoverCalendar departmentId={departmentId} />);

    await userEvent.click(await screen.findByRole('button', { name: 'Підтвердити здачу' }));
    expect(screen.queryByText('Чи сьогодні точно Ви чергуєте?')).not.toBeInTheDocument();
    await waitFor(() => expect(api.confirmDuty).toHaveBeenCalledWith(departmentId, DATE, 'OUTGOING', {
      requestKey: 'request-key', expectedVersion: 0,
    }));
  });

  it('shows an honest unavailable state instead of fabricating cells', async () => {
    api.calendar.mockRejectedValue(new Error('synthetic outage'));
    render(<HandoverCalendar departmentId={departmentId} />);

    expect(await screen.findByText(/Календар змін недоступний/)).toBeInTheDocument();
    expect(screen.queryByTestId(`duty-cell-OUTGOING-${DATE}`)).not.toBeInTheDocument();
  });
});