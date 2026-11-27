import client from './client';

export interface HandoverResult {
  id: string;
  version: number;
  revision: number;
  status: string;
}

export interface HandoverView {
  handover: HandoverResult;
  departmentId: string;
  incomingDate: string;
  outgoingDoctorId: number;
  incomingDoctorId: number;
  originalIncomingDoctorId: number;
  assignmentEpoch: number;
  noShow: boolean;
  summary: string;
  noIssues: boolean;
}

export interface BlockingReason { code: string; message: string }
export interface ReviewProgress {
  totalCards: number;
  reviewedCards: number;
  unreviewedCards: number;
  sourceAcknowledged: boolean;
}
export interface DataFreshness {
  status: string;
  manual: boolean;
  sourceType: string;
  contentVersion: number;
  sourceRevision: number | null;
  sourceAttestationId: string | null;
  attestedAt: string | null;
  frozenAt: string | null;
  note: string;
}
export interface HandoverProgress {
  allowedActions: string[];
  blockingReasons: BlockingReason[];
  reviewProgress: ReviewProgress;
  dataFreshness: DataFreshness;
}
export interface CurrentHandover {
  handover: HandoverView;
  role: string;
  progress: HandoverProgress;
  shift: { date: string };
  noImplicitCreation: boolean;
}
export interface HandoverPage<T> { items: T[]; total: number; page: number; size: number }
export interface HandoverMutation { requestKey: string; expectedVersion: number; revision: number }
export interface HandoverAmendment {
  id: string;
  handoverId: string;
  originalRevision: number;
  version: number;
  status: 'DRAFT' | 'SUBMITTED' | 'ACKNOWLEDGED';
  authorId: number;
  authorRole: string;
  responsibleDoctorId: number;
  reason: string;
  content: string;
  createdAt: string;
  submittedAt: string | null;
  acknowledgedBy: number | null;
  acknowledgedRole: string | null;
  acknowledgedAt: string | null;
}
export interface HandoverReport {
  id: string;
  handoverId: string;
  revision: number;
  originalRevision: number;
  includedAmendments: string[];
  printedBy: number;
  printedRole: string;
  printedAt: string;
  fileName: string;
  contentType: string;
  pdfLength: number;
  pdfSha256: string;
  pdfUrl: string;
  eventId: string;
  requestKey: string;
}

export const shiftHandoverApi = {
  async current(departmentId: string): Promise<CurrentHandover | null> {
    const response = await client.get<CurrentHandover | null>('/handovers/current', { params: { departmentId } });
    return response.data;
  },
  async list(departmentId: string, page = 0, size = 20): Promise<HandoverPage<HandoverResult>> {
    const response = await client.get<HandoverPage<HandoverResult>>('/handovers', {
      params: { departmentId, page, size },
    });
    return response.data;
  },
  async progress(id: string): Promise<HandoverProgress> {
    const response = await client.get<HandoverProgress>(`/handovers/${id}/progress`);
    return response.data;
  },
  async noShow(id: string, mutation: HandoverMutation, reason: string): Promise<HandoverResult> {
    const response = await client.post<HandoverResult>(`/handovers/${id}/exceptions`, {
      type: 'NO_SHOW', mutation, reason,
    });
    return response.data;
  },
  async reassignRecipient(id: string, mutation: HandoverMutation, doctorId: number, reason: string): Promise<HandoverResult> {
    const response = await client.post<HandoverResult>(`/handovers/${id}/recipient-assignments`, {
      mutation, doctorId, reason,
    });
    return response.data;
  },
  async amendments(id: string, page = 0, size = 100): Promise<HandoverPage<HandoverAmendment>> {
    const response = await client.get<HandoverPage<HandoverAmendment>>(`/handovers/${id}/amendments`, {
      params: { page, size },
    });
    return response.data;
  },
  async createReport(id: string, revision: number, includedAmendments: string[], requestKey: string = crypto.randomUUID()): Promise<HandoverReport> {
    const response = await client.post<HandoverReport>(`/handovers/${id}/reports`, {
      requestKey, revision, includedAmendments,
    });
    return response.data;
  },
  async reportPdf(id: string, reportId: string): Promise<Blob> {
    const response = await client.get<Blob>(`/handovers/${id}/reports/${reportId}/pdf`, { responseType: 'blob' });
    return response.data;
  },
  async reports(id: string, page = 0, size = 20): Promise<HandoverPage<HandoverReport>> {
    const response = await client.get<HandoverPage<HandoverReport>>(`/handovers/${id}/reports`, { params: { page, size } });
    return response.data;
  },
};
