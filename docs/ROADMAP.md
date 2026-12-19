# Roadmap

**Initial plan for discussion.** This is the live progress tracker for Simple Infinite Storage:
NeoForge 1.21.1, one block that stores unlimited items and crafts, with its contents in a
save-scoped database. It is a plan, not a record of completed implementation — only the
planning baseline at the bottom of the dashboard exists.

Read [`ARCHITECTURE.md`](ARCHITECTURE.md) for the proposed shape, [`DECISIONS.md`](DECISIONS.md)
for what is accepted versus still proposed, and [`OPEN-QUESTIONS.md`](OPEN-QUESTIONS.md) for
the choices that gate the phases below.

## Dashboard

| Phase | Theme | Items | Done | Status |
|---|---|---|---|---|
| 0 | Planning baseline | 4 | 4 | **Done** |
| 1 | Decisions & feasibility spikes | 4 | 0 | Next — discussion + spikes |
| 2 | Scaffold & walking skeleton | 4 | 0 | Planned |
| 3 | Storage engine core | 6 | 0 | Planned — gated by Phase 1 |
| 4 | Player interface & crafting | 4 | 0 | Planned |
| 5 | Automation exposure | 3 | 0 | Planned |
| 6 | Hardening, scale & release | 5 | 0 | Planned |
| — | **Total** | **30** | **4** | |

Effort: **S** ≤ 1 h · **M** ≈ half a day · **L** ≥ 1 day (rough planning estimates; spikes are
research, not commitments).

ID prefixes: `FND` foundations · `SPD` spikes and decisions · `SKL` skeleton · `ENG` storage
engine · `GUI` player interface · `CRA` crafting · `AUT` automation · `HRD` hardening ·
`REL` release.

## How to use this plan

1. Work the lowest-numbered phase that is open. Do not start a phase whose gate is unresolved.
2. One item per change where practical. The work, its tests, its status flip and any decision
   record go in the same commit. Reference the item id in the commit body.
3. A status line is `- [ ] **Status** — todo`, changing to `- [x] **Status** — done (<version or
   milestone>)` only when the stated acceptance actually passes. If an item is dropped, mark it
   `won't do: <reason>`; never delete it.
4. Deviating from the plan is allowed when evidence demands it — record the decision in
   [`DECISIONS.md`](DECISIONS.md) rather than quietly editing the plan to match what happened.
5. Update the dashboard counts whenever a status changes. After editing, verify the tail and the
   counts.

---

## Phase 0 — Planning baseline

The engineering record and references needed to discuss the design. No code.

### FND-01 · Repository, git and maintainer conventions — **S**
- [x] **Status** — done (planning baseline)

Initialise `Simple-Infinite-Storage/` as its own git repository on `main`. Write
[`../AGENTS.md`](../AGENTS.md) in the shape of the maintainer's existing mod's AGENTS.md,
carrying over the general working habits (correct don't accommodate, evidence over memory,
batch questions, maintainer-owned README, conventional commits, docs as engineering memory)
and stating the communication language and planning-phase limits for this project. It contains
no copied Create/Sable-specific rules.

### FND-02 · Architecture proposal and document set — **M**
- [x] **Status** — done (planning baseline)

Write the proposed architecture and split the engineering record into roadmap, decisions,
architecture, performance model, open questions and references. Docs describe decisions,
reasons, constraints and plans; they do not mirror code or contain low-level design.

### FND-03 · Clone and study AE2 and Refined Storage — **S**
- [x] **Status** — done (planning baseline)

Clone AE2 (`1.21.1`) and Refined Storage 2 (`release/2.0.10`) into the existing shared
`_references/` folder, pin commits in [`REFERENCES.md`](REFERENCES.md), and verify from source
how each stores item data and exposes amounts. Corrects the working premise: AE2 stores cell
contents in item components, RS in world-scoped SavedData; neither is an external database.

### FND-04 · Initial plan and open questions — **M**
- [x] **Status** — done (planning baseline)

Write this roadmap and [`OPEN-QUESTIONS.md`](OPEN-QUESTIONS.md) so the maintainer can discuss
scope and implementation order before anything is built.

---

## Phase 1 — Decisions and feasibility spikes

**Goal:** retire the risky unknowns cheaply before committing to a full implementation. The
spikes are throwaway or test-only code; they are not the mod's architecture. Each must end
with a written result, a decision update and a recommendation.

