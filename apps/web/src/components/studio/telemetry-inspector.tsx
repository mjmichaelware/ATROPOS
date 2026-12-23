/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { EngineSection, EngineTable, when } from '@/components/ui/engine-section';
import { useEngine } from '@/lib/engine/use-engine';

interface EventsPayload {
  readonly count: number;
  readonly events: ReadonlyArray<{ cursor: number; type: string; timestamp: string; detail: string }>;
}

/** The events this engine has raised since it started, newest first. */
export function TelemetryInspector() {
  const reading = useEngine<EventsPayload>('/v1/events', 3000);
  return (
    <div className="flex-1 overflow-auto p-6">
      <EngineSection
        title="Engine events"
        note="Kept while the engine runs, and read again every three seconds."
        reading={reading}
        empty={(data) => (data.events.length === 0 ? 'The engine has raised no event since it started.' : null)}
      >
        {(data) => (
          <EngineTable
            columns={['When', 'Event', 'Detail']}
            rows={[...data.events]
              .sort((a, b) => b.cursor - a.cursor)
              .map((event) => ({
                key: String(event.cursor),
                cells: [when(event.timestamp), event.type.replace(/_/g, ' '), event.detail],
              }))}
          />
        )}
      </EngineSection>
    </div>
  );
}
