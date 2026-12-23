/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { useState } from 'react';
import { EngineSection, PlainButton } from '@/components/ui/engine-section';
import { useEngine } from '@/lib/engine/use-engine';
import { mostRecentFirst, openSession, sendMessage, type BridgeSession } from '@/lib/sessions/client';
import { ConversationThread } from './conversation-thread';
import { MessageComposer } from './message-composer';

/** Stands for the conversation that is about to be started. */
const NEW = 'new';

/** The engine's conversations: pick one, or start one by writing. */
export function SovereignConversationWorkstation() {
  const reading = useEngine<{ count: number; sessions: BridgeSession[] }>('/v1/sessions');
  const [chosen, setChosen] = useState<string | null>(null);
  const sessions = mostRecentFirst(reading.data?.sessions ?? []);
  const active = chosen === null ? sessions[0] : sessions.find((session) => session.id === chosen);

  async function start(text: string) {
    const opened = await openSession(text);
    if (!opened.ok) return opened;
    const sent = await sendMessage(opened.data.session.id, text);
    setChosen(opened.data.session.id);
    reading.reload();
    return sent.ok ? null : sent;
  }

  return (
    <div className="grid gap-6 lg:grid-cols-[18rem_1fr]">
      <EngineSection
        title="Conversations"
        reading={reading}
        empty={(data) => (data.sessions.length === 0 ? 'None yet. Write below to start one.' : null)}
        actions={<PlainButton onClick={() => setChosen(NEW)}>New</PlainButton>}
      >
        {() => (
          <ul className="space-y-2">
            {sessions.map((session) => (
              <li key={session.id}>
                <button
                  type="button"
                  aria-current={session.id === active?.id}
                  onClick={() => setChosen(session.id)}
                  className="w-full rounded-lg border border-sg-neutral-200 p-3 text-left text-sm text-sg-neutral-900 aria-[current=true]:border-sg-neutral-500 dark:border-sg-neutral-800 dark:text-sg-neutral-50"
                >
                  <span className="block font-medium">{session.title || 'Untitled'}</span>
                  <span className="text-xs text-sg-neutral-600 dark:text-sg-neutral-400">
                    {session.turnCount} {session.turnCount === 1 ? 'turn' : 'turns'}
                  </span>
                </button>
              </li>
            ))}
          </ul>
        )}
      </EngineSection>
      {active ? (
        <ConversationThread key={active.id} sessionId={active.id} title={active.title || 'Untitled'} />
      ) : (
        !reading.failure && !reading.loading && <MessageComposer send={start} />
      )}
    </div>
  );
}