**Gate to Phase 2:** the maintainer has reviewed the plan; Q-01 and Q-04 to Q-07 have a
direction; the persistence and identity spikes have a go/no-go result. Full engine
implementation (Phase 3) additionally waits for the storage-engine spike.

### SPD-01 · Storage-engine spike: bundled SQLite at scale — **L**
- [ ] **Status** — todo

Build the smallest possible NeoForge 1.21.1 or plain-JVM harness that opens a bundled SQLite
database in WAL mode under a save directory, commits grouped transactions while a producer
runs, and is killed at arbitrary points. Verify native-library loading and packaging inside a
mod jar on Windows and Linux; measure jar-size cost, insert/extract throughput, commit
latency, reopen/recovery and cold directory load for 10k / 100k / 1M (and if feasible 10M)
synthetic types with small and large keys; watch heap and WAL growth. Compare against a
pure-Java embedded alternative only if SQLite fails. Record the hardware and raw numbers in
[`PERFORMANCE.md`](PERFORMANCE.md) or an appendix; decide Q-02 and inform Q-03.

**Acceptance:** a documented go/no-go with measured evidence, and a packaged-dependency
method that works in the real mod environment. "It works on my machine with a plain main
method" is not enough for native packaging.

### SPD-02 · Item identity round-trip spike — **M**
- [ ] **Status** — todo

Verify canonical encoding of ItemStacks in 1.21.1 with count excluded: plain items, damage,
enchantments in different orders, custom names, written books, potions, containers with
contents, and synthetic modded components. Confirm encode → store bytes → decode preserves
exact identity and distinguishes every different stack; confirm the same logical stack always
produces identical bytes; define how registry-aware data and an unresolvable key (missing mod)
are handled. Update ADR-008 with what is actually guaranteed.

**Acceptance:** a round-trip and canonicality test set that includes failure/opaque cases, or
a written finding that changes the identity design.

### SPD-03 · Automation-boundary spike — **M**
- [ ] **Status** — todo

Prototype the virtual-slot item handler over a fake engine with one type per slot. Exercise it
with a vanilla hopper-like caller and at least one real pipe/storage-bus style automation mod
available for 1.21.1 (candidates: Pipez, AE2 storage bus, RS importer; availability confirmed
before promising one). Test insertion of a brand-new type, insertion of an existing type, new
types appearing/removing during an iteration, extraction of more than one stack, simulation,
and stacks with max size 1. Compare capped-per-call stacks against saturated-int stacks
(Q-06). Record what third-party loops actually do and the per-call cost.

**Acceptance:** observed behaviour with real automation, a chosen slot/insertion contract,
and an honest statement of what generic automation can and cannot read cheaply.

### SPD-04 · Scope confirmation with the maintainer — **S**
- [ ] **Status** — todo

Walk through [`OPEN-QUESTIONS.md`](OPEN-QUESTIONS.md); accept, amend or defer each. Update
ADR statuses from Proposed to Accepted or supersede them. Freeze the first-version scope
(items only, no network/power, crafting depth). This is a discussion milestone, not coding.

**Acceptance:** all questions that gate Phase 2 have a recorded answer or an explicit default
chosen by the maintainer.

---

## Phase 2 — Scaffold and walking skeleton

**Goal:** a loadable mod with the real block, recipe and test infrastructure, but only a stub
of storage. Everything here is proven to build and run before engine work fills it in.

### SKL-01 · Scaffold the NeoForge 1.21.1 project — **S**
- [ ] **Status** — todo

Generate the Gradle project with the dedicated scaffolding tool, not by hand. Set mod id
`simple_infinite_storage`, display name, package, MC 1.21.1, NeoForge pin, ModDevGradle,
Gradle wrapper and Java 21. Confirm the 1.21.1 metadata declares the Java FML loader. Record
final pins in [`../AGENTS.md`](../AGENTS.md); add `.gitignore` for Gradle, run directories and
local database files; add a minimal CI job for build/tests if desired. No optional mod
dependencies yet.

**Acceptance:** clean build through the wrapper produces the jar; dev server starts with the
mod listed and no loader errors.

### SKL-02 · Block, item, recipe and placeholder client assets — **S**
- [ ] **Status** — todo

Register the block and block item, a creative tab entry, translations in `en_us` and `zh_cn`,
placeholder model/texture, blockstate, loot table and the shaped recipe (eight chests around
one crafting table) via data generation. The block entity exists but stores only its binding
state.

**Acceptance:** craftable in-game in a dev run, places and breaks, appears correctly on both
client language files; recipe is generated from a provider rather than hand-edited output.

