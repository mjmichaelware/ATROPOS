# SpecGraph Foundry

Source documents are not prompts. They are compilable authority.

SpecGraph Foundry turns a pile of technical writing into two graphs: an Authority Graph that preserves real relationships (cycles allowed) and an Execution DAG that enforces safe order (no cycles). Every requirement is extracted, fingerprinted, researched, and handed off with a checksum. Nothing is assumed. Nothing is lost.

It was built inside ATROPOS so the engine could stop guessing what a document actually asked for. The documents stay the source of truth. The graphs make them executable.

![SpecGraph Foundry](assets/specgraph-hero.jpg)

## What it does

- Byte-complete ingestion with SHA-256 fingerprints and exact coordinates
- Atomic extraction across completeness dimensions
- Research evidence engine that scores reliability and surfaces gaps
- Dual graph: Authority Graph (cycles for real-world relationships) + Execution DAG (strict ordering)
- Verified handoff exports with checksums
- Independent verification gates so the system cannot grade its own homework

## Why it exists

Long documents contradict themselves. Models average the contradictions and call it synthesis. SpecGraph Foundry refuses that. It keeps the cycles where they belong (relationships, dependencies, policies) and forces a clean directed path where execution needs one.

## Status

Discontinued with ATROPOS (December 2026). The code remains. Security and functionality issues will not be addressed. Apache-2.0.

## Quick look

```
documents → Authority Graph (cycles) → Execution DAG (acyclic) → verified handoff
```

If you only look at one thing in the ATROPOS tree, look here.
