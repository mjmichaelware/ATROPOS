/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { EditorTabs } from '@/components/workbench/editor-tabs';
import { FileExplorer } from '@/components/workbench/file-explorer';
import { useWorkbenchTabs, WorkbenchTabsProvider } from '@/lib/contexts/workbench-tabs-context';

/** The workspace's real files: the engine lists, reads and writes them, and refuses what is out of territory. */
export function SovereignIdeWorkstation() {
  return (
    <WorkbenchTabsProvider>
      <Files />
    </WorkbenchTabsProvider>
  );
}

function Files() {
  const { store, open } = useWorkbenchTabs();
  return (
    <div className="grid gap-4 lg:grid-cols-[20rem_1fr]">
      <FileExplorer onOpen={open} />
      {store.tabs.length > 0 ? (
        <EditorTabs />
      ) : (
        <p className="text-sm text-sg-neutral-600 dark:text-sg-neutral-400">Open a file to read or change it.</p>
      )}
    </div>
  );
}