### SKL-03 · Block entity binding and lifecycle skeleton — **M**
- [ ] **Status** — todo

Implement placement/break binding against a small storage-id abstraction according to ADR-010
and Q-04: constant-size block entity data, dropped item carrying the id, exclusive binding,
refusal on an active duplicate, placeholder record creation. Contents are not implemented yet;
the abstraction is replaced by the real engine record in Phase 3. Add game tests for break and
replace, copied id, chunk unload/reload with a sentinel proving no inventory enters NBT.

**Acceptance:** game tests pass; inspecting saved chunk data shows only a fixed small binding,
never items or counts.

### SKL-04 · Test tiers and CI harness — **M**
- [ ] **Status** — todo

Set up the two automated tiers the maintainer's other mod uses: plain JUnit unit tests for
engine/serialisation logic, and headless game tests for anything needing a level. Wire both
into the build and CI. Establish the rule that a negative test is seen to fail before it is
trusted. Engine property tests from ENG-05 will live in the unit tier; block/menu/capability
tests in the game-test tier.

**Acceptance:** both commands run green locally and in CI on a trivial real assertion;
deliberately breaking that assertion turns the run red.

---

## Phase 3 — Storage engine core

**Goal:** the single authority: correct under adversarial operations and crashes, with the
cost shape in [`PERFORMANCE.md`](PERFORMANCE.md). This is the longest and most important phase.
It can be developed and model-tested mostly without Minecraft.

### ENG-01 · Canonical type keys and compact directory — **L**
- [ ] **Status** — todo

Implement the chosen identity encoding from SPD-02, collision-safe lookup (fingerprint plus
full-key confirmation), on-disk key payload storage, and the bounded in-memory directory with
handles. Materialise a stack/key only for the requested type. Handle unresolvable types as
opaque preserved entries.

**Acceptance:** identity and canonicality tests pass for the SPD-02 corpus; a million synthetic
entries do not store full payloads in heap; lookup never treats a fingerprint as sufficient.

### ENG-02 · Operation semantics and 64-bit arithmetic — **M**
- [ ] **Status** — todo

Implement insert, extract, transfer, simulate and compound atomic reservation on amounts.
Refuse overflow and return exact remainders; extracting more than exists yields only what
exists; simulating never mutates anything (including caches that affect observable state).
No operation partially applies.

**Acceptance:** differential tests against a trivial reference model over long-random
sequences, including zero, max-stack, Long.MAX_VALUE and overflow boundaries; simulate followed
by real run matches exactly.

### ENG-03 · SQLite schema, transactions and group commit — **L**
- [ ] **Status** — todo

Implement the persistence layer per ADR-005/007 and the SPD-01 result: versioned schema and
forward migrations, WAL, single writer thread, grouped transactions, bounded queue,
back-pressure, checkpoint scheduling, clean flush on save/shutdown, recovery with integrity
checks. A write failure puts the record into an unavailable state; nothing falls back to NBT.
Persist key payloads and deltas without cloning the whole state.

**Acceptance:** all writes go through the writer; crash injection at many points never yields
a partial transaction, duplicate or lost committed data; a newer schema is refused without
modification; bounds are enforced under a stalled writer.

### ENG-04 · Record lifecycle: async load, readiness, eviction — **L**
- [ ] **Status** — todo

Implement record creation/binding lookup, asynchronous loading of the directory, explicit
loading/ready/unavailable states, eviction of idle or unloaded records, and re-load on demand.
No server-thread disk reads. Expose readiness to menus and adapters so "empty" and "not ready"
are never confused. Define idempotent recovery on restart.

**Acceptance:** game/integration tests show open/placement never blocks on disk; eviction then
reload preserves exact contents; operations during loading return defined not-ready outcomes
and are never silently dropped.

### ENG-05 · Engine correctness suite: model, crash and concurrency — **L**
- [ ] **Status** — todo

Own the automated proof that the engine is trustworthy: long-running randomised model tests
across insert/extract/transfer/craft-style compound ops, restart between operations,
kill-at-every-step recovery tests, overflow and missing-mod opaque keys, failed writes,
duplicate binding attempts, and calls arriving from unexpected threads. Assert invariants
(total mass conserved except through explicit operations, no negative/zero residue, no
duplicate types). These tests are written alongside ENG-01..04, not after.

**Acceptance:** the suite runs in the unit/CI tier, catches deliberately introduced bugs
(remove a guard and see red), and is deterministic with recorded seeds.

