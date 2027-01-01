export type PrescriptionListStatus = 'Active' | 'Saved' | 'Finished';

export interface PrescriptionList {
  imported?: boolean | null;
  id: string;
  patientId: number;
  hospitalizationId: string | null;
  departmentId: string | null;
  documentName: string;
  status: PrescriptionListStatus;
  createdAt: string;
  updatedAt: string;
}

export interface PrescriptionListCreateRequest {
  patientId: string;
}

export type PrescriptionItemStatus = 'Active';

export interface PrescriptionItem {
  id: string;
  listId: string;
  medicineName: string;
  medicineMethod: string;
  regime: string;
  /** ATC code captured from the MIS catalog at add-time; null for legacy rows. */
  medicineAtcCode: string | null;
  /**
   * MIS medicine category captured at add-time (#467). The second-nurse
   * confirmation is required only for category 7; null = unknown, which fails
   * closed (still requires 2P). The server is the authority.
   */
  medicineCategoryId?: number | null;
  /**
   * MIS medicine package captured at add-time (#474). The prescription row
   * blinks only for blood components ("Компоненти та препарати крові");
   * null/absent = unknown, the row does not blink. The server is the authority.
   */
  medicinePackageName?: string | null;
  status: PrescriptionItemStatus;
  sortOrder: number;
  dayParts?: PrescriptionDayPart[];
}

export interface AntibioticPlanCell {
  listId: string;
  closed: boolean;
  itemId: string;
  medicine: string;
  method: string | null;
  regime: string | null;
  day: string;
  partId: string;
  period: string;
  dose: string | null;
  cancelled: boolean;
  executionId: string | null;
  administeredDay: string | null;
  actualDose: string | null;
}

export interface AntibioticSnapshot {
  patientId: number;
  hospitalizationId: string | null;
  listId: string;
  unclassified: number;
  cells: AntibioticPlanCell[];
}

export interface PrescriptionItemAddRequest {
  medicineName: string;
  medicineMethod: string;
  regime?: string;
  /** ATC code of the selected catalog item (issue #304). */
  medicineAtcCode?: string | null;
}

export interface PrescriptionDayPart {
  id: string;
  dayId?: string;
  dayDate?: string;
  period: string;
  dose: string | null;
  isPlanned: boolean;
  isPlannedFinished: boolean;
  isCompleted: boolean;
  isCompletedFinished: boolean;
  doctorName: string | null;
  nurseName: string | null;
  /** Latest execution of this day part (#443); null while the dose is not executed. */
  executionId?: string | null;
  /** ISO local "yyyy-MM-dd'T'HH:mm:ss" - actual administration time. */
  administeredAt?: string | null;
  /** ISO local "yyyy-MM-dd'T'HH:mm:ss" - actual dispensing time (optional). */
  dispensedAt?: string | null;
  /** True when the actual time was entered/adjusted manually (#443). */
  administeredAtManual?: boolean;
  /** Optimistic-lock version of the latest execution (#446); required by the correction endpoint. */
  executionVersion?: number | null;
}

export interface PrescriptionExecutionCreateRequest {
  actualDose: string;
  /**
   * Optional witness-nurse credentials (#467): the server requires them only
   * for MIS medicine category 7 (and for an unknown category - fail closed).
   * For every other category they must be omitted.
   */
  secondPersonLogin?: string;
  secondPersonPassword?: string;
  /** Optional actual administration time, ISO local "yyyy-MM-dd'T'HH:mm[:ss]" (#443). */
  administeredAt?: string;
  /** Optional actual dispensing time, same format (#443). */
  dispensedAt?: string;
}

/** Body of PUT /prescriptions/executions/{executionId}/actual-time (#444/#446). */
export interface PrescriptionActualTimeUpdateRequest {
  administeredAt: string;
  dispensedAt?: string;
  reason: string;
  version: number;
}

/** Batch metadata for the Form №003-4/о PDF download (Phase 17, no PII). */
export interface PrescriptionPdfInfo {
  pages: number;
  fileName: string;
}

export interface MedicineCatalogItem {
  id: number;
  name: string;
  categoryRef: number | null;
  ptgCode: string | null;
  isHighRisk: boolean | null;
  /** From MIS `medicineCategoryID` (#467): drives the 2P UX mirror. */
  medicineCategoryId?: number | null;
  /** From MIS `medicinePackageName` (#474): the package shown/used for the row highlight. */
  medicinePackageName?: string | null;
  /** From MIS `itemKindAtc`: the ATC code, used for the interaction warnings (#304). */
  itemKindAtc?: string | null;
  /** From MIS `itemKindIsDisabled`: the item exists in the MIS catalog but is
   *  not orderable. Rendered non-selectable (visible, dimmed, no-op) never hidden. */
  itemKindIsDisabled?: boolean | null;
}

/** Server-computed drug-interaction warnings for a prescription list (issue #304). */
export interface PrescriptionInteractionsResponse {
  warnings: ItemInteractionWarning[];
  missingAtc: { present: boolean; names: string[] } | null;
}

export interface ItemInteractionWarning {
  itemId: string;
  nameUk: string;
  interactions: PairInteractionWarning[];
}

export interface PairInteractionWarning {
  otherItemId: string;
  otherNameUk: string;
  severity: 'medium' | 'high' | 'critical';
  interactionText: string;
  overlapStart: string;
  overlapEnd: string;
  interactionIds: string[];
}

/** Report of an administrator drug-interactions dataset import (#304). */
export interface DrugInteractionImportReport {
  drugs: number;
  interactions: number;
  skipped: number;
  skippedDetails: string[];
  durationMs: number;
  sourceHash: string;
}

/** Stored drug-interactions dataset browse view for the admin tab (#305). */
export interface DrugInteractionCatalog {
  summary: {
    drugs: number;
    interactions: number;
    bySeverity: Record<'low' | 'medium' | 'high' | 'critical', number>;
    lastImportAt: string | null;
  };
  drugs: { atcCode: string; ukrainianRaw: string; genericEn: string | null }[];
  page: {
    content: {
      drugAAtc: string;
      drugBAtc: string;
      severity: 'medium' | 'high' | 'critical' | 'low';
      interaction: string;
      interactionId: string | null;
    }[];
    totalElements: number;
    totalPages: number;
  };
}

export interface VitalSignEntry {
  id: string;
  dayId: string;
  period: string;
  temperature: number | null;
  systolicBp: number | null;
  diastolicBp: number | null;
  spo2: number | null;
  pulse: number | null;
  stool: string | null;
  painScore: number | null;
}

export interface VitalSignDay {
  id: string;
  vitalListId: string;
  dayDate: string;
}

export interface VitalSignList {
  id: string;
  prescriptionListId: string;
}

export interface VitalSignEntryCreateRequest {
  prescriptionListId?: string;
  temperature?: number;
  systolicBp?: number;
  diastolicBp?: number;
  spo2?: number;
  pulse?: number;
  stool?: string;
  painScore?: number;
}

export interface VitalGridDay {
  id: string;
  dayDate: string;
  vitalListId: string;
  entries: VitalSignEntry[];
}
