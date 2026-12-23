/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { useState } from 'react';
import { WorkItemCard } from '@/components/atropos/work-item-card';
import { EngineFault, EngineSection, PlainButton } from '@/components/ui/engine-section';
import { workItemOf } from '@/lib/api-atropos/operations';
import type { EngineFailure } from '@/lib/engine/client';
import { useEngine } from '@/lib/engine/use-engine';
import { cancelWork, runWork, type QueueEntry, type QueuePayload } from '@/lib/work-queue/client';
import { AddWork } from './add-work';

const LANES: ReadonlyArray<{ title: string; states: readonly string[] }> = [
  { title: 'Waiting', states: ['QUEUED', 'RETRY_WAIT'] },
  { title: 'Running', states: ['LEASED', 'RUNNING'] },
  { title: 'Finished', states: ['COMPLETED'] },
  { title: 'Stopped', states: ['FAILED', 'REFUSED', 'CANCELLED', 'CORRUPT'] },
];

/** The engine's queue: what waits, what runs, and how each entry ended. */
export function QueueBoard() {
  const reading = useEngine<QueuePayload>('/v1/queue?limit=40', 5000);
  const [busy, setBusy] = useState<string | null>(null);
  const [failure, setFailure] = useState<EngineFailure | null>(null);
  const [note, setNote] = useState<string | null>(null);

  async function run(entry: QueueEntry) {
    setBusy(entry.id);
    setFailure(null);
    setNote(null);
    const result = await runWork(entry.id);
    setBusy(null);
    if (result.ok) setNote(result.data.message);
    else setFailure(result);
    reading.reload();
  }

  async function cancel(entry: QueueEntry) {
    setBusy(entry.id);
    setFailure(null);
    const result = await cancelWork(entry.id);
    setBusy(null);
    if (!result.ok) setFailure({ ...result, ok: false });
    reading.reload();
  }

  return (
    <div className="space-y-6">
      <AddWork onAdded={reading.reload} />
      {failure && <EngineFault failure={failure} />}
      {note && <p role="status" className="text-sm text-sg-neutral-700 dark:text-sg-neutral-300">{note}</p>}
      <EngineSection
        title="The queue"
        note="One queue for the whole engine. It is read again every five seconds."
        reading={reading}
        empty={(data) => (data.entries.length === 0 ? 'No work is queued. Add some above.' : null)}
      >
        {(data) => (
          <div className="grid gap-4 md:grid-cols-2 xl:grid-cols-4">
            {LANES.map((lane) => {
              const entries = data.entries.filter((entry) => lane.states.includes(entry.state.toUpperCase()));
              return (
                <section key={lane.title} aria-label={lane.title} className="space-y-3">
                  <h3 className="text-sm font-semibold text-sg-neutral-900 dark:text-sg-neutral-50">
                    {lane.title} ({entries.length})
                  </h3>
                  {entries.map((entry) => (
                    <div key={entry.id} className="space-y-2">
                      <WorkItemCard item={workItemOf(entry)} />
                      {!entry.terminal && (
                        <div className="flex gap-2">
                          {lane.title === 'Waiting' && (
                            <PlainButton onClick={() => void run(entry)} disabled={busy !== null}>
                              {busy === entry.id ? 'Working…' : 'Run now'}
                            </PlainButton>
                          )}
                          <PlainButton onClick={() => void cancel(entry)} disabled={busy === entry.id && lane.title !== 'Waiting'}>
                            Cancel
                          </PlainButton>
                        </div>
                      )}
                    </div>
                  ))}
                </section>
              );
            })}
          </div>
        )}
      </EngineSection>
    </div>
  );
}
