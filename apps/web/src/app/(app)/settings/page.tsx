/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import Link from 'next/link';
import { NeuralCascadeDebugger } from '@/components/models/neural-cascade-debugger';
import { globalRoutes } from '@/components/navigation/routes';
import { AddressSetting } from '@/components/settings/address-setting';
import { EngineConnection } from '@/components/settings/engine-connection';
import { SystemPanel } from '@/components/settings/system-panel';
import { useSessionState } from '@/lib/contexts/session-state-context';
import { saveSpecGraphWebUrl, specGraphWebUrl } from '@/lib/specgraph/web-address';

/** What this browser may set for itself. Keys and rules belong to the engine and are only shown here. */
export default function SettingsPage() {
  const { session, setDeveloperTools } = useSessionState();
  return (
    <div className="mx-auto max-w-4xl space-y-10 p-4 md:p-8">
      <header className="space-y-1">
        <h1 className="text-2xl font-semibold text-sg-neutral-900 dark:text-sg-neutral-50">Settings</h1>
        <p className="text-sg-neutral-600 dark:text-sg-neutral-400">
          Addresses are kept in this browser. Keys and rules are kept by the engine.
        </p>
      </header>

      <EngineConnection />

      <section aria-label="Providers" className="space-y-3">
        <NeuralCascadeDebugger />
        <p className="text-sm text-sg-neutral-600 dark:text-sg-neutral-400">
          Add or change a key in the terminal, with <code>/providers connect</code>. A key is never typed into a web page.
        </p>
      </section>

      <section aria-label="Rules" className="space-y-1 text-sm text-sg-neutral-600 dark:text-sg-neutral-400">
        <h2 className="text-xl font-semibold text-sg-neutral-900 dark:text-sg-neutral-50">Rules</h2>
        <p>
          The rules in force are shown under{' '}
          <Link href={globalRoutes.governance} className="underline underline-offset-4">Governance</Link>. A web page cannot
          change them.
        </p>
      </section>

      <section aria-label="SpecGraph" className="space-y-3">
        <h2 className="text-xl font-semibold text-sg-neutral-900 dark:text-sg-neutral-50">SpecGraph</h2>
        <AddressSetting
          id="specgraph-address"
          label="SpecGraph website"
          note="Used for the links to SpecGraph. Leave it empty when you have none."
          current={() => specGraphWebUrl() ?? ''}
          save={saveSpecGraphWebUrl}
        />
      </section>

      <section aria-label="Developer Tools" className="space-y-3">
        <h2 className="text-xl font-semibold text-sg-neutral-900 dark:text-sg-neutral-50">Developer Tools</h2>
        <label className="flex items-center gap-3 text-sm text-sg-neutral-900 dark:text-sg-neutral-50">
          <input
            type="checkbox"
            checked={session.developerToolsEnabled}
            onChange={(event) => setDeveloperTools(event.target.checked)}
          />
          Show Developer Tools in the menu
        </label>
      </section>

      <SystemPanel />
    </div>
  );
}
