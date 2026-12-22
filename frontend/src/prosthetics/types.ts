export type FlowInstanceStatus =
  | 'NEW'
  | 'IN_PROGRESS'
  | 'PAUSED'
  | 'BLOCKED_PATIENT'
  | 'BLOCKED_MATERIAL'
  | 'COMPLETED'
  | 'FAILED'
  | 'BRANCHED';

export type TemplateStatus = 'DRAFT' | 'ACTIVE' | 'ARCHIVED';

export type PauseCategory =
  | 'FAMILY_CIRCUMSTANCES'
  | 'MEDICAL_CONTRAINDICATIONS'
  | 'PROSTHETIST_ABSENCE'
  | 'OTHER'
  | 'OPERATIVE_INTERVENTION'
  | 'VLC_PASSING'
  | 'WENT_ABROAD'
  | 'REAMPUTATION';

export interface ProstheticsPatient {
  id: string;
  pib: string;
  birthDate: string;
  gender: string;
}

/** MIS document attached to a candidate (template 120/121, Phase 6 contract). */
export interface ProstheticsCandidateDocument {
  documentId?: number;
  documentTemplateId?: number;
  documentTemplateName?: string;
  documentUrl?: string;
}

/** Ready-to-render worklist entry from `GET .../patients/candidates` (#259). */
export interface ProstheticsCandidate {
  patient: ProstheticsPatient;
  orders: ProstheticsOrder[];
  documents: ProstheticsCandidateDocument[];
  documentsUnknown: boolean;
}

export interface ProstheticsOrder {
  id: string;
  patientId: string;
  orderNumber: string;
  misOrderNumber?: string | null;
  productType: string;
  amputationLevel: string;
  limbSide: string;
  status: string;
  materials: string | null;
  productCode?: string | null;
  doctorName?: string | null;
  prescriptionDate?: string | null;
  createdAt: string;
}

export interface TemplateElement {
  id: string;
  elementType: string;
  label: string;
  required: boolean;
  unit: string | null;
  minValue: number | null;
  maxValue: number | null;
  minCount: number | null;
  maxCount: number | null;
  regexPattern: string | null;
  options: string | null;
  mimeTypes: string | null;
  maxSizeMb: number | null;
}

export interface TemplateStep {
  id: string;
  name: string;
  stepType: string;
  mandatory: boolean;
  allowBackward: boolean;
  autoStartTimer: boolean;
  normDurationMin: number | null;
  elements: TemplateElement[];
}

export interface TemplateStage {
  id: string;
  name: string;
  type: string;
  canSkip: boolean;
  requiresApproval: boolean;
  steps: TemplateStep[];
}

export interface FlowTemplate {
  id: string;
  name: string;
  description: string;
  templateVersion: number;
  productType: string;
  amputationLevel: string;
  limbSide: string;
  status: TemplateStatus;
  estimatedDurationMin: number;
  createdAt: string;
  updatedAt: string;
  stages: TemplateStage[];
}

export interface FlowInstance {
  id: string;
  templateId: string;
  patientId: string;
  orderId: string;
  assignedUserId: number | null;
  status: FlowInstanceStatus;
  currentStageId: string | null;
  currentStepId: string | null;
  currentExecutionId: string | null;
  templateName: string | null;
  patientPib: string | null;
  orderNumber: string | null;
  misOrderNumber?: string | null;
  currentStageName: string | null;
  currentStepName: string | null;
  startTime: string | null;
  endTime: string | null;
  totalActiveSeconds: number | null;
  totalIdleSeconds: number | null;
  failReason: string | null;
  pausedAt: string | null;
  resumedAt: string | null;
  pauseCategory: PauseCategory | null;
  pauseNote?: string | null;
  parentInstanceId?: string | null;
  branchSequence?: number | null;
  originStageId?: string | null;
  originStepId?: string | null;
  /** Values captured in previously-completed steps, keyed by stepId (JSON string). */
  priorStepValues?: Record<string, string> | null;
  createdAt: string;
  updatedAt: string;
}

