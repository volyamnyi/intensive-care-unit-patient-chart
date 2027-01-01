import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor, fireEvent, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { ThemeModeProvider } from '../../styles/ThemeContext';

const mockUseParams = vi.fn();
const mockGetById = vi.fn();
const mockGetItems = vi.fn();
const mockCell = vi.fn();
const mockGetGrid = vi.fn().mockResolvedValue({ data: [] });
const mockAddItemDay = vi.fn();
const mockRemoveItemDay = vi.fn();
const mockCancelMedication = vi.fn();
const mockRestoreToPlanned = vi.fn();
const mockCancelAssignment = vi.fn();
const mockGetInteractions = vi.fn().mockResolvedValue({ data: { warnings: [], missingAtc: null } });
const mockRemoveItem = vi.fn();
const mockPdfDocument = vi.fn();
const mockToastInfo = vi.fn();
const mockPrintPdfBlob = vi.fn();
const mockUpdateActualTime = vi.fn();
const mockToastSuccess = vi.fn();
const mockToastError = vi.fn();
const mockObjectHistory = vi.fn().mockResolvedValue({
  data: { entityType: 'PrescriptionList', entityId: 'list-1', eventCount: 0, events: [] },
});
let mockAuth: () => unknown = () => doctorAuth;

vi.mock('react-router-dom', async () => {
  const actual = await vi.importActual('react-router-dom');
  return { ...actual, useParams: () => mockUseParams() };
});

vi.mock('../../api/medication', () => ({
  prescriptionApi: {
    getById: (...a: unknown[]) => mockGetById(...a),
    getItems: (...a: unknown[]) => mockGetItems(...a),
    addItemDay: (...a: unknown[]) => mockAddItemDay(...a),
    removeItemDay: (...a: unknown[]) => mockRemoveItemDay(...a),
    planDose: vi.fn(), completeDose: vi.fn(),
    cancelMedication: (...a: unknown[]) => mockCancelMedication(...a),
    restoreToPlanned: (...a: unknown[]) => mockRestoreToPlanned(...a),
    cancelAssignment: (...a: unknown[]) => mockCancelAssignment(...a),
    executeDose: vi.fn(),
    updateActualTime: (...a: unknown[]) => mockUpdateActualTime(...a),
    addItem: vi.fn(), removeItem: (...a: unknown[]) => mockRemoveItem(...a), create: vi.fn(), delete: vi.fn(), close: vi.fn(),
    getByPatient: vi.fn(),
    getInteractions: (...a: unknown[]) => mockGetInteractions(...a),
    getMedicineCatalog: () => Promise.resolve({ data: [] }),
    generatePdfDocument: (...a: unknown[]) => mockPdfDocument(...a),
  },
  vitalSignApi: {
    getGrid: (...a: unknown[]) => mockGetGrid(...a),
    getByPrescriptionList: vi.fn(), getEntries: vi.fn(), create: vi.fn(),
    updateEntry: vi.fn(), updateCell: (...args: unknown[]) => mockCell(...args),
  },
}));

const doctorAuth = {
  user: { id: 1, login: 'doctor1', fullName: 'Доктор', role: 'DOCTOR', email: 'd@test.com', app: null },
  token: 'mock-token',
  isAuthenticated: true,
  logout: vi.fn(),
  hasRole: (...roles: string[]) => roles.includes('DOCTOR'),
  hasPermission: (): boolean => true,
  permissions: [],
};

const nurseAuth = { ...doctorAuth, user: { ...doctorAuth.user, id: 2, login: 'nurse1', role: 'NURSE' } };

vi.mock('../../services/AuthContext', () => ({
  useAuth: () => mockAuth(),
}));

vi.mock('../../lib/printPdf', () => ({
  printPdfBlob: (...a: unknown[]) => mockPrintPdfBlob(...a),
}));

vi.mock('../../api/platform', () => ({
  auditEventsApi: {
    objectHistory: (...a: unknown[]) => mockObjectHistory(...a),
  },
}));

vi.mock('sonner', () => ({
  toast: {
    success: (...a: unknown[]) => mockToastSuccess(...a),
    error: (...a: unknown[]) => mockToastError(...a),
    info: (...a: unknown[]) => mockToastInfo(...a),
    warning: vi.fn(),
  },
}));

