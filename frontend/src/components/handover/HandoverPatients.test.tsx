import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { expect, it, vi } from 'vitest';
import { shiftHandoverApi } from '@/api/shiftHandover';
import { HandoverPatients } from './HandoverPatients';
vi.mock('@/api/shiftHandover', () => ({ shiftHandoverApi: {
  patientCards: vi.fn(), reviewCard: vi.fn(), savePatientCard: vi.fn(), departmentPrescriptionLists: vi.fn(),
} }));
vi.mocked(shiftHandoverApi.departmentPrescriptionLists).mockResolvedValue([{
  listId: 'list-1', patientId: 900001, patientName: null, departmentId: 19, hospitalizationId: null,
  documentName: 'Листок', status: 'Saved', version: 1, itemCount: 1,
}]);

it('opening and filtering cards do not create personal reviews', async () => {
  vi.mocked(shiftHandoverApi.patientCards).mockResolvedValue([{
    id: 's1', episodeId: null, prescriptionListId: 'list-1', patientId: 123, hospitalizationId: null, ward: null, bed: null,
    inclusionReason: 'MANUAL', content: { state: 'Синтетичний стан' }, reviewed: false,
  }]);
  render(<HandoverPatients handover={{ id: 'h1', version: 1, revision: 1, status: 'AWAITING_ACCEPTANCE' }}
    departmentId="dept-1" canReview onChanged={vi.fn()} />);
  fireEvent.click(screen.getByRole('button', { name: 'Завантажити картки' }));
  fireEvent.click(await screen.findByText(/Пацієнт № 123/));
  expect(screen.getByText('Синтетичний стан')).toBeInTheDocument();
  expect(shiftHandoverApi.reviewCard).not.toHaveBeenCalled();
  fireEvent.change(screen.getByLabelText('Фільтр карток'), { target: { value: 'REVIEWED' } });
  expect(screen.queryByText(/Пацієнт № 123/)).not.toBeInTheDocument();
  expect(screen.getByRole('status')).toHaveTextContent('Усього карток: 1; показано: 0');
  expect(shiftHandoverApi.reviewCard).not.toHaveBeenCalled();
});

it('separates PPR cards from other significant questions without creating reviews', async () => {
  vi.mocked(shiftHandoverApi.patientCards).mockResolvedValue([
    { id: 's1', episodeId: null, prescriptionListId: 'list-1', patientId: 201, hospitalizationId: null, ward: null, bed: null,
      inclusionReason: 'PPR', content: {}, reviewed: false },
    { id: 's2', episodeId: null, prescriptionListId: 'list-2', patientId: 202, hospitalizationId: null, ward: null, bed: null,
      inclusionReason: 'TASK', content: {}, reviewed: false },
  ]);
  render(<HandoverPatients handover={{ id: 'h1', version: 1, revision: 1, status: 'AWAITING_ACCEPTANCE' }}
    departmentId="dept-1" canReview onChanged={vi.fn()} />);
  fireEvent.click(screen.getByRole('button', { name: 'Завантажити картки' }));
  await screen.findByText(/Пацієнт № 201/);
  fireEvent.change(screen.getByLabelText('Фільтр карток'), { target: { value: 'PPR' } });
  expect(screen.getByText(/Пацієнт № 201/)).toBeInTheDocument();
  expect(screen.queryByText(/Пацієнт № 202/)).not.toBeInTheDocument();
  fireEvent.change(screen.getByLabelText('Фільтр карток'), { target: { value: 'OTHER' } });
  expect(screen.queryByText(/Пацієнт № 201/)).not.toBeInTheDocument();
  expect(screen.getByText(/Пацієнт № 202/)).toBeInTheDocument();
  expect(screen.getByRole('status')).toHaveTextContent('Усього карток: 2; показано: 1');
  expect(shiftHandoverApi.reviewCard).not.toHaveBeenCalled();
});

it('keeps conditional sections unknown until an explicit applicability decision', async () => {
  vi.mocked(shiftHandoverApi.patientCards).mockResolvedValue([]);
  vi.mocked(shiftHandoverApi.savePatientCard).mockResolvedValue({
    id: 'h1', version: 2, revision: 1, status: 'DRAFT',
  });
  render(<HandoverPatients handover={{ id: 'h1', version: 1, revision: 1, status: 'DRAFT' }}
    departmentId="dept-1" canReview={false} canEdit onChanged={vi.fn().mockResolvedValue(undefined)} />);
  fireEvent.click(screen.getByText('Додати або редагувати ручну картку'));
  await screen.findByRole('option', { name: /Пацієнт № 900001/ });
  fireEvent.change(screen.getByLabelText('Листок лікарських призначень для картки'), { target: { value: 'list-1' } });
  fireEvent.change(screen.getByLabelText('Причина включення картки'), { target: { value: 'Ручне включення' } });
  expect(screen.getByLabelText('Евакуація: застосовність')).toHaveValue('UNKNOWN');
  fireEvent.change(screen.getByLabelText('Евакуація: застосовність'), { target: { value: 'NOT_APPLICABLE' } });
  expect(screen.getByLabelText('Евакуація')).toBeDisabled();
  fireEvent.click(screen.getByRole('button', { name: 'Зберегти ручну картку' }));
  await waitFor(() => expect(shiftHandoverApi.savePatientCard).toHaveBeenCalledWith(
    'h1', expect.anything(), null, 'Ручне включення',
    expect.objectContaining({ evacuationApplicability: 'NOT_APPLICABLE' }), 'list-1',
  ));
});

