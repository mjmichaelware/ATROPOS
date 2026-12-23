/* SPDX-License-Identifier: AGPL-3.0-only */
'use client';

import { ModelArenaComparator } from '@/components/models/model-arena-comparator';
import { NeuralCascadeDebugger } from '@/components/models/neural-cascade-debugger';
import { EnginePage } from '@/components/ui/engine-page';

export default function ModelsPage() {
  return (
    <EnginePage title="Models and providers" note="Which providers can answer now, and how each has done on this engine.">
      <NeuralCascadeDebugger />
      <ModelArenaComparator />
    </EnginePage>
  );
}
