import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import EquipmentInventory from './EquipmentInventory';

const mockGet = vi.fn();
const mockPost = vi.fn();

vi.mock('../api/client', () => ({
  default: {
    get: (...args: unknown[]) => mockGet(...args),
    post: (...args: unknown[]) => mockPost(...args),
  },
}));

const inventoryRows = [
  { room: 813, location: '813 кабінет', id: 101, name: 'Апарат' },
  { room: 813, location: '813 кабінет', id: 102, name: 'Кушетка' },
  { room: 713, location: '713 кабінет', id: null, name: null },
];

const movement = {
  id: '53100000-0000-4000-8000-000000000001',
  item: 101,
  name: 'Апарат',
  source: '813 кабінет',
  destination: '713 кабінет',
  sourceId: 813,
  destinationId: 713,
  canReturn: true,
  actor: 'Керівник',
  reason: 'Переміщення',
  time: '10.12.2026 09:00',
};

const retirement = {
  id: '53200000-0000-4000-8000-000000000001',
  item: 101,
  name: 'Апарат',
  source: '813 кабінет',
  replacementId: 202,
  replacementName: 'Новий апарат',
  actor: 'Керівник',
  reason: 'Замінено',
  time: '10.12.2026 10:00',
};

function renderInventory(onChanged = vi.fn()) {
  const rendered = render(<EquipmentInventory onChanged={onChanged} />);
  return { onChanged, ...rendered };
}

async function selectRoom(room = '813') {
  const select = await screen.findByLabelText('Кабінет / зона');
  await userEvent.selectOptions(select, room);
}

beforeEach(() => {
  vi.clearAllMocks();
  vi.stubGlobal('crypto', { randomUUID: () => 'inventory-request' });
  mockGet.mockImplementation((path: string) => {
    if (path.endsWith('/movements')) {
      return Promise.resolve({ data: [movement] });
    }
    if (path.endsWith('/retirements')) {
      return Promise.resolve({ data: [retirement] });
    }
    return Promise.resolve({ data: inventoryRows });
  });
  mockPost.mockResolvedValue({ status: 204 });
});

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

