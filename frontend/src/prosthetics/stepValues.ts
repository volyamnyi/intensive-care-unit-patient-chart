import type { StepExecution } from './types';

/**
 * Step values restore (issue #490).
 *
 * The wizard persists values only when a step is completed. Going backward
 * creates a fresh execution for the target step, so the form would otherwise
 * be empty. This helper resolves the values to prefill:
 *  1. the current execution's own values win (a real draft);
 *  2. otherwise the latest COMPLETED execution of the same step in the same
 *     instance is used (highest attemptNumber, then latest completedAt).
 *
 * It applies to every step type, not only the upper-limb measurement form.
 */
export type StepValues = Record<string, unknown>;

function isPlainObject(value: unknown): value is StepValues {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

export function parseStepValues(raw: string | null | undefined): StepValues {
  if (!raw) return {};
  try {
    const parsed: unknown = JSON.parse(raw);
    return isPlainObject(parsed) ? parsed : {};
  } catch {
    return {};
  }
}

export function hasStepValues(values: StepValues): boolean {
  return Object.keys(values).length > 0;
}

export function findLatestCompletedExecution(
  executions: StepExecution[],
  stepId: string | null | undefined,
): StepExecution | undefined {
  if (!stepId) return undefined;
  return executions
    .filter((execution) => execution.stepId === stepId && execution.status === 'COMPLETED')
    .filter((execution) => typeof execution.values === 'string' && execution.values !== '')
    .sort((a, b) => {
      const byAttempt = (b.attemptNumber ?? 0) - (a.attemptNumber ?? 0);
      if (byAttempt !== 0) return byAttempt;
      return (b.completedAt ?? '').localeCompare(a.completedAt ?? '');
    })[0];
}

export function resolveStepRestoreValues(
  executions: StepExecution[],
  currentExecutionId: string | null | undefined,
  stepId: string | null | undefined,
): StepValues {
  const current = currentExecutionId
    ? executions.find((execution) => execution.id === currentExecutionId)
    : undefined;
  const currentValues = parseStepValues(current?.values);
  if (hasStepValues(currentValues)) {
    return currentValues;
  }

  const prior = findLatestCompletedExecution(executions, stepId);
  return parseStepValues(prior?.values);
}