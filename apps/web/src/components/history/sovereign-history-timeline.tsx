/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { EngineSection, EngineTable, when } from '@/components/ui/engine-section';
import type { ActivityPayload } from '@/lib/activity/client';
import { useEngine } from '@/lib/engine/use-engine';
import { formatBytes, type EvidenceListPayload } from '@/lib/governance/client';

/** What happened, and the evidence that was stored for it. */
export function SovereignHistoryTimeline() {
  const activity = useEngine<ActivityPayload>('/v1/activity');
  const evidence = useEngine<EvidenceListPayload>('/v1/evidence/list');
  return (
    <div className="space-y-8">
      <EngineSection
        title="What happened"
        note="Newest first, as the engine recorded it."
        reading={activity}
        empty={(data) => (data.events.length === 0 ? 'Nothing has been recorded yet.' : null)}
      >
        {(data) => (
          <EngineTable
            columns={['When', 'Stage', 'What', 'Outcome', 'Detail']}
            rows={[...data.events]
              .sort((a, b) => b.at.localeCompare(a.at))
              .map((event) => ({
                key: event.id,
                cells: [when(event.at), event.stage, event.subject, event.outcome, event.detail],
              }))}
          />
        )}
      </EngineSection>
      <EngineSection
        title="Stored evidence"
        note="Each file is named by the SHA-256 hash of its content, so a changed file no longer matches its name."
        reading={evidence}
        empty={(data) => (data.items.length === 0 ? 'No evidence has been stored yet.' : null)}
      >
        {(data) => (
          <EngineTable
            columns={['Stored', 'Kind', 'Size', 'SHA-256']}
            rows={data.items.map((item) => ({
              key: item.id,
              cells: [
                when(item.createdAt),
                item.kind.toLowerCase().replace(/_/g, ' '),
                formatBytes(item.bytes),
                <code key="hash" className="break-all text-xs">{item.sha256}</code>,
              ],
            }))}
          />
        )}
      </EngineSection>
    </div>
  );
}
