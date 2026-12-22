import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import EquipmentReport from './EquipmentReport';
import type { ReportData } from '../equipment/report';

const mockGet = vi.fn();

vi.mock('../api/client', () => ({
  default: {
    get: (...args: unknown[]) => mockGet(...args),
  },
}));

const report: ReportData = {
  items: [
    {
      id: 1, name: 'Апарат', active: true, room: 'Кабінет A', ok: false,
      note: 'Не тримає', checked: '10.12.2026 09:00', since: '10.12.2026 09:00',
      faults: 2,
    },
    {
      id: 2, name: 'Кушетка', active: true, room: 'Кабінет B', ok: null,
      note: null, checked: null, since: null, faults: 0,
    },
    {
      id: 3, name: 'Виведений', active: false, room: 'Кабінет C', ok: false,
      note: null, checked: '09.12.2026 09:00', since: '09.12.2026 09:00', faults: 1,
    },
  ],
  mondays: [
    { day: '06.12.2026', room: 'Кабінет A', done: true, late: true,
      checked: '08.12.2026 10:00', today: false },
    { day: '06.12.2026', room: 'Кабінет B', done: false, late: null,
      checked: null, today: false },
    { day: '06.12.2026', room: 'Кабінет C', done: false, late: null,
      checked: null, today: false },
    { day: '13.12.2026', room: 'Кабінет A', done: false, late: null,
      checked: null, today: true },
  ],
};

const timeline = [
  { ok: true, note: null, room: 'Кабінет A', inspector: 'Керівник',
    time: '01.12.2026 09:00' },
  { ok: false, note: 'Не тримає', room: 'Кабінет B', inspector: 'Керівник',
    time: '05.12.2026 09:00' },
];

function deferred<T>() {
  let resolve!: (value: T) => void;
  let reject!: (reason?: unknown) => void;
  const promise = new Promise<T>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

function renderReport() {
  return render(<EquipmentReport />);
}

function metric(container: HTMLElement, name: string): string {
  return container.querySelector(`[data-metric="${name}"] strong`)?.textContent ?? '';
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'] });
  vi.setSystemTime(new Date(2026, 11, 15, 12));
  vi.clearAllMocks();
  mockGet.mockImplementation((path: string) =>
    path.endsWith('/timeline')
      ? Promise.resolve({ data: timeline })
      : Promise.resolve({ data: report }),
  );
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

describe('EquipmentReport', () => {
  it('shows the four control totals independently of filters and search', async () => {
    const { container } = renderReport();
    expect(await screen.findByText('Звіт керівника')).toBeInTheDocument();
    await screen.findByText(/Апарат · № 1/);

    expect(metric(container, 'broken')).toBe('1');
    expect(metric(container, 'faults')).toBe('3');
    expect(metric(container, 'late')).toBe('1');
    expect(metric(container, 'missed')).toBe('2');

    expect(screen.getByText(/Апарат · № 1/)).toBeInTheDocument();
    expect(screen.queryByText(/Кушетка · № 2/)).not.toBeInTheDocument();
    expect(screen.queryByText(/Виведений · № 3/)).not.toBeInTheDocument();

    const filter = screen.getByLabelText('Показати');
    await userEvent.selectOptions(filter, 'unknown');
    expect(screen.getByText(/Кушетка · № 2/)).toBeInTheDocument();
    await userEvent.selectOptions(filter, 'all');
    expect(screen.getByText(/Апарат · № 1/)).toBeInTheDocument();
    expect(screen.getByText(/Кушетка · № 2/)).toBeInTheDocument();
    expect(screen.queryByText(/Виведений · № 3/)).not.toBeInTheDocument();
    await userEvent.selectOptions(filter, 'faults');
    expect(screen.getByText(/Виведений · № 3/)).toBeInTheDocument();
    await userEvent.type(screen.getByLabelText('Пошук'), 'кушетка');
    expect(screen.queryByText(/Апарат · № 1/)).not.toBeInTheDocument();
    expect(metric(container, 'broken')).toBe('1');
    expect(metric(container, 'faults')).toBe('3');
    expect(metric(container, 'late')).toBe('1');
    expect(metric(container, 'missed')).toBe('2');
  });

  it('opens the timeline for the selected ID once and labels every state', async () => {
    renderReport();
    await screen.findByText(/Апарат · № 1/);
    await userEvent.click(screen.getByRole('button', { name: 'Історія стану' }));

    await waitFor(() => expect(mockGet).toHaveBeenCalledWith(
      '/equipment-checks/report/1/timeline',
    ));
    const list = document.querySelector('.eq-timeline') as HTMLElement;
    expect(within(list).getByText(/05\.12\.2026 09:00 · Несправне/)).toBeInTheDocument();
    expect(within(list).getByText(/01\.12\.2026 09:00 · Справне/)).toBeInTheDocument();
    expect(document.querySelector('.eq-state-bar')).toBeInTheDocument();
    expect(screen.getByText('Немає даних')).toBeInTheDocument();
    expect(mockGet.mock.calls.filter(([path]) => String(path).endsWith('/timeline'))).toHaveLength(1);
  });

  it('ignores a slow report response from the previous period', async () => {
    const first = deferred<{ data: ReportData }>();
    const second = deferred<{ data: ReportData }>();
    mockGet
      .mockImplementationOnce(() => first.promise)
      .mockImplementationOnce(() => second.promise);
    renderReport();
    fireEvent.change(screen.getByLabelText('Від'), { target: { value: '2026-11-01' } });
    await waitFor(() => expect(mockGet).toHaveBeenCalledTimes(2));

    await act(async () => {
      first.resolve({
        data: {
          ...report,
          items: [{ ...report.items[0], name: 'Старий' }],
        },
      });
    });
    await act(async () => {
      second.resolve({
        data: {
          ...report,
          items: [{ ...report.items[0], name: 'Новий' }],
        },
      });
    });
    expect(await screen.findByText(/Новий/)).toBeInTheDocument();
    expect(screen.queryByText(/Старий/)).not.toBeInTheDocument();
  });

  it('shows invalid period, load error and retry states separately', async () => {
    mockGet.mockRejectedValueOnce(new Error('down'));
    renderReport();
    expect(await screen.findByText(/Не вдалося завантажити звіт/)).toBeInTheDocument();
    await userEvent.click(within(screen.getByRole('alert')).getByRole('button', { name: 'Оновити' }));
    await screen.findByText(/Апарат · № 1/);

    fireEvent.change(screen.getByLabelText('Від'), { target: { value: '2026-12-20' } });
    expect(screen.getByText('Оберіть коректний період.')).toBeInTheDocument();
    expect(screen.queryByText(/Апарат · № 1/)).not.toBeInTheDocument();
  });

  it('groups plans by day and marks late, on-time, missed and today', async () => {
    renderReport();
    await screen.findByText(/Апарат · № 1/);
    const summary = screen.getByText(/06\.12\.2026 · Перевірено 1 із 3/);
    expect(summary).toBeInTheDocument();
    expect(screen.getByText(/Кабінет A — Перевірено із запізненням/)).toBeInTheDocument();
    expect(screen.getByText(/Кабінет B — Пропущено/)).toBeInTheDocument();
    expect(screen.getByText(/13\.12\.2026 · Перевірено 0 із 1/)).toBeInTheDocument();
    expect(screen.getByText(/Кабінет A — Очікує перевірки/)).toBeInTheDocument();
  });
});