describe('EquipmentInventory', () => {
  it('shows rooms including an empty one and adds a named item', async () => {
    const { onChanged } = renderInventory();
    expect(await screen.findByRole('option', { name: '813 кабінет' })).toBeInTheDocument();
    expect(screen.getByRole('option', { name: '713 кабінет' })).toBeInTheDocument();

    await selectRoom('813');
    expect(screen.getByText(/Апарат/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Додати обладнання' }));

    const save = screen.getByRole('button', { name: 'Зберегти' });
    expect(save).toBeDisabled();
    await userEvent.type(screen.getByLabelText('Назва та позначення апарата'), 'Новий апарат');
    await userEvent.type(screen.getByLabelText('Причина додавання'), '  Додано  ');
    expect(save).toBeEnabled();
    await userEvent.click(save);

    await waitFor(() => expect(mockPost).toHaveBeenCalledTimes(1));
    expect(mockPost).toHaveBeenCalledWith('/equipment-checks/inventory', {
      requestId: 'inventory-request',
      toRoom: 813,
      name: 'Новий апарат',
      reason: 'Додано',
    });
    expect(onChanged).toHaveBeenCalledTimes(1);
    expect(await screen.findByText('Обладнання додано.')).toBeInTheDocument();
  });

  it('moves the selected item to another room', async () => {
    const { onChanged } = renderInventory();
    await selectRoom('813');
    const itemRow = screen.getByText(/Апарат/).closest('.eq-item');
    await userEvent.click(within(itemRow as HTMLElement).getByRole('button', { name: 'Перемістити' }));

    await userEvent.selectOptions(screen.getByLabelText('До якого кабінету'), '713');
    await userEvent.type(screen.getByLabelText('Причина переміщення'), 'Переміщено');
    await userEvent.click(screen.getByRole('button', { name: 'Зберегти' }));

    await waitFor(() => expect(mockPost).toHaveBeenCalledTimes(1));
    expect(mockPost.mock.calls[0][1]).toEqual({
      requestId: 'inventory-request',
      item: 101,
      fromRoom: 813,
      toRoom: 713,
      reason: 'Переміщено',
    });
    expect(onChanged).toHaveBeenCalledTimes(1);
    expect(await screen.findByText('Обладнання переміщено.')).toBeInTheDocument();
  });

  it('filters movement history and returns only the latest movement', async () => {
    const { onChanged } = renderInventory();
    await userEvent.click(screen.getByRole('button', { name: 'Історія обладнання' }));
    expect(await screen.findByText('Апарат · № 101')).toBeInTheDocument();

    const search = screen.getByLabelText('Пошук за апаратом, номером або кабінетом');
    await userEvent.type(search, 'Кушетка');
    expect(screen.getByText('За цим запитом переміщень не знайдено.')).toBeInTheDocument();
    await userEvent.clear(search);

    await userEvent.click(screen.getByRole('button', { name: 'Повернути назад' }));
    expect(screen.getByText('713 кабінет → 813 кабінет')).toBeInTheDocument();
    await userEvent.type(screen.getByLabelText('Причина повернення'), 'Повернуто');
    await userEvent.click(screen.getByRole('button', { name: 'Підтвердити повернення' }));

    await waitFor(() => expect(mockPost).toHaveBeenCalledTimes(1));
    expect(mockPost.mock.calls[0][1]).toEqual({
      requestId: 'inventory-request',
      item: 101,
      fromRoom: 713,
      toRoom: 813,
      reversalOf: movement.id,
      reason: 'Повернуто',
    });
    expect(onChanged).toHaveBeenCalledTimes(1);
    expect(await screen.findByText('Обладнання повернуто: 813 кабінет.')).toBeInTheDocument();
  });

  it('cancels a return without a request', async () => {
    renderInventory();
    await userEvent.click(screen.getByRole('button', { name: 'Історія обладнання' }));
    await screen.findByText('Апарат · № 101');
    await userEvent.click(screen.getByRole('button', { name: 'Повернути назад' }));
    await userEvent.click(screen.getByRole('button', { name: 'Скасувати' }));

    expect(screen.queryByLabelText('Причина повернення')).not.toBeInTheDocument();
    expect(mockPost).not.toHaveBeenCalled();
  });

  it('refreshes inventory and history after a 409 and blocks double submit', async () => {
    let rejectPost: ((reason?: unknown) => void) | undefined;
    mockPost.mockImplementation(
      () =>
        new Promise((_resolve, reject) => {
          rejectPost = reject;
        }),
    );
    renderInventory();
    await userEvent.click(screen.getByRole('button', { name: 'Історія обладнання' }));
    await screen.findByText('Апарат · № 101');
    await userEvent.click(screen.getByRole('button', { name: 'Повернути назад' }));
    await userEvent.type(screen.getByLabelText('Причина повернення'), 'Конфлікт');
    const submit = screen.getByRole('button', { name: 'Підтвердити повернення' });
    await userEvent.click(submit);
    await userEvent.click(submit);
    expect(mockPost).toHaveBeenCalledTimes(1);
    const callsBefore = mockGet.mock.calls.length;

    rejectPost?.(Object.assign(new Error('conflict'), {
      isAxiosError: true,
      response: { status: 409 },
    }));
    expect(
      await screen.findByText('Дані змінилися. Перевірте розташування та історію.'),
    ).toBeInTheDocument();
    await waitFor(() => expect(mockGet.mock.calls.length).toBeGreaterThan(callsBefore));
    expect(screen.queryByLabelText('Причина повернення')).not.toBeInTheDocument();
  });

  it('replaces an item with a new name through the retire endpoint', async () => {
    const { onChanged } = renderInventory();
    await selectRoom('813');
    const itemRow = screen.getByText(/Апарат/).closest('.eq-item');
    await userEvent.click(within(itemRow as HTMLElement).getByRole('button', { name: 'Замінити' }));

    expect(screen.getByRole('button', { name: 'Замінити обладнання' })).toBeDisabled();
    await userEvent.type(
      screen.getByLabelText('Назва та позначення нового апарата'),
      'Новий апарат',
    );
    await userEvent.type(screen.getByLabelText('Причина заміни'), 'Замінено');
    await userEvent.click(screen.getByRole('button', { name: 'Замінити обладнання' }));

    await waitFor(() => expect(mockPost).toHaveBeenCalledTimes(1));
    expect(mockPost).toHaveBeenCalledWith('/equipment-checks/inventory/retirements', {
      requestId: 'inventory-request',
      item: 101,
      room: 813,
      reason: 'Замінено',
      replacementName: 'Новий апарат',
    });
    expect(onChanged).toHaveBeenCalledTimes(1);
    expect(await screen.findByText('Обладнання замінено.')).toBeInTheDocument();
  });

  it('retires an item without a replacement name', async () => {
    const { onChanged } = renderInventory();
    await selectRoom('813');
    const itemRow = screen.getByText(/Апарат/).closest('.eq-item');
    await userEvent.click(within(itemRow as HTMLElement).getByRole('button', {
      name: 'Вивести з експлуатації',
    }));

    expect(screen.queryByLabelText('Назва та позначення нового апарата')).not.toBeInTheDocument();
    await userEvent.type(screen.getByLabelText('Причина виведення з експлуатації'), 'Списано');
    await userEvent.click(screen.getByRole('button', { name: 'Вивести з експлуатації' }));

    await waitFor(() => expect(mockPost).toHaveBeenCalledTimes(1));
    expect(mockPost).toHaveBeenCalledWith('/equipment-checks/inventory/retirements', {
      requestId: 'inventory-request',
      item: 101,
      room: 813,
      reason: 'Списано',
      replacementName: null,
    });
    expect(onChanged).toHaveBeenCalledTimes(1);
    expect(await screen.findByText('Обладнання виведено з експлуатації.')).toBeInTheDocument();
  });

  it('shows and searches replacement/retirement history with old and new identities', async () => {
    renderInventory();
    await userEvent.click(screen.getByRole('button', { name: 'Історія обладнання' }));
    await userEvent.selectOptions(screen.getByLabelText('Вид історії'), 'retirements');

    expect(await screen.findByText(/Заміна · 813 кабінет/)).toBeInTheDocument();
    expect(screen.getByText('Апарат · № 101')).toBeInTheDocument();
    expect(screen.getByText(/Новий апарат · № 202/)).toBeInTheDocument();
    expect(screen.getByText(/10\.12\.2026 10:00 · Керівник/)).toBeInTheDocument();

    const search = screen.getByLabelText('Пошук за апаратом, номером або кабінетом');
    await userEvent.type(search, '202');
    expect(screen.getByText(/Новий апарат · № 202/)).toBeInTheDocument();
    await userEvent.clear(search);
    await userEvent.type(search, 'Невідомо');
    expect(screen.getByText('За цим запитом записів не знайдено.')).toBeInTheDocument();
  });

  it('shows a load error with retry and an empty room message', async () => {
    mockGet.mockRejectedValueOnce(new Error('down'));
    renderInventory();
    expect(await screen.findByText(/Не вдалося завантажити перелік/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Оновити' }));
    expect(await screen.findByRole('option', { name: '813 кабінет' })).toBeInTheDocument();

    await selectRoom('713');
    expect(screen.getByText('У кабінеті ще немає обладнання.')).toBeInTheDocument();
  });
});