import PrescriptionDetailPage, { PrescriptionDetail } from '../../pages/prescription/PrescriptionDetailPage';

function makeList() {
  return {
    id: 'list-1',
    patientId: 1001,
    hospitalizationId: null,
    departmentId: null,
    documentName: 'Листок призначень',
    status: 'Active' as const,
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
  };
}

function makeItem(id = 'item-1', dayId = 'day-1') {
  const today = new Date().toISOString().slice(0, 10);
  return {
    id,
    listId: 'list-1',
    medicineName: 'Dopamine',
    medicineMethod: 'IV',
    regime: 'stat',
    status: 'Active' as const,
    sortOrder: 0,
    dayParts: [
      {
        id: 'dp-1', dayId, dayDate: today, period: 'morning', dose: '5mg',
        isPlanned: false, isPlannedFinished: false, isCompleted: false, isCompletedFinished: false,
        doctorName: null, nurseName: null,
      },
    ],
  };
}

function makeTwoDayItem() {
  const today = new Date().toISOString().slice(0, 10);
  const part = (id: string, dayId: string, dayDate: string) => ({
    id, dayId, dayDate, period: 'morning', dose: '5mg',
    isPlanned: false, isPlannedFinished: false, isCompleted: false, isCompletedFinished: false,
    doctorName: null, nurseName: null,
  });
  return { ...makeItem(), dayParts: [part('dp-1', 'day-1', today), part('dp-2', 'day-2', '2999-12-31')] };
}

function makeCellItem(flags: { isPlanned: boolean; isPlannedFinished: boolean; isCompleted?: boolean }) {
  const today = new Date().toISOString().slice(0, 10);
  return {
    ...makeItem(),
    dayParts: [
      {
        id: 'dp-1', dayId: 'day-1', dayDate: today, period: 'morning', dose: '5mg',
        isPlanned: flags.isPlanned,
        isPlannedFinished: flags.isPlannedFinished,
        isCompleted: flags.isCompleted ?? false,
        isCompletedFinished: false,
        doctorName: null, nurseName: null,
      },
    ],
  };
}
function renderPage(auth: () => unknown = () => doctorAuth, items = [makeItem()]) {
  mockAuth = auth;
  mockUseParams.mockReturnValue({ id: 'list-1' });
  mockGetById.mockResolvedValue({ data: makeList() });
  mockGetItems.mockResolvedValue({ data: items });
  return render(
    <ThemeModeProvider>
      <PrescriptionDetailPage />
    </ThemeModeProvider>
  );
}

async function openDayMenuItem(name: RegExp) {
  // The grid re-renders as its async loads settle, so a previously queried cell
  // node can go stale mid-test — a contextmenu fired on a detached node never
  // reaches React and the menu silently never opens. Re-query fresh on every
  // attempt instead of holding a node across awaits.
  for (let attempt = 0; attempt < 3; attempt++) {
    const row = (await screen.findByText('Dopamine')).closest('tr');
    expect(row).not.toBeNull();
    fireEvent.contextMenu(row!.querySelectorAll('td')[1]);
    try {
      return await screen.findByRole('menuitem', { name }, { timeout: 1000 });
    } catch {
      if (attempt === 2) throw new Error(`day menu item ${name} did not open`);
    }
  }
  throw new Error('unreachable');
}

