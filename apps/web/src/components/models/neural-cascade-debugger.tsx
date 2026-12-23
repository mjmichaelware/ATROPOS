/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { EngineSection, when } from '@/components/ui/engine-section';
import { useEngine } from '@/lib/engine/use-engine';
import { sortByQuotaWeight, stateOf, type QuotaPayload, type QuotaProvider } from '@/lib/quota/client';

/** Why a provider cannot be asked right now, or null when it can. */
export function whyNotAsked(provider: QuotaProvider): string | null {
  if (!provider.configured) return 'no key is connected';
  if (provider.paidLocked) return 'it costs money, and paid use is locked';
  if (stateOf(provider) === 'ready') return null;
  const until = provider.cooldownUntilEpochMs ? ` until ${when(provider.cooldownUntilEpochMs)}` : '';
  return `the ledger says it is ${stateOf(provider)}${until}`;
}

/** The providers a request could go to, and what stops the others. */
export function NeuralCascadeDebugger() {
  const reading = useEngine<QuotaPayload>('/v1/quota');
  return (
    <EngineSection
      title="Who can answer now"
      note="Lowest quota weight first. The engine makes the final choice for each request."
      reading={reading}
      empty={(data) => (data.providers.length === 0 ? 'No provider is known to this engine yet.' : null)}
    >
      {(data) => (
        <ul className="space-y-2">
          {sortByQuotaWeight(data.providers).map((provider) => {
            const reason = whyNotAsked(provider);
            return (
              <li key={provider.id} className="rounded-lg border border-sg-neutral-200 p-3 text-sm dark:border-sg-neutral-800">
                <span className="font-semibold text-sg-neutral-900 dark:text-sg-neutral-50">{provider.id}</span>{' '}
                <span className="text-sg-neutral-600 dark:text-sg-neutral-400">
                  {reason ? `✗ skipped: ${reason}` : `✓ can be asked (${provider.billingClass.toLowerCase()})`}
                </span>
              </li>
            );
          })}
        </ul>
      )}
    </EngineSection>
  );
}
