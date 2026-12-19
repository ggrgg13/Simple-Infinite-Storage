# AGENTS.md

Guidance for contributors and automated coding agents working in this repository.
Read this before touching anything. The project is currently in its **architecture and
planning phase** — there is no Gradle project or Java source yet.

## What this project is

**Simple Infinite Storage** is a planned NeoForge mod for **Minecraft 1.21.1**. It adds a
storage block that stores an unlimited number of items (and an unlimited number of distinct
item types) and offers a crafting-table function. Automation reaches a storage only through a
dedicated **I/O block**; an **Extender block** can later extend one storage structure so it can
be interacted with and accept I/O blocks like the main block. Those two blocks are delivered
only after the main block works and is verified. The working names are:

| Thing | Value |
|---|---|
| Display name | Simple Infinite Storage |
| Mod id | `simple_infinite_storage` (NeoForge ids use underscores, not spaces or hyphens) |
| Java package | `com.ggrgg.simpleinfinistorage` (proposed with the scaffold) |
| Repository | `Simple-Infinite-Storage/`, a sibling of the shared `_references/` folder |

The block is crafted from eight chests in a ring around one crafting table.

The maintainer's requirements come from an architecture discussion whose answers are recorded
in [`docs/DECISIONS.md`](docs/DECISIONS.md) and [`docs/OPEN-QUESTIONS.md`](docs/OPEN-QUESTIONS.md).
When a requirement below and an older proposed decision disagree, the requirement wins and the
decision is updated in the same change.

What the mod must do, and the reasoning behind the planned design, live in [`docs/`](docs/README.md).
Read [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) and [`docs/DECISIONS.md`](docs/DECISIONS.md)
before proposing or changing anything technical.

## Working with me

### Correct me — do not accommodate me

If I state something factually wrong — a misunderstanding of how this code works, how an API
behaves, why a bug happens, what a version supports — **stop and say so**. Do not quietly
build on top of an incorrect premise, and do not implement a workaround for a problem that
does not exist.

- State plainly what I got wrong and what the actual behaviour is.
- Back the correction with evidence: a file and line, a decompiled signature, a log, a test
  result, an upstream commit. "I checked, and it's the other way round" is fine; "it depends"
  without a follow-up is not.
- If you are **not** sure I am wrong, say that too, and describe how to find out. A wrong
  correction is worse than an unexamined assumption — when it matters, verify before asserting.
- If the wrong premise is already in this repository's docs or comments, fix the doc as part
  of the same change, so the error is not inherited again.

This applies equally when the "me" in the sentence is a written assumption in `docs/`.

One correction is already on record: I describe AE2 as keeping its items in a database
outside the world. AE2 actually serialises storage-cell contents into the cell **item's**
data components; Refined Storage 2 keeps them in world-scoped `SavedData`. Neither is a true
external database. Our requirement is deliberately stronger than both, and the evidence is in
[`docs/REFERENCES.md`](docs/REFERENCES.md).

### How to communicate with me

- **Reply in Simplified Chinese.** Documents, code, comments and commit messages are written
  in English, matching my other mod repositories. Keep identifiers and technical terms in
  English inside Chinese prose.
- Be direct and concise. State what was done, the evidence for it, and what is still open.
  No filler, no flattery, no claiming something is finished when it is only planned.
- **Label what a statement is:** a requirement from me, a verified fact (with evidence), a
  proposal awaiting my decision, or an assumption. Do not present proposals as settled.
- **Batch questions.** When several decisions are missing, ask once, with the recommended
  option first and a one-line reason. Never re-ask what I already answered. If I say "you
  decide", choose the recommended default, say which one you chose, and record it.
- When I ask for architecture or a plan, **writing implementation code is premature**. Bring
  the choices I need to make to me; implement only what has been agreed.
- If new evidence invalidates an accepted decision, tell me before changing course. Do not
  silently rewrite the plan to fit whatever was easier to build.

### Do not edit `README.md`

The repository-root `README.md` is **the maintainer's file only**. It is the public
storefront (Modrinth / CurseForge description) and is written in my own voice. It may not
exist yet; agents must not create, modify or "improve" it either way.

- If `README.md` needs a change, say so in your reply and let me make it.
- Documentation agents own lives in [`docs/`](docs/README.md) and this file.
- Never point other files at a root README section. Roadmap notes, comments and decision
  records must be self-contained.

### Commit at every milestone

When a task is finished and you stop to report, that is a milestone: **commit the work**.

