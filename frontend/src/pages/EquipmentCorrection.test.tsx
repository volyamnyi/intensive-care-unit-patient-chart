import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import EquipmentCorrection from './EquipmentCorrection';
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
    inspector: 'Інспектор',
    kind: 'weekly',
    time: '10.12.2026 09:00',
    revision: 0,
    items: [
      { id: 101, name: 'Апарат ударно-хвильової терапії', ok: true, note: null },
      { id: 102, name: 'Кушетка медична', ok: false, note: 'Старий опис' },
    ],
    ...overrides,
  };
}

const historyRows = [
  {
    revision: 2,
    name: 'Кушетка медична',
    item: 102,
    wasOk: true,
    wasNote: null,
    ok: false,
    note: 'Не тримає',
    reason: 'Після ремонту',
    actor: 'Адміністратор',
    time: '10.12.2026 09:00',
  },
  {
    revision: 1,
    name: 'Апарат ударно-хвильової терапії',
    item: 101,
    wasOk: true,
    wasNote: null,
    ok: false,
    note: null,
    reason: 'Перша перевірка',
    actor: 'Адміністратор',
    time: '10.12.2026 08:00',
  },
];

function renderEditor(options: { canEdit?: boolean; data?: EquipmentSheet } = {}) {
  const onReload = vi.fn();
  const rendered = render(
    <EquipmentCorrection
      sheet={options.data ?? sheet()}
      canEdit={options.canEdit ?? true}
      onReload={onReload}
    />,
  );
  return { onReload, ...rendered };
}

async function openAndSelect(item = '101') {
  await userEvent.click(screen.getByRole('button', { name: 'Виправити запис' }));
  await userEvent.selectOptions(screen.getByLabelText('Обладнання'), item);
}

beforeEach(() => {
  vi.clearAllMocks();
  vi.stubGlobal('crypto', { randomUUID: () => 'request-1' });
  mockPost.mockResolvedValue({ status: 204 });
});

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

