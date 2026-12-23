/* SPDX-License-Identifier: AGPL-3.0-only */
import { BridgeApprovalList } from '@/components/approvals/bridge-approval-list';
import { CheckpointRail } from '@/components/checkpoint/checkpoint-rail';
import { InterruptControls } from '@/components/work-queue/interrupt-controls';
import { QueueBoard } from '@/components/work-queue/queue-board';
import { GlobalSection } from '@/components/workspace/global-section';

export default function WorkPage() {
  return (
    <GlobalSection title="Work" description="What the engine is doing, what waits, and what needs you." segment="work">
      {/* HOE-C04: the checkpoint is a product object, and Resume is its
          primary action. It sits above the fold on Work because that is where
          an operator returns to continue. */}
      <CheckpointRail />
      <BridgeApprovalList />
      <QueueBoard />
      <InterruptControls />
    </GlobalSection>
  );
}
