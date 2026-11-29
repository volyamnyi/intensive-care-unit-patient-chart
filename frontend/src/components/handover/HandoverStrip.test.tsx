import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, expect, it, vi } from 'vitest';
import { shiftHandoverApi, type HandoverPrescriptionListStrip } from '@/api/shiftHandover';
import { HandoverStrip } from './HandoverStrip';

vi.mock('@/api/shiftHandover', () => ({ shiftHandoverApi: { prescriptionListStrip: vi.fn() } }));

const strip: HandoverPrescriptionListStrip = {
  prescriptionListId: 'list-1',
  misDepartmentId: 19,
  departmentId: 'dept-19',
  departmentName: 'Хірургія',
  handovers: 2,
  handoverId: 'handover-1',
  status: 'AWAITING_ACCEPTANCE',
  incomingDate: '2026-11-29',
  submittedAt: '2026-11-29T06:10:00Z',
  acceptedAt: null,
  outgoingDoctor: 'Олександр Мельник',
  incomingDoctor: 'Наталія Бойко',
  role: 'INCOMING',
  measuredAt: '2026-11-29T06:20:00Z',
};

function renderStrip(listId = 'list-1', enabled = true) {
  return render(
    <MemoryRouter>
      <HandoverStrip listId={listId} enabled={enabled} />
    </MemoryRouter>,
  );
}

beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(shiftHandoverApi.prescriptionListStrip).mockResolvedValue(strip);
});

it('mirrors the latest handover and links into the module for the same department', async () => {
  renderStrip();

  expect(await screen.findByText('Передача зміни · Хірургія')).toBeInTheDocument();
  expect(screen.getByText('Очікує прийняття')).toBeInTheDocument();
  expect(screen.getByText(/29\.11\.2026/)).toBeInTheDocument();
  expect(screen.getByText(/Здає: Олександр Мельник · Приймає: Наталія Бойко/)).toBeInTheDocument();
  expect(screen.getByText('Передач із цим листком: 2')).toBeInTheDocument();
  expect(screen.getByRole('link', { name: /Відкрити передачу/ }))
    .toHaveAttribute('href', '/shift-handover?department=dept-19');
  expect(shiftHandoverApi.prescriptionListStrip).toHaveBeenCalledWith('list-1');
});

it('states honestly that the list is not included yet and still links to the module', async () => {
  vi.mocked(shiftHandoverApi.prescriptionListStrip).mockResolvedValue({
    ...strip, handovers: 0, handoverId: null, status: null, incomingDate: null,
    outgoingDoctor: null, incomingDoctor: null, role: null,
  });
  renderStrip();

  expect(await screen.findByText(/Листок ще не включено до жодної передачі/)).toBeInTheDocument();
  expect(screen.getByRole('link', { name: /Відкрити модуль передачі/ }))
    .toHaveAttribute('href', '/shift-handover?department=dept-19');
});

it('hides itself when the module is unavailable instead of blocking the clinical screen', async () => {
  vi.mocked(shiftHandoverApi.prescriptionListStrip).mockRejectedValue(new Error('404'));
  const { container } = renderStrip();

  await vi.waitFor(() => expect(shiftHandoverApi.prescriptionListStrip).toHaveBeenCalled());
  expect(container.querySelector('[data-testid="handover-strip"]')).toBeNull();
});

it('hides itself for an empty response and does not call the API when disabled', async () => {
  vi.mocked(shiftHandoverApi.prescriptionListStrip).mockResolvedValue(null);
  const first = renderStrip();
  await vi.waitFor(() => expect(shiftHandoverApi.prescriptionListStrip).toHaveBeenCalled());
  expect(first.container.querySelector('[data-testid="handover-strip"]')).toBeNull();

  first.unmount();
  vi.mocked(shiftHandoverApi.prescriptionListStrip).mockClear();
  const second = renderStrip('list-1', false);
  expect(second.container.querySelector('[data-testid="handover-strip"]')).toBeNull();
  expect(shiftHandoverApi.prescriptionListStrip).not.toHaveBeenCalled();
});
