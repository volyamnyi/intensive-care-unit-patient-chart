import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import PrescriptionArchivePage from '../../pages/prescription/PrescriptionArchivePage';

const archive = vi.hoisted(() => vi.fn());
vi.mock('../../api/medication', () => ({ prescriptionApi: { archive } }));
vi.mock('../../pages/prescription/PrescriptionDetailPage', () => ({
  PrescriptionDetail: ({ archivePatientId, id }: { archivePatientId: number; id: string }) => archivePatientId === 7 && <div>Перегляд {id}</div>,
}));

function open(query = '') {
  render(<MemoryRouter initialEntries={['/prescriptions/archive' + query]}><PrescriptionArchivePage /></MemoryRouter>);
}

describe('Prescription archive', () => {
  beforeEach(() => {
    archive.mockReset().mockResolvedValue({ data: { sheets: [
      { id: 'L1', patientId: 7, documentName: 'Листок 1', createdAt: '2026-01-01', hasVitals: true },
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

  it('offers patient search in the global archive', async () => {
    open();
    expect(archive).toHaveBeenCalledWith(undefined, 0, expect.anything());
    await userEvent.type(screen.getByRole('textbox'), '7');
    await userEvent.click(screen.getByText('Знайти'));
    expect(archive).toHaveBeenCalledWith(7, 0, expect.anything());
  });
});
