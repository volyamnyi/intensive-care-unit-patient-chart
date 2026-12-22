import client from './client';
import type {
  AntibioticSnapshot, PrescriptionList, PrescriptionListCreateRequest,
  PrescriptionItem, PrescriptionItemAddRequest,
  PrescriptionDayPart, PrescriptionExecutionCreateRequest, PrescriptionActualTimeUpdateRequest,
  PrescriptionPdfInfo, PrescriptionInteractionsResponse, DrugInteractionImportReport,
  DrugInteractionCatalog,
  MedicineCatalogItem,
  VitalSignEntry, VitalSignDay, VitalSignEntryCreateRequest, VitalGridDay,
} from '../types/medication';

export const prescriptionApi = {
  antibiotics: (listId: string, signal?: AbortSignal) =>
    client.get<AntibioticSnapshot>(`/prescriptions/${listId}/antibiotics`, { signal }),
  getByPatient: (patientId: number, signal?: AbortSignal) =>
    client.get<PrescriptionList[]>('/prescriptions', { params: { patientId }, signal }),
  getById: (id: string) =>
    client.get<PrescriptionList>(`/prescriptions/${id}`),
  create: (data: PrescriptionListCreateRequest) =>
    client.post<PrescriptionList>('/prescriptions', data),
  delete: (id: string) =>
    client.delete(`/prescriptions/${id}`),
  close: (id: string) =>
    client.post<PrescriptionList>(`/prescriptions/${id}/close`),
  getItems: (listId: string) =>
    client.get<PrescriptionItem[]>(`/prescriptions/${listId}/items`),
  addItem: (listId: string, data: PrescriptionItemAddRequest) =>
    client.post<PrescriptionItem>(`/prescriptions/${listId}/items`, data),
  removeItem: (itemId: string) =>
    client.delete(`/prescriptions/items/${itemId}`),
  addItemDay: (itemId: string, extension?: { count: number; expectedEnd: string }) => {
    const url = `/prescriptions/items/${itemId}/days`;
    return extension ? client.post<PrescriptionItem>(url, extension) : client.post<PrescriptionItem>(url);
  },
  removeItemDay: (itemId: string, dayId: string) =>
    client.delete<void>(`/prescriptions/items/${itemId}/days/${dayId}`),
  planDose: (dayPartId: string, dose: string) =>
    client.put<PrescriptionDayPart>(`/prescriptions/day-parts/${dayPartId}/plan`, { dose }),
  // #359: completing a dose goes through the same two-person contract as execute -
// the request body carries the second nurse's credentials.
  completeDose: (dayPartId: string, data: PrescriptionExecutionCreateRequest) =>
    client.put<PrescriptionDayPart>(`/prescriptions/day-parts/${dayPartId}/complete`, data),
  cancelMedication: (dayPartId: string) =>
    client.put<PrescriptionDayPart>(`/prescriptions/day-parts/${dayPartId}/cancel`),
  restoreToPlanned: (dayPartId: string) =>
    client.put<PrescriptionDayPart>(`/prescriptions/day-parts/${dayPartId}/replan`),
  cancelAssignment: (dayPartId: string) =>
    client.put<PrescriptionDayPart>(`/prescriptions/day-parts/${dayPartId}/cancel-assignment`),
  executeDose: (dayPartId: string, data: PrescriptionExecutionCreateRequest) =>
    client.post<void>(`/prescriptions/day-parts/${dayPartId}/execute`, data),
  // #444/#446: correction of an already recorded actual time (administration
  // and/or dispensing). Requires PRESCRIPTION_ACTUAL_TIME_EDIT on the server.
  updateActualTime: (executionId: string, data: PrescriptionActualTimeUpdateRequest) =>
    client.put<PrescriptionDayPart>(`/prescriptions/executions/${executionId}/actual-time`, data),
  getMedicineCatalog: (keyword?: string, signal?: AbortSignal) =>
    client.get<MedicineCatalogItem[]>('/prescriptions/medicine-catalog', { params: { keyword }, signal }),
  getInteractions: (listId: string) =>
    client.get<PrescriptionInteractionsResponse>(`/prescriptions/${listId}/interactions`),
  getPdfInfo: (id: string) =>
    client.get<PrescriptionPdfInfo>(`/prescriptions/${id}/pdf/info`),
  generatePdfDocument: (id: string, range?: { from: string; to: string }) =>
    client.post<Blob>(`/prescriptions/${id}/pdf/document`, undefined, { responseType: 'blob', params: range }),
  generatePdfZip: (id: string) =>
    client.post<Blob>(`/prescriptions/${id}/pdf/file`, undefined, { responseType: 'blob' }),
  generatePdfPage: (id: string, pageIndex: number) =>
    client.post<Blob>(`/prescriptions/${id}/pdf/pages/${pageIndex}`, undefined, { responseType: 'blob' }),
};

/** Administrator drug-interactions dataset import (served by the medication module, #304). */
export const drugInteractionAdminApi = {
  importDataset: (file: File) => {
    const form = new FormData();
    form.append('file', file);
    return client.post<DrugInteractionImportReport>('/admin/drug-interactions/import', form, {
      headers: { 'Content-Type': 'multipart/form-data' },
    });
  },
  /** Stored dataset browse view for the admin tab: summary + drugs + paged pairs (#305). */
  getCatalog: (params?: { severity?: string; query?: string; page?: number; size?: number }) =>
    client.get<DrugInteractionCatalog>('/admin/drug-interactions', { params }),
};

export const vitalSignApi = {
  getByPrescriptionList: (prescriptionListId: string) =>
    client.get<VitalSignDay[]>(`/vital-signs`, { params: { prescriptionListId } }),
  getEntries: (dayId: string) =>
    client.get<VitalSignEntry[]>(`/vital-signs/days/${dayId}/entries`),
  // #365: a GET must never provision rows, so the grid load goes through the
  // POST ensure first (nurses and VITALS_ENTER holders provision on open). A
  // read-only visitor gets 403 there and falls back to the pure GET - the grid
  // shows whatever data exists, provisioning is a clinical act.
  getGrid: async (prescriptionListId: string) => {
    try {
      return await client.post<VitalGridDay[]>(`/vital-signs/grid`, null,
        { params: { prescriptionListId } });
    } catch (err) {
      const status = (err as { response?: { status?: number } })?.response?.status;
      if (status === 403) {
        return await client.get<VitalGridDay[]>(`/vital-signs/grid`,
          { params: { prescriptionListId } });
      }
      throw err;
    }
  },
  create: (data: VitalSignEntryCreateRequest) =>
    client.post<VitalSignEntry>('/vital-signs', data),
  updateEntry: (entryId: string, data: { temperature?: number; systolicBp?: number; diastolicBp?: number; spo2?: number; pulse?: number; stool?: string; painScore?: number }) =>
    client.put<VitalSignEntry>(`/vital-signs/entries/${entryId}`, data),
  updateCell: (dayId: string, period: string, data: { temperature?: number; systolicBp?: number; diastolicBp?: number; spo2?: number; pulse?: number; stool?: string; painScore?: number }) =>
    client.put<VitalSignEntry>(`/vital-signs/cells?dayId=${dayId}&period=${period}`, data),
};
