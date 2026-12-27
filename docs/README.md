# Documentation

This folder is **tracked in git on purpose**. It is the engineering record for Simple Infinite
Storage: what the maintainer asked for, what we decided and why, how the system is meant to
scale, what is still open and what happens next.

It is **not** a code dump. Once code exists, anything readable directly from the code stays
there. What belongs here is what code cannot show: reasons, rejected alternatives, guarantees,
limits, measurements, plans and the history of decisions.

## Status

**Implemented, under verification and hardening (2026-12).** The NeoForge 1.21.1 project,
storage engine, compact terminal with a real vanilla crafting grid, commands/copying, I/O port
with built-in selectors, and Extender structure logic exist under `src/`. Unit and
embedded-server integration tests pass (87 tests); the release jar bundles SQLite, started a
real installed NeoForge server on Windows, the earlier terminal pass was exercised in the
graphical Prism client, and the new compact real-crafting UI was observed rendering there
(ADR-026/027). Shaped recipes are tag-driven (ADR-025). Twenty-one of 42
roadmap items are checked; unchecked items are not claimed delivered. Open items in
[`OPEN-QUESTIONS.md`](OPEN-QUESTIONS.md) include Q-18 (measured directory memory above the
planning target), Q-19 (Linux/WSL real-jar run and real pipe mod), Q-20 (third-party
slot-interaction mod runtime); Q-21 art direction is resolved and implemented. I/O settings v4
adds whole-port output frequency in ticks alongside output speed (ADR-031). Start reading progress and acceptance evidence in
[`ROADMAP.md`](ROADMAP.md), then measured results in [`PERFORMANCE.md`](PERFORMANCE.md).
Mod release versioning is single-sourced from `mod_version` in `gradle.properties`; the build
checks the jar filename, manifest and embedded NeoForge metadata for agreement (ADR-034).
The main storage block and valid Extenders directly expose a standard item inventory while
the record is at or below `automation.maxSearchableTypes` (default 10000; `-1` disables).
At the ceiling existing types remain accessible but a new type is refused; above it the
direct inventory closes until the count returns. The dedicated I/O block is independent of
that limit: its passive input, bounded fair search output and exact output all continue above
it (ADR-039, superseding ADR-035's I/O pause rule).
ADR-040 adds a volatile bounded read projection for that direct inventory so post-restart
display scans see decoded representative stacks synchronously; visible counts saturate at
the `IItemHandler` int ceiling while extraction stays one normal stack per call. SQLite
remains the sole durable authority and the engine's measured 4096-key hot cache is unchanged.
ADR-041 adds a client-only zero-slot discovery probe so Jade requests the real server-side
inventory for main blocks and valid Extenders; the Create Stock Ticker reads in live testing
without an observed 64-per-slot cap. The maintainer has since confirmed Jade reads both main
blocks and Extenders.
ADR-042 adds an empty marker block entity to Extenders so Create's Packager discovery filter
accepts them; it stores no record, items, or saved state and adds no per-block storage load.
ADR-043 makes open terminals follow external I/O changes by revision-driven push: compact
amount-only keyed patches at most once per server tick for stable windows, and one bounded
coalesced full query for membership or amount-sort changes. ADR-044 closes I/O conservation
edge cases: refused refunds wait in a service-level retry queue that pauses new output, and
partial foreign inserts that throw or return malformed remainders are reconciled from target
counts before refunding.
ADR-046 trims SQLite JDBC's bundled native libraries to seven desktop platforms, reducing the
release jar from about 12.78 MB to about 5.05 MB while keeping the SQLite driver, metadata and
database format unchanged; the allowlist is overridable with `-PsqliteNativePlatforms`.
Optional terminal crafting recipe transfer now supports the mainstream NeoForge 1.21.1 recipe
viewers JEI, EMI and REI through their official compile-only APIs; none is bundled or required
(ADR-036). The release version is `1.21.1-0.2.0`.
ADR-037 adds the original 512x512 opaque mod icon (flat blue-green ground, pixelated main
block, cream foreground infinity mark) referenced by NeoForge `logoFile` metadata.
ADR-038 licenses the project under MIT; the licence text ships with the release artifact and
the NeoForge metadata reads `MIT`.

## Contents

| File | What it is for | Read it when |
|---|---|---|
| [`ROADMAP.md`](ROADMAP.md) | Phased plan and live progress tracker. Items have IDs, status and acceptance criteria | Choosing what to do next; before starting a phase |
| [`DECISIONS.md`](DECISIONS.md) | Decision log (ADR-nnn): accepted requirements and proposed technical decisions, with context, consequences and rejected alternatives | Before reopening a settled question; before changing direction |
| [`ARCHITECTURE.md`](ARCHITECTURE.md) | Proposed system shape: main storage block, the dedicated I/O block, Extender structures, data model, persistence and failure behaviour, crafting and record lifecycle | Before designing or reviewing any part of the mod |
| [`STORAGE-ENGINE.md`](STORAGE-ENGINE.md) | Proposed logical database tables, key dictionary, entries, compact in-memory directory, selector access paths, rapid crafting/placing analysis and deletion/garbage collection | Before designing storage, persistence, I/O selectors or benchmarking scale |
| [`PERFORMANCE.md`](PERFORMANCE.md) | Scaling axes, expected cost of each path, memory model, chunk-ban reasoning and measured engine results with budgets/limits | Before adding a hot path or claiming a performance property |
| [`OPEN-QUESTIONS.md`](OPEN-QUESTIONS.md) | Resolved planning-question index plus newly discovered open engineering gaps Q-18 to Q-21 | Before reopening a design choice or claiming the memory/verification/art gaps are closed |
| [`REFERENCES.md`](REFERENCES.md) | Upstream mods cloned for study, pinned commits, verified source findings, and what we borrow or deliberately reject | Before citing AE2/RS behaviour or reopening the persistence design |
| [`OPERATIONS.md`](OPERATIONS.md) | Administrator facts: config defaults, database backup/restore, commands/permissions, I/O selector schema, tick budgets, supported scale and known limits | Before operating, backing up or auditing a save |
| [`../AGENTS.md`](../AGENTS.md) | Conventions for contributors and agents: how to communicate with the maintainer, evidence rules, requirements and documentation duties | Before touching anything |

## What belongs where

- **A requirement from the maintainer** → `AGENTS.md` (requirements list) and, when it has
  consequences, an Accepted entry in `DECISIONS.md`.
- **A choice made with reasons** → a new `ADR-nnn` entry in `DECISIONS.md`. Proposed choices
  become Accepted only after the maintainer agrees or a spike provides the evidence.
- **A plan, phase or task** → `ROADMAP.md`, with a status line and acceptance criteria.
- **A choice still open** → `OPEN-QUESTIONS.md`, with a recommendation. Once settled, the
  question points to the deciding ADR.
- **A performance target, cost model or measurement** → `PERFORMANCE.md`.
- **What an upstream mod actually does** → `REFERENCES.md` with file path, line and pinned
  commit. Put conclusions there, not in memory.

Do **not** put in `docs/`: Java or JSON snippets, class-by-class designs, API signatures,
generated output, whole logs or benchmark dumps. Small factual line references in
`REFERENCES.md` are evidence, not a design dump. Code comments carry low-level *how* and *why*;
docs carry the project-level record.

## How to keep it honest

1. Tick roadmap items only when their acceptance actually passes; flip the status and update
   dashboard counts in the same commit as the work.
2. Never delete an item or a superseded decision. Mark it done, won't do with a reason, or
   superseded by a new ADR.
3. Correct factual errors in place and note the correction; do not silently rewrite history to
   look as if the wrong version never existed.
4. After editing a long file, check the tail and the counts. A stale anchor truncated a
   roadmap in the maintainer's other mod; that is the failure this rule exists to prevent.
5. The repository-root `README.md` is the maintainer's public storefront and is never created
   or edited by agents.
