/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { useState } from 'react';
import { EngineFault, PlainButton } from '@/components/ui/engine-section';
import type { EngineFailure } from '@/lib/engine/client';
import { MESSAGE_LIMIT } from '@/lib/sessions/client';

/** Where a message is written. What was typed stays until the engine has taken it. */
export function MessageComposer({ send }: { send: (text: string) => Promise<EngineFailure | null> }) {
  const [text, setText] = useState('');
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<EngineFailure | null>(null);

  async function submit() {
    if (!text.trim() || busy) return;
    setBusy(true);
    setFailure(null);
    const refused = await send(text.trim());
    setBusy(false);
    setFailure(refused);
    if (!refused) setText('');
  }

  return (
    <form
      className="space-y-2"
      onSubmit={(event) => {
        event.preventDefault();
        void submit();
      }}
    >
      <label htmlFor="message" className="sr-only">
        Message to the engine
      </label>
      <textarea
        id="message"
        rows={3}
        maxLength={MESSAGE_LIMIT}
        value={text}
        placeholder="Write to the engine"
        onChange={(event) => setText(event.target.value)}
        className="w-full rounded-lg border border-sg-neutral-300 bg-transparent p-3 text-sm text-sg-neutral-900 dark:border-sg-neutral-700 dark:text-sg-neutral-50"
      />
      <PlainButton onClick={() => void submit()} disabled={busy || !text.trim()}>
        {busy ? 'Waiting for the engine…' : 'Send'}
      </PlainButton>
      {failure && <EngineFault failure={failure} />}
    </form>
  );
}
