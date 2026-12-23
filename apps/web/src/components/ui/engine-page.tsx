/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import type { ReactNode } from 'react';
import { EngineSixAnswers } from '@/components/answers/engine-six-answers';

/** A page whose heading says what it is for and whose six answers come from the engine. */
export function EnginePage({ title, note, children }: { title: string; note: string; children: ReactNode }) {
  return (
    <div className="mx-auto max-w-7xl space-y-8 p-4 md:p-8">
      <header className="space-y-1">
        <h1 className="text-2xl font-semibold text-sg-neutral-900 dark:text-sg-neutral-50">{title}</h1>
        <p className="text-sg-neutral-600 dark:text-sg-neutral-400">{note}</p>
      </header>
      <EngineSixAnswers />
      {children}
    </div>
  );
}
