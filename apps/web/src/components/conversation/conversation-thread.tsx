/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { EngineSection, when } from '@/components/ui/engine-section';
import { useEngine } from '@/lib/engine/use-engine';
import { messagesPath, sendMessage, type TurnsPayload } from '@/lib/sessions/client';
import { MessageComposer } from './message-composer';

/** One conversation as the engine keeps it. Read again every five seconds, because work it started reports back here. */
export function ConversationThread({ sessionId, title }: { sessionId: string; title: string }) {
  const reading = useEngine<TurnsPayload>(messagesPath(sessionId), 5000);

  async function send(text: string) {
    const result = await sendMessage(sessionId, text);
    reading.reload();
    return result.ok ? null : result;
  }

  return (
    <div className="space-y-4">
      <EngineSection
        title={title}
        reading={reading}
        empty={(data) => (data.turns.length === 0 ? 'Nothing has been said here yet.' : null)}
      >
        {(data) => (
          <ol className="space-y-3">
            {data.turns.map((turn) => (
              <li key={turn.id} className="rounded-lg border border-sg-neutral-200 p-3 text-sm dark:border-sg-neutral-800">
                <p className="text-xs text-sg-neutral-600 dark:text-sg-neutral-400">
                  {turn.author === 'operator' ? 'You' : 'Engine'} · {when(turn.at)}
                </p>
                <p className="whitespace-pre-wrap break-words text-sg-neutral-900 dark:text-sg-neutral-50">{turn.text}</p>
              </li>
            ))}
          </ol>
        )}
      </EngineSection>
      <MessageComposer send={send} />
    </div>
  );
}
