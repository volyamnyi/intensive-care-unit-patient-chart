import { describe, expect, it } from 'vitest';
import {
  findLatestCompletedExecution,
  hasStepValues,
  mergeStepRestoreValues,
  parseStepValues,
  resolveStepRestoreValues,
} from '@/prosthetics/stepValues';
import type { StepExecution } from '@/prosthetics/types';

function execution(overrides: Partial<StepExecution> = {}): StepExecution {
  return {
    id: 'exec-1',
    instanceId: 'inst-1',
    stageId: 'stage-1',
    stepId: 'step-1',
    attemptNumber: 1,
    status: 'IN_PROGRESS',
    startedAt: null,
    completedAt: null,
    activeSeconds: 0,
    values: null,
    note: null,
    completedBy: null,
    ...overrides,
  };
}

describe('stepValues — restore step values (#490)', () => {
  it('parses valid JSON objects and tolerates invalid values', () => {
    expect(parseStepValues('{"a":"1","b":true}')).toEqual({ a: '1', b: true });
    expect(parseStepValues(null)).toEqual({});
    expect(parseStepValues(undefined)).toEqual({});
    expect(parseStepValues('')).toEqual({});
    expect(parseStepValues('not-json')).toEqual({});
    expect(parseStepValues('["a"]')).toEqual({});
    expect(parseStepValues('"text"')).toEqual({});
  });

  it('detects non-empty value maps', () => {
    expect(hasStepValues({ a: '1' })).toBe(true);
    expect(hasStepValues({ a: '' })).toBe(true);
    expect(hasStepValues({})).toBe(false);
  });

  it('prefers the current execution draft over completed attempts', () => {
    const executions = [
      execution({ id: 'exec-current', values: '{"el-1":"99"}' }),
      execution({
        id: 'exec-prior',
        status: 'COMPLETED',
        attemptNumber: 3,
        completedAt: '2026-11-29T10:00:00',
        values: '{"el-1":"42"}',
      }),
    ];

    expect(resolveStepRestoreValues(executions, 'exec-current', 'step-1')).toEqual({
      'el-1': '99',
    });
  });

  it('falls back to the latest completed attempt of the same step', () => {
    const executions = [
      execution({ id: 'exec-current', values: null }),
      execution({
        id: 'exec-attempt-1',
        status: 'COMPLETED',
        attemptNumber: 1,
        completedAt: '2026-11-29T09:00:00',
        values: '{"el-1":"first"}',
      }),
      execution({
        id: 'exec-attempt-2',
        status: 'COMPLETED',
        attemptNumber: 2,
        completedAt: '2026-11-29T10:00:00',
        values: '{"el-1":"second"}',
      }),
    ];

    expect(resolveStepRestoreValues(executions, 'exec-current', 'step-1')).toEqual({
      'el-1': 'second',
    });
    expect(findLatestCompletedExecution(executions, 'step-1')?.id).toBe('exec-attempt-2');
  });

  it('uses completedAt as a tie-breaker when attempt numbers are equal', () => {
    const executions = [
      execution({
        id: 'exec-older',
        status: 'COMPLETED',
        attemptNumber: 1,
        completedAt: '2026-11-29T09:00:00',
        values: '{"el-1":"older"}',
      }),
      execution({
        id: 'exec-newer',
        status: 'COMPLETED',
        attemptNumber: 1,
        completedAt: '2026-11-29T11:00:00',
        values: '{"el-1":"newer"}',
      }),
    ];

    expect(findLatestCompletedExecution(executions, 'step-1')?.id).toBe('exec-newer');
  });

  it('ignores other steps and non-completed executions', () => {
    const executions = [
      execution({
        id: 'exec-other-step',
        stepId: 'step-2',
        status: 'COMPLETED',
        values: '{"other":"value"}',
      }),
      execution({
        id: 'exec-in-progress',
        status: 'IN_PROGRESS',
        values: '{"el-1":"draft"}',
      }),
      execution({ id: 'current', values: null, stepId: 'step-1' }),
    ];

    expect(resolveStepRestoreValues(executions, 'current', 'step-1')).toEqual({});
  });

  it('returns an empty object when there is no current execution or prior attempt', () => {
    expect(resolveStepRestoreValues([], null, 'step-1')).toEqual({});
    expect(resolveStepRestoreValues([], 'missing', 'step-1')).toEqual({});
    expect(findLatestCompletedExecution([], 'step-1')).toBeUndefined();
    expect(findLatestCompletedExecution([], null)).toBeUndefined();
  });

  it('treats a corrupted current draft as empty and falls back to a completed attempt', () => {
    const executions = [
      execution({ id: 'current', values: 'not-json' }),
      execution({
        id: 'prior',
        status: 'COMPLETED',
        values: '{"el-1":"42"}',
      }),
    ];

    expect(resolveStepRestoreValues(executions, 'current', 'step-1')).toEqual({
      'el-1': '42',
    });
  });

  it('honours the latest completed empty attempt over an older filled attempt', () => {
    const executions = [
      execution({ id: 'current', values: null }),
      execution({
        id: 'older',
        status: 'COMPLETED',
        attemptNumber: 1,
        completedAt: '2026-11-29T09:00:00',
        values: '{"el-1":"old"}',
      }),
      execution({
        id: 'latest',
        status: 'COMPLETED',
        attemptNumber: 2,
        completedAt: '2026-11-29T10:00:00',
        values: '{}',
      }),
    ];

    expect(resolveStepRestoreValues(executions, 'current', 'step-1')).toEqual({});
  });

  it('never wipes input typed while the restore fetch was in flight', () => {
    // The user fills the blank as soon as the form renders; the execution fetch
    // resolves afterwards with an empty (or older) draft (CI flake on
    // tp-ll-02-lower-limb-measurement: the typed number was replaced by the
    // MIS-prefilled blank number).
    expect(mergeStepRestoreValues({}, { 'e-nomer': '123' })).toEqual({ 'e-nomer': '123' });
    expect(
      mergeStepRestoreValues({ 'e-nomer': 'З-2026-0002', 'e-pib': 'Старе' }, { 'e-nomer': '123' }),
    ).toEqual({ 'e-nomer': '123', 'e-pib': 'Старе' });
  });

  it('fills only the keys the user has not touched and keeps explicit clears', () => {
    expect(mergeStepRestoreValues({ 'e-a': 'restored' }, {})).toEqual({ 'e-a': 'restored' });
    expect(
      mergeStepRestoreValues({ 'e-a': 'restored', 'e-b': true }, { 'e-b': false }),
    ).toEqual({ 'e-a': 'restored', 'e-b': false });
    expect(mergeStepRestoreValues({ 'e-a': 'restored' }, { 'e-a': undefined })).toEqual({});
  });
});