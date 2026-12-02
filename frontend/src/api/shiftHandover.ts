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
  pendingSourceChanges?: number;
}
export interface HandoverSourceChange {
  id: string;
  handoverId: string;
  revision: number;
  sourceEventId: string;
  prescriptionListId: string | null;
  changeType: string;
  status: 'PENDING' | 'APPLIED' | 'DISMISSED';
  createdAt: string;
  resolvedAt: string | null;
  resolvedBy: number | null;
  reason: string | null;
}
export interface HandoverTask {
  taskId: string;
  handoverId: string;
  prescriptionListId?: string | null;
  patientId: number | null;
  source: string;
  action: string;
  dueAt: string | null;
  dueCondition: string | null;
  responsible: string | null;
  status: string;
  overdue: boolean;
  reason: string | null;
  risks?: string | null;
  version: number;
}
export interface HandoverTaskSnapshot {
  taskId: string;
  revision: number;
  action: string;
  status: string;
  responsible: string | null;
  dueAt: string | null;
  dueCondition: string | null;
  taskVersion: number;
  prescriptionListId?: string | null;
  risks?: string | null;
}
export interface HandoverPatientCard {
  id: string; prescriptionListId?: string | null;
  prescriptionDocumentName?: string | null; prescriptionStatus?: string | null;
  prescriptionSnapshot?: string | null;
  patientId: number; patientName?: string | null; hospitalizationId: string | null;
  ward: string | null; bed: string | null; inclusionReason: string;
  content: Record<string, string>; reviewed: boolean;
}
export interface HandoverSource {
  id: string | null; mode: string; actorId: number; attestedAt: string | null;
  reason: string | null; provenance: string | null; statisticsStatus: string; warning: string;
}
export interface HandoverRevision {
  revision: number; summary: string; noIssues: boolean; frozenAt: string | null;
  confirmations: { side: string; actorId: number; actorRole: string; replacedDoctorId: number;
    administrative: boolean; reason: string | null; confirmedAt: string }[];
}
export interface CurrentHandover {
  handover: HandoverView;
  role: string;
  progress: HandoverProgress;
  shift: { date: string };
  noImplicitCreation: boolean;
}

/**
 * Compact mirror of the handover module on the prescription list screen.
 * `handoverId === null` means the list is mapped but no handover has included it yet.
 */
export interface HandoverPrescriptionListStrip {
  prescriptionListId: string;
  misDepartmentId: number | null;
  departmentId: string;
  departmentName: string;
  handovers: number;
  handoverId: string | null;
  status: string | null;
  incomingDate: string | null;
  submittedAt: string | null;
  acceptedAt: string | null;
  outgoingDoctor: string | null;
  incomingDoctor: string | null;
  role: string | null;
  measuredAt: string;
}
export interface HandoverPage<T> { items: T[]; total: number; page: number; size: number }
export interface HandoverArchiveFilters {
  from?: string;
  to?: string;
  status?: string;
  outgoingDoctorId?: number;
  incomingDoctorId?: number;
  patientId?: number;
  prescriptionListId?: string;
}
export interface HandoverCalendarSide {
  assignedDoctorId: number;
  assignedDoctorName: string | null;
  confirmedActorId: number | null;
  confirmedActorName: string | null;
  confirmedAt: string | null;
  active: boolean;
  version: number;
  canConfirm: boolean;
  blockedReason: string | null;
}

export interface HandoverCalendarDay {
  date: string;
  startAt: string;
  endAt: string;
  handoverId: string | null;
  revision: number | null;
  version: number | null;
  assignmentEpoch: number | null;
  status: string | null;
  outgoing: HandoverCalendarSide | null;
  incoming: HandoverCalendarSide | null;
  allowedActions: string[];
  blockingReasons: BlockingReason[];
}

export interface HandoverCalendar {
  departmentId: string;
  zone: string;
  serverNow: string;
  currentDate: string;
  nextBoundary: string;
  from: string;
  to: string;
  days: HandoverCalendarDay[];
}

export type HandoverDutySide = 'OUTGOING' | 'INCOMING';

export interface PatientPprState {
  departmentId: string;
  patientId: number;
  active: boolean;
  comment: string | null;
  version: number;
  lastActorId: number;
  lastActorRole: string;
  lastChangedAt: string;
}

export interface PatientPprRoster {
  departmentId: string;
  canChangePpr: boolean;
  blockedReason: string | null;
  states: PatientPprState[];
}

