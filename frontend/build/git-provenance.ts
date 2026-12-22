import { execFileSync } from 'node:child_process';
import { existsSync, mkdirSync, rmSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import {
  evaluateEquipmentProvenance,
  type EquipmentProvenanceResult,
} from '../src/equipment/provenance.ts';

export type GitRunner = (root: string, args: string[]) => string | null;

function git(root: string, args: string[]): string | null {
  try {
    return execFileSync('git', ['-C', root, ...args], {
      encoding: 'utf8',
      timeout: 5000,
      stdio: ['ignore', 'pipe', 'ignore'],
    }).trim();
  } catch {
    return null;
  }
}

function findRepoRoot(start: string): string | null {
  let current = resolve(start);
  for (;;) {
    if (existsSync(join(current, '.git'))) return current;
    const parent = dirname(current);
    if (parent === current) return null;
    current = parent;
  }
}

/**
 * Reads the live git state from the same repository root for the Vite build.
 * The result is also written as a non-committed one-time metadata artifact.
 */
export function readEquipmentProvenance(
  start: string,
  runGit: GitRunner = git,
): EquipmentProvenanceResult {
  const expectedRoot = findRepoRoot(start);
  if (!expectedRoot) {
    return evaluateEquipmentProvenance({
      metadataEnabled: false,
      metadataBranch: null,
      buildSha: null,
      liveBranch: null,
      liveSha: null,
      repoRoot: null,
      expectedRoot: null,
      sentinels: false,
    });
  }
  const liveBranch = runGit(expectedRoot, ['symbolic-ref', '--quiet', 'HEAD']);
  const liveSha = runGit(expectedRoot, ['rev-parse', 'HEAD']);
  const repoRoot = runGit(expectedRoot, ['rev-parse', '--show-toplevel']);
  const sentinels = existsSync(join(expectedRoot, 'backend/pom.xml'))
    && existsSync(join(expectedRoot, 'frontend/package.json'))
    && existsSync(join(expectedRoot, 'AGENTS.md'));

  return evaluateEquipmentProvenance({
    metadataEnabled: Boolean(liveSha),
    metadataBranch: liveBranch,
    buildSha: liveSha,
    liveBranch,
    liveSha,
    repoRoot,
    expectedRoot,
    sentinels,
  });
}

/** Snapshot the dev checkout once per page load, never during a running form. */
export function equipmentDevScript(start: string, runGit: GitRunner = git): string {
  const { enabled, sha } = readEquipmentProvenance(start, runGit);
  // Only a boolean and a validated hex SHA (or empty string) may enter HTML.
  return `const __EQUIPMENT_ENABLED__ = ${enabled}; const __EQUIPMENT_BUILD_SHA__ = ${JSON.stringify(sha)};`;
}

/** Replaces the previous metadata marker; never writes into the repository. */
export function writeEquipmentProvenanceMetadata(
  outputPath: string,
  result: EquipmentProvenanceResult,
): void {
  mkdirSync(dirname(outputPath), { recursive: true });
  rmSync(outputPath, { force: true });
  writeFileSync(outputPath, `${JSON.stringify({
    ...result,
    generatedAt: new Date().toISOString(),
  }, null, 2)}\n`, 'utf8');
}
