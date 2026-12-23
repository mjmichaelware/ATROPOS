/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { EngineSection } from '@/components/ui/engine-section';
import { useEngine } from '@/lib/engine/use-engine';
import { sortByQuotaWeight, type QuotaPayload } from '@/lib/quota/client';
import { ProviderTable } from './provider-table';

/** The providers side by side, on the work they really did here. */
export function ModelArenaComparator() {
  const reading = useEngine<QuotaPayload>('/v1/quota');
  return (
    <EngineSection
      title="How each provider has done"
      note="Measured on this engine's own requests. Nothing here is a published benchmark."
      reading={reading}
      empty={(data) => (data.providers.length === 0 ? 'No provider is known to this engine yet.' : null)}
    >
      {(data) => <ProviderTable providers={sortByQuotaWeight(data.providers)} />}
    </EngineSection>
  );
}
