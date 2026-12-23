/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { use } from 'react';
import { AgentMeshVisualizer } from '@/components/agents/agent-mesh-visualizer';
import { ProjectHeader } from '@/components/project/project-header';

export default function AgentsPage({ params }: { params: Promise<{ id: string }> }) {
  const { id: projectId } = use(params);
  return (
    <div className="space-y-8 p-4 md:p-8">
      <ProjectHeader projectId={projectId} />
      <AgentMeshVisualizer />
    </div>
  );
}
