/* SPDX-License-Identifier: AGPL-3.0-only */

/** What the engine knows, in the shapes this surface's cards and lists use. */

import { readPendingApprovals } from '@/lib/approvals/client';
import { engine, type EngineProject, type EngineProjectsPayload } from '@/lib/engine/client';
import type { QueueEntry } from '@/lib/work-queue/client';
import { answered, EngineError } from './client';
import type { CanonicalStatus, Notification, Project, WorkItem } from './types';

const TERMS: readonly CanonicalStatus[] = [
  'idle', 'planning', 'waiting', 'working', 'review-required', 'blocked', 'completed', 'failed', 'cancelled',
];

const QUEUE_STATUS: Readonly<Record<string, CanonicalStatus>> = {
  QUEUED: 'waiting',
  RETRY_WAIT: 'waiting',
  LEASED: 'working',
  RUNNING: 'working',
  COMPLETED: 'completed',
  FAILED: 'failed',
  REFUSED: 'blocked',
  CANCELLED: 'cancelled',
  CORRUPT: 'failed',
};

const TITLE_LENGTH = 120;

/** A state this surface has no word for is one a person must look at; it is never shown as fine. */
export function statusOf(term: string): CanonicalStatus {
  return TERMS.find((known) => known === term) ?? 'review-required';
}

export function projectOf(project: EngineProject): Project {
  return {
    id: project.id,
    name: project.name,
    description: project.objective,
    status: statusOf(project.status),
    completionIsVerifiable: project.completionIsVerifiable,
  };
}

/** The projects, or the fault that kept them from being read: an unreadable registry is not an empty one. */
export function projectsOf(payload: EngineProjectsPayload): Project[] {
  if (!payload.readable) {
    throw new EngineError({
      detail: 'The engine could not read its project registry.',
      remedy: 'Run /project list in the terminal to see why.',
    });
  }
  return payload.projects.map(projectOf);
}

export function workItemOf(entry: QueueEntry): WorkItem {
  const firstLine = entry.task.split('\n', 1)[0].trim();
  const title = firstLine.length > TITLE_LENGTH ? `${firstLine.slice(0, TITLE_LENGTH)}…` : firstLine;
  const evidence = entry.evidence
    ? [{ id: entry.evidence, type: 'reference' as const, title: entry.evidence, timestamp: entry.updatedAt }]
    : undefined;
  return {
    id: entry.id,
    title,
    description: entry.failureReason || (title === entry.task ? undefined : entry.task),
    status: QUEUE_STATUS[entry.state.toUpperCase()] ?? 'review-required',
    created_at: entry.createdAt,
    updated_at: entry.updatedAt,
    evidence,
    six_answers: {
      objective: entry.task,
      currentOperation: `${entry.checkpoint.toLowerCase().replace(/_/g, ' ')}, attempt ${entry.attempts} of ${entry.maxAttempts}`,
      reasoning: entry.failureReason || undefined,
      evidence,
    },
  };
}

export const projectOperations = {
  async list(): Promise<Project[]> {
    return projectsOf(answered(await engine.projects()));
  },
};

export const notificationOperations = {
  /** What waits for a person. The engine keeps no other notifications. */
  async list(): Promise<Notification[]> {
    return answered(await readPendingApprovals()).map((approval) => ({
      id: approval.id,
      type: 'approval',
      title: `${approval.operation} needs your decision`,
      message: `${approval.actor}: ${approval.reason}`,
      timestamp: approval.requestedAt,
      read: false,
      action_url: '/work',
      action_label: 'Decide',
    }));
  },
};
