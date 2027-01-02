import { beforeEach, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import AntibioticPage from './AntibioticPage';

const api = vi.hoisted(() => ({ antibioticLists: vi.fn(), archive: vi.fn(), antibiotics: vi.fn() }));
vi.mock('@/api/medication', () => ({ prescriptionApi: api }));
vi.mock('@/api/platform', () => ({ patientApi: {
  getPatientPool: async () => ({ data: { content: [{ id: '17', fullName: 'Пацієнт' }] } }),
} }));
vi.mock('./ReportCharts', () => ({ ReportCharts: () => null }));

const sheet = { id: 'ABC', patientId: 17, createdAt: '2026-12-01', documentName: 'Перший' };

beforeEach(() => {
  vi.resetAllMocks();
  api.antibioticLists.mockResolvedValue({ data: [] });
  api.archive.mockResolvedValue({ data: { sheets: [sheet], hasMore: false } });
  api.antibiotics.mockResolvedValue({ data: {
    listId: 'abc', patientId: 17, hospitalizationId: null, unclassified: 0,
    cells: [{ day: '2026-12-01', listId: 'abc', itemId: 'a', partId: 'p', medicine: 'Тестовий препарат',
      dose: '1 g', method: 'Пероральний', period: 'morning', closed: true, cancelled: false }],
  } });
});

async function selectPatient() {
  render(<MemoryRouter><AntibioticPage /></MemoryRouter>);
  await userEvent.click(await screen.findByRole('button', { name: /ID 17/ }));
}

it('builds the report when the only sheet comes from the archive', async () => {
  await selectPatient();
  expect(await screen.findByText('Тестовий препарат')).toBeInTheDocument();
  expect(api.archive).toHaveBeenCalledWith(17, 0, expect.anything());
  expect(api.antibiotics).toHaveBeenCalledWith('ABC', expect.anything());
});

it('reads all patient archive pages and does not duplicate a sheet', async () => {
  api.archive.mockResolvedValueOnce({ data: { sheets: [sheet], hasMore: true } })
    .mockResolvedValueOnce({ data: { sheets: [sheet, { ...sheet, id: 'def' }], hasMore: false } });
  await selectPatient();
  expect(await screen.findAllByRole('option')).toHaveLength(3);
  expect(api.archive).toHaveBeenCalledWith(17, 1, expect.anything());
});

it('does not label a failed archive lookup as empty', async () => {
  api.archive.mockRejectedValue(new Error());
  await selectPatient();
  expect(await screen.findByRole('alert')).toBeInTheDocument();
});

it('never displays another patient’s archived sheet', async () => {
  api.archive.mockResolvedValue({ data: { sheets: [{ ...sheet, patientId: 18 }] } });
  await selectPatient();
  expect(await screen.findByRole('alert')).toBeInTheDocument();
  expect(api.antibiotics).not.toHaveBeenCalled();
});

it('shows an empty state only after checking both sources', async () => {
  api.archive.mockResolvedValue({ data: { sheets: [], hasMore: false } });
  await selectPatient();
  expect(await screen.findByText(/немає доступних листків/)).toBeInTheDocument();
});
