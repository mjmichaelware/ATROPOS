/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { EngineSection } from '@/components/ui/engine-section';
import { engineBaseUrl, saveEngineAddress } from '@/lib/engine/address';
import { useEngine } from '@/lib/engine/use-engine';
import { AddressSetting } from './address-setting';

/** Which engine this browser talks to, and whether it answers. */
export function EngineConnection() {
  const health = useEngine<{ ok: boolean; engine: string }>('/v1/health');
  return (
    <EngineSection title="Engine" reading={health} empty={() => null} always={
      <AddressSetting
        id="engine-address"
        label="Engine address"
        note="The engine only answers pages opened on its own device. Change this if yours uses another port."
        current={engineBaseUrl}
        save={saveEngineAddress}
        onSaved={health.reload}
      />
    }>
      {(data) => <p className="text-sm text-sg-neutral-900 dark:text-sg-neutral-50">✓ {data.engine} answers.</p>}
    </EngineSection>
  );
}
