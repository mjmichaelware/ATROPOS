/* SPDX-License-Identifier: AGPL-3.0-only */

import type { EngineFailure, EngineResult } from '@/lib/engine/client';

export type EngineTrouble = Pick<EngineFailure, 'detail' | 'remedy'>;

/** Carries an engine refusal through code that expects an exception, without losing what to do about it. */
export class EngineError extends Error {
  constructor(readonly trouble: EngineTrouble) {
    super(trouble.detail);
    this.name = 'EngineError';
  }
}

export function engineFailureOf(error: Error): EngineTrouble {
  if (error instanceof EngineError) return error.trouble;
  return { detail: error.message, remedy: 'Read it again. If it stays, check the engine log.' };
}

export function answered<T>(result: EngineResult<T>): T {
  if (!result.ok) throw new EngineError(result);
  return result.data;
}
