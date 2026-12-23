/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { useCallback, useEffect, useState } from 'react';
import { readEngine, type EngineFailure } from '@/lib/engine/client';

export interface EngineReading<T> {
  data: T | null;
  failure: EngineFailure | null;
  loading: boolean;
  reload: () => void;
}

/** Reads one engine address, again every `everyMs` when given. An answer to another address is never shown as this one's. */
export function useEngine<T>(path: string, everyMs = 0): EngineReading<T> {
  const [answer, setAnswer] = useState<{ path: string; data: T | null; failure: EngineFailure | null } | null>(null);
  const [turn, setTurn] = useState(0);
  const reload = useCallback(() => setTurn((value) => value + 1), []);

  useEffect(() => {
    let cancelled = false;
    const read = async () => {
      const result = await readEngine<T>(path);
      if (cancelled) return;
      setAnswer(result.ok ? { path, data: result.data, failure: null } : { path, data: null, failure: result });
    };
    void read();
    const timer = everyMs > 0 ? setInterval(() => void read(), everyMs) : undefined;
    return () => {
      cancelled = true;
      if (timer) clearInterval(timer);
    };
  }, [path, everyMs, turn]);

  const current = answer?.path === path ? answer : null;
  return { data: current?.data ?? null, failure: current?.failure ?? null, loading: current === null, reload };
}
