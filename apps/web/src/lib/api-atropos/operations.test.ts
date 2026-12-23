/* SPDX-License-Identifier: AGPL-3.0-only */
import { describe, expect, it } from 'vitest';
import type { QueueEntry } from '@/lib/work-queue/client';
import { engineFailureOf } from './client';
import { projectsOf, statusOf, workItemOf } from './operations';

const entry = (over: Partial<QueueEntry> = {}): QueueEntry => ({
  id: 'q-1',
  task: 'Write the parser',
  state: 'QUEUED',
  checkpoint: 'CONTEXT_READY',
  attempts: 1,
  maxAttempts: 3,
  terminal: false,
  failureReason: '',
  evidence: '',
  createdAt: '2026-01-02T00:00:00Z',
  updatedAt: '2026-01-02T00:01:00Z',
  ...over,
});

describe('engine records as cards', () => {
  it('says how an entry ended and why', () => {
    const item = workItemOf(entry({ state: 'REFUSED', failureReason: 'outside its territory' }));
    expect(item.status).toBe('blocked');
    expect(item.description).toBe('outside its territory');
    expect(item.six_answers?.currentOperation).toBe('context ready, attempt 1 of 3');
  });

  it('links evidence only when the engine has some, so an unproven completion stays visible', () => {
    expect(workItemOf(entry({ state: 'COMPLETED' })).evidence).toBeUndefined();
    expect(workItemOf(entry({ state: 'COMPLETED', evidence: 'run.md' })).evidence?.[0].title).toBe('run.md');
  });

  it('never shows a state it does not know as fine', () => {
    expect(statusOf('working')).toBe('working');
    expect(statusOf('something-new')).toBe('review-required');
    expect(workItemOf(entry({ state: 'SOMETHING_NEW' })).status).toBe('review-required');
  });

  it('reports an unreadable registry as a fault, not as no projects', () => {
    expect(projectsOf({ ok: true, readable: true, projects: [] })).toEqual([]);
    let trouble = null;
    try {
      projectsOf({ ok: true, readable: false, projects: [] });
    } catch (error) {
      trouble = engineFailureOf(error as Error);
    }
    expect(trouble?.detail).toContain('could not read');
  });
});
