# Documentation

This folder is **tracked in git on purpose**. It is the engineering record for Simple Infinite
Storage: what the maintainer asked for, what we decided and why, how the system is meant to
scale, what is still open and what happens next.

It is **not** a code dump. Once code exists, anything readable directly from the code stays
there. What belongs here is what code cannot show: reasons, rejected alternatives, guarantees,
limits, measurements, plans and the history of decisions.

## Status

The project is in its **architecture and planning phase**. There is no Gradle project, Java
source, build or test yet. Roadmap items marked "done (planning baseline)" record work done
before any implementation. The documents were revised after the first design review: the
maintainer accepted a number of decisions and added the dedicated I/O block, Extender block,
configurable copying, record-retention commands, no distance gate and the originality rule.
A second review then fixed I/O input as unconditional insert-only and output as active and
selector-driven by our I/O block only (no readable inventory for other mods), the creative and
survival copying mechanisms, and the loaded-main-only Extender rule. It also asked for a
concrete database data-structure analysis and many-record burst analysis. Everything still
marked Proposed is a recommendation awaiting discussion.

## Contents

| File | What it is for | Read it when |
|---|---|---|
| [`ROADMAP.md`](ROADMAP.md) | Phased plan and live progress tracker. Items have IDs, status and acceptance criteria | Choosing what to do next; before starting a phase |
| [`DECISIONS.md`](DECISIONS.md) | Decision log (ADR-nnn): accepted requirements and proposed technical decisions, with context, consequences and rejected alternatives | Before reopening a settled question; before changing direction |
| [`ARCHITECTURE.md`](ARCHITECTURE.md) | Proposed system shape: main storage block, the dedicated I/O block, Extender structures, data model, persistence and failure behaviour, crafting and record lifecycle | Before designing or reviewing any part of the mod |
| [`STORAGE-ENGINE.md`](STORAGE-ENGINE.md) | Proposed logical database tables, key dictionary, entries, compact in-memory directory, selector access paths, rapid crafting/placing analysis and deletion/garbage collection | Before designing storage, persistence, I/O selectors or benchmarking scale |
| [`PERFORMANCE.md`](PERFORMANCE.md) | Scaling axes, expected cost of each path, memory model, chunk-ban reasoning and the measurement plan. Targets only — no measurements yet | Before adding a hot path or claiming a performance property |
| [`OPEN-QUESTIONS.md`](OPEN-QUESTIONS.md) | Choices waiting for the maintainer, each with a recommended default and alternatives | Before implementing anything a question gates |
| [`REFERENCES.md`](REFERENCES.md) | Upstream mods cloned for study, pinned commits, verified source findings, and what we borrow or deliberately reject | Before citing AE2/RS behaviour or reopening the persistence design |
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
