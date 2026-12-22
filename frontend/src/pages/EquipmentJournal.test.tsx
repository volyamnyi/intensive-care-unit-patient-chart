import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import EquipmentJournal from './EquipmentJournal';
import type { EquipmentSheet } from '../equipment/checkSheet';

const mockGet = vi.fn();
const mockPost = vi.fn();

vi.mock('../api/client', () => ({
  default: {
    get: (...args: unknown[]) => mockGet(...args),
    post: (...args: unknown[]) => mockPost(...args),
  },
}));

function sheet(overrides: Partial<EquipmentSheet> = {}): EquipmentSheet {
  return {
    id: '52800000-0000-4000-8000-000000000001',
    location: '813 кабінет',
    inspector: 'Працівник A',
    kind: 'weekly',
    time: '10.12.2026 10:00',
    revision: 0,
    items: [{ id: 101, name: 'Апарат ударно-хвильової терапії', ok: true, note: null }],
    ...overrides,
  };
}

const newest = sheet();
const older = sheet({
  id: '52800000-0000-4000-8000-000000000002',
  inspector: 'Працівник B',
  kind: 'extra',
  time: '10.12.2026 09:00',
  items: [{ id: 101, name: 'Апарат ударно-хвильової терапії', ok: false, note: 'Не тримає' }],
});
const otherRoom = sheet({
  id: '52800000-0000-4000-8000-000000000003',
  location: '713 кабінет',
  inspector: 'Працівник C',
  time: '10.12.2026 08:00',
});

function renderPage() {
  return render(
    <MemoryRouter>
      <EquipmentJournal />
    </MemoryRouter>,
  );
}

function deferred<T>() {
  let resolve!: (value: T) => void;
  let reject!: (reason?: unknown) => void;
  const promise = new Promise<T>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

let failDecode = false;

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'] });
  vi.setSystemTime(new Date(2026, 11, 15, 12));
  vi.clearAllMocks();
  failDecode = false;
  Object.defineProperty(HTMLImageElement.prototype, 'decode', {
    configurable: true,
    value: () => (failDecode ? Promise.reject(new Error('image failed')) : Promise.resolve()),
  });
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
});