describe('PrescriptionDetailPage — per-item day actions', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockAuth = () => doctorAuth;
    mockAddItemDay.mockResolvedValue({ data: makeItem() });
    mockRemoveItemDay.mockResolvedValue({ data: null });
    mockCancelMedication.mockResolvedValue({ data: makeItem() });
    mockRestoreToPlanned.mockResolvedValue({ data: makeItem() });
    mockCancelAssignment.mockResolvedValue({ data: makeItem() });
  });

  it('doctor: «+ День» adds a day via API and refreshes items', async () => {
    renderPage();
    const btn = await screen.findByRole('button', { name: 'Додати день' });
    await userEvent.click(btn);

    await waitFor(() => expect(mockAddItemDay).toHaveBeenCalledTimes(1));
    expect(mockAddItemDay).toHaveBeenCalledWith('item-1', { count: 1, expectedEnd: new Date().toISOString().slice(0, 10) });
    await waitFor(() => expect(mockGetItems).toHaveBeenCalledTimes(2));
    await waitFor(() => expect(mockToastSuccess).toHaveBeenCalledWith(expect.stringContaining('Dopamine · Додано')));
    expect(screen.queryByText(/Не вдалося додати день/)).not.toBeInTheDocument();
  });

  it('doctor: «−» removes the last day via API and refreshes items', async () => {
    renderPage(() => doctorAuth, [makeTwoDayItem()]);
    await userEvent.click(await screen.findByRole('button', { name: 'Видалити день' }));

    await waitFor(() => expect(mockRemoveItemDay).toHaveBeenCalledTimes(1));
    expect(mockRemoveItemDay).toHaveBeenCalledWith('item-1', 'day-2');
    await waitFor(() => expect(mockGetItems).toHaveBeenCalledTimes(2));
    await waitFor(() => expect(mockToastSuccess).toHaveBeenCalledWith('День видалено'));
    expect(screen.queryByText(/Не вдалося видалити день/)).not.toBeInTheDocument();
  });

  it('doctor: failed removeDay shows an error toast with the backend message', async () => {
    const ukMessage = 'День містить виконані призначення, видалення неможливе';
    mockRemoveItemDay.mockRejectedValue({ response: { data: { message: ukMessage }, status: 422 } });
    renderPage(() => doctorAuth, [makeTwoDayItem()]);
    await userEvent.click(await screen.findByRole('button', { name: 'Видалити день' }));

    await waitFor(() => expect(mockRemoveItemDay).toHaveBeenCalledTimes(1));
    await waitFor(() => expect(mockToastError).toHaveBeenCalledWith(ukMessage));
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('doctor: «Відмінити це призначення» calls cancelAssignment and refreshes items', async () => {
    renderPage(() => doctorAuth, [makeCellItem({ isPlanned: true, isPlannedFinished: false })]);

    await userEvent.click(await openDayMenuItem(/Відмінити це призначення/));

    await waitFor(() => expect(mockCancelAssignment).toHaveBeenCalledTimes(1));
    expect(mockCancelAssignment).toHaveBeenCalledWith('dp-1');
    await waitFor(() => expect(mockGetItems).toHaveBeenCalledTimes(2));
    await waitFor(() => expect(mockToastSuccess).toHaveBeenCalledWith('Призначення відмінено'));
  });

  it('doctor: failed cancelAssignment shows an error toast with the backend message', async () => {
    const ukMessage = 'Виконане призначення не може бути відмінене';
    mockCancelAssignment.mockRejectedValue({ response: { data: { message: ukMessage }, status: 422 } });
    renderPage(() => doctorAuth, [makeCellItem({ isPlanned: true, isPlannedFinished: false })]);

    await userEvent.click(await openDayMenuItem(/Відмінити це призначення/));

    await waitFor(() => expect(mockCancelAssignment).toHaveBeenCalledTimes(1));
    await waitFor(() => expect(mockToastError).toHaveBeenCalledWith(ukMessage));
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('doctor: «Відмінити препарат» calls cancelMedication and refreshes items', async () => {
    renderPage(() => doctorAuth, [makeCellItem({ isPlanned: true, isPlannedFinished: false })]);

    await userEvent.click(await openDayMenuItem(/Відмінити препарат/));

    await waitFor(() => expect(mockCancelMedication).toHaveBeenCalledTimes(1));
    expect(mockCancelMedication).toHaveBeenCalledWith('dp-1');
    await waitFor(() => expect(mockGetItems).toHaveBeenCalledTimes(2));
    await waitFor(() => expect(mockToastSuccess).toHaveBeenCalledWith('Препарат відмінено'));
  });

  it('doctor: «Повернути у Заплановано» calls restoreToPlanned and refreshes items', async () => {
    renderPage(() => doctorAuth, [makeCellItem({ isPlanned: true, isPlannedFinished: true })]);

    await userEvent.click(await openDayMenuItem(/Повернути у Заплановано/));

    await waitFor(() => expect(mockRestoreToPlanned).toHaveBeenCalledTimes(1));
    expect(mockRestoreToPlanned).toHaveBeenCalledWith('dp-1');
    await waitFor(() => expect(mockGetItems).toHaveBeenCalledTimes(2));
    await waitFor(() => expect(mockToastSuccess).toHaveBeenCalledWith('Повернуто у Заплановано'));
  });

  it('doctor: failed restore shows an error toast with the backend message', async () => {
    const ukMessage = 'Призначення не у статусі «Відмінено», повернення неможливе';
    mockRestoreToPlanned.mockRejectedValue({ response: { data: { message: ukMessage }, status: 422 } });
    renderPage(() => doctorAuth, [makeCellItem({ isPlanned: true, isPlannedFinished: true })]);

    await userEvent.click(await openDayMenuItem(/Повернути у Заплановано/));

    await waitFor(() => expect(mockToastError).toHaveBeenCalledTimes(1));
    expect(mockToastError).toHaveBeenCalledWith(ukMessage);
    expect(screen.queryByRole('alert')).not.toBeInTheDocument();
  });

  it('nurse: «+ День» is not rendered and API is never called', async () => {
    renderPage(() => nurseAuth);
    await screen.findByText('Dopamine');
    expect(screen.queryByRole('button', { name: 'Додати день' })).not.toBeInTheDocument();
    expect(mockAddItemDay).not.toHaveBeenCalled();
  });
});

describe('PrescriptionDetailPage — Form 003-4/о PDF actions', () => {
  beforeEach(() => {
    mockPdfDocument.mockReset().mockResolvedValue({ status: 200, data: new Blob(['%PDF'], { type: 'application/pdf' }) });
    mockToastInfo.mockClear();
    mockPrintPdfBlob.mockReset().mockResolvedValue(undefined);
    mockToastSuccess.mockClear();
    mockToastError.mockClear();
  });

  it('downloads a single PDF named for the list', async () => {
    const createObjectURL = vi.fn(() => 'blob:document');
    const revokeObjectURL = vi.fn();
    let fileName = '';
    const click = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) { fileName = this.download; });
    vi.stubGlobal('URL', { createObjectURL, revokeObjectURL });
    renderPage(() => doctorAuth);

    await userEvent.click(await screen.findByRole('button', { name: /Завантажити PDF/ }));

    await waitFor(() => expect(mockPdfDocument).toHaveBeenCalledExactlyOnceWith('list-1'));
    expect(createObjectURL).toHaveBeenCalledTimes(1);
    expect(revokeObjectURL).toHaveBeenCalledWith('blob:document');
    expect(fileName).toBe('prescription-list-1.pdf');
    await waitFor(() => expect(mockToastSuccess).toHaveBeenCalledWith('PDF завантажено'));
    vi.unstubAllGlobals();
    click.mockRestore();
  });

  it.each([doctorAuth, nurseAuth])('prints the entire response once for $user.role', async (auth) => {
    renderPage(() => auth);

    await userEvent.click(await screen.findByRole('button', { name: /Друкувати PDF/ }));

    await waitFor(() => expect(mockPdfDocument).toHaveBeenCalledExactlyOnceWith('list-1'));
    expect(mockPrintPdfBlob).toHaveBeenCalledExactlyOnceWith((await mockPdfDocument.mock.results[0].value).data);
    expect(mockToastSuccess).toHaveBeenCalledWith('PDF надіслано на друк');
  });

  it.each(['Друкувати PDF', 'Завантажити PDF'])('handles 204 before creating a URL for %s', async (name) => {
    mockPdfDocument.mockResolvedValueOnce({ status: 204 });
    const createObjectURL = vi.fn();
    vi.stubGlobal('URL', { createObjectURL });
    renderPage(() => doctorAuth);
    await userEvent.click(await screen.findByRole('button', { name }));
    expect(mockToastInfo).toHaveBeenCalledWith('Немає призначень для друку');
    expect(createObjectURL).not.toHaveBeenCalled();
    expect(mockPrintPdfBlob).not.toHaveBeenCalled();
    vi.unstubAllGlobals();
  });

  it('re-enables printing after a failed render', async () => {
    mockPdfDocument.mockRejectedValueOnce(new Error('render failed'));
    renderPage(() => nurseAuth);
    const button = await screen.findByRole('button', { name: 'Друкувати PDF' });
    await userEvent.click(button);
    expect(mockToastError).toHaveBeenCalledTimes(1);
    await userEvent.click(button);
    expect(mockPrintPdfBlob).toHaveBeenCalledTimes(1);
  });

  it('PDF buttons are visible for the nurse view too', async () => {
    renderPage(() => nurseAuth);
    await screen.findByText('Dopamine');
    expect(screen.getByRole('button', { name: /Завантажити PDF/ })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Друкувати PDF/ })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Закрити листок/ })).not.toBeInTheDocument();
  });
});

