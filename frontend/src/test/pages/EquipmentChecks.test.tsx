import { beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import EquipmentChecks from '../../pages/EquipmentChecks';

// Exercise the enabled page independently of the checkout used by Vitest.
vi.mock('../../equipment/featureGate', () => ({ EQUIPMENT_ENABLED: true }));

const mockGet = vi.fn();
const mockPost = vi.fn();
const authState = vi.hoisted(() => ({
  permissions: ['EQUIPMENT_CHECK'],
  admin: false,
}));
let uuidCounter = 0;

vi.mock('../../api/client', () => ({
  default: {
    get: (...args: unknown[]) => mockGet(...args),
    post: (...args: unknown[]) => mockPost(...args),
  },
}));

vi.mock('../../services/AuthContext', () => ({
  useAuth: () => ({
    hasRole: (role: string) => authState.admin && role === 'ADMINISTRATOR',
    hasPermission: (permission: string) => authState.permissions.includes(permission),
  }),
}));

const schedule = {
  reminderTime: '09:00',
  revision: 0,
  checkDay: 1,
  reminderDay: 2,
  nextCheck: '2026-12-14',
  reminderFor: '2026-12-14',
  nextReminder: '2026-12-15T09:00+02:00',
};

const report = {
  items: [{
    id: 101,
    name: 'Апарат',
    active: true,
    room: 'Кабінет 1',
    ok: false,
    note: null,
    checked: '10.12.2026 09:00',
    since: '10.12.2026 09:00',
    faults: 2,
  }],
  mondays: [],
};

const catalog = [
  { room: 1, location: 'Кабінет 1', id: 101, name: 'Апарат ударно-хвильової терапії' },
  { room: 1, location: 'Кабінет 1', id: 102, name: 'Кушетка медична' },
  { room: 2, location: 'Кабінет 2', id: 201, name: 'Бігова доріжка' },
];

function renderPage() {
  return render(<MemoryRouter><EquipmentChecks /></MemoryRouter>);
}

function response(data: unknown = catalog) {
  return Promise.resolve({ data });
}

describe('EquipmentChecks', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    authState.permissions = ['EQUIPMENT_CHECK'];
    authState.admin = false;
    uuidCounter = 0;
    vi.stubGlobal('crypto', {
      randomUUID: () => `00000000-0000-4000-8000-${String(++uuidCounter).padStart(12, '0')}`,
    });
    mockGet.mockImplementation(() => response());
    mockPost.mockResolvedValue({ status: 204 });
  });

  it('fills a weekly checklist, adds a note, and sends the immutable snapshot', async () => {
    renderPage();
    expect(await screen.findByRole('option', { name: 'Кабінет 1' })).toBeInTheDocument();
    await userEvent.selectOptions(screen.getByLabelText('Кабінет / зона'), '1');

    expect(screen.getByText('Перевірено 0 із 2')).toBeInTheDocument();
    const itemOne = screen.getByRole('radiogroup', { name: /Апарат ударно-хвильової терапії/ });
    const itemTwo = screen.getByRole('radiogroup', { name: /Кушетка медична/ });
    expect(within(itemOne).getByRole('radio', { name: /Так, справне/ })).not.toBeChecked();
    expect(within(itemTwo).getByRole('radio', { name: /Ні, несправне/ })).not.toBeChecked();

    await userEvent.click(within(itemOne).getByRole('radio', { name: /Так, справне/ }));
    expect(screen.getByText('Перевірено 1 із 2')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Зберегти перевірку' })).toBeDisabled();

    await userEvent.click(within(itemTwo).getByRole('radio', { name: /Ні, несправне/ }));
    await userEvent.click(screen.getByRole('button', { name: /Додати опис несправності/ }));
    await userEvent.type(screen.getByLabelText('Опис несправності'), '  не тримає висоту  ');
    expect(screen.getByRole('button', { name: 'Зберегти перевірку' })).toBeEnabled();

    await userEvent.click(screen.getByRole('button', { name: 'Зберегти перевірку' }));
    await waitFor(() => expect(mockPost).toHaveBeenCalledTimes(1));
    expect(mockPost).toHaveBeenCalledWith('/equipment-checks', expect.objectContaining({
      id: expect.stringMatching(/^00000000-0000-4000-8000-\d{12}$/),
      room: 1,
      kind: 'weekly',
      answers: { 101: true, 102: false },
      notes: { 102: 'не тримає висоту' },
    }));
    expect(await screen.findByText('Перевірку збережено.')).toBeInTheDocument();
    expect(screen.getByLabelText('Кабінет / зона')).toHaveValue('0');
  });

  it('keeps the entered data and the same UUID on a failed request, and blocks double submit', async () => {
    let rejectPost: ((reason?: unknown) => void) | undefined;
    mockPost.mockImplementation(() => new Promise((_resolve, reject) => { rejectPost = reject; }));
    renderPage();
    expect(await screen.findByRole('option', { name: 'Кабінет 1' })).toBeInTheDocument();
    await userEvent.selectOptions(screen.getByLabelText('Кабінет / зона'), '1');
    const goodRadios = screen.getAllByRole('radio', { name: /Так, справне/ });
    const brokenRadios = screen.getAllByRole('radio', { name: /Ні, несправне/ });
    await userEvent.click(goodRadios[0]);
    await userEvent.click(brokenRadios[1]);

    const save = screen.getByRole('button', { name: 'Зберегти перевірку' });
    await userEvent.click(save);
    await userEvent.click(save);
    expect(mockPost).toHaveBeenCalledTimes(1);
    const firstCall = mockPost.mock.calls[0][1];

    rejectPost?.(new Error('network'));
    await waitFor(() => expect(screen.getByText(/Результат збереження не підтверджено/)).toBeInTheDocument());
    expect(screen.getByText(/Повтор попереднього збереження/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Повторити збереження' }));
    await waitFor(() => expect(mockPost).toHaveBeenCalledTimes(2));
    expect(mockPost.mock.calls[1][1]).toEqual(firstCall);
  });

  it('shows an error and retries the catalog load', async () => {
    mockGet.mockRejectedValueOnce(new Error('down'));
    renderPage();
    expect(await screen.findByText('Не вдалося завантажити перелік обладнання.')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Спробувати ще' }));
    await waitFor(() => expect(mockGet).toHaveBeenCalledTimes(2));
    expect(await screen.findByRole('option', { name: 'Кабінет 1' })).toBeInTheDocument();
  });

  it('opens the inventory for a MANAGE-only user without fetching the checklist catalogue', async () => {
    authState.permissions = ['EQUIPMENT_MANAGE'];
    mockGet.mockImplementation((path: string) =>
      path === '/equipment-checks/inventory'
        ? response([{ room: 1, location: 'Кабінет 1', id: null, name: null }])
        : response(catalog));
    renderPage();

    expect(screen.getByRole('button', { name: 'Обладнання кабінетів' })).toHaveAttribute(
      'aria-pressed',
      'true',
    );
    expect(await screen.findByRole('option', { name: 'Кабінет 1' })).toBeInTheDocument();
    expect(mockGet).toHaveBeenCalledWith('/equipment-checks/inventory');
    expect(mockGet).not.toHaveBeenCalledWith('/equipment-checks/catalog');
  });

  it('opens the journal only when HISTORY is granted, not for CHECK alone', async () => {
    authState.permissions = ['EQUIPMENT_CHECK'];
    const checkOnly = renderPage();
    expect(screen.queryByRole('button', { name: 'Журнал перевірок' })).not.toBeInTheDocument();
    checkOnly.unmount();

    authState.permissions = ['EQUIPMENT_HISTORY'];
    mockGet.mockImplementation((path: string) =>
      path === '/equipment-checks' ? response([]) : response(catalog));
    renderPage();
    const journal = screen.getByRole('button', { name: 'Журнал перевірок' });
    await userEvent.click(journal);

    expect(await screen.findByText('За обраний період перевірок немає.')).toBeInTheDocument();
    expect(mockGet).toHaveBeenCalledWith('/equipment-checks', expect.objectContaining({
      params: expect.objectContaining({ from: expect.any(String), to: expect.any(String) }),
    }));
  });

  it('shows the schedule tab read-only for a CHECK user', async () => {
    authState.permissions = ['EQUIPMENT_CHECK'];
    mockGet.mockImplementation((path: string) =>
      path === '/equipment-checks/schedule' ? response(schedule) : response(catalog));
    renderPage();
    await userEvent.click(screen.getByRole('button', { name: 'Графік перевірок' }));

    expect(await screen.findByText('Планова перевірка — Понеділок')).toBeInTheDocument();
    expect(screen.getByText(/Найближчий день перевірки:/)).toHaveTextContent('14.12.2026');
    expect(screen.queryByRole('button', { name: 'Зберегти графік' })).not.toBeInTheDocument();
  });

  it('shows the manager report only with HISTORY', async () => {
    authState.permissions = ['EQUIPMENT_CHECK'];
    const checkOnly = renderPage();
    await screen.findByRole('button', { name: 'Графік перевірок' });
    expect(screen.queryByRole('button', { name: 'Звіт керівника' })).not.toBeInTheDocument();
    checkOnly.unmount();

    authState.permissions = ['EQUIPMENT_CHECK', 'EQUIPMENT_HISTORY'];
    mockGet.mockImplementation((path: string) =>
      path === '/equipment-checks/report' ? response(report) : response(catalog));
    renderPage();
    await userEvent.click(screen.getByRole('button', { name: 'Звіт керівника' }));

    expect(await screen.findByRole('heading', { name: 'Звіт керівника' })).toBeInTheDocument();
    expect(
      document.querySelector('[data-metric="broken"] strong')?.textContent,
    ).toBe('1');
  });

  it('shows the empty catalog state without a save action', async () => {
    mockGet.mockResolvedValue({ data: [] });
    renderPage();
    expect(await screen.findByText(/Немає доступного активного обладнання/)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Зберегти перевірку' })).not.toBeInTheDocument();
  });
});
