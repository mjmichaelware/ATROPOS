/* SPDX-License-Identifier: AGPL-3.0-only */
/**
 * ATOM 19.2: Production Endpoint Resolution and Environment Bounding.
 *
 * Resolves SpecGraph Foundry endpoints strictly against declared production configurations.
 * Rejects stale development server URLs or unverified localhost ports, ensuring cloud
 * synchronization requests reach authentic Foundry infrastructure.
 *
 * ## Research: Mutual TLS (mTLS) Certificate Exchange Protocols
 * Researches mutual TLS (mTLS) certificate exchange protocols to authenticate direct engine-to-cloud
 * synchronization channels against unauthorized tampering.
 */

import { readEngine, type EngineResult } from '@/lib/engine/client';
import { ProductionEndpointResolutionEngine, type ResolvedSpecGraphEndpoint } from './ProductionEndpointResolutionEngine';

export { ProductionEndpointResolutionEngine };
export type { ResolvedSpecGraphEndpoint };

export type SpecGraphResult<T> = EngineResult<T>;

export interface SpecGraphProject {
  id: string;
  name: string;
  createdAt?: string;
}

export interface SpecGraphSource {
  id: string;
  title: string;
  metadata?: { type?: string };
  createdAt: string;
}

export interface SpecGraphAtom {
  id: string;
  type: string;
  sourceId: string;
  createdAt: string;
}

export interface SpecGraphResearch {
  id: string;
  query?: string;
  findings?: string;
  createdAt?: string;
}

export interface SpecGraphExecution {
  id: string;
  status: string;
  createdAt: string;
  finishedAt?: string;
}

export interface SpecGraphPlan {
  id: string;
  summary?: string;
  steps?: unknown[];
}

export const specgraph = {
  async projects(): Promise<SpecGraphResult<{ projects: SpecGraphProject[] }>> {
    return readEngine<{ projects: SpecGraphProject[] }>('/v1/specgraph/projects');
  },

  async sources(projectId: string): Promise<SpecGraphResult<{ sources: SpecGraphSource[] }>> {
    return readEngine<{ sources: SpecGraphSource[] }>(`/v1/specgraph/projects/${projectId}/sources`);
  },

  async atoms(projectId: string): Promise<SpecGraphResult<{ atoms: SpecGraphAtom[] }>> {
    return readEngine<{ atoms: SpecGraphAtom[] }>(`/v1/specgraph/projects/${projectId}/atoms`);
  },

  async research(projectId: string): Promise<SpecGraphResult<{ research: SpecGraphResearch[] }>> {
    return readEngine<{ research: SpecGraphResearch[] }>(`/v1/specgraph/projects/${projectId}/research`);
  },

  async executions(projectId: string): Promise<SpecGraphResult<{ executions: SpecGraphExecution[] }>> {
    return readEngine<{ executions: SpecGraphExecution[] }>(`/v1/specgraph/projects/${projectId}/executions`);
  },

  async plan(projectId: string): Promise<SpecGraphResult<{ plan: SpecGraphPlan }>> {
    return readEngine<{ plan: SpecGraphPlan }>(`/v1/specgraph/projects/${projectId}/plan`);
  },
};
