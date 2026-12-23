# SpecGraph Foundry 🔥

> **Source documents are not prompts. They are compilable authority.**

**Byte-complete provenance • Research-enriched plans • Independently verifiable handoffs • Mathematically superior architecture**

![SpecGraph Foundry Hero](docs/assets/specgraph-hero.png)
*(Add the generated professional hero banner showing document ingestion → authority graph → execution DAG → verified handoff to ATROPOS)*

SpecGraph Foundry is the **high-fidelity planning and verification substrate** of a new sovereign software development paradigm. It transforms complex, messy source documentation into complete, research-backed, machine-verifiable software blueprints with uncompromising provenance and correctness guarantees.

While other tools treat requirements as vague prompts for AI generation, SpecGraph treats them as **compilable authority** — immutable, addressable, researchable, and independently verifiable.

---

## The Vision: Planning at the Level of Execution

Most software projects fail not because of bad code, but because of **lost context, unverified assumptions, and superficial planning**.

Current approaches either:
- Rely on LLM prompting (high hallucination, no provenance)
- Use lightweight task lists or kanban (no deep research or verification)
- Produce plans that cannot be independently audited

**SpecGraph Foundry solves this at the architectural level.**

It delivers:
- **Byte-complete ingestion** with SHA-256 fingerprints and exact coordinates
- **Atomic requirement extraction** across 16 completeness dimensions
- **Real research evidence engine** with leasing, reliability scoring, and gap matrices
- **Dual-graph architecture**: Authority Graph (cycles allowed for real-world relationships) + Execution DAG (strict ordering for safe implementation)
- **Verified handoff exports** designed for deterministic execution engines like ATROPOS
- **Independent verification gates** that reject empty implementations, self-verification, and source-less requirements

This is not another planning tool. This is **infrastructure for trustworthy, long-horizon software development**.

---

## Mathematical & Architectural Superiority

| Dimension                        | Typical Planning / Agent Tools                  | SpecGraph Foundry                                      | Why It Is Superior |
|----------------------------------|------------------------------------------------|-------------------------------------------------------|--------------------|
| **Provenance**                   | Weak or absent                                 | Byte-complete SHA-256 + exact line/byte addressing    | True auditability from day one |
| **Research Quality**             | LLM guesswork or shallow search                | Evidence-leased tasks with reliability scoring        | Bounded, auditable, non-hallucinated research |
| **Graph Modeling**               | Single graph or none                           | Authority Graph + Execution DAG (cycles vs acyclic)   | Correctly models both relationships and safe ordering |
| **Verification**                 | Post-hoc or self-referential                   | Independent gates + runtime receipt evaluation        | No self-verification theater |
| **Handoff Integrity**            | Ad-hoc or lossy                                | Checksummed, deterministic export bundles             | Safe consumption by execution engines |
| **Scaling & Governance**         | Uncontrolled agent chat or simple workflows    | Policy-controlled routing + explicit paid unlocks     | Cost discipline and intentionality by design |
| **Long-term Maintainability**    | Context loss over time                         | Persistent, queryable authority + research history    | Institutional memory that compounds |

**SpecGraph is mathematically superior in provenance fidelity, research rigor, graph correctness, and verification independence.**

---

## How a document is read

A list of words cannot tell what somebody wants: the same wish can be put in endless ways, and "must" can be in a sentence that wants nothing. So a model does the reading, and code does everything a model cannot be trusted with.

1. **Three blind readings** of every passage: what it must do, as a story, and the furthest reading the exact words still allow.
2. **Two blind judges** hold what the readings found against the original words. Where they part, both look again and must copy the words that decide it. If they still disagree, it becomes a question for the author.
3. **Code** checks that every quoted word is really there, that every line was accounted for, and that every answer stays the one that was given. If something has no usable answer, the reading stops and says so. Nothing is guessed.

The prompts name no product, person or file, so the skill does not lean on any one document. Any model fits:

| Setting | Meaning |
| --- | --- |
| `SPECGRAPH_READER_URL`, `SPECGRAPH_READER_MODEL`, `SPECGRAPH_READER_KEY` | Any address that speaks the common chat format, local or hosted. The key may be left out. |
| `SPECGRAPH_READER_COMMAND` | A command-line model instead. The prompt goes to standard input, or where `{prompt}` stands. |
| `SPECGRAPH_WITNESS_...` | The same settings for the second judge. A different model is better; without one the first is asked again, blind, and the result says so. |
| `SPECGRAPH_READER_AT_ONCE` | How many questions may be open at once. Default 1. |
| `SPECGRAPH_READER_ANSWERS` | Where answers are kept. Default: `answers` beside the database. |

```bash
specgraph read plan.md                                  # what it asks for
specgraph complete plan.md rules.pdf --built ../project # is it all there?
```

`complete` reads what was made with the same two seats and marks each thing that was asked for as found, partly there, missing, made to go against it, or unclear, with the file, the lines and the words that show it. It ends with exit code 3 until everything is found. It works on any folder, this one included. Found means both readers can point at it; whether it runs takes running it.

A program that has models of its own can use `python -m specgraph_foundry.reader`, which hands out the questions and takes back the replies.

## Architecture Overview

```mermaid
flowchart LR
    A[Source Documents<br/>Byte-Complete + SHA-256] --> B[Immutable Ingestion<br/>Exact Coordinates + Deduplication]
    B --> C[Atomic Extraction<br/>16 Completeness Dimensions]
    C --> D[Research Evidence Engine<br/>Leasing + Reliability + Gap Matrix]
    D --> E[Authority Graph<br/>Relationships • Conflicts • Decisions]
    E --> F[Execution DAG Synthesis<br/>Safe Ordering + Readiness Scoring]
    F --> G[Verified Handoff Export<br/>atropos_handoff.json + Checksums]
    G --> H[ATROPOS Execution Engine]
    H --> I[Domain Applications<br/>MusicMakerLM + Future Apps]