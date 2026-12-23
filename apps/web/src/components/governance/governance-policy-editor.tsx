/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { EngineSection, EngineTable } from '@/components/ui/engine-section';
import { useEngine } from '@/lib/engine/use-engine';
import type { AuthorityReport, CascadePayload } from '@/lib/governance/client';

/** The rules in force and the documents they come from. They change by accepted amendments, not on this page. */
export function GovernancePolicyEditor() {
  const authority = useEngine<AuthorityReport>('/v1/authority');
  const cascade = useEngine<CascadePayload>('/v1/cascade');
  return (
    <div className="space-y-8">
      <EngineSection
        title="Authority documents"
        note="Each document is compared with the hash that was recorded for it."
        reading={authority}
        empty={(data) => (data.documents.length === 0 ? 'No authority document is registered.' : null)}
      >
        {(data) => (
          <div className="space-y-3">
            <EngineTable
              columns={['Document', 'State', 'Detail']}
              rows={data.documents.map((document) => ({
                key: document.path,
                cells: [document.path, document.state, document.detail ?? ''],
              }))}
            />
            {data.violations.map((violation) => (
              <p key={`${violation.key}-${violation.heldBy}`} role="alert" className="text-sm text-sg-red-700 dark:text-sg-red-200">
                {violation.key}: {violation.detail}
              </p>
            ))}
          </div>
        )}
      </EngineSection>
      <EngineSection
        title="Rules in force"
        note="Changed by an accepted amendment, never on this page."
        reading={cascade}
        empty={(data) => (data.keys.length === 0 ? 'No rule is registered.' : null)}
      >
        {(data) => (
          <EngineTable
            columns={['Rule', 'Value', 'Set by', 'Can be overruled', 'State']}
            rows={data.keys.map((key) => ({
              key: key.key,
              cells: [key.key, key.value, key.heldBy, key.final ? 'no' : 'yes', key.state],
            }))}
          />
        )}
      </EngineSection>
    </div>
  );
}
