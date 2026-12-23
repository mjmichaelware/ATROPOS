/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { EngineSection, EngineTable, when } from '@/components/ui/engine-section';
import { useEngine } from '@/lib/engine/use-engine';
import type { TerritoryAssignment, TerritoryAssignmentsPayload } from '@/lib/workspace/client';

function standing(assignment: TerritoryAssignment): string {
  if (assignment.expired) return 'expired';
  return assignment.readOnly ? 'may read' : 'may write';
}

/** Which agents hold which part of the workspace. An agent that holds nothing may write nothing. */
export function AgentMeshVisualizer() {
  const reading = useEngine<TerritoryAssignmentsPayload>('/v1/territory');
  return (
    <EngineSection
      title="Agents and their territory"
      note="Who may work where in this workspace, as the engine granted it. This covers the whole engine, not one project."
      reading={reading}
      empty={(data) => (data.assignments.length === 0 ? 'No agent holds any territory right now.' : null)}
    >
      {(data) => (
        <EngineTable
          columns={['Agent', 'Role', 'Territory', 'Standing', 'Not allowed', 'Granted', 'Ends']}
          rows={data.assignments.map((assignment) => ({
            key: assignment.id,
            cells: [
              assignment.ownerId,
              assignment.ownerRole,
              <code key="prefix" className="text-xs">{assignment.allowedPrefix || '/'}</code>,
              standing(assignment),
              assignment.deniedPatterns.join(', ') || 'nothing named',
              when(assignment.grantedAt),
              assignment.expiresAt ? when(assignment.expiresAt) : 'no end set',
            ],
          }))}
        />
      )}
    </EngineSection>
  );
}
