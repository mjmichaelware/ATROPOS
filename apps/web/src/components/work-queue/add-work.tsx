/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { useState } from 'react';
import { EngineFault, PlainButton } from '@/components/ui/engine-section';
import type { EngineFailure } from '@/lib/engine/client';
import { enqueueWork } from '@/lib/work-queue/client';

/** Puts one piece of work, in the operator's own words, on the engine's queue. */
export function AddWork({ onAdded }: { onAdded: () => void }) {
  const [task, setTask] = useState('');
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<Pick<EngineFailure, 'detail' | 'remedy'> | null>(null);

  async function add() {
    setBusy(true);
    setFailure(null);
    const result = await enqueueWork(task);
    setBusy(false);
    if (!result.ok) return setFailure(result);
    if (!result.data.ok) {
      return setFailure({ detail: 'The engine did not add this work.', remedy: result.data.failure ?? result.data.output });
    }
    setTask('');
    onAdded();
  }

  return (
    <form
      className="space-y-2"
      onSubmit={(event) => {
        event.preventDefault();
        if (task.trim() && !busy) void add();
      }}
    >
      <label htmlFor="new-work" className="block text-sm font-medium text-sg-neutral-900 dark:text-sg-neutral-50">
        What should be done?
      </label>
      <textarea
        id="new-work"
        rows={3}
        value={task}
        onChange={(event) => setTask(event.target.value)}
        className="w-full rounded-lg border border-sg-neutral-300 bg-transparent p-3 text-sm text-sg-neutral-900 dark:border-sg-neutral-700 dark:text-sg-neutral-50"
      />
      <PlainButton onClick={() => void add()} disabled={busy || !task.trim()}>
        {busy ? 'Adding…' : 'Add to the queue'}
      </PlainButton>
      {failure && <EngineFault failure={failure} />}
    </form>
  );
}
