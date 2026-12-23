/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { AutonomousWorkflowComposer } from '@/components/automation/autonomous-workflow-composer';
import { EnginePage } from '@/components/ui/engine-page';

export default function AutomationPage() {
  return (
    <EnginePage title="Automation" note="Work the engine carries out on its own, one entry at a time.">
      <AutonomousWorkflowComposer />
    </EnginePage>
  );
}
