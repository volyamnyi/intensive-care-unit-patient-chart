import { describe, expect, it } from 'vitest';
import {
  EQUIPMENT_BRANCH_REF,
  evaluateEquipmentProvenance,
  type EquipmentProvenanceInput,
} from '../../equipment/provenance';

const SHA = '0123456789abcdef0123456789abcdef01234567';

function input(overrides: Partial<EquipmentProvenanceInput> = {}): EquipmentProvenanceInput {
  return {
    metadataEnabled: true,
    metadataBranch: EQUIPMENT_BRANCH_REF,
    buildSha: SHA,
    liveBranch: EQUIPMENT_BRANCH_REF,
    liveSha: SHA,
    repoRoot: 'C:/projects/intensive-care-unit-patient-chart',
    expectedRoot: 'C:\\projects\\intensive-care-unit-patient-chart',
    sentinels: true,
    ...overrides,
  };
}

describe('evaluateEquipmentProvenance', () => {
  it('turns ON only for the exact branch, SHA and root', () => {
    const result = evaluateEquipmentProvenance(input());
    expect(result).toMatchObject({
      enabled: true,
      branch: EQUIPMENT_BRANCH_REF,
      sha: SHA,
      reason: 'OK',
    });
  });

  it('is OFF for every metadata mismatch', () => {
    expect(evaluateEquipmentProvenance(input({ metadataEnabled: false })).reason)
      .toBe('METADATA_OFF');
    expect(evaluateEquipmentProvenance(input({ metadataBranch: 'refs/heads/main' })).reason)
      .toBe('METADATA_BRANCH_MISMATCH');
    expect(evaluateEquipmentProvenance(input({ buildSha: 'not-a-sha' })).reason)
      .toBe('METADATA_SHA_INVALID');
  });

  it('is OFF for main, a similar branch, a tag/detached HEAD or missing git', () => {
    expect(evaluateEquipmentProvenance(input({ liveBranch: 'refs/heads/main' })).reason)
      .toBe('LIVE_BRANCH_MISMATCH');
    expect(evaluateEquipmentProvenance(input({
      liveBranch: 'refs/heads/feature-equipment-checks-extra',
    })).reason).toBe('LIVE_BRANCH_MISMATCH');
    expect(evaluateEquipmentProvenance(input({ liveBranch: null })).reason)
      .toBe('LIVE_BRANCH_MISMATCH');
    expect(evaluateEquipmentProvenance(input({ liveSha: null })).reason)
      .toBe('LIVE_SHA_MISMATCH');
  });

  it('is OFF for a different SHA or a foreign root', () => {
    expect(evaluateEquipmentProvenance(input({
      liveSha: 'fedcba9876543210fedcba9876543210fedcba98',
    })).reason).toBe('LIVE_SHA_MISMATCH');
    expect(evaluateEquipmentProvenance(input({ repoRoot: 'C:/somewhere/else' })).reason)
      .toBe('ROOT_MISMATCH');
    expect(evaluateEquipmentProvenance(input({ sentinels: false })).reason)
      .toBe('ROOT_MISMATCH');
  });
});