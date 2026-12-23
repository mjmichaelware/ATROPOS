/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { useSyncExternalStore, type ReactNode } from 'react';
import { specGraphWebUrl } from '@/lib/specgraph/web-address';

const never = () => () => {};

export function useSpecGraphWebUrl(): string | null {
  return useSyncExternalStore(never, specGraphWebUrl, () => null);
}

/** A link to this installation's SpecGraph Foundry; nothing at all when none is set. */
export function SpecGraphLink({ path = '', className, children }: { path?: string; className?: string; children: ReactNode }) {
  const address = useSpecGraphWebUrl();
  if (!address) return null;
  return (
    <a href={`${address}${path}`} target="_blank" rel="noopener noreferrer" className={className}>
      {children}
    </a>
  );
}
