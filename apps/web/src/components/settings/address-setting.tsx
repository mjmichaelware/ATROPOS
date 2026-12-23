/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { useState, useSyncExternalStore } from 'react';
import { PlainButton } from '@/components/ui/engine-section';

const never = () => () => {};
const unknown = () => '';

/** One web address kept in this browser. Emptying it goes back to the one the site was built with. */
export function AddressSetting({
  id,
  label,
  note,
  current,
  save,
  onSaved,
}: {
  id: string;
  label: string;
  note: string;
  current: () => string;
  save: (value: string) => boolean;
  onSaved?: () => void;
}) {
  const kept = useSyncExternalStore(never, current, unknown);
  const [typed, setTyped] = useState<string | null>(null);
  const [outcome, setOutcome] = useState<string | null>(null);

  function keep() {
    if (!save(typed ?? '')) {
      setOutcome('Not saved. It must be a web address like http://127.0.0.1:4317, without a name or password in it.');
      return;
    }
    setTyped(null);
    setOutcome('Saved in this browser.');
    onSaved?.();
  }

  return (
    <div className="space-y-2">
      <label htmlFor={id} className="block text-sm font-medium text-sg-neutral-900 dark:text-sg-neutral-50">
        {label}
      </label>
      <input
        id={id}
        type="url"
        value={typed ?? kept}
        onChange={(event) => setTyped(event.target.value)}
        className="w-full rounded-lg border border-sg-neutral-300 bg-transparent px-3 py-2 text-sm text-sg-neutral-900 dark:border-sg-neutral-700 dark:text-sg-neutral-50"
      />
      <p className="text-sm text-sg-neutral-600 dark:text-sg-neutral-400">{note}</p>
      <PlainButton onClick={keep} disabled={typed === null}>
        Save
      </PlainButton>
      {outcome && <p role="status" className="text-sm text-sg-neutral-700 dark:text-sg-neutral-300">{outcome}</p>}
    </div>
  );
}
