/* SPDX-License-Identifier: AGPL-3.0-only */
/** ATOM M5.1: the opening of the public page. It claims nothing that has not been measured. */

'use client';

import Link from 'next/link';
import { ArrowRight, Zap } from 'lucide-react';
import { SpecGraphLink } from '@/components/dev-tools/specgraph-link';

export function VercelMarketingFunnelHero() {
  return (
    <div className="vercel-marketing-funnel-hero flex flex-col items-center text-center px-4 py-12 max-w-5xl mx-auto">
      {/* Top Banner */}
      <div className="inline-flex items-center gap-2 px-3 py-1 mb-6 text-xs font-mono font-medium rounded-full bg-emerald-500/10 text-emerald-400 border border-emerald-500/20">
        <Zap className="w-3.5 h-3.5" />
        <span>Sovereign AI Workstation & Data Center Engine</span>
      </div>

      <h1 className="text-4xl md:text-6xl font-extrabold tracking-tight text-white mb-4">
        Autonomous Software Engineering. <br />
        <span className="text-emerald-400">Checked before it counts as done.</span>
      </h1>

      <p className="text-lg text-sg-neutral-400 max-w-2xl mb-8">
        Atropos unifies SpecGraph Foundry planning, Tree-Sitter AST navigation,
        and deterministic compiler verification into a self-repairing standalone workstation.
      </p>

      {/* CTA Buttons */}
      <div className="flex flex-wrap items-center justify-center gap-4 mb-16">
        <Link
          href="/auth/sign-in"
          className="inline-flex items-center gap-2 px-6 py-3 rounded-lg bg-emerald-500 hover:bg-emerald-400 text-black font-semibold transition-colors"
        >
          <span>Launch Cloud Console</span>
          <ArrowRight className="w-4 h-4" />
        </Link>
        <SpecGraphLink className="inline-flex items-center gap-2 rounded-lg border border-sg-neutral-700 bg-sg-neutral-900 px-6 py-3 font-medium text-white transition-colors hover:bg-sg-neutral-800">
          Explore SpecGraph Foundry ↗
        </SpecGraphLink>
      </div>
    </div>
  );
}
