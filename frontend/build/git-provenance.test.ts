import { mkdtempSync, mkdirSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, describe, expect, it } from 'vitest';
import { equipmentDevScript, readEquipmentProvenance, type GitRunner } from './git-provenance.ts';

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
  it('refreshes the dev SHA on reload after a commit without exposing Git paths or refs', () => {
    const root = repo();
    let head = SHA;
    const git: GitRunner = (cwd, args) => runner(root, 'refs/heads/main', head)(cwd, args);
    expect(equipmentDevScript(root, git)).toContain(SHA);
    head = 'a'.repeat(40);
    expect(equipmentDevScript(root, git)).toBe(
      `const __EQUIPMENT_ENABLED__ = true; const __EQUIPMENT_BUILD_SHA__ = "${head}";`,
    );
    head = '</script>';
    expect(equipmentDevScript(root, git)).toBe(
      'const __EQUIPMENT_ENABLED__ = false; const __EQUIPMENT_BUILD_SHA__ = "";',
    );
  });

  it('turns ON on main with the same SHA and root', () => {
    const root = repo();
    const result = readEquipmentProvenance(root, runner(root, 'refs/heads/main', SHA));
    expect(result).toMatchObject({ enabled: true, sha: SHA, reason: 'OK' });
  });

  it('accepts other branches and detached HEAD but requires a SHA', () => {
    const root = repo();
    expect(readEquipmentProvenance(root, runner(root, null, SHA)).reason)
      .toBe('OK');
    expect(readEquipmentProvenance(root, runner(root, 'refs/heads/release', SHA)).reason)
      .toBe('OK');
    expect(readEquipmentProvenance(root, runner(root, 'refs/heads/main', null)).reason)
      .toBe('METADATA_OFF');
  });

  it('turns OFF when git metadata is absent', () => {
    const root = mkdtempSync(join(tmpdir(), 'equipment-no-git-'));
    roots.push(root);
    expect(readEquipmentProvenance(root, runner(root, 'refs/heads/main', SHA)).enabled)
      .toBe(false);
  });
});
