import { describe, it, expect, vi, beforeEach } from 'vitest';
import { authApi, patientApi, userApi, auditApi, auditEventsApi, adminApi } from '../../api/platform';
import { auditActionConfig } from '../../lib/auditAction';
import { episodeApi, clinicalDayApi, hourlyRecordApi, medicalOrderApi, orderExecutionApi, medicalNoteApi, clinicalScaleApi, fluidBalanceApi, pdfApi } from '../../api/icu';
import { prescriptionApi, vitalSignApi } from '../../api/medication';

const { mockClient } = vi.hoisted(() => ({
  mockClient: {
    post: vi.fn(),
    get: vi.fn(),
    patch: vi.fn(),
    put: vi.fn(),
    delete: vi.fn(),
  },
}));

vi.mock('../../api/client', () => ({ default: mockClient }));

beforeEach(() => {
  vi.clearAllMocks();
});

describe('authApi', () => {
  it('login posts to /auth/login', () => {
    authApi.login({ login: 'doctor1', password: 'pass' });
    expect(mockClient.post).toHaveBeenCalledWith('/auth/login', { login: 'doctor1', password: 'pass' });
  });
});

describe('patientApi', () => {
  it('search calls /patients with query param', () => {
    patientApi.search('Іван');
    expect(mockClient.get).toHaveBeenCalledWith('/patients', {
      params: { query: 'Іван' },
      signal: undefined,
    });
  });

  it('getById calls /patients/:id', () => {
    patientApi.getById('1001');
    expect(mockClient.get).toHaveBeenCalledWith('/patients/1001', { signal: undefined });
  });

  it('getById forwards an abort signal', () => {
    const signal = new AbortController().signal;
    patientApi.getById('1001', signal);
    expect(mockClient.get).toHaveBeenCalledWith('/patients/1001', { signal });
  });

  it('searchByModule calls /patients with module param', () => {
    patientApi.searchByModule('medication', '');
    expect(mockClient.get).toHaveBeenCalledWith('/patients', {
      params: { query: '', module: 'medication' },
      signal: undefined,
    });
  });
});

describe('episodeApi', () => {
  it('search calls /episodes with params', () => {
    episodeApi.search({ status: 'ACTIVE' });
    expect(mockClient.get).toHaveBeenCalledWith('/episodes', { params: { status: 'ACTIVE' } });
  });

  it('getById calls /episodes/:id', () => {
    episodeApi.getById('ep-1');
    expect(mockClient.get).toHaveBeenCalledWith('/episodes/ep-1');
  });

  it('create posts to /episodes', () => {
    episodeApi.create({ patientId: 1001, hospitalizationId: '2001', departmentId: '3001', admissionDate: '2024-01-01T00:00:00Z' });
    expect(mockClient.post).toHaveBeenCalledWith('/episodes', { patientId: 1001, hospitalizationId: '2001', departmentId: '3001', admissionDate: '2024-01-01T00:00:00Z' });
  });
});

describe('clinicalDayApi', () => {
  it('getById calls /clinical-days/:id', () => {
    clinicalDayApi.getById('cd-1');
    expect(mockClient.get).toHaveBeenCalledWith('/clinical-days/cd-1');
  });

  it('signNurse posts to /clinical-days/:id/sign/nurse', () => {
    clinicalDayApi.signNurse('cd-1', { userId: 1 });
    expect(mockClient.post).toHaveBeenCalledWith('/clinical-days/cd-1/sign/nurse', { userId: 1 });
  });
});

describe('hourlyRecordApi', () => {
  it('getByClinicalDay calls /clinical-days/:id/hourly-records', () => {
    hourlyRecordApi.getByClinicalDay('cd-1');
    expect(mockClient.get).toHaveBeenCalledWith('/clinical-days/cd-1/hourly-records');
  });
});

describe('medicalOrderApi', () => {
  it('cancel posts to /orders/:id/cancel', () => {
    medicalOrderApi.cancel('ord-1', { version: 1 });
    expect(mockClient.post).toHaveBeenCalledWith('/orders/ord-1/cancel', { version: 1 });
  });
});

