/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { InterruptControls } from '@/components/work-queue/interrupt-controls';
import { QueueBoard } from '@/components/work-queue/queue-board';

/** Work the engine carries out by itself, and the controls that stop it. */
export function AutonomousWorkflowComposer() {
  return (
    <div className="space-y-8">
      <QueueBoard />
      <InterruptControls />
    </div>
  );
}