export interface StepExecution {
  id: string;
  instanceId: string;
  stageId: string;
  stepId: string;
  attemptNumber: number;
  status: string;
  startedAt: string | null;
  completedAt: string | null;
  activeSeconds: number | null;
  values: string | null;
  note: string | null;
  completedBy: number | null;
}

export interface ResourceUsageResponse {
  id: string;
  stepExecutionId: string | null;
  stepId: string | null;
  stepName: string | null;
  material: string;
  qty: number | null;
  unit: string | null;
  minutes: number | null;
  recordedBy: number | null;
  createdAt: string | null;
}

export interface FailureSnapshot {
  id: string;
  instanceId: string;
  category: string;
  description: string | null;
  snapshot: string | null;
  createdBy: number | null;
  createdAt: string | null;
}

export interface InstanceCreateRequest {
  orderId: string;
  templateId: string;
}

export interface StepCompleteRequest {
  values: string;
  resources?: ResourceUsageRequest[];
}

export interface ResourceUsageRequest {
  material: string;
  quantity: number | null;
  unit: string | null;
  minutes: number | null;
}

export interface PauseRequest {
  category: PauseCategory;
  note?: string;
}

export interface FailRequest {
  category: string;
  description: string;
  snapshot?: string;
}

export interface EvidenceFile {
  id: string;
  fileName: string;
  mimeType: string;
  sizeBytes: number;
  checksum: string;
  stepExecutionId?: string | null;
  createdAt?: string | null;
}

export interface StepNotePatchRequest {
  note?: string | null;
}

export interface ProstheticsPdf {
  id: string;
  fileName: string;
  fileVersion: number;
  generatedAt: string;
  generatedBy: number;
  checksum: string | null;
  totalActiveSeconds: number | null;
  totalIdleSeconds: number | null;
  status: FlowInstanceStatus;
}

export interface TemplateCreateRequest {
  name: string;
  description?: string;
  productType: string;
  amputationLevel: string;
  limbSide: string;
  stages: TemplateStageCreateRequest[];
}

export interface TemplateStageCreateRequest {
  name: string;
  type: string;
  canSkip: boolean;
  requiresApproval: boolean;
  steps: TemplateStepCreateRequest[];
}

export interface TemplateStepCreateRequest {
  name: string;
  description?: string;
  stepType: string;
  mandatory: boolean;
  allowBackward: boolean;
  autoStartTimer: boolean;
  normDurationMin: number | null;
  elements: TemplateElementCreateRequest[];
}

export interface TemplateElementCreateRequest {
  elementType: string;
  label: string;
  placeholder?: string;
  required: boolean;
  unit?: string;
  minValue?: number;
  maxValue?: number;
  minCount?: number;
  maxCount?: number;
  regexPattern?: string;
  options?: string[];
  mimeTypes?: string[];
  maxSizeMb?: number;
}

export interface TemplatePatchRequest {
  name?: string;
  description?: string;
  productType?: string;
  amputationLevel?: string;
  limbSide?: string;
  status?: TemplateStatus;
  version?: number;
}

export type WizardStep = 'select-patient' | 'select-order' | 'review-order';

export interface ProstheticsDraft {
  patientId: string | null;
  orderId: string | null;
  templateId: string | null;
  instanceId: string | null;
  /** MIS limb-order document picked on step 2 (feeds step 3 review). */
  misDocumentUrl?: string | null;
  misDocumentId?: string | null;
  misDocumentTemplateName?: string | null;
  /** MIS template id of the picked document (346 = lower-limb repair). */
  misDocumentTemplateId?: string | null;
}

/** MIS limb-prosthesis order document (upper/lower SPI procedures, templates 120/121; 346 = lower-limb repair). */
export interface MisOrderDocument {
  documentId?: number;
  documentName?: string;
  documentCreationDate?: string;
  documentUserLogin?: string;
  documentTemplateId?: number;
  documentTemplateName?: string;
  documentUrl?: string;
  patientId?: number;
  orderDate?: string;
  /** Blank/order number from MIS (#283); absent stays undefined — never synthesised. */
  orderNumber?: string;
  patientFullName?: string;
  patientAddress?: string;
  productCode?: string;
  productName?: string;
  mobilityLevel?: string;
  patientGender?: string;
  age?: number;
  height?: number;
  weight?: number;
  note?: string;
}

