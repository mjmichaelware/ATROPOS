/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { EngineFault } from '@/components/ui/engine-section';
import { useEngine } from '@/lib/engine/use-engine';
import { coolingCount, healthyCount, sortByQuotaWeight, stateOf, type QuotaPayload } from '@/lib/quota/client';

/** ADD-W-007: which providers can answer right now, from the engine's own ledger. */
export function QuotaChips() {
  const { data, failure } = useEngine<QuotaPayload>('/v1/quota');
  if (failure) return <EngineFault failure={failure} />;
  if (!data) return null;

  return (
    <div className="wb-quota-chips" role="status" aria-label="Provider quota summary">
      <div className="wb-quota-summary">
        <span className="wb-quota-healthy">✓ {healthyCount(data)} ready</span>
        <span className="wb-quota-cooling">⏳ {coolingCount(data)} cooling down</span>
        <span className="wb-quota-total">Σ {data.providers.length} known</span>
      </div>
      <ul className="wb-quota-list" aria-label="Provider quota details">
        {sortByQuotaWeight(data.providers).map((provider) => (
          <li
            key={provider.id}
            className="wb-quota-chip"
            title={`Requests: ${provider.usedRequests} · Tokens: ${provider.usedTokens}`}
          >
            <span className={`wb-quota-chip-state wb-quota-state-${stateOf(provider).replace(/ /g, '-')}`}>
              {provider.id} · {stateOf(provider)}
            </span>
            <span className="wb-quota-chip-mode">{provider.billingClass.toLowerCase()}</span>
          </li>
        ))}
      </ul>
    </div>
  );
}
