/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import Link from 'next/link';
import { SpecGraphLink, useSpecGraphWebUrl } from '@/components/dev-tools/specgraph-link';
import { globalRoutes } from '@/components/navigation/routes';

/** Where SpecGraph runs for this installation. It compiles on its own server, so nothing about a compile is shown here. */
export function SpecGraphLiveBridge() {
  const address = useSpecGraphWebUrl();
  return (
    <div className="flex-1 space-y-4 overflow-auto p-6 text-sm text-slate-300">
      <h2 className="text-lg font-semibold text-white">SpecGraph Foundry</h2>
      <p>SpecGraph turns documents into a checked plan. It runs as its own service, apart from this engine.</p>
      {address ? (
        <SpecGraphLink className="inline-block rounded-lg border border-slate-600 px-3 py-2 text-white hover:bg-slate-800">
          Open {address} ↗
        </SpecGraphLink>
      ) : (
        <p>No SpecGraph website is set for this installation. You can name one under Settings.</p>
      )}
      <p>
        <Link href={globalRoutes.specGraph} className="underline underline-offset-4">
          Show the SpecGraph projects this site can reach
        </Link>
      </p>
    </div>
  );
}
