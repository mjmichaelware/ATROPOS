/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { SpecGraphLink } from './specgraph-link';

/** ATOM 19.1: the way from this cockpit to the SpecGraph Foundry website this installation names. */
export function DedicatedSpecGraphPortalLauncher({ projectId }: { projectId?: string }) {
  return (
    <SpecGraphLink
      path={projectId ? `/projects/${encodeURIComponent(projectId)}` : ''}
      className="inline-flex items-center gap-1.5 rounded-md bg-cyan-700 px-3 py-1.5 text-xs font-medium text-white hover:bg-cyan-600"
    >
      Open SpecGraph Foundry ↗
    </SpecGraphLink>
  );
}