describe('orderExecutionApi', () => {
  it('getByOrder gets /orders/:id/executions', () => {
    orderExecutionApi.getByOrder('ord-1');
    expect(mockClient.get).toHaveBeenCalledWith('/orders/ord-1/executions');
  });

  it('plan puts to /orders/:id/plan', () => {
    orderExecutionApi.plan('ord-1', { hour: 10, dose: '5мг' });
    expect(mockClient.put).toHaveBeenCalledWith('/orders/ord-1/plan', { hour: 10, dose: '5мг' });
  });

  it('planFinish puts to /orders/:id/plan/finish', () => {
    orderExecutionApi.planFinish('ord-1', { hour: 10 });
    expect(mockClient.put).toHaveBeenCalledWith('/orders/ord-1/plan/finish', { hour: 10 });
  });

  it('cancel puts to /orders/:id/cancel', () => {
    orderExecutionApi.cancel('ord-1', { hour: 10 });
    expect(mockClient.put).toHaveBeenCalledWith('/orders/ord-1/cancel', { hour: 10 });
  });

  it('execute posts to /orders/:id/execute', () => {
    orderExecutionApi.execute('ord-1', { hour: 10, actualDose: '5мг', comment: 'ок' });
    expect(mockClient.post).toHaveBeenCalledWith('/orders/ord-1/execute', { hour: 10, actualDose: '5мг', comment: 'ок' });
  });

  it('executeFinish posts to /orders/:id/execute/finish', () => {
    orderExecutionApi.executeFinish('ord-1', { hour: 10 });
    expect(mockClient.post).toHaveBeenCalledWith('/orders/ord-1/execute/finish', { hour: 10 });
  });

  it('update patches to /executions/:id', () => {
    orderExecutionApi.update('ex-1', { actualDose: '6мг', version: 2 });
    expect(mockClient.patch).toHaveBeenCalledWith('/executions/ex-1', { actualDose: '6мг', version: 2 });
  });
});

describe('medicalNoteApi', () => {
  it('getByClinicalDay calls /clinical-days/:id/notes', () => {
    medicalNoteApi.getByClinicalDay('cd-1');
    expect(mockClient.get).toHaveBeenCalledWith('/clinical-days/cd-1/notes');
  });
});

describe('clinicalScaleApi', () => {
  it('getAvailable calls /scales', () => {
    clinicalScaleApi.getAvailable();
    expect(mockClient.get).toHaveBeenCalledWith('/scales');
  });
});

describe('fluidBalanceApi', () => {
  it('getByClinicalDay calls /clinical-days/:id/fluid-balance', () => {
    fluidBalanceApi.getByClinicalDay('cd-1');
    expect(mockClient.get).toHaveBeenCalledWith('/clinical-days/cd-1/fluid-balance');
  });
});

describe('pdfApi', () => {
  it('generate posts to /clinical-days/:id/pdf', () => {
    pdfApi.generate('cd-1');
    expect(mockClient.post).toHaveBeenCalledWith('/clinical-days/cd-1/pdf');
  });

  it('downloadFile gets bytes from /clinical-days/:id/pdf/file', () => {
    pdfApi.downloadFile('cd-1');
    expect(mockClient.get).toHaveBeenCalledWith('/clinical-days/cd-1/pdf/file', {
      responseType: 'blob',
    });
  });
});

describe('userApi', () => {
  it('getMe calls /users/me', () => {
    userApi.getMe();
    expect(mockClient.get).toHaveBeenCalledWith('/users/me');
  });

  it('getDoctors calls /users/doctors', () => {
    userApi.getDoctors();
    expect(mockClient.get).toHaveBeenCalledWith('/users/doctors');
  });

  it('getNurses calls /users/nurses', () => {
    userApi.getNurses();
    expect(mockClient.get).toHaveBeenCalledWith('/users/nurses');
  });
});

describe('auditApi', () => {
  it('list calls /audit with params', () => {
    auditApi.list({ page: 0, size: 10 });
    expect(mockClient.get).toHaveBeenCalledWith('/audit', { params: { page: 0, size: 10 } });
  });
});

describe('auditEventsApi', () => {
  it('search calls /audit/events with combined params', () => {
    auditEventsApi.search({ module: 'platform', action: 'platform.user.view', outcome: 'SUCCESS', page: 0, size: 20 });
    expect(mockClient.get).toHaveBeenCalledWith('/audit/events', {
      params: { module: 'platform', action: 'platform.user.view', outcome: 'SUCCESS', page: 0, size: 20 },
    });
  });

  it('detail calls /audit/events/:id', () => {
    auditEventsApi.detail('audit-1');
    expect(mockClient.get).toHaveBeenCalledWith('/audit/events/audit-1');
  });

  it('objectHistory calls /audit/entities/:type/:id', () => {
    auditEventsApi.objectHistory('Episode', 'a111');
    expect(mockClient.get).toHaveBeenCalledWith('/audit/entities/Episode/a111');
  });
});

