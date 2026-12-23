/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { useEffect, useRef } from 'react';
import { useAppContext } from '@/lib/contexts/app-context';
import { notificationOperations } from './operations';

const EVERY_MS = 5000;

/** Announces each waiting decision once. An engine that does not answer is reported by the pages that read it. */
export function useLiveNotifications(enabled = true) {
  const { addNotification } = useAppContext();
  const announced = useRef(new Set<string>());

  useEffect(() => {
    if (!enabled) return;
    let cancelled = false;

    const poll = async () => {
      const notifications = await notificationOperations.list().catch(() => []);
      if (cancelled) return;
      for (const { id, type, title, message, action_url, action_label } of notifications) {
        if (announced.current.has(id)) continue;
        announced.current.add(id);
        addNotification({ type, title, message, action_url, action_label });
      }
    };

    void poll();
    const interval = setInterval(() => void poll(), EVERY_MS);
    return () => {
      cancelled = true;
      clearInterval(interval);
    };
  }, [enabled, addNotification]);
}