### ENG-06 · Engine scale benchmark and published budgets — **M**
- [ ] **Status** — todo

Run the measurement plan in [`PERFORMANCE.md`](PERFORMANCE.md) against the real engine at the
agreed scales; record hardware, workload, raw numbers, memory per type, recovery time and
limits. Set numeric budgets and state the supported scale. If the compact directory cannot
meet memory targets, evaluate the disk-backed index option before proceeding; record the
outcome as a decision.

**Acceptance:** a written performance report with reproducible method, and updated targets
that later phases are held to.

---

## Phase 4 — Player interface and crafting

**Goal:** the block is pleasant to use, opening never stalls the server, and crafting is
correct and atomic. Depends on Phase 3 being ready for real records.

### GUI-01 · Menu, paged queries and server-authoritative intents — **M**
- [ ] **Status** — todo

Implement the server menu and network protocol: request a page by sort/search/cursor, receive
only that page with exact 64-bit amounts and a view version; player transfers as validated
intents; affected-row deltas; bounded packet sizes; throttling/coalescing of scroll and search
so quick input cannot flood the server. Search/sort must not full-scan on the tick thread
(ADR-011).

**Acceptance:** protocol tests and game tests for page boundaries, stale version handling,
oversized requests, move-to/from-player including full inventories, and no mutation from a
client packet without server validation.

### GUI-02 · Client screen and item interactions — **M**
- [ ] **Status** — todo

Build the terminal screen: searchable, sortable, paged list with icons, exact amounts,
take/put gestures, loading/unavailable/error states, and all text in both language files. The
client holds only visible rows; scroll and search are debounced. Keep layout/hit-testing
arithmetic in a client-free helper so it can be unit-tested, as in the maintainer's other mod.
This is the first point where a client-only rendering check is needed; there is no scripted
GPU test by default.

**Acceptance:** manual dev-client checklist passes; unit tests cover geometry; opening a
large cold storage shows loading without a tick stall; no full list is ever received.

### CRA-01 · Ghost 3×3 grid, recipe resolution and preview — **M**
- [ ] **Status** — todo

Per ADR-012/Q-05: present a ghost crafting grid, resolve vanilla/mod/datapack crafting recipes
through the server recipe manager, show the result and craftable count from stored amounts
without consuming anything, and handle recipes that cannot be ghost-crafted honestly. Recipe
lookup must be indexed/cached so modpack-sized recipe tables do not lag the UI; measure it.

**Acceptance:** game tests for shaped/shapeless, components-sensitive ingredients, recipe
remainders, insufficient ingredients, unknown/modded recipes; preview never mutates storage.

### CRA-02 · Atomic crafting execution and bounded batch crafting — **M**
- [ ] **Status** — todo

Consume ingredients and produce result plus container remainders as one engine operation with
exact simulation. Shift-craft in bounded, cancellable batches with progress; concurrent
automation cannot spend the same ingredients twice; disconnecting or closing mid-batch leaves
a consistent state with no items in limbo. All user text translated.

**Acceptance:** game tests race crafting against extraction, force failure mid-operation and
close the menu; items are conserved, never duplicated; a request for a huge batch yields as
predicted and does not freeze a tick.

---

## Phase 5 — Automation exposure

**Goal:** other mods can reliably use the store without our adapter becoming the lag source.
Depends on the engine and on the SPD-03 contract.

### AUT-01 · Standard item-handler capability — **M**
- [ ] **Status** — todo

Implement the capability view over the engine: virtual slots for all resolvable types,
extraction/reads by slot, insertion routed by stack identity, exact simulation, max-stack
capped per-call results, stable view semantics, readiness handling and no held items. Register
on every face. Include unresolvable types' placeholder behaviour.

**Acceptance:** contract tests plus game tests with a hopper and at least one external
automation mod; insertion of new types works; overflow never wraps; removing the block or
unloading leaves no orphaned items.

### AUT-02 · Long-aware public API for addons and adapters — **S**
- [ ] **Status** — todo

Expose a small, documented, versioned server-side interface for exact 64-bit queries and
simulated/real transfers keyed by stored type, so other mods and future native adapters do not
have to go through int-sized stacks. Keep it optional surface; base functionality never
depends on it.

**Acceptance:** an external test addon/module reads exact counts above int range and extracts
through the API; API documentation states threading expectations and failure returns.

### AUT-03 · Automation compatibility matrix and limits — **L**
- [ ] **Status** — todo