describe('adminApi', () => {
  it('updateRolePermission forwards an axios config (audit intent correlation)', () => {
    adminApi.updateRolePermission('DOCTOR', 'EPISODE_CREATE', true, auditActionConfig('action-1'));
    expect(mockClient.put).toHaveBeenCalledWith(
      '/admin/permissions',
      { role: 'DOCTOR', permissionCode: 'EPISODE_CREATE', granted: true },
      { auditActionId: 'action-1' },
    );
  });

  it('runLegacyBackfill posts to /admin/audit/backfill', () => {
    adminApi.runLegacyBackfill();
    expect(mockClient.post).toHaveBeenCalledWith('/admin/audit/backfill');
  });

  it('runRetention posts to /admin/audit/retention/run', () => {
    adminApi.runRetention();
    expect(mockClient.post).toHaveBeenCalledWith('/admin/audit/retention/run');
  });
});

describe('prescriptionApi', () => {
  it('getByPatient calls /prescriptions with patientId', () => {
    prescriptionApi.getByPatient(1001);
    expect(mockClient.get).toHaveBeenCalledWith('/prescriptions', { params: { patientId: 1001 } });
  });

  it('getByPatient forwards an abort signal', () => {
    const signal = new AbortController().signal;
    prescriptionApi.getByPatient(1001, signal);
    expect(mockClient.get).toHaveBeenCalledWith(
      '/prescriptions',
      { params: { patientId: 1001 }, signal },
    );
  });

  it('create posts to /prescriptions', () => {
    prescriptionApi.create({ patientId: '1001' });
    expect(mockClient.post).toHaveBeenCalledWith('/prescriptions', { patientId: '1001' });
  });

  it('getItems calls /prescriptions/:id/items', () => {
    prescriptionApi.getItems('list-1');
    expect(mockClient.get).toHaveBeenCalledWith('/prescriptions/list-1/items');
  });

  it('addItem posts to /prescriptions/:id/items', () => {
    prescriptionApi.addItem('list-1', { medicineName: 'Penicillin', medicineMethod: 'Пероральний' });
    expect(mockClient.post).toHaveBeenCalledWith('/prescriptions/list-1/items', { medicineName: 'Penicillin', medicineMethod: 'Пероральний' });
  });

  it('removeItem deletes /prescriptions/items/:id', () => {
    prescriptionApi.removeItem('item-1');
    expect(mockClient.delete).toHaveBeenCalledWith('/prescriptions/items/item-1');
  });

  it('close posts to /prescriptions/:id/close', () => {
    prescriptionApi.close('list-1');
    expect(mockClient.post).toHaveBeenCalledWith('/prescriptions/list-1/close');
  });

  it('planDose puts to /prescriptions/day-parts/:id/plan', () => {
    prescriptionApi.planDose('part-1', '10mg');
    expect(mockClient.put).toHaveBeenCalledWith('/prescriptions/day-parts/part-1/plan', { dose: '10mg' });
  });

  it('cancelMedication puts to /prescriptions/day-parts/:id/cancel', () => {
    prescriptionApi.cancelMedication('part-1');
    expect(mockClient.put).toHaveBeenCalledWith('/prescriptions/day-parts/part-1/cancel');
  });

  it('restoreToPlanned puts to /prescriptions/day-parts/:id/replan', () => {
    prescriptionApi.restoreToPlanned('part-1');
    expect(mockClient.put).toHaveBeenCalledWith('/prescriptions/day-parts/part-1/replan');
  });

  it('cancelAssignment puts to /prescriptions/day-parts/:id/cancel-assignment', () => {
    prescriptionApi.cancelAssignment('part-1');
    expect(mockClient.put).toHaveBeenCalledWith('/prescriptions/day-parts/part-1/cancel-assignment');
  });

  it('addItemDay posts to /prescriptions/items/:id/days', () => {
    prescriptionApi.addItemDay('item-1');
    expect(mockClient.post).toHaveBeenCalledWith('/prescriptions/items/item-1/days');
  });

  it('removeItemDay deletes /prescriptions/items/:id/days/:dayId', () => {
    prescriptionApi.removeItemDay('item-1', 'day-1');
    expect(mockClient.delete).toHaveBeenCalledWith('/prescriptions/items/item-1/days/day-1');
  });

  it('completeDose puts the two-person body to /prescriptions/day-parts/:id/complete', () => {
    // #359: complete carries the same second-nurse credentials as execute.
    const body = { actualDose: '5mg', secondPersonLogin: 'nurse2', secondPersonPassword: 'nurse123' };
    prescriptionApi.completeDose('part-1', body);
    expect(mockClient.put).toHaveBeenCalledWith('/prescriptions/day-parts/part-1/complete', body);
  });

  it('executeDose posts to /prescriptions/day-parts/:id/execute', () => {
    prescriptionApi.executeDose('part-1', { actualDose: '5mg', secondPersonLogin: 'nurse2', secondPersonPassword: 'nurse123' });
    expect(mockClient.post).toHaveBeenCalledWith('/prescriptions/day-parts/part-1/execute', { actualDose: '5mg', secondPersonLogin: 'nurse2', secondPersonPassword: 'nurse123' });
  });

  it('getMedicineCatalog calls /prescriptions/medicine-catalog', () => {
    prescriptionApi.getMedicineCatalog('Penicillin');
    expect(mockClient.get).toHaveBeenCalledWith('/prescriptions/medicine-catalog', { params: { keyword: 'Penicillin' }, signal: undefined });
  });

  it('passes medicineCategoryId through from the MIS catalog (#467)', async () => {
    mockClient.get.mockResolvedValue({
      data: [{ id: 1, name: 'Morphine', categoryRef: null, ptgCode: null, isHighRisk: false, medicineCategoryId: 7 }],
    });
    const res = await prescriptionApi.getMedicineCatalog('Morphine');
    expect(res.data[0].medicineCategoryId).toBe(7);
  });

  it('passes medicineCategoryId through for prescription items (#467)', async () => {
    mockClient.get.mockResolvedValue({
      data: [{ id: 'item-1', listId: 'list-1', medicineName: 'Morphine', medicineCategoryId: 5 }],
    });
    const res = await prescriptionApi.getItems('list-1');
    expect(res.data[0].medicineCategoryId).toBe(5);
  });

  it('getPdfInfo calls /prescriptions/:id/pdf/info', () => {
    prescriptionApi.getPdfInfo('list-1');
    expect(mockClient.get).toHaveBeenCalledWith('/prescriptions/list-1/pdf/info');
  });

  it('generatePdfZip POSTs the ZIP render action as blob', () => {
    prescriptionApi.generatePdfZip('list-1');
    expect(mockClient.post).toHaveBeenCalledWith('/prescriptions/list-1/pdf/file', undefined, { responseType: 'blob' });
  });

  it('generates one PDF with inclusive calendar bounds', () => {
    const range = { from: '2026-10-20', to: '2026-11-23' };
    prescriptionApi.generatePdfDocument('list-1', range);
    expect(mockClient.post).toHaveBeenCalledWith('/prescriptions/list-1/pdf/document', undefined,
      { responseType: 'blob', params: range });
  });

  it('generatePdfPage POSTs one sheet render action as blob', () => {
    prescriptionApi.generatePdfPage('list-1', 2);
    expect(mockClient.post).toHaveBeenCalledWith('/prescriptions/list-1/pdf/pages/2', undefined, { responseType: 'blob' });
  });
});

