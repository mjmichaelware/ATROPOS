/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { useEffect, useRef, useState } from 'react';
import { subscribeActivity, type ActivityEvent } from '@/lib/events/client';

const KEPT = 200;

type Connection = 'connecting' | 'live' | 'closed';

/**
 * The bottom output panel (F-WEB-006): the engine's own event stream, newest last. Logs only.
 * There is no shell here.
 */
export function LogPanel() {
  const [events, setEvents] = useState<ActivityEvent[]>([]);
  const [failure, setFailure] = useState<string | null>(null);
  const [open, setOpen] = useState(true);
  const [connection, setConnection] = useState<Connection>('connecting');
  const scrollRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    if (!open) return;
    const stop = new AbortController();
    void (async () => {
      try {
        for await (const received of subscribeActivity(stop.signal)) {
          if (stop.signal.aborted) return;
          setEvents(received.slice(-KEPT));
          setConnection('live');
          setFailure(null);
        }
      } catch {
        if (!stop.signal.aborted) setFailure('The engine did not answer with its events. Check that it is running.');
      }
      if (!stop.signal.aborted) setConnection('closed');
    })();
    return () => stop.abort();
  }, [open]);

  // Keep the newest event visible, the way a terminal tail does.
  useEffect(() => {
    const node = scrollRef.current;
    if (node && open) node.scrollTop = node.scrollHeight;
  }, [events, open]);

  return (
    <div className="wb-logpanel" data-testid="log-panel">
      <div className="wb-logpanel-header">
        <span className="wb-logpanel-title">Output</span>
        <span className="wb-logpanel-connection">
          {connection === 'live' && <span className="wb-stream-live" aria-hidden="true" />}
          {connection === 'live' && ' Live'}
          {connection === 'closed' && ' Closed'}
        </span>
        <button
          type="button"
          aria-expanded={open}
          aria-label={open ? 'Collapse output panel' : 'Expand output panel'}
          className="wb-logpanel-toggle"
          onClick={() => setOpen((value) => !value)}
        >
          {open ? '▾' : '▸'}
        </button>
      </div>
      {open && (
        <div ref={scrollRef} className="wb-logpanel-body" role="log" aria-live="polite">
          {failure !== null ? (
            <p className="wb-log-fault">{failure}</p>
          ) : events.length === 0 ? (
            <p className="wb-log-empty">No pipeline activity yet.</p>
          ) : (
            events.map((event) => (
              <p key={event.id} className="wb-log-line">
                <span className="wb-log-time">{new Date(event.at).toLocaleTimeString()}</span>{' '}
                <span className="wb-log-stage">{event.stage}</span>{' '}
                <span className="wb-log-outcome">{event.outcome}</span>{' '}
                <span className="wb-log-detail">{event.detail}</span>
              </p>
            ))
          )}
        </div>
      )}
    </div>
  );
}
