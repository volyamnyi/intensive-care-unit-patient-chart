import { fireEvent, render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { shiftHandoverApi } from '@/api/shiftHandover';
import { HandoverMeetingSummary } from './HandoverMeetingSummary';

vi.mock('@/api/shiftHandover', () => ({ shiftHandoverApi: { statistics: vi.fn(), attestStatistic: vi.fn() } }));

const api = vi.mocked(shiftHandoverApi);
const handoverId = '11111111-1111-4111-8111-111111111111';

beforeEach(() => {
  vi.clearAllMocks();
  api.attestStatistic.mockResolvedValue({
    id: 'attestation-1', metricCode: 'NEW_HOSPITALIZATIONS', value: 4, asOf: '2026-11-27T10:00:00Z',
    provenance: 'Synthetic ward journal', reason: 'Synthetic manual count', authorId: 1, authorRole: 'DOCTOR',
    recordedAt: '2026-11-27T10:05:00Z',
  });
  api.statistics.mockResolvedValue({
    departmentId: '22222222-2222-4222-8222-222222222222',
    measuredAt: '2026-11-27T06:00:00Z',
    outgoingStart: '2026-11-27T06:00:00Z',
    outgoingEnd: '2026-11-28T06:00:00Z',
    metrics: [
      {
        code: 'PPR_ACTIVE_EPISODES', label: 'Пацієнти ППР', value: 3, unit: 'patients',
        status: 'LOCAL_MEASURED', source: 'LOCAL_PPR_REGISTRY', asOf: '2026-11-27T06:00:00Z',
        note: 'Унікальні пацієнти з активним ППР листка лікарських призначень.',
      },
      {
        code: 'ICU_PATIENTS', label: 'Пацієнти в ПІТ', value: null, unit: 'patients',
        status: 'RULE_NOT_CONFIGURED', source: 'NO_APPROVED_SOURCE_ADAPTER',
        asOf: '2026-11-27T06:00:00Z', note: 'Потребує погодженого визначення ПІТ/ВАІТ (D-07).',
      },
      {
        code: 'DISCHARGES', label: 'Виписки', value: null, unit: 'events',
        status: 'UNAVAILABLE', source: 'NO_APPROVED_SOURCE_ADAPTER',
        asOf: '2026-11-27T06:00:00Z', note: 'Джерело виписок не підключене.',
      },
      {
        code: 'NEW_HOSPITALIZATIONS', label: 'Нові госпіталізації', value: 4, unit: 'events',
        status: 'MANUAL_ATTESTED', source: 'MANUAL_ATTESTED', asOf: '2026-11-27T10:00:00Z',
        note: 'Ручне резервне значення з автором і походженням; не автоматичне джерело.',
        authorId: 1, provenance: 'Synthetic ward journal',
      },
    ],
  });
});

describe('HandoverMeetingSummary', () => {
  it('shows measured values and renders unavailable metrics as unknown, never as zero', async () => {
    render(<HandoverMeetingSummary handoverId={handoverId} />);
    await userEvent.click(screen.getByRole('button', { name: 'Завантажити підсумок наради' }));

    expect(await screen.findByText('Пацієнти ППР')).toBeInTheDocument();
    expect(screen.getByText('3')).toBeInTheDocument();
    expect(screen.getByText('Недоступно')).toBeInTheDocument();
    expect(screen.getByText('Правило не налаштоване')).toBeInTheDocument();
    expect(screen.getAllByText('Ручне засвідчення').length).toBeGreaterThan(0);
    expect(screen.getByText('Автор № 1')).toBeInTheDocument();
    expect(screen.getByText('Походження: Synthetic ward journal')).toBeInTheDocument();
    expect(screen.queryByText('0')).not.toBeInTheDocument();
    expect(screen.getByText(/Вихідний інтервал:/)).toBeInTheDocument();
    expect(api.statistics).toHaveBeenCalledWith(handoverId);
  });

  it('records a manual statistic with author and provenance through the explicit form', async () => {
    render(<HandoverMeetingSummary handoverId={handoverId} canAttest />);
    await userEvent.click(screen.getByRole('button', { name: 'Завантажити підсумок наради' }));
    await userEvent.click(await screen.findByText('Зафіксувати ручне значення показника'));
    fireEvent.change(screen.getByLabelText('Показник'), { target: { value: 'NEW_HOSPITALIZATIONS' } });
    fireEvent.change(screen.getByLabelText('Значення'), { target: { value: '4' } });
    fireEvent.change(screen.getByLabelText('Станом на (локальний час)'), { target: { value: '2026-11-27T10:00' } });
    fireEvent.change(screen.getByLabelText('Походження (перевірене джерело)'),
      { target: { value: 'Synthetic ward journal' } });
    fireEvent.change(screen.getByLabelText('Причина ручного запису'), { target: { value: 'Synthetic manual count' } });
    await userEvent.click(screen.getByRole('button', { name: 'Зберегти ручне значення' }));
    expect(api.attestStatistic).toHaveBeenCalledWith(handoverId, {
      requestKey: expect.any(String), metricCode: 'NEW_HOSPITALIZATIONS', value: 4,
      asOf: '2026-11-27T10:00', provenance: 'Synthetic ward journal', reason: 'Synthetic manual count',
    });
    expect(await screen.findByText(/Ручне значення збережено з вашим авторством/)).toBeInTheDocument();
    expect(api.statistics).toHaveBeenCalledTimes(2);
  });

  it('does not invent numbers when the summary cannot be loaded', async () => {
    api.statistics.mockRejectedValueOnce(new Error('synthetic failure'));
    render(<HandoverMeetingSummary handoverId={handoverId} />);
    await userEvent.click(screen.getByRole('button', { name: 'Завантажити підсумок наради' }));

    expect(await screen.findByText('Підсумок недоступний. Числа не підставляються.')).toBeInTheDocument();
    expect(screen.queryByText('Пацієнти ППР')).not.toBeInTheDocument();
  });
});