// Phase 5 types
export type ProcessStatus = FlowInstanceStatus;

export interface TemplateElementField {
  id: string;
  elementType: string;
  label: string;
  placeholder?: string;
  required: boolean;
  unit?: string | null;
  minValue?: number | null;
  maxValue?: number | null;
  minCount?: number | null;
  maxCount?: number | null;
  regexPattern?: string | null;
  options?: string[] | null;
  hint?: string;
}

// Immutable template snapshot attached to a flow instance (GET /snapshot).
export interface SnapshotTemplate {
  name: string;
  version: number;
  productType: string;
  amputationLevel: string | null;
  limbSide: string | null;
  estimatedDurationMin: number | null;
  stages: SnapshotStage[];
}

export interface SnapshotStage {
  id: string;
  name: string;
  stageType: string;
  canSkip: boolean;
  requiresApproval: boolean;
  steps: SnapshotStep[];
}

export interface SnapshotStep {
  id: string;
  name: string;
  stepType: string;
  mandatory: boolean;
  allowBackward: boolean;
  autoStartTimer: boolean;
  normDurationMin: number | null;
  elements: SnapshotElement[];
}

export interface SnapshotElement {
  id: string;
  elementType: string;
  label: string;
  required: boolean;
  unit: string | null;
  minValue: number | null;
  maxValue: number | null;
  minCount: number | null;
  maxCount: number | null;
  regexPattern: string | null;
  options: string[] | null;
  mimeTypes: string[] | null;
  maxSizeMb: number | null;
}

export interface BrakCreateRequest {
  returnStageId: string;
  softTissueMisalignment: boolean;
  painDiscomfort: boolean;
  note?: string | null;
}

export interface BrakEvent {
  id: string;
  instanceId: string;
  stageId: string;
  stepId: string;
  softTissueMisalignment: boolean;
  painDiscomfort: boolean;
  note: string | null;
  returnStageId: string;
  returnStageName?: string | null;
  newInstanceId: string | null;
  createdBy: number | null;
  createdAt: string | null;
}

export interface BranchResponse {
  brakEventId: string;
  originalInstanceId: string;
  newInstanceId: string;
  returnStageId: string;
  returnStageName: string | null;
  newStatus: FlowInstanceStatus;
}

export const ALLOWED_RETURN_STAGE_IDS = [
  'd0000012-0000-0000-0000-000000000012',
  'd0000013-0000-0000-0000-000000000013',
  'd0000014-0000-0000-0000-000000000014',
] as const;

export const ALLOWED_RETURN_STAGE_LABELS: Record<string, string> = {
  'd0000012-0000-0000-0000-000000000012': 'Виготовлення гіпсового негатива',
  'd0000013-0000-0000-0000-000000000013': 'Виготовлення гіпсової моделі кукси',
  'd0000014-0000-0000-0000-000000000014': 'Виготовлення тренувальної гільзи',
};

// Production monitoring read-model (epic #271, GET .../production).
export type ProductionQuality = 'ALL' | 'CLEAN' | 'BRAK' | 'REPEAT_BRAK' | 'REWORK';

export type ProductionSort =
  | 'NEWEST'
  | 'OLDEST'
  | 'LONGEST'
  | 'MOST_BRAK'
  | 'MOST_IDLE'
  | 'MOST_DEVIATION';

export interface ProductionWorkItem {
  instanceId: string;
  orderId: string;
  patientId: string | null;
  patientPib: string | null;
  prosthetistUserId: number | null;
  prosthetistFullName: string | null;
  orderNumber: string | null;
  misOrderNumber?: string | null;
  productCode: string | null;
  productType: string | null;
  prosthesisType: string | null;
  prescriptionDate: string | null;
  templateName: string | null;
  currentStageName: string | null;
  currentStepName: string | null;
  status: FlowInstanceStatus | null;
  startTime: string | null;
  endTime: string | null;
  lastActivityAt: string | null;
  createdAt: string | null;
  updatedAt: string | null;
  elapsedSeconds: number | null;
  activeSeconds: number | null;
  idleSeconds: number | null;
  expectedActiveSeconds: number | null;
  activeDeviationSeconds: number | null;
  brakCount: number;
  reworkCount: number;
  failed: boolean;
  attentionFlags: string[];
}

