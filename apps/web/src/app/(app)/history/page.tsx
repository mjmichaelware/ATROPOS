/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { SovereignHistoryTimeline } from '@/components/history/sovereign-history-timeline';
import { EnginePage } from '@/components/ui/engine-page';

export default function HistoryPage() {
  return (
    <EnginePage title="History" note="What the engine recorded, and the evidence it kept.">
      <SovereignHistoryTimeline />
    </EnginePage>
  );
}
