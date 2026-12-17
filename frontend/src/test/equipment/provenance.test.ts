import { describe, expect, it } from 'vitest';
import {
  evaluateEquipmentProvenance,
  type EquipmentProvenanceInput,
} from '../../equipment/provenance';

const SHA = '0123456789abcdef0123456789abcdef01234567';

function input(overrides: Partial<EquipmentProvenanceInput> = {}): EquipmentProvenanceInput {
  return {
    metadataEnabled: true,
    metadataBranch: 'refs/heads/main',
    buildSha: SHA,
    liveBranch: 'refs/heads/main',
    liveSha: SHA,
    repoRoot: 'C:/projects/intensive-care-unit-patient-chart',
    expectedRoot: 'C:\\projects\\intensive-care-unit-patient-chart',
    sentinels: true,
    ...overrides,
  };
}

describe('evaluateEquipmentProvenance', () => {
  it('turns ON on main with matching metadata, SHA and root', () => {
    const result = evaluateEquipmentProvenance(input());
    expect(result).toMatchObject({
      enabled: true,
      branch: 'refs/heads/main',
      sha: SHA,
      reason: 'OK',
    });
  });

  it('requires enabled metadata and a valid SHA', () => {
    expect(evaluateEquipmentProvenance(input({ metadataEnabled: false })).reason)
      .toBe('METADATA_OFF');
    expect(evaluateEquipmentProvenance(input({ metadataBranch: 'refs/heads/release' })).reason)
      .toBe('OK');
    expect(evaluateEquipmentProvenance(input({ buildSha: 'not-a-sha' })).reason)
      .toBe('METADATA_SHA_INVALID');
  });

  it('allows any branch and detached HEAD but requires Git', () => {
    expect(evaluateEquipmentProvenance(input({ liveBranch: 'refs/heads/main' })).reason)
      .toBe('OK');
    expect(evaluateEquipmentProvenance(input({
      liveBranch: 'refs/heads/release',
    })).reason).toBe('OK');
    expect(evaluateEquipmentProvenance(input({ liveBranch: null })).reason)
      .toBe('OK');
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