- Use [Conventional Commits](https://www.conventionalcommits.org/): `type(scope): summary`
  with `docs`, `feat`, `fix`, `refactor`, `perf`, `test`, `chore`, `build` or `ci`.
- Subject line imperative, lowercase, no trailing period, 72 characters or fewer.
- Body (optional) explains **why**, wrapped at 72 columns; reference the roadmap or decision
  id (`Refs: ENG-03`, `Decides: ADR-006`) and note anything a reader would otherwise have to
  reverse-engineer.
- One logical change per commit. A roadmap item plus its status flip is one commit; three
  unrelated items are three commits.
- Never commit generated output (`build/`, `run/`, `repo/`, database files from test runs).
  Never commit anything that does not build once a build exists.
- Do not push unless I ask. This repository starts with no remote.

## Where this project is right now

| Area | State |
|---|---|
| Architecture, decisions, open questions, roadmap | written — see [`docs/`](docs/README.md) |
| Implementation plan | **initial draft**, awaiting discussion with me |
| Gradle project, Java sources, resources | **do not exist yet** |
| Automated tests, CI | do not exist yet |

Do not report the mod as implemented, building, or tested. The next step is to settle the open
questions and run the feasibility spikes in the roadmap, not to start a full implementation.

### Planned toolchain (pin at scaffold time)

Nothing below exists in the repository yet. It is the target matrix taken from the project's
NeoForge 1.21.1 baseline; confirm it when the project is scaffolded and record the final pins.

| Component | Planned value | Notes |
|---|---|---|
| Minecraft | 1.21.1 | fixed requirement from me |
| NeoForge | 21.1.249 | planned pin for the 1.21.1 line |
| ModDevGradle | `net.neoforged.moddev` 2.0.144 | **not** legacyforge |
| Gradle wrapper | 9.2.1 | committed with the scaffold |
| Java | 21 | toolchain |
| Metadata | `META-INF/neoforge.mods.toml` | 1.21.1 **must** declare `modLoader="javafml"` and `loaderVersion` |

When a project exists: scaffold new projects with the dedicated scaffolding tool, build
through the Gradle wrapper (or the dedicated Gradle tool where one is provided), never a
system Gradle. The first build runs the NeoForm decompile pipeline and can take a long time
with no output — that is not a hang. Do not upgrade the wrapper, plugin or loader as a side
effect of an unrelated change; version moves are roadmap items.

## Requirements I have set (not open for silent reinterpretation)

1. NeoForge 1.21.1: one storage block first, with a separate I/O block and an Extender block
   delivered only after the main block is implemented and verified.
2. It stores unlimited items — no capacity limit and no limit on distinct item types.
3. It also works as a crafting table.
4. Recipe: eight chests forming a ring around one crafting table in the centre.
5. Other mods and automation must be able to insert items into a storage through the
   dedicated I/O block, and our I/O block must be able to deliver any selected stored items to
   their target inventories. Other mods do **not** get to enumerate or arbitrarily read the
   storage's contents; the main block exposes no automation item-handler capability at all.
6. Stored data must be reliable.
7. Item data must **never** live in chunk data (no chunk ban from large inventories). It belongs
   in a database outside the chunk / world-info files, as requested.
8. Opening the interface must not stutter, and holding a very large number of distinct items
   must not lag.
9. Exposing the contents to other mods' automation must not itself cause lag.
10. `docs/` records roadmap, important decisions and things code cannot show. It is not a
    code dump. Reference mods are cloned into the workspace's existing `_references/` folder.
11. **No distance limit on opening or using the storage UI.** Other mods that implement
    remote clicking must be able to open it; the mod must not add a "too far away" gate.
12. **A dedicated I/O block is the only automation gateway.** Its transfer speed is adjustable;
    the configurable maximum defaults to unlimited. The two additional blocks (I/O, Extender)
    may be left until the main block is implemented and verified.
    - **Input is unconditional:** items offered to the I/O block go straight into storage with
      no filter. Only if a 64-bit amount would overflow the data limit is anything refused;
      the maintainer allows choosing between refusing the excess and deleting it by whichever
      costs less. Refusing the excess is the working choice because it never destroys items.
    - **Output is decided only by our own I/O block.** Other mods must not enumerate, read or
      pull arbitrary stored contents out of the infinite storage. They only see whether their
      own target inventory can accept items. Our I/O selects what to output and how: a single
      item, all items, by tag, by list, more complex filters, and later Create-style filtering
      conditions. A standard readable virtual-slot inventory on the storage or I/O block is
      therefore not the design.
13. **An Extender extends one main block's structure.** It can be interacted with like the
    main block and I/O blocks can connect to it. Connectivity is face adjacency only. A
    structure with more than one **loaded** main block is invalid for Extenders and the I/O
    attached through them; the main blocks themselves are never disabled. An Extender with no
    loaded main is invalid. If two mains meet at an Extender and only one is loaded, the loaded
    one is used; the confusion this may cause is accepted by the maintainer and is not the
    mod's responsibility.
14. **Storage records outlive blocks, including in creative mode.** Every storage has a unique
    id. A command can give a storage block bound to an existing id only — never create a new
    record. Records, even with no remaining block, are never automatically deleted. Commands
    can list records and their data size and delete records the maintainer confirms are not
    needed.
15. **Copying a storage block is supported behind a config switch**, so one storage can
    simultaneously exist in several locations. Creative-mode pick-block must copy a bound
    block. Survival copying must work by crafting a fresh, never-placed block (which has no
    id yet) together with a bound block: the result is two blocks bound to the same id. A
    freshly crafted block has no id; its id is generated only when it is placed.
16. **Ideas may be borrowed; nothing may be copied.** The implementation must be original.
    No source code, assets, textures, models, language files, sounds, recipe data or distinctive
    layouts may be copied from Applied Energistics 2, Refined Storage or any other mod. Reading
    their source to understand behaviour and study interaction patterns is research; the
    implementation is written independently from our own architecture notes.

Everything about *how* to meet these is still a proposal until recorded as accepted in
[`docs/DECISIONS.md`](docs/DECISIONS.md). The current proposal is in
[`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).

## Evidence and reference sources

Upstream source for the mods we study is cloned **outside this repository**, in the
workspace-level `_references/` folder (sibling of this repository). It is not committed and is
not part of the build.

- [`docs/REFERENCES.md`](docs/REFERENCES.md) lists every clone with its branch, pinned commit
  and what we learned from it. Read that file before opening a clone.
- Reference clones are shallow and **go stale**. Before relying on a signature or behaviour,
  check that the clone still matches what the roadmap targets.
- Read upstream source before claiming what an API does. Never write an API signature from
  memory: verify it against the clone, the vendored/decompiled jar, or official
  documentation. If a signature cannot be verified, say so instead of guessing.
- Do not edit files under `_references/`. They are third-party checkouts under their own
  licences.

## Originality — borrow ideas, never copy

The maintainer requires that this mod does not constitute plagiarism of any other mod. This
is a project invariant, not a preference.

- **Allowed:** learning concepts, data-model ideas and interaction patterns — for example
  keyed storage with 64-bit amounts, a paged searchable terminal, a ghost crafting grid, a
  storage bus model. Study how AE2 and Refined Storage behave as products; then design and
  write our own code, assets and text from our architecture notes.
- **Never:** copying, translating, decompiling-and-repasting, or lightly renaming another
  mod's classes, methods, algorithms, mixins, data generators, resources, textures, models,
  sounds, translation strings, recipes or distinctive screen layout. Do not include another
  mod's jar or source in ours.
- `REFERENCES.md` records behavioural findings with file/line evidence for verification. That
  is research evidence, not an implementation checklist to transcribe. When writing code,
  work from `ARCHITECTURE.md` and our own design, not side-by-side with upstream source.
- Public API calls needed for optional interoperability (calling another mod's documented API
  from our own adapter) are fine; do not copy their implementation to make the call.
- If a design would be indistinguishable from another mod's distinctive expression, change
  our design. Similar functionality is expected in this genre; copied expression is not.

## Architecture constraints for any implementation

These follow from the requirements above and the proposed design. They are binding on code
until a recorded decision replaces them with evidence.

1. **Items never enter chunk or block-entity payloads.** The block entity stores identity and
   binding state only — fixed size regardless of contents. Not the stacks, not counts, not
   cached pages, not a list of types.
2. **One source of truth.** All inserts, extracts and crafting consumption go through the
   storage engine. The menu, the capability adapter and any compatibility adapter are clients
   of that engine; none keeps a second authoritative inventory.
3. **The database belongs to one world save.** It lives in the save's own folder so that
   copying, backing up or deleting a world carries its storage with it. Never a machine-global
   file shared between saves or servers.
4. **The server is authoritative.** Clients never write storage state directly; they request
   pages and operations. No packet carries the whole inventory.
5. **No unbounded work on the server thread.** No full-inventory scan, serialisation or
   blocking database read on open, on tick or on save. Work is proportional to the page or
   operation requested, not to the number of stored types or the size of a count.
6. **Identity is the whole stack, not the item id.** Two stacks with different components are
   different stored types and must never be merged.
7. **Fail visibly and safely.** Corruption, unsupported schema versions, failed writes and
   loading states must be observable and must not silently discard, duplicate or merge items.
   Unexpected exceptions are logged with context; they are never swallowed.
8. **"Unlimited" has an explicit numeric contract.** Counts are signed 64-bit with
   overflow-safe insertion; an operation never wraps or truncates a count silently.
9. **Automation only through an I/O block.** The main storage block and extenders hold no
   automation item capability and never process pipe/hopper transfers themselves. Player UI
   and crafting are not "automation I/O" and remain available on the main block.
10. **A record is never deleted automatically.** Breaking or losing every block, a failed
    load, an empty-looking record or a config change never deletes stored data. Only an
    explicit, confirmed administrative delete removes a record.
11. **Resolution comes from the maintainer's latest explicit decision.** When an earlier
    proposal in this repository conflicts with one of the requirements above, update the
    affected docs and code rather than preserving the stale proposal.

## Documentation duty

[`docs/`](docs/README.md) is **tracked, not ignored**. It is the engineering record.

| File | Purpose |
|---|---|
| [`docs/ROADMAP.md`](docs/ROADMAP.md) | phased plan and the live progress tracker |
| [`docs/DECISIONS.md`](docs/DECISIONS.md) | decision log: what was decided, why, alternatives, status |
| [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) | planned system shape, responsibilities, data flow, boundaries |
| [`docs/STORAGE-ENGINE.md`](docs/STORAGE-ENGINE.md) | proposed database tables, in-memory directory, access paths and many-record burst behaviour |
| [`docs/PERFORMANCE.md`](docs/PERFORMANCE.md) | scaling model, cost guarantees, measurement plan |
| [`docs/OPEN-QUESTIONS.md`](docs/OPEN-QUESTIONS.md) | choices waiting for the maintainer, with recommendations |
| [`docs/REFERENCES.md`](docs/REFERENCES.md) | upstream clones, pinned commits, verified findings |

Rules for these documents:

- Write decisions, constraints, reasons and pointers — **not code and not low-level design**.
  If something can be read directly from code once it exists, it generally does not belong
  here; the *why* and the rejected alternatives do.
- When work completes, flip its roadmap status in the same commit as the work. If a deviation
  from the plan is needed, add or amend a decision entry instead of editing the item away.
- If an item becomes obsolete, mark it won't-do with a reason. Never delete it.
- A decision that is superseded gets a new entry referring to the old one. Do not rewrite
  history; correct factual errors in place and note the correction.
- After a bulk edit to a long document, verify the tail and re-check status counts. A stale
  anchor once truncated a different roadmap; do not let that happen here.
- Anything a reader would need to know that is **not** visible in code — why SQLite rather
  than SavedData, why per-call caps exist, what happens on crash — must be written down before
  the code lands.

## Conventions for when code exists

Carried over from my other NeoForge mod, where these habits are established:

- 4 spaces, no reformatting of untouched code. Comments explain *why* — especially around
  ordering, threading, persistence and failure paths.
- Server-only code must not import client-only classes. Keep client code behind a dist gate.
- All user-facing text goes through translation keys, added to **both** `en_us.json` and
  `zh_cn.json`.
- Constants and limits live in one place; never duplicate a value with a "MUST MATCH" comment.
- Optional integrations with a maven artifact prefer `compileOnly` and a presence-gated typed
  bridge; reflection is a last resort and is shaped so absence disables the feature without a
  crash. Failures of an installed-but-incompatible mod are logged once at WARN naming what is
  disabled; absence is expected.
- Tests: a negative test proves nothing until you have seen it fail. Unit-test pure engine and
  serialisation logic; use game tests for anything needing a level; data-integrity and
  crash-recovery tests are first-class, not an afterthought. See [`docs/ROADMAP.md`](docs/ROADMAP.md)
  for the planned tiers.

## Before you call it done

- While this is a docs-only repository: links and cross-references resolve, the roadmap
  dashboard counts match the items, `git status` shows only intended changes, and the work is
  committed.
- Once code exists: the build passes with no new warnings, the relevant tests pass, the
  roadmap and decision log are updated, and you state plainly what was verified and what was
  not. A failed compile is not "almost done".
