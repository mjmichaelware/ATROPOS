/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { createContext, useContext, useState, useSyncExternalStore, type ReactNode } from 'react';

/**
 * ADD-W-004: Independent Surface Verbosity Channel & Local Disclosure State
 * Section 1.3 mandate: Web reasoning disclosure level is isolated from CLI terminal depth.
 */

export enum DisclosureLevel {
  SIMPLE = 1,
  STANDARD = 2,
  DETAILED = 3,
  INTERNAL = 4,
}

export interface DisclosureField<T> {
  level: DisclosureLevel;
  value: T;
}

export interface WebDisclosureContextValue {
  level: DisclosureLevel;
  setLevel: (level: DisclosureLevel) => void;
  canExpandFurther: boolean;
}

const STORAGE_KEY = 'atropos.disclosure.web';

export function coerceDisclosureLevel(rawStoredValue: unknown): DisclosureLevel {
  if (typeof rawStoredValue === 'number') {
    if (rawStoredValue in DisclosureLevel) {
      return rawStoredValue as DisclosureLevel;
    }
  }
  if (typeof rawStoredValue === 'string') {
    const parsed = parseInt(rawStoredValue, 10);
    if (!isNaN(parsed) && parsed in DisclosureLevel) {
      return parsed as DisclosureLevel;
    }
    const upper = rawStoredValue.toUpperCase();
    if (upper === 'SIMPLE') return DisclosureLevel.SIMPLE;
    if (upper === 'STANDARD') return DisclosureLevel.STANDARD;
    if (upper === 'DETAILED') return DisclosureLevel.DETAILED;
    if (upper === 'INTERNAL') return DisclosureLevel.INTERNAL;
  }
  return DisclosureLevel.STANDARD;
}

export function filterFieldsByLevel<T>(
  fields: DisclosureField<T>[],
  level: DisclosureLevel
): T[] {
  return fields
    .filter((f) => f.level <= level)
    .map((f) => f.value);
}

const UNMOUNTED: WebDisclosureContextValue = {
  level: DisclosureLevel.STANDARD,
  setLevel: () => {},
  canExpandFurther: true,
};

const WebDisclosureContext = createContext<WebDisclosureContextValue | null>(null);

const neverChanges = () => () => {};

function storedLevel(): DisclosureLevel {
  try {
    const stored = localStorage.getItem(STORAGE_KEY);
    return stored ? coerceDisclosureLevel(stored) : DisclosureLevel.STANDARD;
  } catch {
    return DisclosureLevel.STANDARD;
  }
}

export function WebDisclosureProvider({ children }: { children: ReactNode }) {
  const stored = useSyncExternalStore(neverChanges, storedLevel, () => DisclosureLevel.STANDARD);
  const [chosen, setChosen] = useState<DisclosureLevel | null>(null);
  const level = chosen ?? stored;

  const setLevel = (newLevel: DisclosureLevel) => {
    setChosen(newLevel);
    try {
      localStorage.setItem(STORAGE_KEY, String(newLevel));
    } catch {
      // Ignore
    }
  };

  const canExpandFurther = level < DisclosureLevel.INTERNAL;

  return (
    <WebDisclosureContext.Provider value={{ level, setLevel, canExpandFurther }}>
      {children}
    </WebDisclosureContext.Provider>
  );
}

export function useWebDisclosure(): WebDisclosureContextValue {
  return useContext(WebDisclosureContext) ?? UNMOUNTED;
}

export function useOptionalWebDisclosure(): WebDisclosureContextValue | null {
  return useContext(WebDisclosureContext);
}