export interface PatientPprEvent {
  id: string;
  departmentId: string;
  patientId: number;
  version: number;
  eventType: 'SET' | 'EDIT' | 'CLEAR' | string;
  oldActive: boolean;
  newActive: boolean;
  oldComment: string | null;
  newComment: string | null;
  actorId: number;
  actorRole: string;
  occurredAt: string;
}

export type PatientPprAction = 'SET' | 'EDIT' | 'CLEAR';

export interface HandoverPprPatient {
  patientId: number;
  patientName: string | null;
  active: boolean;
  comment: string | null;
  version: number;
  changedAt: string;
  changedBy: number;
  changedByRole: string;
}

export interface HandoverPprView {
  handoverId: string;
  revision: number;
  departmentId: string;
  frozen: boolean;
  frozenAt: string | null;
  patients: HandoverPprPatient[];
}

export interface HandoverDutyConfirmation {
  departmentId: string;
  date: string;
  side: HandoverDutySide | string;
  actorId: number;
  actorRole: string;
  confirmedAt: string;
  version: number;
  active: boolean;
  correctedBy: number | null;
  correctedAt: string | null;
  correctionReason: string | null;
}

export interface HandoverOperations {
  departmentId: string; measuredAt: string; handovers: number; incomplete: number;
  pendingSourceChanges: number; openTasks: number; pendingNotifications: number; failedNotifications: number;
  clinicalCoverage: string; overdueRule: string;
}
export interface HandoverMetric {
  code: string; label: string; value: number | null; unit: string;
  status: 'LOCAL_MEASURED' | 'MANUAL_ATTESTED' | 'UNAVAILABLE' | 'RULE_NOT_CONFIGURED';
  source: string; asOf: string; note: string;
  authorId?: number | null; provenance?: string | null;
}
export interface HandoverStatisticAttestationView {
  id: string; metricCode: string; value: number; asOf: string; provenance: string; reason: string;
  authorId: number; authorRole: string; recordedAt: string;
}
export interface HandoverStatistics {
  departmentId: string; measuredAt: string; outgoingStart: string; outgoingEnd: string;
  metrics: HandoverMetric[];
}
export interface CurrentHuddle {
  handoverId: string;
  summary: HandoverStatistics;
}
export interface HandoverNoShowEscalation {
  id: string;
  revision: number;
  expectedDoctorId: number;
  authorId: number;
  recipientUserId: number;
  status: 'PENDING' | 'ACKNOWLEDGED' | 'FAILED';
  reason: string;
  createdAt: string;
  acknowledgedAt: string | null;
  acknowledgedBy: number | null;
}
export interface HandoverAcceptanceBrief {
  specialAttentionPatients: string[];
  unresolvedProblems: string[];
  incompleteOrders: string[];
  nextShiftTasks: string[];
  monitoringPatients: string[];
  plannedEvacuations: string[];
}
export interface UnscheduledOrderRecord {
  order: string; reason: string; prescribedAt: string; performedAt?: string;
  followUp: string; owner: string;
}
export interface ConsultationRecord {
  urgency: 'URGENT' | 'PLANNED'; requestedAt: string; performedAt?: string;
  result?: string; resultStatus?: 'PENDING' | 'RECEIVED' | 'NOT_APPLICABLE';
  resultReviewer?: string; nextAction: string; responsible: string;
}
export interface ProcedureRecord {
  type: 'DRESSING' | 'PROCEDURE' | 'WOUND_REVIEW'; performedAt?: string;
  result?: string; plannedAt?: string; condition?: string;
  nextReviewAt?: string; nextReviewCondition?: string; responsible?: string; unresolved?: string;
}
export interface HandoverDepartmentOption {
  id: string; name: string; parentName: string | null; misDepartmentId: number | null;
  member: boolean; managesAssignments: boolean;
  activeEpisodes: number | null; lastHandoverDate: string | null;
}
export interface HandoverDoctorOption {
  userId: number; login: string; fullName: string; managesAssignments: boolean;
}
export interface HandoverDepartmentMember {
  departmentId: string; userId: number; active: boolean; managesAssignments: boolean; version: number;
}
export interface HandoverDepartmentNameView {
  departmentId: string; name: string; parentName: string | null; misDepartmentId: number | null;
  created: boolean;
}
export interface HandoverPrescriptionListOption {
  listId: string; patientId: number; patientName?: string | null; departmentId: number;
  hospitalizationId: string | null; documentName: string | null; status: string;
  version: number; itemCount: number;
}
export interface HandoverListPprEvent {
  id: string; prescriptionListId: string; departmentId: string; sourceVersion: number;
  active: boolean; reason: string; actorId: number; recordedAt: string;
}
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
export interface HandoverNotification {
  eventId: string;
  handoverId: string;
  status: 'PENDING' | 'FAILED' | 'DELIVERED';
  action: string;
  reason: string | null;
  attempts: number;
  lastAttemptAt: string | null;
  lastError: string | null;
  deliveredAt: string | null;
}

