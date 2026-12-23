/* SPDX-License-Identifier: AGPL-3.0-only */
import { AgentMeshVisualizer } from '@/components/agents/agent-mesh-visualizer';
import { GlobalSection } from '@/components/workspace/global-section';

export default function AgentsPage() {
  return (
    <GlobalSection title="Agents" description="The agents at work, and the territory each holds." segment="agents">
      <AgentMeshVisualizer />
    </GlobalSection>
  );
}
