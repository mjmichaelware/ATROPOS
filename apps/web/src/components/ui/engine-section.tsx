/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import type { ReactNode } from 'react';
import type { EngineFailure } from '@/lib/engine/client';
import type { EngineReading } from '@/lib/engine/use-engine';

/** Why nothing can be shown, and what to do about it. */
export function EngineFault({ failure }: { failure: Pick<EngineFailure, 'detail' | 'remedy'> }) {
  return (
    <div
      role="status"
      className="space-y-1 rounded-lg border border-sg-amber-300 bg-sg-amber-50 p-4 text-sm text-sg-amber-900 dark:border-sg-amber-900 dark:bg-sg-amber-900/20 dark:text-sg-amber-100"
    >
      <p className="font-semibold">{failure.detail}</p>
      <p>{failure.remedy}</p>
    </div>
  );
}

/** A titled part of a page that shows one engine reading: still reading, refused, empty, or the answer. */
export function EngineSection<T>({
  title,
  note,
  reading,
  empty,
  actions,
  always,
  children,
}: {
  title: string;
  note?: string;
  reading: EngineReading<T>;
  /** What to say when the answer holds nothing; null when it holds something. */
  empty: (data: T) => string | null;
  actions?: ReactNode;
  /** Shown whatever the engine answered. */
  always?: ReactNode;
  children: (data: T) => ReactNode;
}) {
  const nothing = reading.data ? empty(reading.data) : null;
  return (
    <section aria-label={title} className="space-y-3">
      <header className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h2 className="text-xl font-semibold text-sg-neutral-900 dark:text-sg-neutral-50">{title}</h2>
          {note && <p className="text-sm text-sg-neutral-600 dark:text-sg-neutral-400">{note}</p>}
        </div>
        <div className="flex items-center gap-2">
          {actions}
          <PlainButton onClick={reading.reload}>Read again</PlainButton>
        </div>
      </header>
      {reading.loading && <p className="text-sm text-sg-neutral-600 dark:text-sg-neutral-400">Reading the engine…</p>}
      {reading.failure && <EngineFault failure={reading.failure} />}
      {nothing && <p className="text-sm text-sg-neutral-600 dark:text-sg-neutral-400">{nothing}</p>}
      {reading.data && !nothing && children(reading.data)}
      {always}
    </section>
  );
}

export function PlainButton({
  onClick,
  disabled,
  children,
}: {
  onClick: () => void;
  disabled?: boolean;
  children: ReactNode;
}) {
  return (
    <button
      type="button"
      onClick={onClick}
      disabled={disabled}
      className="rounded-lg border border-sg-neutral-300 px-3 py-1.5 text-xs font-medium text-sg-neutral-800 hover:bg-sg-neutral-100 disabled:opacity-50 dark:border-sg-neutral-700 dark:text-sg-neutral-200 dark:hover:bg-sg-neutral-800"
    >
      {children}
    </button>
  );
}

/** A table that scrolls sideways inside itself on a phone. Every row's first cell is its key. */
export function EngineTable({ columns, rows }: { columns: readonly string[]; rows: ReadonlyArray<{ key: string; cells: ReactNode[] }> }) {
  return (
    <div className="overflow-x-auto rounded-lg border border-sg-neutral-200 dark:border-sg-neutral-800">
      <table className="w-full text-left text-sm">
        <thead className="text-xs uppercase tracking-wide text-sg-neutral-600 dark:text-sg-neutral-400">
          <tr>
            {columns.map((column) => (
              <th key={column} scope="col" className="whitespace-nowrap px-3 py-2 font-medium">
                {column}
              </th>
            ))}
          </tr>
        </thead>
        <tbody className="text-sg-neutral-900 dark:text-sg-neutral-100">
          {rows.map((row) => (
            <tr key={row.key} className="border-t border-sg-neutral-200 align-top dark:border-sg-neutral-800">
              {row.cells.map((cell, index) => (
                <td key={columns[index]} className="px-3 py-2">
                  {cell}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/** A time as the reader's own clock shows it; a missing one is said, not guessed. */
export function when(value: string | number | null | undefined): string {
  if (value === null || value === undefined || value === '') return 'not recorded';
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? 'not recorded' : date.toLocaleString();
}