it('exposes evacuation details only when the clinician marks the section applicable', async () => {
  vi.mocked(shiftHandoverApi.patientCards).mockResolvedValue([]);
  vi.mocked(shiftHandoverApi.savePatientCard).mockResolvedValue({
    id: 'h1', version: 2, revision: 1, status: 'DRAFT',
  });
  render(<HandoverPatients handover={{ id: 'h1', version: 1, revision: 1, status: 'DRAFT' }}
    departmentId="dept-1" canReview={false} canEdit onChanged={vi.fn().mockResolvedValue(undefined)} />);
  fireEvent.click(screen.getByText('Додати або редагувати ручну картку'));
  await screen.findByRole('option', { name: /Пацієнт № 900001/ });
  fireEvent.change(screen.getByLabelText('Листок лікарських призначень для картки'), { target: { value: 'list-1' } });
  fireEvent.change(screen.getByLabelText('Причина включення картки'), { target: { value: 'Ручне включення' } });
  expect(screen.queryByText('Деталі евакуації (вносить лікар)')).not.toBeInTheDocument();
  fireEvent.change(screen.getByLabelText('Евакуація: застосовність'), { target: { value: 'APPLICABLE' } });
  expect(screen.getByText('Деталі евакуації (вносить лікар)')).toBeInTheDocument();
  fireEvent.change(screen.getByLabelText('Стан планування/погодження'), { target: { value: 'PLANNED' } });
  fireEvent.change(screen.getAllByLabelText('Очікуваний час бригади').find(element => element.tagName === 'SELECT')!, { target: { value: 'UNKNOWN' } });
  fireEvent.click(screen.getByRole('button', { name: 'Зберегти ручну картку' }));
  await waitFor(() => expect(shiftHandoverApi.savePatientCard).toHaveBeenCalledWith(
    'h1', expect.anything(), null, 'Ручне включення',
    expect.objectContaining({ evacuationApplicability: 'APPLICABLE',
      evacuationPlanStatus: 'PLANNED', evacuationEtaStatus: 'UNKNOWN' }), 'list-1',
  ));
});

it('records an explicit unresolved reason when joint reconstruction review did not occur', async () => {
  vi.mocked(shiftHandoverApi.patientCards).mockResolvedValue([]);
  vi.mocked(shiftHandoverApi.savePatientCard).mockResolvedValue({
    id: 'h1', version: 2, revision: 1, status: 'DRAFT',
  });
  render(<HandoverPatients handover={{ id: 'h1', version: 1, revision: 1, status: 'DRAFT' }}
    departmentId="dept-1" canReview={false} canEdit onChanged={vi.fn().mockResolvedValue(undefined)} />);
  fireEvent.click(screen.getByText('Додати або редагувати ручну картку'));
  await screen.findByRole('option', { name: /Пацієнт № 900001/ });
  fireEvent.change(screen.getByLabelText('Листок лікарських призначень для картки'), { target: { value: 'list-1' } });
  fireEvent.change(screen.getByLabelText('Причина включення картки'), { target: { value: 'Ручне включення' } });
  fireEvent.change(screen.getByLabelText('Реконструктивні втручання: застосовність'),
    { target: { value: 'APPLICABLE' } });
  fireEvent.change(screen.getAllByLabelText('Спільний огляд').find(element => element.tagName === 'SELECT')!, { target: { value: 'NOT_PERFORMED' } });
  fireEvent.change(screen.getByLabelText('Причина відсутності огляду (невирішене питання)'),
    { target: { value: 'Очікує огляду' } });
  fireEvent.click(screen.getByRole('button', { name: 'Зберегти ручну картку' }));
  await waitFor(() => expect(shiftHandoverApi.savePatientCard).toHaveBeenCalledWith(
    'h1', expect.anything(), null, 'Ручне включення',
    expect.objectContaining({ reconstructionApplicability: 'APPLICABLE',
      reconstructionJointReviewStatus: 'NOT_PERFORMED',
      reconstructionJointReviewReason: 'Очікує огляду' }), 'list-1',
  ));
});