describe('vitalSignApi', () => {
  it('reads by default without provisioning', async () => {
    await vitalSignApi.getGrid('list-1');
    expect(mockClient.post).not.toHaveBeenCalled();
    expect(mockClient.get).toHaveBeenCalledWith('/vital-signs/grid', { params: { prescriptionListId: 'list-1' } });
  });

  it('getByPrescriptionList calls /vital-signs', () => {
    vitalSignApi.getByPrescriptionList('list-1');
    expect(mockClient.get).toHaveBeenCalledWith('/vital-signs', { params: { prescriptionListId: 'list-1' } });
  });

  it('create posts to /vital-signs', () => {
    vitalSignApi.create({ pulse: 80 });
    expect(mockClient.post).toHaveBeenCalledWith('/vital-signs', { pulse: 80 });
  });

  it('getGrid ensures via POST first - a GET must never provision (#365)', async () => {
    await vitalSignApi.getGrid('list-1', true);
    expect(mockClient.post).toHaveBeenCalledWith('/vital-signs/grid', null,
      { params: { prescriptionListId: 'list-1' } });
  });

  it('getGrid falls back to the pure GET when provisioning is forbidden', async () => {
    mockClient.post.mockRejectedValueOnce({ response: { status: 403 } });
    mockClient.get.mockResolvedValueOnce({ data: [] });

    expect(await vitalSignApi.getGrid('list-1', true)).toMatchObject({ readOnly: true, data: [] });

    expect(mockClient.get).toHaveBeenCalledWith('/vital-signs/grid',
      { params: { prescriptionListId: 'list-1' } });
  });

  it('getGrid rethrows non-403 failures instead of masking them', async () => {
    mockClient.post.mockRejectedValueOnce({ response: { status: 500 } });

    await expect(vitalSignApi.getGrid('list-1', true)).rejects.toMatchObject({
      response: { status: 500 },
    });
    expect(mockClient.get).not.toHaveBeenCalled();
  });
});