describe('PrescriptionDetailPage — drug interaction warnings (#304)', () => {
  beforeEach(() => {
    mockGetInteractions.mockReset();
    mockGetInteractions.mockResolvedValue({ data: { warnings: [], missingAtc: null } });
  });

  const today = new Date().toISOString().slice(0, 10);

  function makePlannedItem(id = 'item-1') {
    return {
      ...makeItem(id),
      dayParts: [
        {
          id: 'dp-1', dayId: 'day-1', dayDate: today, period: 'morning', dose: '5mg',
          isPlanned: true, isPlannedFinished: false, isCompleted: false, isCompletedFinished: false,
          doctorName: null, nurseName: null,
        },
      ],
    };
  }

  it('fetches interaction warnings on mount and refreshes them after a mutation', async () => {
    renderPage(() => doctorAuth, [makePlannedItem()]);
    await screen.findByText('Dopamine');
    await waitFor(() => expect(mockGetInteractions).toHaveBeenCalled());
    const callsAfterMount = mockGetInteractions.mock.calls.length;

    await userEvent.click(await screen.findByRole('button', { name: 'Додати день' }));
    await waitFor(() => expect(mockAddItemDay).toHaveBeenCalledTimes(1));
    // A planned-set mutation must trigger a refresh beyond the mount-time fetches.
    await waitFor(() => {
      expect(mockGetInteractions.mock.calls.length).toBeGreaterThan(callsAfterMount);
    });
  });

  it('shows a non-blocking warning when ATC is missing for some items', async () => {
    mockGetInteractions.mockResolvedValue({
      data: {
        warnings: [],
        missingAtc: { present: true, names: ['Dopamine'] },
      },
    });
    renderPage(() => doctorAuth, [makePlannedItem()]);
    await waitFor(() => {
      expect(screen.getByText(/Не вдалося перевірити взаємодії/)).toBeInTheDocument();
      expect(screen.getByText(/Немає ATC-коду: Dopamine/)).toBeInTheDocument();
    });
    // Grid stays visible — the warning never blocks the page.
    expect(screen.getByText('Dopamine')).toBeInTheDocument();
  });

  it('marks the item name + planned overlap cells with interaction warnings', async () => {
    mockGetInteractions.mockResolvedValue({
      data: {
        warnings: [
          {
            itemId: 'item-1', nameUk: 'Dopamine',
            interactions: [
              {
                otherItemId: 'item-2', otherNameUk: 'Warfarin', severity: 'high',
                interactionText: 'Повернення підвищує ризик кровотечі',
                overlapStart: today, overlapEnd: today, interactionIds: ['i-1'],
              },
            ],
          },
        ],
        missingAtc: null,
      },
    });
    renderPage(() => doctorAuth, [makePlannedItem()]);
    // 'Dopamine' now renders twice: the grid row and the interaction alert title (#354).
    const matches = await screen.findAllByText('Dopamine');
    expect(matches.length).toBeGreaterThanOrEqual(1);
    await waitFor(() => {
      expect(document.querySelector('td[data-interaction-severity="high"]')).not.toBeNull();
      expect(document.querySelector('td[data-interaction-warn="true"]')).not.toBeNull();
    });
  });

  it('shows no interaction marks when the list has no warnings', async () => {
    renderPage(() => doctorAuth, [makePlannedItem()]);
    await screen.findByText('Dopamine');
    expect(document.querySelector('td[data-interaction-severity]')).toBeNull();
    expect(document.querySelector('td[data-interaction-warn="true"]')).toBeNull();
  });

  it('shows a HIGH banner with max-severity summary and one deduped row (#355)', async () => {
    const today = new Date().toISOString().slice(0, 10);
    const pair = {
      otherItemId: 'item-2', otherNameUk: 'Warfarin', severity: 'high',
      interactionText: 'Повернення підвищує ризик кровотечі',
      overlapStart: today, overlapEnd: today, interactionIds: ['i-1'],
    };
    mockGetInteractions.mockResolvedValue({
      data: {
        warnings: [
          { itemId: 'item-1', nameUk: 'Dopamine', interactions: [pair] },
          {
            itemId: 'item-2', nameUk: 'Warfarin',
            interactions: [{ ...pair, otherItemId: 'item-1', otherNameUk: 'Dopamine' }],
          },
        ],
        missingAtc: null,
      },
    });
    renderPage(() => doctorAuth, [makePlannedItem()]);
    const alert = await screen.findByRole('alert');
    const label = alert.getAttribute('aria-label') ?? '';
    expect(label).toContain('Увага. Виявлено взаємодію високого рівня: Dopamine та Warfarin.');
    expect(label).toContain('Повернення підвищує ризик кровотечі');
    expect(label).toContain('Період перетину:');
    // The overlay shows the same pair title: scope to the in-flow banner.
    expect(within(screen.getByTestId('interaction-alert')).getByText('Dopamine + Warfarin')).toBeInTheDocument();
    expect(screen.getByTestId('interaction-alert-overlay')).toBeInTheDocument();
  });

  it('removing the warned item clears the banner and announces resolution (#355)', async () => {
    const today = new Date().toISOString().slice(0, 10);
    const warned = {
      warnings: [{
        itemId: 'item-1', nameUk: 'Dopamine',
        interactions: [{
          otherItemId: 'item-2', otherNameUk: 'Warfarin', severity: 'high',
          interactionText: 'Повернення підвищує ризик кровотечі',
          overlapStart: today, overlapEnd: today, interactionIds: ['i-1'],
        }],
      }],
      missingAtc: null,
    };
    mockGetItems
      .mockResolvedValueOnce({ data: [makePlannedItem()] })
      .mockResolvedValue({ data: [] });
    mockGetInteractions
      .mockResolvedValueOnce({ data: warned })
      .mockResolvedValue({ data: { warnings: [], missingAtc: null } });
    mockRemoveItem.mockResolvedValue({ data: null });
    renderPage(() => doctorAuth, [makePlannedItem()]);

    await screen.findByRole('alert');
    await userEvent.click(screen.getByRole('button', { name: 'Видалити препарат' }));
    await userEvent.click(screen.getByRole('button', { name: 'Видалити' }));
    await waitFor(() => expect(mockRemoveItem).toHaveBeenCalledWith('item-1'));

    await waitFor(() => expect(screen.queryByTestId('interaction-alert')).toBeNull());
    expect(await screen.findByText('Взаємодій препаратів більше не виявлено.')).toBeInTheDocument();
    expect(document.querySelector('td[data-interaction-severity]')).toBeNull();
    expect(document.querySelector('td[data-interaction-warn="true"]')).toBeNull();
  });
});

