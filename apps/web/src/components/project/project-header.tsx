/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { EngineSixAnswers } from '@/components/answers/engine-six-answers';
import { CompletionChip, UnverifiedClaim } from '@/components/ui/completion-chip';
import { EngineFault } from '@/components/ui/engine-section';
import { StatusBadge } from '@/components/ui/status-badge';
import { engineFailureOf } from '@/lib/api-atropos/client';
import { useProject } from '@/lib/api-atropos/hooks';

/** Which project this is and where it stands, as the engine's registry has it. */
export function ProjectHeader({ projectId }: { projectId: string }) {
  const { data: project, loading, error } = useProject(projectId);
  return (
    <header className="space-y-4 border-b border-sg-neutral-200 pb-6 dark:border-sg-neutral-800">
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div>
          <h1 className="text-2xl font-semibold text-sg-neutral-900 dark:text-sg-neutral-50">{project?.name ?? projectId}</h1>
          {project?.description && (
            <p className="text-sm text-sg-neutral-600 dark:text-sg-neutral-400">{project.description}</p>
          )}
        </div>
        {project && (
          <span className="flex items-center gap-2">
            <StatusBadge status={project.status} />
            {project.completionIsVerifiable ? <CompletionChip term="verified" /> : <UnverifiedClaim />}
          </span>
        )}
      </div>
      {loading && <p className="text-sm text-sg-neutral-600 dark:text-sg-neutral-400">Reading the project…</p>}
      {error && <EngineFault failure={engineFailureOf(error)} />}
      <EngineSixAnswers />
    </header>
  );
}