export interface ProductionSummary {
  totalItems: number;
  inWork: number;
  active: number;
  paused: number;
  completed: number;
  failed: number;
  brakItems: number;
  reworkItems: number;
  avgElapsedSeconds: number | null;
  avgActiveSeconds: number | null;
}

/** Spring Data page envelope (subset used by the dashboard). */
export interface ProductionPage<T> {
  content: T[];
  totalElements: number;
  totalPages: number;
  number: number;
  size: number;
}

export interface ProductionListParams {
  assigneeId?: number;
  status?: FlowInstanceStatus;
  stageId?: string;
  quality?: ProductionQuality;
  dateFrom?: string;
  dateTo?: string;
  sort?: ProductionSort;
  page?: number;
  size?: number;
}

// Editable overdue/stale thresholds (epic #271, GET/PUT .../settings/normative).
export interface ProductionNormative {
  overdueMultiplier: number;
  staleDays: number;
}

// Team workload row (epic #271, GET .../production/team).
export interface ProductionTeamRow {
  userId: number;
  fullName: string | null;
  inWork: number;
  paused: number;
  completed: number;
  failed: number;
  brakItems: number;
  reworkItems: number;
  overdueItems: number;
  activeSeconds: number;
}

// Production detail view (epic #271, GET .../production/{id}).
export interface ProductionPatient {
  id: string;
  pib: string | null;
  birthDate: string | null;
  gender: string | null;
  heightCm: number | null;
  weightKg: number | null;
  socialStatus: string | null;
  cause: string | null;
  amputationDate: string | null;
  affectedLimb: string | null;
  amputationLevel: string | null;
  amputationSite: string | null;
  phone: string | null;
  email: string | null;
  residence: string | null;
  healthStatus: string | null;
  clinicalState: string | null;
  stump: string | null;
  departmentId: number | null;
}

export interface ProductionDetail {
  workItem: ProductionWorkItem;
  timeline: StepExecution[];
  brakEvents: BrakEvent[];
  branches: FlowInstance[];
  order: ProstheticsOrder | null;
  patient: ProductionPatient | null;
  patientDetailsVisible: boolean;
  documents: MisOrderDocument[];
  matchedDocument: MisOrderDocument | null;
  documentsUnknown: boolean;
}

// ---------------------------------------------------------------------------
// Delegation of process responsibility (decisions 2026-12-01).
// ---------------------------------------------------------------------------

export type DelegationStatus =
  | 'PENDING'
  | 'ACCEPTED'
  | 'DECLINED'
  | 'CANCELLED'
  | 'EXPIRED'
  | 'INVALID';

export interface DelegationRequest {
  requestId: string;
  status: DelegationStatus;
  force: boolean;
  initiatorUserId: number;
  initiatorName: string | null;
  recipientUserId: number;
  recipientName: string | null;
  itemCount: number;
  reason: string | null;
  createdAt: string;
  expiresAt: string;
  decidedAt: string | null;
}

export interface DelegationPage {
  content: DelegationRequest[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface DelegationEligibleInstance {
  id: string;
  expectedVersion: number;
  status: FlowInstanceStatus;
  templateName: string | null;
  currentStageName: string | null;
  currentStepName: string | null;
}

export interface DelegationRecipient {
  id: number;
  fullName: string;
  role: string | null;
}

export interface DelegationTransfer {
  auditId: string;
  action: string;
  actorUserId: number | null;
  actorName: string | null;
  occurredAt: string;
  fromUserId: number | null;
  toUserId: number | null;
  delegationRequestId: string | null;
}

export interface DelegationTransferPage {
  content: DelegationTransfer[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  originalUserId: number | null;
  currentUserId: number | null;
}

export interface DelegationOfferItem {
  instanceId: string;
  expectedVersion: number;
}

export interface DelegationOfferRequest {
  requestKey: string;
  recipientUserId: number;
  items: DelegationOfferItem[];
  reason?: string | null;
  force?: boolean;
}

export interface FlowInstancePage {
  content: FlowInstance[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}
