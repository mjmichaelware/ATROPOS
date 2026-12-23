/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { use } from 'react';
import { SovereignIdeWorkstation } from '@/components/ide/sovereign-ide-workstation';
import { ProjectHeader } from '@/components/project/project-header';

export default function ProjectFilesPage({ params }: { params: Promise<{ id: string }> }) {
  const { id: projectId } = use(params);
  return (
    <div className="space-y-8 p-4 md:p-8">
      <ProjectHeader projectId={projectId} />
      <SovereignIdeWorkstation />
    </div>
  );
}
