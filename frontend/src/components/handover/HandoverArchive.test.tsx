import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { beforeEach, expect, it, vi } from 'vitest';
import { shiftHandoverApi } from '@/api/shiftHandover';
import { patientApi } from '@/api/platform';
import { HandoverArchive } from './HandoverArchive';

vi.mock('@/api/shiftHandover', () => ({ shiftHandoverApi: {
  list: vi.fn(), departmentDoctors: vi.fn(),
} }));
vi.mock('@/api/platform', () => ({ patientApi: { searchByModule: vi.fn() } }));

const initial = { items: [{ id: 'h1', revision: 1, version: 0, status: 'RETURNED' }], total: 21, page: 0, size: 20 };

beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(shiftHandoverApi.departmentDoctors).mockResolvedValue([
    { userId: 123, login: 'doctor', fullName: 'Doctor', managesAssignments: true },
  ]);
  vi.mocked(patientApi.searchByModule).mockResolvedValue({
    data: [
      { id: 123, fullName: 'Пацієнт Хірургії', birthDate: '', sexCode: '', address: '', phone: '', email: '',
        bloodGroup: '', rhFactor: '', departmentId: 19 },
      { id: 456, fullName: 'Пацієнт Реабілітації', birthDate: '', sexCode: '', address: '', phone: '', email: '',
        bloodGroup: '', rhFactor: '', departmentId: 37 },
    ],
  } as never);
});

it('paginates on the server and preserves submitted filters', async () => {
  vi.mocked(shiftHandoverApi.list).mockResolvedValue(initial);
  render(<HandoverArchive departmentId="department-1" misDepartmentId={19} initial={initial} />);
  await screen.findByRole('option', { name: 'Пацієнт № 123 — Пацієнт Хірургії' });
  fireEvent.change(screen.getByLabelText('Пацієнт'), { target: { value: '123' } });
  fireEvent.click(screen.getByRole('button', { name: 'Застосувати фільтри архіву' }));
  await waitFor(() => expect(shiftHandoverApi.list).toHaveBeenCalledWith('department-1', 0, 20, { patientId: 123 }));
  await waitFor(() => expect(screen.getByRole('button', { name: 'Наступна сторінка' })).toBeEnabled());
  fireEvent.click(screen.getByRole('button', { name: 'Наступна сторінка' }));
  await waitFor(() => expect(shiftHandoverApi.list).toHaveBeenLastCalledWith('department-1', 1, 20, { patientId: 123 }));
});

it('loads patient options from the medication roster for the selected MIS department', async () => {
  render(<HandoverArchive departmentId="department-1" misDepartmentId={19} initial={initial} />);
  await screen.findByRole('option', { name: 'Пацієнт № 123 — Пацієнт Хірургії' });
  expect(screen.queryByRole('option', { name: /Пацієнт № 456/ })).not.toBeInTheDocument();
  expect(patientApi.searchByModule).toHaveBeenCalledWith('medication', '', expect.any(AbortSignal));
  expect(screen.queryByLabelText('Статус передачі')).not.toBeInTheDocument();
  expect(screen.queryByLabelText('Листок призначень')).not.toBeInTheDocument();
});

it('rejects an inverted date range without fetching', () => {
  render(<HandoverArchive departmentId="department-1" misDepartmentId={19} initial={initial} />);
  fireEvent.change(screen.getByLabelText('Дата зміни від'), { target: { value: '2026-11-29' } });
  fireEvent.change(screen.getByLabelText('Дата зміни до'), { target: { value: '2026-11-28' } });
  fireEvent.click(screen.getByRole('button', { name: 'Застосувати фільтри архіву' }));
  expect(screen.getByText(/Кінцева дата/)).toBeInTheDocument();
  expect(shiftHandoverApi.list).not.toHaveBeenCalled();
});

it('retains old results with an explicit error rather than false empty success', async () => {
  vi.mocked(shiftHandoverApi.list).mockRejectedValue(new Error('offline'));
  render(<HandoverArchive departmentId="department-1" misDepartmentId={19} initial={initial} />);
  fireEvent.click(screen.getByRole('button', { name: 'Застосувати фільтри архіву' }));
  await screen.findByText(/Показано попередній результат/);
  expect(screen.getByText(/h1; редакція/)).toBeInTheDocument();
});