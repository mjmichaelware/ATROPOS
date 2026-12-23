/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { use } from 'react';
import { BridgeApprovalList } from '@/components/approvals/bridge-approval-list';
import { ProjectHeader } from '@/components/project/project-header';
import { InterruptControls } from '@/components/work-queue/interrupt-controls';
import { QueueBoard } from '@/components/work-queue/queue-board';

export default function WorkPage({ params }: { params: Promise<{ id: string }> }) {
  const { id: projectId } = use(params);
  return (
    <div className="space-y-8 p-4 md:p-8">
      <ProjectHeader projectId={projectId} />
      <BridgeApprovalList />
      <QueueBoard />
      <InterruptControls />
    </div>
  );
}