export const shiftHandoverApi = {
  async capabilities(departmentId: string): Promise<{ departmentId: string; canCreate: boolean; canChangePpr?: boolean }> {
    return (await client.get<{ departmentId: string; canCreate: boolean; canChangePpr?: boolean }>('/handovers/capabilities', { params: { departmentId } })).data;
  },
  async create(departmentId: string, incomingDate: string, outgoingDoctorId: number, incomingDoctorId: number): Promise<HandoverResult> {
    return (await client.post<HandoverResult>('/handovers', { departmentId, incomingDate, outgoingDoctorId, incomingDoctorId })).data;
  },
  async revision(id: string, revision: number): Promise<HandoverRevision> {
    return (await client.get<HandoverRevision>(`/handovers/${id}/revisions/${revision}`)).data;
  },
  async operations(departmentId: string): Promise<HandoverOperations> {
    return (await client.get<HandoverOperations>('/handovers/operations', { params: { departmentId } })).data;
  },
  async statistics(id: string): Promise<HandoverStatistics> {
    return (await client.get<HandoverStatistics>(`/handovers/${id}/statistics`)).data;
  },
  async huddleCurrent(departmentId: string): Promise<CurrentHuddle> {
    return (await client.get<CurrentHuddle>('/handovers/huddle/current', { params: { departmentId } })).data;
  },
  async acceptanceBrief(id: string): Promise<HandoverAcceptanceBrief> {
    return (await client.get<HandoverAcceptanceBrief>(`/handovers/${id}/acceptance-brief`)).data;
  },
  async noShowEscalations(id: string): Promise<HandoverNoShowEscalation[]> {
    return (await client.get<HandoverNoShowEscalation[]>(`/handovers/${id}/no-show/escalations`)).data;
  },
  async acknowledgeNoShowEscalation(id: string, escalationId: string): Promise<HandoverNoShowEscalation> {
    return (await client.post<HandoverNoShowEscalation>(
      `/handovers/${id}/no-show/escalations/${escalationId}/acknowledge`)).data;
  },
  async departments(): Promise<HandoverDepartmentOption[]> {
    return (await client.get<HandoverDepartmentOption[]>('/handovers/departments')).data;
  },
  async calendar(departmentId: string, from: string, to: string, signal?: AbortSignal): Promise<HandoverCalendar> {
    return (await client.get<HandoverCalendar>(`/handovers/departments/${departmentId}/calendar`,
      { params: { from, to }, signal })).data;
  },
  async confirmDuty(departmentId: string, date: string, side: HandoverDutySide,
    input: { requestKey: string; expectedVersion: number }): Promise<HandoverDutyConfirmation> {
    return (await client.post<HandoverDutyConfirmation>(
      `/handovers/departments/${departmentId}/duty/${date}/${side}/confirmation`, input)).data;
  },
  async pprRoster(departmentId: string, patientIds: number[], signal?: AbortSignal): Promise<PatientPprRoster> {
    return (await client.get<PatientPprRoster>(`/handovers/departments/${departmentId}/ppr`, {
      params: { patientIds: patientIds.join(',') }, signal,
    })).data;
  },
  async patientPprHistory(departmentId: string, patientId: number): Promise<PatientPprEvent[]> {
    return (await client.get<PatientPprEvent[]>(
      `/handovers/departments/${departmentId}/ppr/${patientId}/history`)).data;
  },
  async changePatientPpr(departmentId: string, patientId: number, input: {
    action: PatientPprAction; comment?: string | null; expectedVersion: number; requestKey: string;
  }): Promise<PatientPprState> {
    return (await client.put<PatientPprState>(
      `/handovers/departments/${departmentId}/ppr/${patientId}`, input)).data;
  },
  async handoverPpr(handoverId: string, revision?: number): Promise<HandoverPprView> {
    return (await client.get<HandoverPprView>(`/handovers/${handoverId}/ppr`,
      { params: revision == null ? undefined : { revision } })).data;
  },
  async registryDepartments(): Promise<HandoverDepartmentOption[]> {
    return (await client.get<HandoverDepartmentOption[]>('/handovers/departments/registry')).data;
  },
  async registerDepartment(departmentId: string, input: { name: string; parentName?: string | null; misDepartmentId: number }): Promise<HandoverDepartmentNameView> {
    return (await client.put<HandoverDepartmentNameView>(`/handovers/departments/${departmentId}/name`, {
      name: input.name, parentName: input.parentName ?? null, misDepartmentId: input.misDepartmentId,
    })).data;
  },
  async departmentMembers(departmentId: string): Promise<HandoverDepartmentMember[]> {
    return (await client.get<HandoverDepartmentMember[]>(`/handovers/authority/departments/${departmentId}/members`)).data;
  },
  async assignDepartmentMember(departmentId: string, userId: number, change: {
    active: boolean; managesAssignments: boolean; expectedVersion: number; requestKey: string; reason: string;
  }): Promise<{ id: string; version: number }> {
    return (await client.put<{ id: string; version: number }>(`/handovers/authority/departments/${departmentId}/members/${userId}`, {
      requestKey: change.requestKey, expectedVersion: change.expectedVersion, active: change.active,
      managesAssignments: change.managesAssignments, reason: change.reason,
    })).data;
  },
  async departmentDoctors(departmentId: string): Promise<HandoverDoctorOption[]> {
    return (await client.get<HandoverDoctorOption[]>(
      `/handovers/departments/${departmentId}/doctors`)).data;
  },
  async departmentPrescriptionLists(departmentId: string): Promise<HandoverPrescriptionListOption[]> {
    return (await client.get<HandoverPrescriptionListOption[]>(
      `/handovers/departments/${departmentId}/prescription-lists`)).data;
  },
  async listPprHistory(departmentId: string, listId: string): Promise<HandoverListPprEvent[]> {
    return (await client.get<HandoverListPprEvent[]>(`/handovers/ppr/lists/${listId}/history`,
      { params: { departmentId } })).data;
  },
  async changeListPpr(listId: string, input: {
    departmentId: string; requestKey: string; expectedSourceVersion: number; active: boolean; reason: string;
  }): Promise<HandoverListPprEvent> {
    return (await client.put<HandoverListPprEvent>(`/handovers/ppr/lists/${listId}`, input)).data;
  },
  async attestStatistic(id: string, request: {
    requestKey: string; metricCode: string; value: number; asOf: string; provenance: string; reason: string;
  }): Promise<HandoverStatisticAttestationView> {
    return (await client.post<HandoverStatisticAttestationView>(
      `/handovers/${id}/statistics/attestations`, request)).data;
  },
  async get(id: string): Promise<HandoverView> {
    return (await client.get<HandoverView>(`/handovers/${id}`)).data;
  },
  async createAmendment(id: string, request: {
    requestKey: string; expectedHandoverVersion: number; originalRevision: number; content: string; reason: string;
  }): Promise<{ id: string; version: number; status: string }> {
    return (await client.post<{ id: string; version: number; status: string }>(`/handovers/${id}/amendments`, request)).data;
  },
  async amendmentAction(id: string, amendment: HandoverAmendment, action: 'submit' | 'acknowledge',
    requestKey: string): Promise<{ id: string; version: number; status: string }> {
    return (await client.post<{ id: string; version: number; status: string }>(
      `/handovers/${id}/amendments/${amendment.id}/${action}`, { requestKey, expectedVersion: amendment.version })).data;
  },
  async nextShift(id: string, request: {
    requestKey: string; originalRevision: number; assignmentEpoch: number; incomingDate: string;
    outgoingDoctorId: number; incomingDoctorId: number; reason: string; taskIds: string[];
  }): Promise<{ nextHandoverId: string; originalHandoverId: string; taskIds: string[] }> {
    return (await client.post<{ nextHandoverId: string; originalHandoverId: string; taskIds: string[] }>(
      `/handovers/${id}/next-shift`, request)).data;
  },
  async source(id: string, revision: number): Promise<HandoverSource> {
    return (await client.get<HandoverSource>(`/handovers/${id}/revisions/${revision}/source`)).data;
  },
  async attestSource(id: string, mutation: HandoverMutation, reason: string, provenance: string): Promise<HandoverResult> {
    return (await client.post<HandoverResult>(`/handovers/${id}/source/manual`, {
      mutation, reason, provenance, complete: true,
    })).data;
  },
  async acknowledgeSource(id: string, mutation: HandoverMutation): Promise<HandoverResult> {
    return (await client.post<HandoverResult>(`/handovers/${id}/source/acknowledge`, mutation)).data;
  },
  async patientCards(id: string, revision: number): Promise<HandoverPatientCard[]> {
    return (await client.get<HandoverPatientCard[]>(`/handovers/${id}/revisions/${revision}/patients`)).data;
  },
  async savePatientCard(id: string, mutation: HandoverMutation, inclusionReason: string,
    content: Record<string, string>, prescriptionListId: string): Promise<HandoverResult> {
    return (await client.put<HandoverResult>(`/handovers/${id}/draft/patients`, {
      mutation, prescriptionListId, inclusionReason, content,
    })).data;
  },
  async reviewCard(id: string, snapshot: string, mutation: HandoverMutation, reviewed: boolean): Promise<HandoverResult> {
    return (reviewed
      ? await client.put<HandoverResult>(`/handovers/${id}/reviews/${snapshot}`, mutation)
      : await client.delete<HandoverResult>(`/handovers/${id}/reviews/${snapshot}`, { data: mutation })).data;
  },
  async command(id: string, mutation: HandoverMutation, action: 'EDIT' | 'READY' | 'SUBMIT' | 'ACCEPT' | 'RETURN' | 'WITHDRAW',
    input: { summary: string; noIssues: boolean; checklist: boolean; administrative: boolean; reason: string }): Promise<HandoverResult> {
    const body = { ...mutation, ...input, action };
    return (action === 'EDIT'
      ? await client.patch<HandoverResult>(`/handovers/${id}/draft`, body)
      : await client.post<HandoverResult>(`/handovers/${id}/${action.toLowerCase()}`, body)).data;
  },
  async tasks(id: string): Promise<HandoverTask[]> {
    return (await client.get<HandoverTask[]>(`/handovers/${id}/tasks`)).data;
  },
  async createTask(id: string, revision: number, taskId: string, action: string, responsible: string,
    dueCondition: string, reason: string, risks?: string, prescriptionListId?: string): Promise<HandoverTask> {
    return (await client.post<HandoverTask>(`/handovers/${id}/tasks`, {
      taskId, source: 'MANUAL', action, responsible, dueCondition, reason, status: 'SCHEDULED',
      risks: risks?.trim() || null,
      prescriptionListId: prescriptionListId?.trim() || null,
    }, { params: { revision } })).data;
  },
  async taskSnapshots(id: string, revision: number): Promise<HandoverTaskSnapshot[]> {
    return (await client.get<HandoverTaskSnapshot[]>(`/handovers/${id}/tasks/snapshots/${revision}`)).data;
  },
  async updateTask(task: HandoverTask, status: string, reason: string): Promise<HandoverTask> {
    return (await client.patch<HandoverTask>(`/handovers/tasks/${task.taskId}`, {
      expectedVersion: task.version, status, reason, responsible: task.responsible,
      dueAt: task.dueAt, dueCondition: task.dueCondition, risks: task.risks ?? null,
    })).data;
  },
  async sourceChanges(id: string, revision: number): Promise<HandoverSourceChange[]> {
    return (await client.get<HandoverSourceChange[]>(`/handovers/${id}/source-changes`, { params: { revision } })).data;
  },
  async resolveSourceChange(id: string, changeId: string, mutation: HandoverMutation,
    status: 'APPLIED' | 'DISMISSED', reason: string): Promise<HandoverResult> {
    return (await client.post<HandoverResult>(`/handovers/${id}/source-changes/${changeId}/resolve`, {
      ...mutation, status, reason,
    })).data;
  },
  async current(departmentId: string): Promise<CurrentHandover | null> {
    const response = await client.get<CurrentHandover | null>('/handovers/current', { params: { departmentId } });
    return response.data;
  },
  async prescriptionListStrip(listId: string): Promise<HandoverPrescriptionListStrip | null> {
    const response = await client.get<HandoverPrescriptionListStrip | null>(
      `/handovers/by-prescription-list/${listId}`);
    return response.data;
  },
  async list(departmentId: string, page = 0, size = 20, filters: HandoverArchiveFilters = {}): Promise<HandoverPage<HandoverResult>> {
    const response = await client.get<HandoverPage<HandoverResult>>('/handovers', {
      params: { departmentId, page, size, ...filters },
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
  async draftReportPdf(id: string, revision: number): Promise<Blob> {
    const response = await client.post<Blob>(`/handovers/${id}/reports/draft-preview`,
      undefined, { params: { revision }, responseType: 'blob' });
    return response.data;
  },
  async reports(id: string, page = 0, size = 20): Promise<HandoverPage<HandoverReport>> {
    const response = await client.get<HandoverPage<HandoverReport>>(`/handovers/${id}/reports`, { params: { page, size } });
    return response.data;
  },
  async notifications(id: string): Promise<HandoverNotification[]> {
    const response = await client.get<HandoverNotification[]>(`/handovers/${id}/notifications`);
    return response.data;
  },
  async retryNotification(id: string, eventId: string): Promise<void> {
    await client.post(`/handovers/${id}/notifications/${eventId}/retry`);
  },
};
