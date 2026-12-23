/* SPDX-License-Identifier: AGPL-3.0-only */

import { readEngine, type EngineResult } from '@/lib/engine/client';

/** One provider's ledger row, as `GET /v1/quota` sends it. Null means the provider never said. */
export interface QuotaProvider {
  readonly id: string;
  readonly billingClass: 'FREE' | 'PAID';
  readonly quotaWeight: number;
  readonly state: string;
  readonly configured: boolean;
  readonly verified: boolean;
  readonly usedRequests: number;
  readonly usedTokens: number;
  readonly remainingRequests: number | null;
  readonly remainingTokens: number | null;
  readonly resetAtEpochMs: number | null;
  readonly cooldownUntilEpochMs: number | null;
  readonly latencyMsAvg: number | null;
  readonly successScore: number;
  readonly verifiedPredicateCount: number;
  readonly costPerVerifiedPredicateTokens: number | null;
  readonly lastErrorClass: string | null;
  readonly paidLocked: boolean;
}

export interface QuotaPayload {
  readonly readable: boolean;
  readonly providers: readonly QuotaProvider[];
}

export type QuotaResult = EngineResult<QuotaPayload>;

export const quota = {
  read: (): Promise<QuotaResult> => readEngine<QuotaPayload>('/v1/quota'),
};

/** The engine's spelling is upper case; every surface compares and shows it in lower case. */
export function stateOf(provider: { readonly state: string }): string {
  return provider.state.toLowerCase().replace(/_/g, ' ');
}

export function healthyCount(payload: { providers: readonly { state: string }[] }): number {
  return payload.providers.filter((provider) => stateOf(provider) === 'ready').length;
}

export function coolingCount(payload: { providers: readonly { state: string }[] }): number {
  return payload.providers.filter((provider) => stateOf(provider) === 'cooldown').length;
}

export function sortByQuotaWeight<T extends { quotaWeight: number; id: string }>(providers: readonly T[]): T[] {
  return [...providers].sort((a, b) => a.quotaWeight - b.quotaWeight || a.id.localeCompare(b.id));
}
