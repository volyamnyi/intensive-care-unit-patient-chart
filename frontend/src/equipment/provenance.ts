/**
 * Pure build-provenance decision for the equipment module.
 *
 * The feature exists only in the exact branch
 * `refs/heads/feature-equipment-checks`. Both the Vite build and the backend
 * build derive their decision from git; no environment variable, URL
 * parameter, browser storage or directory name can enable it. Any mismatch or
 * missing git information is OFF.
 */
export const EQUIPMENT_BRANCH_REF = 'refs/heads/feature-equipment-checks';

export interface EquipmentProvenanceInput {
  /** The Maven/Vite generated metadata says ON. */
  metadataEnabled: boolean;
  /** Branch recorded by the build metadata. */
  metadataBranch: string | null;
  /** SHA recorded by the build metadata. */
  buildSha: string | null;
  /** Branch observed in the live working tree. */
  liveBranch: string | null;
  /** SHA observed in the live working tree. */
  liveSha: string | null;
  /** Root returned by `git rev-parse --show-toplevel`. */
  repoRoot: string | null;
  /** Root the build was started from. */
  expectedRoot: string | null;
  /** Known repository sentinels exist next to `.git`. */
  sentinels: boolean;
}

export interface EquipmentProvenanceResult {
  enabled: boolean;
  branch: string;
  sha: string;
  root: string;
  reason: string;
}

const SHA = /^[0-9a-f]{40}$/i;

function samePath(left: string | null, right: string | null): boolean {
  if (!left || !right) return false;
  const normalize = (value: string) =>
    value.replace(/\\/g, '/').replace(/\/+$/, '').toLowerCase();
  return normalize(left) === normalize(right);
}

export function evaluateEquipmentProvenance(
  input: EquipmentProvenanceInput,
): EquipmentProvenanceResult {
  const off = (reason: string): EquipmentProvenanceResult => ({
    enabled: false,
    branch: EQUIPMENT_BRANCH_REF,
    sha: '',
    root: '',
    reason,
  });

  if (!input.metadataEnabled) return off('METADATA_OFF');
  if (!input.metadataBranch || input.metadataBranch.trim() !== EQUIPMENT_BRANCH_REF) {
    return off('METADATA_BRANCH_MISMATCH');
  }
  if (!input.buildSha || !SHA.test(input.buildSha.trim())) return off('METADATA_SHA_INVALID');
  if (!input.liveBranch || input.liveBranch.trim() !== EQUIPMENT_BRANCH_REF) {
    return off('LIVE_BRANCH_MISMATCH');
  }
  if (!input.liveSha || input.liveSha.trim().toLowerCase() !== input.buildSha.trim().toLowerCase()) {
    return off('LIVE_SHA_MISMATCH');
  }
  if (!samePath(input.repoRoot, input.expectedRoot) || !input.sentinels) {
    return off('ROOT_MISMATCH');
  }
  return {
    enabled: true,
    branch: EQUIPMENT_BRANCH_REF,
    sha: input.buildSha.trim().toLowerCase(),
    root: input.expectedRoot ?? '',
    reason: 'OK',
  };
}