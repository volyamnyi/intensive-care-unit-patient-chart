import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { shiftHandoverApi, type PatientPprState } from '@/api/shiftHandover';
import { PatientPprControl } from '@/components/prescription/PatientPprControl';

vi.mock('@/api/shiftHandover', () => ({
  shiftHandoverApi: { changePatientPpr: vi.fn() },
}));

const api = vi.mocked(shiftHandoverApi);
const departmentId = 'hd-surgery';

function state(overrides: Partial<PatientPprState> = {}): PatientPprState {
  return {
    departmentId, patientId: 1001, active: false, comment: null, version: 1,
    lastActorId: 2, lastActorRole: 'DOCTOR', lastChangedAt: '2026-12-01T07:05:00Z',
    ...overrides,
  };
}

function renderControl(overrides: Partial<{
  state: PatientPprState | null; canChangePpr: boolean; blockedReason: string | null;
}> = {}, onSaved = vi.fn().mockResolvedValue(undefined)) {
  const props = {
    departmentId, patientId: 1001, patientName: 'Петренко Іван',
    state: null as PatientPprState | null, canChangePpr: true, blockedReason: null as string | null,
    ...overrides,
  };
  const view = render(<PatientPprControl {...props} onSaved={onSaved} />);
  return { view, onSaved };
}

beforeEach(() => {
  vi.clearAllMocks();
  vi.stubGlobal('crypto', { randomUUID: () => 'request-key' });
});

describe('PatientPprControl', () => {
  it('stays read-only without the personal right and explains why', async () => {
    const { view } = renderControl({ canChangePpr: false, blockedReason: 'NOT_ON_DUTY' });
    const control = screen.getByRole('button', { name: 'ППР: Петренко Іван' });
    expect(control).toBeDisabled();
    expect(control).toHaveAttribute('title', expect.stringContaining('приймач'));
    await userEvent.click(control);
    expect(screen.queryByTestId('ppr-dialog')).not.toBeInTheDocument();

    view.rerender(<PatientPprControl departmentId={departmentId} patientId={1001}
      patientName="Петренко Іван" state={null} canChangePpr blockedReason={null} onSaved={vi.fn()} />);
    expect(screen.getByRole('button', { name: 'ППР: Петренко Іван' })).toBeEnabled();
  });

  it('requires a non-blank comment and sends one SET command', async () => {
    api.changePatientPpr.mockResolvedValue(state({ active: true, comment: 'Під наглядом', version: 1 }));
    const { onSaved } = renderControl();
    await userEvent.click(screen.getByRole('button', { name: 'ППР: Петренко Іван' }));
    const dialog = screen.getByTestId('ppr-dialog');
    ctxSave(dialog, true);
    await userEvent.type(within(dialog).getByLabelText('Коментар (обов’язковий)'), '   ');
    ctxSave(dialog, true);
    await userEvent.type(within(dialog).getByLabelText('Коментар (обов’язковий)'), 'Під наглядом');
    ctxSave(dialog, false);

    await userEvent.click(within(dialog).getByRole('button', { name: 'Зберегти' }));
    await waitFor(() => expect(api.changePatientPpr).toHaveBeenCalledWith(departmentId, 1001, {
      action: 'SET', comment: 'Під наглядом', expectedVersion: 0, requestKey: 'request-key',
    }));
    await waitFor(() => expect(onSaved).toHaveBeenCalled());
    expect(screen.queryByTestId('ppr-dialog')).not.toBeInTheDocument();
  });

  it('edits an active flag and clears it only after explicit confirmation', async () => {
    const active = state({ active: true, comment: 'Старий текст', version: 3 });
    api.changePatientPpr.mockResolvedValue(state({ active: true, comment: 'Новий текст', version: 4 }));
    const { view } = renderControl({ state: active });
    await userEvent.click(screen.getByRole('button', { name: 'ППР: Петренко Іван' }));
    const dialog = screen.getByTestId('ppr-dialog');
    expect(within(dialog).getByLabelText('Коментар (обов’язковий)')).toHaveValue('Старий текст');
    ctxSave(dialog, true);
    await userEvent.type(within(dialog).getByLabelText('Коментар (обов’язковий)'), ' оновлено');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Зберегти' }));
    await waitFor(() => expect(api.changePatientPpr).toHaveBeenCalledWith(departmentId, 1001, {
      action: 'EDIT', comment: 'Старий текст оновлено', expectedVersion: 3, requestKey: 'request-key',
    }));

    api.changePatientPpr.mockResolvedValue(state({ active: false, comment: null, version: 4 }));
    view.rerender(<PatientPprControl departmentId={departmentId} patientId={1001}
      patientName="Петренко Іван" state={active} canChangePpr blockedReason={null} onSaved={vi.fn()} />);
    await userEvent.click(screen.getByRole('button', { name: 'ППР: Петренко Іван' }));
    await userEvent.click(screen.getByRole('button', { name: 'Зняти ППР' }));
    expect(screen.getByText('Зняти ознаку ППР? Текст коментаря залишиться в історії.')).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Залишити' }));
    expect(api.changePatientPpr).toHaveBeenCalledTimes(1);
    await userEvent.click(screen.getByRole('button', { name: 'Зняти ППР' }));
    await userEvent.click(screen.getByRole('button', { name: 'Так, зняти' }));
    await waitFor(() => expect(api.changePatientPpr).toHaveBeenLastCalledWith(departmentId, 1001, {
      action: 'CLEAR', comment: null, expectedVersion: 3, requestKey: 'request-key',
    }));
  });

  it('keeps the draft and request key across a server error and retry', async () => {
    api.changePatientPpr
      .mockRejectedValueOnce({ response: { data: { message: 'Ознаку ППР змінено. Оновіть дані.' } } })
      .mockResolvedValueOnce(state({ active: true, comment: 'Чернетка', version: 5 }));
    const { view } = renderControl({ state: state({ version: 4 }) });
    await userEvent.click(screen.getByRole('button', { name: 'ППР: Петренко Іван' }));
    const dialog = screen.getByTestId('ppr-dialog');
    await userEvent.type(within(dialog).getByLabelText('Коментар (обов’язковий)'), 'Чернетка');
    await userEvent.click(within(dialog).getByRole('button', { name: 'Зберегти' }));
    expect(await screen.findByText('Ознаку ППР змінено. Оновіть дані.')).toBeInTheDocument();
    expect(within(dialog).getByLabelText('Коментар (обов’язковий)')).toHaveValue('Чернетка');

    view.rerender(<PatientPprControl departmentId={departmentId} patientId={1001}
      patientName="Петренко Іван" state={state({ version: 5 })} canChangePpr blockedReason={null}
      onSaved={vi.fn()} />);
    await userEvent.click(within(dialog).getByRole('button', { name: 'Зберегти' }));
    await waitFor(() => expect(api.changePatientPpr).toHaveBeenCalledTimes(2));
    expect(api.changePatientPpr.mock.calls[1][2]).toMatchObject({
      expectedVersion: 5, requestKey: 'request-key',
    });
  });
});

/** Small helper: asserts the save button state without repeating the locator everywhere. */
function ctxSave(dialog: HTMLElement, disabled: boolean) {
  const save = within(dialog).getByRole('button', { name: 'Зберегти' });
  if (disabled) expect(save).toBeDisabled(); else expect(save).toBeEnabled();
}