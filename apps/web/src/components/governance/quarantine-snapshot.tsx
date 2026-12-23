/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { EngineFault, EngineTable, when } from '@/components/ui/engine-section';
import { useEngine } from '@/lib/engine/use-engine';
import type { QuarantinePayload } from '@/lib/governance/client';

/** What the engine set aside, and what it is still watching after a change. */
export function QuarantineSnapshot() {
  const { data, failure } = useEngine<QuarantinePayload>('/v1/quarantine');
  if (failure) return <EngineFault failure={failure} />;
  if (!data) return <p className="text-sm text-sg-neutral-600 dark:text-sg-neutral-400">Reading quarantine…</p>;
  if (data.items.length === 0 && data.observation.length === 0) {
    return (
      <p className="text-sm text-sg-neutral-600 dark:text-sg-neutral-400">Nothing is in quarantine or under observation.</p>
    );
  }
  return (
    <div className="space-y-4">
      {data.items.length > 0 && (
        <EngineTable
          columns={['Set aside', 'Why', 'State', 'Since']}
          rows={data.items.map((item) => ({ key: item.id, cells: [item.title, item.summary, item.state, when(item.createdAt)] }))}
        />
      )}
      {data.observation.length > 0 && (
        <EngineTable
          columns={['Under observation', 'Since', 'For']}
          rows={data.observation.map((watch) => ({
            key: watch.subsystem,
            cells: [watch.subsystem, when(watch.startedAt), `${Math.round(watch.durationSeconds / 60)} min`],
          }))}
        />
      )}
    </div>
  );
}