describe('EquipmentCorrection', () => {
  it('saves a corrected item with the base revision and reloads the journal', async () => {
    const { onReload } = renderEditor();
    await openAndSelect('101');

    expect(screen.getByText('Поточний запис: Так, справне')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Зберегти виправлення' })).toBeDisabled();

    await userEvent.selectOptions(screen.getByLabelText('Справність'), 'false');
    await userEvent.type(screen.getByLabelText('Опис несправності'), '  Не тримає  ');
    await userEvent.type(screen.getByLabelText('Причина виправлення'), '  Після ремонту  ');
    expect(screen.getByRole('button', { name: 'Зберегти виправлення' })).toBeEnabled();

    await userEvent.click(screen.getByRole('button', { name: 'Зберегти виправлення' }));
    await waitFor(() => expect(mockPost).toHaveBeenCalledTimes(1));
    expect(mockPost).toHaveBeenCalledWith(
      '/equipment-checks/52800000-0000-4000-8000-000000000001/corrections',
      {
        requestId: 'request-1',
        revision: 0,
        item: 101,
        ok: false,
        note: 'Не тримає',
        reason: 'Після ремонту',
      },
    );
    expect(onReload).toHaveBeenCalledWith('Виправлення збережено.');
    expect(screen.queryByRole('button', { name: 'Зберегти виправлення' })).not.toBeInTheDocument();
  });

  it('blocks an unchanged form, requires a reason and clears the note for an OK item', async () => {
    renderEditor();
    await openAndSelect('101');

    await userEvent.type(screen.getByLabelText('Причина виправлення'), 'Причина');
    expect(screen.getByRole('button', { name: 'Зберегти виправлення' })).toBeDisabled();

    await userEvent.selectOptions(screen.getByLabelText('Справність'), 'false');
    expect(screen.getByRole('button', { name: 'Зберегти виправлення' })).toBeEnabled();
    await userEvent.click(screen.getByRole('button', { name: 'Зберегти виправлення' }));
    await waitFor(() => expect(mockPost).toHaveBeenCalledTimes(1));
    expect(mockPost.mock.calls[0][1]).toMatchObject({ item: 101, ok: false, note: '' });

    // An OK result hides the defect note and sends an empty note.
    mockPost.mockClear();
    await openAndSelect('102');
    expect(screen.getByLabelText('Опис несправності')).toHaveValue('Старий опис');
    await userEvent.selectOptions(screen.getByLabelText('Справність'), 'true');
    expect(screen.queryByLabelText('Опис несправності')).not.toBeInTheDocument();
    await userEvent.type(screen.getByLabelText('Причина виправлення'), 'Відремонтовано');
    await userEvent.click(screen.getByRole('button', { name: 'Зберегти виправлення' }));
    await waitFor(() => expect(mockPost).toHaveBeenCalledTimes(1));
    expect(mockPost.mock.calls[0][1]).toMatchObject({ item: 102, ok: true, note: '' });
  });

  it('sends one request on double submit', async () => {
    let resolvePost: ((value: unknown) => void) | undefined;
    mockPost.mockImplementation(
      () =>
        new Promise((resolve) => {
          resolvePost = resolve;
        }),
    );
    const { onReload } = renderEditor();
    await openAndSelect('101');
    await userEvent.selectOptions(screen.getByLabelText('Справність'), 'false');
    await userEvent.type(screen.getByLabelText('Причина виправлення'), 'Причина');

    const save = screen.getByRole('button', { name: 'Зберегти виправлення' });
    await userEvent.click(save);
    await userEvent.click(save);
    expect(mockPost).toHaveBeenCalledTimes(1);
    resolvePost?.({ status: 204 });
    await waitFor(() => expect(onReload).toHaveBeenCalledWith('Виправлення збережено.'));
  });

  it('stops editing an old revision on 409 and offers a journal reload', async () => {
    const conflict = Object.assign(new Error('conflict'), {
      isAxiosError: true,
      response: { status: 409 },
    });
    mockPost.mockRejectedValueOnce(conflict);
    const { onReload } = renderEditor();
    await openAndSelect('101');
    await userEvent.selectOptions(screen.getByLabelText('Справність'), 'false');
    await userEvent.type(screen.getByLabelText('Причина виправлення'), 'Причина');

    await userEvent.click(screen.getByRole('button', { name: 'Зберегти виправлення' }));
    expect(
      await screen.findByText(/Запис уже змінився\. Оновіть журнал/),
    ).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Оновити журнал' })).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Оновити журнал' }));
    expect(onReload).toHaveBeenCalledWith('Журнал оновлено.');
    expect(screen.queryByRole('button', { name: 'Зберегти виправлення' })).not.toBeInTheDocument();
  });

  it('closes the editor when the parent reloads a newer revision', async () => {
    const { rerender } = render(
      <EquipmentCorrection sheet={sheet()} canEdit onReload={vi.fn()} />,
    );
    await openAndSelect('101');
    expect(screen.getByRole('button', { name: 'Зберегти виправлення' })).toBeInTheDocument();

    rerender(
      <EquipmentCorrection sheet={sheet({ revision: 1 })} canEdit onReload={vi.fn()} />,
    );
    expect(screen.queryByRole('button', { name: 'Зберегти виправлення' })).not.toBeInTheDocument();
  });

  it('shows the history to a reader without CORRECT and hides the editor', async () => {
    mockGet.mockResolvedValue({ data: historyRows });
    renderEditor({ canEdit: false, data: sheet({ revision: 2 }) });

    expect(screen.queryByRole('button', { name: 'Виправити запис' })).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Виправлено · Історія (2)' }));

    expect(await screen.findByText(/Кушетка медична · № 102/)).toBeInTheDocument();
    expect(screen.getAllByText(/Було: Так, справне/)).toHaveLength(2);
    expect(screen.getByText(/Стало: Ні, несправне — Не тримає/)).toBeInTheDocument();
    expect(screen.getByText(/Причина: Після ремонту/)).toBeInTheDocument();
    expect(screen.getByText(/10\.12\.2026 09:00 · Адміністратор/)).toBeInTheDocument();
    expect(mockGet).toHaveBeenCalledWith(
      '/equipment-checks/52800000-0000-4000-8000-000000000001/corrections',
    );
  });

  it('reports malformed history locally instead of rendering it', async () => {
    mockGet.mockResolvedValue({ data: [{ revision: 0 }] });
    renderEditor({ canEdit: false, data: sheet({ revision: 2 }) });
    await userEvent.click(screen.getByRole('button', { name: 'Виправлено · Історія (2)' }));
    expect(
      await screen.findByText('Отримано некоректну історію виправлень.'),
    ).toBeInTheDocument();
  });
});