// Actual-time correction (#444/#446): a dedicated permission, a mandatory
// reason, an optimistic lock and a grid refresh after a successful save.
describe('PrescriptionDetailPage — actual time correction (#446)', () => {
  function makeExecutedItem() {
    return {
      ...makeItem(),
      dayParts: [
        {
          id: 'dp-1', dayId: 'day-1', dayDate: '2020-01-02', period: 'morning', dose: '5mg',
          isPlanned: true, isPlannedFinished: false, isCompleted: true, isCompletedFinished: false,
          doctorName: null, nurseName: null,
          executionId: 'exec-1',
          administeredAt: '2020-01-02T10:30:00',
          dispensedAt: '2020-01-02T10:29:00',
          administeredAtManual: true,
          executionVersion: 3,
        },
      ],
    };
  }

  const withoutPermission = {
    ...doctorAuth,
    hasPermission: (code: string) => code !== 'PRESCRIPTION_ACTUAL_TIME_EDIT',
  };

  beforeEach(() => {
    vi.clearAllMocks();
    mockUpdateActualTime.mockReset().mockResolvedValue({ data: {} });
    mockGetInteractions.mockReset().mockResolvedValue({ data: { warnings: [], missingAtc: null } });
  });

  it('opens the correction dialog for an executed dose and saves it through the API', async () => {
    renderPage(() => doctorAuth, [makeExecutedItem()]);
    await screen.findByText('Dopamine');

    const cell = screen.getAllByText('✓')[0].closest('td');
    await userEvent.click(cell!);
    expect(await screen.findByText('Коригування фактичного часу')).toBeInTheDocument();

    await userEvent.type(screen.getByLabelText('Причина коригування'), 'Помилка медсестри');
    await userEvent.click(screen.getByRole('button', { name: 'Зберегти' }));

    await waitFor(() => expect(mockUpdateActualTime).toHaveBeenCalledTimes(1));
    expect(mockUpdateActualTime).toHaveBeenCalledWith('exec-1', {
      administeredAt: '2020-01-02T10:30:00',
      dispensedAt: '2020-01-02T10:29:00',
      reason: 'Помилка медсестри',
      version: 3,
    });
    // The grid is refreshed so the corrected fact is displayed again.
    await waitFor(() => expect(mockGetItems).toHaveBeenCalledTimes(2));
    await waitFor(() => expect(mockToastSuccess).toHaveBeenCalledWith('Фактичний час оновлено'));
  });

  it('does not open the correction dialog without PRESCRIPTION_ACTUAL_TIME_EDIT', async () => {
    renderPage(() => withoutPermission, [makeExecutedItem()]);
    await screen.findByText('Dopamine');

    const cell = screen.getAllByText('✓')[0].closest('td');
    await userEvent.click(cell!);

    await waitFor(() => expect(screen.queryByText('Коригування фактичного часу')).not.toBeInTheDocument());
    expect(mockUpdateActualTime).not.toHaveBeenCalled();
  });
});

