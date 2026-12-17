import { mkdtempSync, mkdirSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, describe, expect, it } from 'vitest';
import { readEquipmentProvenance, type GitRunner } from './git-provenance.ts';
import { EQUIPMENT_BRANCH_REF } from '../src/equipment/provenance.ts';

const SHA = '0123456789abcdef0123456789abcdef01234567';
const roots: string[] = [];

function repo(): string {
  const root = mkdtempSync(join(tmpdir(), 'equipment-provenance-'));
  roots.push(root);
  mkdirSync(join(root, '.git'));
  mkdirSync(join(root, 'backend'));
  mkdirSync(join(root, 'frontend'));
  writeFileSync(join(root, 'backend/pom.xml'), '<project/>');
  writeFileSync(join(root, 'frontend/package.json'), '{}');
  writeFileSync(join(root, 'AGENTS.md'), '# guide');
  return root;
}

function runner(root: string, branch: string | null, sha: string | null): GitRunner {
  return (_cwd: string, args: string[]) => {
    if (args[0] === 'symbolic-ref') return branch;
    if (args[0] === 'rev-parse' && args[1] === 'HEAD') return sha;
    if (args[0] === 'rev-parse' && args[1] === '--show-toplevel') return root;
    return null;
  };
}

afterEach(() => {
  for (const root of roots.splice(0)) rmSync(root, { recursive: true, force: true });
});

describe('readEquipmentProvenance', () => {
  it('turns ON on the exact branch with the same SHA and root', () => {
    const root = repo();
    const result = readEquipmentProvenance(root, runner(root, EQUIPMENT_BRANCH_REF, SHA));
    expect(result).toMatchObject({ enabled: true, sha: SHA, reason: 'OK' });
  });

  it('turns OFF on main, a similar branch or a missing SHA', () => {
    const root = repo();
    expect(readEquipmentProvenance(root, runner(root, 'refs/heads/main', SHA)).reason)
      .toBe('METADATA_BRANCH_MISMATCH');
    expect(readEquipmentProvenance(root, runner(root, `${EQUIPMENT_BRANCH_REF}-extra`, SHA)).reason)
      .toBe('METADATA_BRANCH_MISMATCH');
    expect(readEquipmentProvenance(root, runner(root, EQUIPMENT_BRANCH_REF, null)).reason)
      .toBe('METADATA_OFF');
  });

  it('turns OFF when git metadata is absent', () => {
    const root = mkdtempSync(join(tmpdir(), 'equipment-no-git-'));
    roots.push(root);
    expect(readEquipmentProvenance(root, runner(root, EQUIPMENT_BRANCH_REF, SHA)).enabled)
      .toBe(false);
  });
});