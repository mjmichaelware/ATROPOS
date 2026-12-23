/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { useMemo } from 'react';
import type { EngineProjectsPayload } from '@/lib/engine/client';
import { useEngine } from '@/lib/engine/use-engine';
import { EngineError } from './client';
import { projectsOf } from './operations';
import type { Project } from './types';

interface Reading<T> {
  data: T | null;
  loading: boolean;
  error: Error | null;
}

export function useProjects(): Reading<Project[]> {
  const { data, failure, loading } = useEngine<EngineProjectsPayload>('/v1/projects');
  return useMemo(() => {
    if (failure) return { data: null, loading, error: new EngineError(failure) };
    if (!data) return { data: null, loading, error: null };
    try {
      return { data: projectsOf(data), loading, error: null };
    } catch (error) {
      return { data: null, loading, error: error instanceof Error ? error : new Error(String(error)) };
    }
  }, [data, failure, loading]);
}

export function useProject(id: string): Reading<Project> {
  const { data, loading, error } = useProjects();
  return useMemo(() => {
    const project = data?.find((candidate) => candidate.id === id) ?? null;
    if (!data || project) return { data: project, loading, error };
    const unknown = new EngineError({
      detail: `The engine has no project '${id}'.`,
      remedy: 'Open Projects to see the ones it has.',
    });
    return { data: null, loading, error: unknown };
  }, [data, loading, error, id]);
}