Test with representative automation available for 1.21.1: vanilla hopper/dropper, at least one
pipe/logistics mod, and AE2 storage bus or RS importer/exporter against our capability view.
Record which mods/versions were tested, observed behaviour (especially full scans and
oversized stacks), and per-call cost at scale. Write the honest capability limits for users.
Native AE2/RS adapters remain optional parked ideas unless separately promoted by a decision.

**Acceptance:** a compatibility table with real runs and pinned versions, linked from the
docs; any unsupported behaviour is documented rather than hidden.

---

## Phase 6 — Hardening, scale and release

**Goal:** turn a working mod into one safe to put in a real world with valuable items.

### HRD-01 · Integrated load tests in a running server — **L**
- [ ] **Status** — todo

Drive the real mod in a dev server with synthetic large storages and concurrent simulated
players/automation: GUI open/scroll/search, crafting, capability calls, saves and checkpoints.
Measure tick percentiles and heap; confirm no O(N) work on tick/open/save, no packet or log
growth. Publish results and the supported-scale statement.

**Acceptance:** measured results meet the budgets set in ENG-06 or the gap is documented and
fixed before release.

### HRD-02 · Crash, power-loss and backup drill — **L**
- [ ] **Status** — todo

Kill a running dev server at many points during heavy mutation and during a checkpoint; restart
and verify the model-checked committed state, no duplicates/loss beyond the declared window,
and correct unavailable behaviour on a deliberately corrupted file. Verify that copying the
save folder while stopped (or with a consistent backup method) carries the storages, and that
restoring gives identical contents. Document the backup/restore steps that actually work.

**Acceptance:** a written test record with reproducible steps and results; recovery from a
corrupt main file is either possible through SQLite/WAL or reported clearly without silent
partial data.

### HRD-03 · Administrative inspect and recovery commands — **M**
- [ ] **Status** — todo

Per Q-10: permission-gated server commands to inspect records (binding state, type count,
amount of a named type, integrity state) and to recover/rebind an orphaned record. Never dump
the whole inventory to chat or logs. Hidden/admin-only or documented; translations included.

**Acceptance:** command tests for permissions, missing/invalid ids, and successful rebind of a
lost-binding record; no ordinary-player access.

### HRD-04 · Failure UX and observability review — **M**
- [ ] **Status** — todo

Review every failure state end-to-end (loading, unavailable, corrupt, queue full, unknown
type, schema too new): log once with ids and cause, show a clear UI message, refuse rather
than lose, and never crash the server or silently return empty. Check no unexpected exception
is swallowed. Add rate limiting to repeated log paths.

**Acceptance:** a failure-injection checklist with observed logs and UI for each row; no path
silently discards items.

### REL-01 · Release checklist and user-facing limitations — **S**
- [ ] **Status** — todo

When implementation is stable: version and tag, changelog, config defaults and documentation,
a statement of supported NeoForge/MC versions, known limitations (including third-party scan
cost and per-call int limits) and the durability guarantee. The root README is written by the
maintainer, not by agents; provide the facts they need. Final build through the wrapper with
all tests green.

**Acceptance:** reproducible release artifact, docs updated, maintainer has the facts and
open risks in hand.

---

## Parking lot

Ideas deliberately **not** committed to the plan. Each needs its own decision before work
starts; some may never happen.

- Native AE2 node/storage-bus-style integration and native Refined Storage network
  integration, giving long-aware access without virtual-slot scanning. Only after the base
  capability and benchmark show a need; compile-only optional bridges, no hard dependency.
- Pattern-based auto-crafting / crafting CPU with recursive ingredient trees, missing-item
  calculation and crafting stock. Large feature, separate design.
- Fluids, gases, chemicals or energy storage. Would extend the resource-kind model and add
  capability contracts.
- Multiple connected storages, cables, channels, power or wireless terminals. This changes the
  product from one block to a network.
- Per-face opt-in filters/visibility restrictions for automation, if users want to cap what a
  pipe can enumerate.
- Recipe-viewer (JEI/EMI) transfer integration, recipe book support, favourite/pinned items.
- Import/export or scheduled backup commands, storage statistics, Prometheus-style metrics.
- Port to other Minecraft lines. The database schema would need a versioned migration and a
  new reference audit; nothing here is promised for other versions.

## Decision log

Decisions are recorded in [`DECISIONS.md`](DECISIONS.md), not in this file. Roadmap items
reference `ADR-nnn`; open choices reference `Q-nn` in [`OPEN-QUESTIONS.md`](OPEN-QUESTIONS.md).