describe('vital sign access', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    mockGetGrid.mockResolvedValueOnce({ data: [{ id: 'd1', dayDate: '2026-01-01', entries: [
      { period: 'morning', temperature: 36.6 },
    ] }] });
  });

  it('opens archived vitals without provisioning or editing for a nurse', async () => {
    mockAuth = () => nurseAuth;
    mockGetById.mockResolvedValueOnce({ data: { ...makeList(), status: 'Finished' } });
    mockGetItems.mockResolvedValueOnce({ data: [makeItem()] });
    render(<ThemeModeProvider><PrescriptionDetail id="list-1" archivePatientId={1001} /></ThemeModeProvider>);
    expect(await screen.findByText('36.6')).toBeInTheDocument();
    expect(mockGetGrid).toHaveBeenCalledWith('list-1', false);
    expect(screen.getByText('Лише перегляд')).toBeInTheDocument();
    expect(screen.queryByLabelText(/^Температура,/)).not.toBeInTheDocument();
  });

  it.each([
    ['doctor', doctorAuth, false],
    ['nurse without permission', { ...nurseAuth, hasPermission: (): boolean => false }, false],
    ['closed sheet', nurseAuth, true],
  ] as const)('shows measurements read-only for %s', async (_, auth, closed) => {
    if (closed) mockGetById.mockResolvedValueOnce({ data: { ...makeList(), status: 'Finished' } });
    renderPage(() => auth);
    expect(await screen.findByText('36.6')).toBeInTheDocument();
    expect(screen.getByText('Лише перегляд')).toBeInTheDocument();
    expect(screen.queryByLabelText(/^Температура,/)).toBeNull();
    expect(mockGetGrid).toHaveBeenCalledWith('list-1', false);
  });

  it('locks the grid when the server denies provisioning', async () => {
    mockGetGrid.mockReset().mockResolvedValueOnce({
      readOnly: true, data: [{ id: 'd1', dayDate: '2026-01-01', entries: [] }],
    }).mockResolvedValue({ data: [] });
    renderPage(() => nurseAuth);
    expect(await screen.findByText('Пульс')).toBeInTheDocument();
    expect(screen.getByText('Лише перегляд')).toBeInTheDocument();
    expect(screen.queryByLabelText(/^Температура,/)).toBeNull();
  });

  it('allows explicit nurse entry and validates before sending a single parameter', async () => {
    renderPage(() => nurseAuth);
    fireEvent.click(await screen.findByLabelText(/^Температура, .*День/));
    expect(mockGetGrid).toHaveBeenCalledWith('list-1', true);
    const input = screen.getByLabelText('Температура');
    expect(input).toHaveAttribute('inputmode', 'decimal');
    fireEvent.change(input, { target: { value: '36,66' } });
    fireEvent.click(screen.getByText('Зберегти'));
    expect(mockCell).not.toHaveBeenCalled();
    fireEvent.change(input, { target: { value: '36,7' } });
    fireEvent.click(screen.getByText('Зберегти'));
    await waitFor(() => expect(mockCell).toHaveBeenCalledWith('d1', 'day', { temperature: 36.7 }));
    expect(mockCell).toHaveBeenCalledTimes(1);
  });
});
