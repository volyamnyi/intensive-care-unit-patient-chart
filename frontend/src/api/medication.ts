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

export interface ArchivePage {
  sheets: { id: string; patientId: number; documentName: string; createdAt: string; hasVitals: boolean; version: number }[];
  hasMore: boolean;
}

export const prescriptionApi = {
  reopenImport: ({ id, patientId, version }: ArchivePage['sheets'][number]) =>
    client.post<void>(`/prescriptions/archive/${id}/reopen`, { patientId, version }),
  archive: (patientId: number | undefined, page: number, signal?: AbortSignal) =>
    client.get<ArchivePage>('/prescriptions/archive', { params: { patientId, page }, signal }),
  antibioticLists: (patientId: number, signal?: AbortSignal) =>
    client.get<PrescriptionList[]>('/prescriptions/antibiotics/lists', { params: { patientId }, signal }),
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
  confirmRoute: (itemId: string, medicineMethod: string) =>
    client.put<void>(`/prescriptions/items/${itemId}/confirm-route`, { medicineMethod }),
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
  // Only provision rows for a nurse opening an editable sheet.
  getGrid: async (prescriptionListId: string, provision = false) => {
    if (!provision) return client.get<VitalGridDay[]>('/vital-signs/grid', { params: { prescriptionListId } });
    try {
      return await client.post<VitalGridDay[]>(`/vital-signs/grid`, null,
        { params: { prescriptionListId } });
    } catch (err) {
      const status = (err as { response?: { status?: number } })?.response?.status;
      if (status === 403) {
        const response = await client.get<VitalGridDay[]>('/vital-signs/grid', { params: { prescriptionListId } });
        return { ...response, readOnly: true };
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
