/* SPDX-License-Identifier: AGPL-3.0-only */

/**
 * Territory Optical Focus (ADD-W-006).
 *
 * Desaturates off-territory paths and sharpens in-territory ones.
 * Uses `/v1/territory/check` to determine membership. This is the
 * "territory-as-material" effect from the design system — paths inside
 * the operator's declared scope render sharply; outside paths are
 * visually muted. No color-only signal (§E): the desaturation is
 * accompanied by a text indicator and reduced opacity.
 */

'use client';

import { useEffect, useState } from 'react';
import {
  checkTerritoryMembership,
  listTerritoryAssignments,
  listTerritoryViolations,
  type TerritoryAssignment,
  type TerritoryViolation,
} from '@/lib/workspace/client';

interface TerritoryFocusState {
  inside: boolean;
  loading: boolean;
  path: string;
  /** False when the engine did not say; `inside` is then only how to draw it, not a finding. */
  known: boolean;
}

/**
 * Hook that tracks territory membership for a given path.
 */
export function useTerritoryFocus(path: string): TerritoryFocusState {
  const [answer, setAnswer] = useState<TerritoryFocusState | null>(null);

  useEffect(() => {
    if (!path) return;
    let cancelled = false;
    checkTerritoryMembership(path)
      .then((result) => ({ inside: result.anyAllowed, known: true }))
      // Drawn as inside, so that an engine which does not answer hides no content.
      .catch(() => ({ inside: true, known: false }))
      .then((found) => {
        if (!cancelled) setAnswer({ ...found, loading: false, path });
      });
    return () => {
      cancelled = true;
    };
  }, [path]);

  return answer?.path === path ? answer : { inside: true, loading: path !== '', path, known: false };
}

/**
 * Higher-order component that applies territory focus to a child component.
 * Desaturates the child when the path is outside territory.
 */
interface TerritoryFocusWrapperProps {
  path: string;
  children: React.ReactNode;
  /** Show a small "outside territory" badge when outside. */
  showBadge?: boolean;
}

export function TerritoryFocusWrapper({
  path,
  children,
  showBadge = true,
}: TerritoryFocusWrapperProps) {
  const { inside, loading } = useTerritoryFocus(path);

  return (
    <div
      className={`wb-territory-wrapper ${!inside ? 'wb-outside' : ''} ${loading ? 'wb-loading' : ''}`}
      style={{
        opacity: inside ? 1 : 0.6,
        filter: inside ? 'none' : 'grayscale(100%)',
        transition: 'opacity 200ms ease, filter 200ms ease',
      }}
      data-territory={inside ? 'inside' : 'outside'}
    >
      {children}
      {showBadge && !inside && !loading && (
        <span className="wb-territory-badge" aria-label="Outside declared territory">
          Outside territory
        </span>
      )}
    </div>
  );
}

/**
 * Hook for getting all territory assignments and violations.
 */
export function useTerritoryAssignments() {
  const [assignments, setAssignments] = useState<TerritoryAssignment[]>([]);
  const [violations, setViolations] = useState<TerritoryViolation[]>([]);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let cancelled = false;
    void (async () => {
      try {
        const [assignmentsResult, violationsResult] = await Promise.all([
          listTerritoryAssignments(),
          listTerritoryViolations(),
        ]);
        if (cancelled) return;
        setAssignments(assignmentsResult.assignments);
        setViolations(violationsResult.violations);
      } catch {
        // Silently fail; territory is advisory
      } finally {
        if (!cancelled) setLoading(false);
      }
    })();
    return () => {
      cancelled = true;
    };
  }, []);

  return { assignments, violations, loading };
}

/**
 * Component that renders a territory status indicator for a path.
 */
interface TerritoryIndicatorProps {
  path: string;
  /** Show as inline badge instead of tooltip. */
  inline?: boolean;
}

export function TerritoryIndicator({ path, inline = false }: TerritoryIndicatorProps) {
  const { inside, loading, known } = useTerritoryFocus(path);

  if (loading) {
    return inline ? (
      <span className="wb-territory-indicator wb-loading" aria-busy="true">
        Checking…
      </span>
    ) : null;
  }

  const indicator = (
    <span
      className={`wb-territory-indicator ${inside ? 'wb-inside' : 'wb-outside'}`}
      data-territory={inside ? 'inside' : 'outside'}
    >
      {!known ? '?' : inside ? '✓' : '✗'}
    </span>
  );

  if (inline) return indicator;

  return (
    <span className="wb-territory-tooltip" data-path={path}>
      {indicator}
      <span className="wb-territory-tooltip-content">
        {!known ? 'The engine did not say' : inside ? 'Inside declared territory' : 'Outside declared territory'}
      </span>
    </span>
  );
}
