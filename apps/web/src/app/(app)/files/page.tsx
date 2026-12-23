/* SPDX-License-Identifier: AGPL-3.0-only */
import { ExportPanel } from '@/components/export/export-panel';
import { SovereignIdeWorkstation } from '@/components/ide/sovereign-ide-workstation';
import { GlobalSection } from '@/components/workspace/global-section';

export default function FilesPage() {
  return (
    <GlobalSection title="Files" description="The files of the workspace this engine runs in, and what it exported." segment="files">
      <SovereignIdeWorkstation />
      <ExportPanel />
    </GlobalSection>
  );
}
