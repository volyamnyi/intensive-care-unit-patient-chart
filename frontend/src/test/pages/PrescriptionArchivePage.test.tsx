import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Routes, Route } from 'react-router-dom';
import PrescriptionArchivePage from '../../pages/prescription/PrescriptionArchivePage';

const archive = vi.hoisted(() => vi.fn());
const reopenImport = vi.hoisted(() => vi.fn());
const auth = vi.hoisted(() => ({ user: { role: 'DOCTOR' }, hasPermission: () => true }));
vi.mock('../../services/AuthContext', () => ({ useAuth: () => auth }));
vi.mock('../../api/medication', () => ({ prescriptionApi: { archive, reopenImport } }));
vi.mock('../../pages/prescription/PrescriptionDetailPage', () => ({
  PrescriptionDetail: ({ archivePatientId, id, archiveAction }: { archivePatientId: number; id: string; archiveAction: React.ReactNode }) =>
    archivePatientId === 7 && <><div>Перегляд {id}</div>{archiveAction}</>,
}));

function open(query = '') {
  render(<MemoryRouter initialEntries={['/prescriptions/archive' + query]}>
    <Routes>
      <Route path="/prescriptions/archive" element={<PrescriptionArchivePage />} />
      <Route path="/prescriptions/doctor/L1" element={<p>Активний листок L1</p>} />
    </Routes>
  </MemoryRouter>);
}

describe('Prescription archive', () => {
  beforeEach(() => {
    auth.user.role = 'DOCTOR';
    reopenImport.mockReset();
    archive.mockReset().mockResolvedValue({ data: { sheets: [
      { id: 'L1', patientId: 7, documentName: 'Листок 1', createdAt: '2026-01-01', hasVitals: true, version: 2 },
    ], hasMore: true } });
  });

  it('keeps the patient scope during paging and opens a read-only sheet', async () => {
    open('?patientId=7');
    await screen.findByText('Життєві показники');
    expect(screen.queryByRole('textbox')).not.toBeInTheDocument();
    expect(archive).toHaveBeenCalledWith(7, 0, expect.anything());
    await userEvent.click(screen.getByText('Далі'));
    expect(archive).toHaveBeenCalledWith(7, 1, expect.anything());
    await userEvent.click(await screen.findByText('Листок 1'));
    expect(screen.getByText('Перегляд L1')).toBeInTheDocument();
  });

  it('never falls back to all patients for an invalid patient ID', () => {
    open('?patientId=');
    expect(screen.getByRole('alert')).toBeInTheDocument();
    expect(archive).not.toHaveBeenCalled();
  });

  it('does not render another patient if the API returns a mismatched response', async () => {
    open('?patientId=8');
    expect(await screen.findByRole('alert')).toBeInTheDocument();
    expect(screen.queryByText('Листок 1')).not.toBeInTheDocument();
  });

  it('takes the doctor to the same working sheet after successful confirmation', async () => {
    reopenImport.mockResolvedValueOnce({});
    open();
    await userEvent.click(await screen.findByText('Листок 1'));
    await userEvent.click(screen.getByText('Відкрити для роботи'));
    await userEvent.click(screen.getByText('Відкрити листок'));
    expect(await screen.findByText('Активний листок L1')).toBeInTheDocument();
    expect(reopenImport).toHaveBeenCalledTimes(1);
  });

  it('requires doctor confirmation and retains the archive when another list is active', async () => {
    reopenImport.mockRejectedValueOnce({ response: { data: { message: 'Є активний листок' } } });
    open('?patientId=7');
    await userEvent.click(await screen.findByText('Листок 1'));
    await userEvent.click(screen.getByText('Відкрити для роботи'));
    expect(reopenImport).not.toHaveBeenCalled();
    await userEvent.click(screen.getByText('Відкрити листок'));
    expect(await screen.findByRole('alert')).toHaveTextContent('Є активний листок');
    expect(reopenImport).toHaveBeenCalledWith(expect.objectContaining({ id: 'L1', patientId: 7, version: 2 }));
  });

  it.each(['NURSE', 'ADMINISTRATOR'])('keeps the archive read-only for %s', async role => {
    auth.user.role = role;
    open();
    await userEvent.click(await screen.findByText('Листок 1'));
    expect(screen.queryByText('Відкрити для роботи')).not.toBeInTheDocument();
  });

  it('offers patient search in the global archive', async () => {
    open();
    expect(archive).toHaveBeenCalledWith(undefined, 0, expect.anything());
    await userEvent.type(screen.getByRole('textbox'), '7');
    await userEvent.click(screen.getByText('Знайти'));
    expect(archive).toHaveBeenCalledWith(7, 0, expect.anything());
  });
});
