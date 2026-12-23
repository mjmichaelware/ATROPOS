/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { EngineTable, when } from '@/components/ui/engine-section';
import { type QuotaProvider } from '@/lib/quota/client';

const count = (value: number | null, unit = '') => (value === null ? 'not measured' : `${value.toLocaleString()}${unit}`);

/** What the ledger recorded about each provider's own work. An unmeasured value is said, never estimated. */
export function ProviderTable({ providers }: { providers: readonly QuotaProvider[] }) {
  return (
    <EngineTable
      columns={['Provider', 'Cost', 'Average answer time', 'Success', 'Requests', 'Tokens', 'Verified results', 'Tokens per verified result', 'Last error', 'Resets']}
      rows={providers.map((provider) => ({
        key: provider.id,
        cells: [
          provider.id,
          provider.paidLocked ? 'paid, locked' : provider.billingClass.toLowerCase(),
          count(provider.latencyMsAvg, ' ms'),
          provider.usedRequests === 0 ? 'not measured' : `${Math.round(provider.successScore * 100)}%`,
          count(provider.usedRequests),
          count(provider.usedTokens),
          count(provider.verifiedPredicateCount),
          count(provider.costPerVerifiedPredicateTokens),
          provider.lastErrorClass ?? 'none',
          when(provider.resetAtEpochMs),
        ],
      }))}
    />
  );
}