describe('EquipmentJournal', () => {
  it('keeps both rooms collapsed and shows the newest sheet of one open room', async () => {
    mockGet.mockResolvedValue({ data: [newest, older, otherRoom] });
    renderPage();

    expect(screen.getByText('Завантаження журналу…')).toBeInTheDocument();
    const room813 = await screen.findByRole('button', { name: /813 кабінет/ });
    const room713 = screen.getByRole('button', { name: /713 кабінет/ });
    expect(room813).toHaveAttribute('aria-expanded', 'false');
    expect(room713).toHaveAttribute('aria-expanded', 'false');
    expect(screen.queryByRole('article')).not.toBeInTheDocument();

    await userEvent.click(room813);
    expect(room813).toHaveAttribute('aria-expanded', 'true');
    expect(room813).toHaveAttribute('aria-controls', 'equipment-journal-panel-1');
    expect(within(screen.getByRole('article')).getByText(/Працівник A/)).toBeInTheDocument();

    const picker = screen.getByRole('combobox', { name: 'Перевірка' });
    expect(within(picker).getByRole('option', { name: /10.12.2026 10:00 · Планова · Працівник A/ }))
      .toBeInTheDocument();
    expect(within(picker).getByRole('option', { name: /10.12.2026 09:00 · Позапланова · Працівник B/ }))
      .toBeInTheDocument();
    expect((within(picker).getByRole('option', { name: /Працівник B/ }) as HTMLOptionElement).value)
      .toBe(older.id);

    await userEvent.selectOptions(picker, older.id);
    const selected = screen.getByRole('article');
    expect(within(selected).getByText(/Працівник B/)).toBeInTheDocument();
    expect(within(selected).getByText('Не тримає')).toBeInTheDocument();

    await userEvent.click(room713);
    expect(room813).toHaveAttribute('aria-expanded', 'false');
    expect(room713).toHaveAttribute('aria-expanded', 'true');
    expect(screen.getAllByRole('article')).toHaveLength(1);
    expect(within(screen.getByRole('article')).getByText(/Працівник C/)).toBeInTheDocument();
  });

  it('ignores stale responses and resets the selection when the period changes', async () => {
    const stale = deferred<{ data: EquipmentSheet[] }>();
    const fresh = deferred<{ data: EquipmentSheet[] }>();
    mockGet
      .mockResolvedValueOnce({ data: [newest, older] })
      .mockImplementationOnce(() => stale.promise)
      .mockImplementationOnce(() => fresh.promise);
    renderPage();

    const room = await screen.findByRole('button', { name: /813 кабінет/ });
    await userEvent.click(room);
    expect(screen.getByRole('article')).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('Від'), { target: { value: '2026-12-01' } });
    await waitFor(() => expect(mockGet).toHaveBeenCalledTimes(2));
    expect(screen.queryByRole('article')).not.toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('Від'), { target: { value: '2026-12-02' } });
    await waitFor(() => expect(mockGet).toHaveBeenCalledTimes(3));

    await act(async () => {
      stale.resolve({
        data: [sheet({ location: 'Старий кабінет', inspector: 'Застарілий' })],
      });
    });
    expect(screen.queryByText('Старий кабінет')).not.toBeInTheDocument();
    expect(screen.getByText('Завантаження журналу…')).toBeInTheDocument();

    await act(async () => {
      fresh.resolve({ data: [sheet({ location: 'Новий кабінет', inspector: 'Актуальний' })] });
    });
    expect(await screen.findByRole('button', { name: /Новий кабінет/ })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Старий кабінет/ })).not.toBeInTheDocument();
  });

  it('distinguishes an invalid period, empty data, malformed data and a load error with retry', async () => {
    mockGet.mockResolvedValue({ data: [] });
    renderPage();
    expect(await screen.findByText('За обраний період перевірок немає.')).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('Від'), { target: { value: '2026-12-20' } });
    expect(
      screen.getByText(/Перевірте період: обидві дати обов’язкові/),
    ).toBeInTheDocument();
    expect(screen.queryByText(/Завантаження журналу/)).not.toBeInTheDocument();
    expect(mockGet).toHaveBeenCalledTimes(1);

    fireEvent.change(screen.getByLabelText('Від'), { target: { value: '2026-12-01' } });
    expect(await screen.findByText('За обраний період перевірок немає.')).toBeInTheDocument();
    mockGet.mockResolvedValueOnce({ data: [{ ...newest, items: '[{"id":' }] });
    await userEvent.click(screen.getByRole('button', { name: 'Оновити' }));
    expect(await screen.findByText('Отримано некоректні дані журналу.')).toBeInTheDocument();
    expect(screen.queryByText('За обраний період перевірок немає.')).not.toBeInTheDocument();

    mockGet.mockRejectedValueOnce(new Error('down'));
    await userEvent.click(screen.getByRole('button', { name: 'Спробувати ще раз' }));
    expect(await screen.findByText('Не вдалося завантажити журнал.')).toBeInTheDocument();
    expect(screen.queryByText('Отримано некоректні дані журналу.')).not.toBeInTheDocument();

    mockGet.mockResolvedValueOnce({ data: [newest] });
    await userEvent.click(screen.getByRole('button', { name: 'Спробувати ще раз' }));
    expect(await screen.findByRole('button', { name: /813 кабінет/ })).toBeInTheDocument();
  });

  it('keeps the selected sheet and its revision across a same-period refresh', async () => {
    mockGet.mockResolvedValueOnce({ data: [newest, older] });
    renderPage();

    await userEvent.click(await screen.findByRole('button', { name: /813 кабінет/ }));
    const picker = screen.getByRole('combobox', { name: 'Перевірка' });
    await userEvent.selectOptions(picker, older.id);
    expect(screen.getByRole('article')).toHaveAttribute('data-check-id', older.id);
    expect(screen.getByRole('article')).toHaveAttribute('data-revision', '0');

    mockGet.mockResolvedValueOnce({
      data: [newest, { ...older, inspector: 'Працівник B (оновлено)', revision: 3 }],
    });
    await userEvent.click(screen.getByRole('button', { name: 'Оновити' }));

    await waitFor(() =>
      expect(screen.getByRole('article')).toHaveAttribute('data-revision', '3'),
    );
    const article = screen.getByRole('article');
    expect(article).toHaveAttribute('data-check-id', older.id);
    expect(within(article).getByText(/Працівник B \(оновлено\)/)).toBeInTheDocument();
    expect(within(article).getByText(/Редакція 3/)).toBeInTheDocument();
  });

  it('prints the selected older sheet and then the whole period, and clears after afterprint', async () => {
    mockGet.mockResolvedValue({ data: [newest, older, otherRoom] });
    const { container } = renderPage();
    await userEvent.click(await screen.findByRole('button', { name: /813 кабінет/ }));
    await userEvent.selectOptions(screen.getByRole('combobox', { name: 'Перевірка' }), older.id);

    const printCalls: number[] = [];
    const print = vi.spyOn(window, 'print').mockImplementation(() => {
      printCalls.push(container.querySelectorAll('.equipment-paper').length);
    });

    await userEvent.click(screen.getByRole('button', { name: 'Друкувати цей лист' }));
    await waitFor(() => expect(printCalls).toEqual([1]));
    const selectedPaper = container.querySelector('.equipment-paper');
    expect(selectedPaper).toHaveAttribute('data-check-id', older.id);
    expect(selectedPaper).toHaveAttribute('data-revision', '0');

    await userEvent.click(screen.getByRole('button', { name: 'Друкувати за період' }));
    await waitFor(() => expect(printCalls).toEqual([1, 3]));
    expect(container.querySelectorAll('.equipment-paper')).toHaveLength(3);
    expect(
      Array.from(container.querySelectorAll('.equipment-paper')).map((paper) =>
        paper.getAttribute('data-check-id'),
      ),
    ).toEqual([newest.id, older.id, otherRoom.id]);

    fireEvent(window, new Event('afterprint'));
    expect(container.querySelector('.equipment-print-set')).toBeNull();
    print.mockRestore();
  });

  it('labels and prints a corrected sheet with its current revision', async () => {
    const corrected = { ...older, revision: 3, inspector: 'Працівник B (оновлено)' };
    mockGet.mockResolvedValue({ data: [newest, corrected] });
    const { container } = renderPage();
    await userEvent.click(await screen.findByRole('button', { name: /813 кабінет/ }));
    await userEvent.selectOptions(screen.getByRole('combobox', { name: 'Перевірка' }), corrected.id);

    vi.spyOn(window, 'print').mockImplementation(() => undefined);
    await userEvent.click(screen.getByRole('button', { name: 'Друкувати виправлений лист' }));

    await waitFor(() => expect(container.querySelectorAll('.equipment-paper')).toHaveLength(1));
    const paper = container.querySelector('.equipment-paper');
    expect(paper).toHaveAttribute('data-revision', '3');
    expect(within(paper as HTMLElement).getByText(/Працівник B \(оновлено\)/)).toBeInTheDocument();
  });

  it('prints the corrected checkbox after a correction reloads the same sheet', async () => {
    const initial = sheet({ items: [{ id: 101, name: 'Апарат', ok: true, note: null }] });
    const corrected = {
      ...initial,
      revision: 1,
      items: [{ id: 101, name: 'Апарат', ok: false, note: 'Не тримає' }],
    };
    mockGet
      .mockResolvedValueOnce({ data: [initial] })
      .mockResolvedValueOnce({ data: [corrected] });
    mockPost.mockResolvedValueOnce({ status: 204 });
    const { container } = render(
      <MemoryRouter>
        <EquipmentJournal canCorrect />
      </MemoryRouter>,
    );

    await userEvent.click(await screen.findByRole('button', { name: /813 кабінет/ }));
    await userEvent.click(screen.getByRole('button', { name: 'Виправити запис' }));
    await userEvent.selectOptions(screen.getByLabelText('Обладнання'), '101');
    await userEvent.selectOptions(screen.getByLabelText('Справність'), 'false');
    await userEvent.type(screen.getByLabelText('Причина виправлення'), 'Після ремонту');
    await userEvent.click(screen.getByRole('button', { name: 'Зберегти виправлення' }));

    expect(await screen.findByText('Виправлення збережено.')).toBeInTheDocument();
    expect(await screen.findByRole('button', { name: 'Друкувати виправлений лист' }))
      .toBeInTheDocument();
    expect(screen.getByRole('article')).toHaveAttribute('data-check-id', initial.id);
    expect(screen.getByRole('article')).toHaveAttribute('data-revision', '1');

    vi.spyOn(window, 'print').mockImplementation(() => undefined);
    await userEvent.click(screen.getByRole('button', { name: 'Друкувати виправлений лист' }));
    await waitFor(() => expect(container.querySelectorAll('.equipment-paper')).toHaveLength(1));
    const cells = container.querySelectorAll('.equipment-paper tbody tr td');
    expect(cells[2].textContent).toBe('');
    expect(cells[3].textContent).toBe('✓');
  });

  it('does not print and reports a failed print resource', async () => {
    failDecode = true;
    mockGet.mockResolvedValue({ data: [newest] });
    const { container } = renderPage();
    await userEvent.click(await screen.findByRole('button', { name: /813 кабінет/ }));
    const print = vi.spyOn(window, 'print').mockImplementation(() => undefined);

    await userEvent.click(screen.getByRole('button', { name: 'Друкувати цей лист' }));

    expect(
      await screen.findByText(/Не вдалося підготувати друк: зображення або шрифти/),
    ).toBeInTheDocument();
    expect(print).not.toHaveBeenCalled();
    expect(container.querySelector('.equipment-print-set')).toBeNull();
    print.mockRestore();
  });
});
