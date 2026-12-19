# Roadmap

**Initial plan, revised after the first design review.** This is the live progress tracker for
Simple Infinite Storage: NeoForge 1.21.1, a storage block with unlimited item capacity/types and
a crafting table, backed by a save-scoped database, with automation only through a dedicated I/O
block and reach extended later by Extender blocks. Only the planning baseline is done; nothing
is implemented.

Read [`ARCHITECTURE.md`](ARCHITECTURE.md) for the proposed shape, [`DECISIONS.md`](DECISIONS.md)
for accepted versus proposed decisions, and [`OPEN-QUESTIONS.md`](OPEN-QUESTIONS.md) for what
still gates each phase.

## Dashboard

| Phase | Theme | Items | Done | Status |
|---|---|---|---|---|
| 0 | Planning baseline | 4 | 4 | **Done** |
| 1 | Feasibility spikes & remaining decisions | 4 | 0 | Next |
| 2 | Scaffold & walking skeleton | 4 | 0 | Planned |
| 3 | Storage engine core | 6 | 0 | Planned — gated by Phase 1 |
| 4 | Main block interface & crafting | 4 | 0 | Planned |
| 5 | Records, commands & copying | 4 | 0 | Planned |
| 6 | I/O block (sole automation gateway) | 5 | 0 | Planned — after main block verified |
| 7 | Extender block | 4 | 0 | Planned — after I/O verified |
| 8 | Hardening, scale & release | 5 | 0 | Planned |
| — | **Total** | **40** | **4** | |

Effort: **S** ≤ 1 h · **M** ≈ half a day · **L** ≥ 1 day (rough planning estimates; spikes are
research, not commitments).

ID prefixes: `FND` foundations · `SPD` spikes and decisions · `SKL` skeleton · `ENG` storage
engine · `GUI` player interface · `CRA` crafting · `REC` records/commands/copying · `AUT`
automation through the I/O block · `EXT` Extender · `HRD` hardening · `REL` release.

## How to use this plan

1. Work the lowest-numbered open phase that is not gated. The main block is delivered and
   verified before either additional block is started (maintainer requirement).
2. One item per change where practical. Work, tests, status flip and any decision record go in
   the same commit. Reference the item id in the commit body.
3. A status line is `- [ ] **Status** — todo`, changing to `- [x] **Status** — done (<version or
   milestone>)` only when the stated acceptance passes. If an item is dropped, mark it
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
reasons, constraints and plans; they do not mirror code or contain low-level design. Revised
after the design review to add the I/O block, Extenders, copying, record commands, no distance
gate and the originality rule.

### FND-03 · Clone and study AE2 and Refined Storage — **S**
- [x] **Status** — done (planning baseline)

Clone AE2 (`1.21.1`) and Refined Storage 2 (`release/2.0.10`) into the existing shared
`_references/` folder, pin commits in [`REFERENCES.md`](REFERENCES.md), and verify from source
how each stores item data and exposes amounts. Corrects the working premise: AE2 stores cell
contents in item components, RS in world-scoped SavedData; neither is an external database.

### FND-04 · Initial plan and open questions — **M**
- [x] **Status** — done (planning baseline)

Write this roadmap and [`OPEN-QUESTIONS.md`](OPEN-QUESTIONS.md) so the maintainer can discuss
scope and implementation order before anything is built. Incorporated the maintainer's answers
to Q-01..Q-11 and the new I/O block / Extender requirements into the revised plan.

---

## Phase 1 — Feasibility spikes and remaining decisions

**Goal:** retire the risky unknowns cheaply before committing to implementation. The spikes are
throwaway or test-only code, not the mod's architecture. Each ends with a written result, a
decision update and a recommendation.

**Gates:** the scaffold (Phase 2) may start once the maintainer has confirmed the revised plan
and SPD-01/SPD-02 have a viable direction. Q-06, Q-12, Q-13, Q-14 and Q-15 may stay open while
the main block is built, but each gates its own phase. Full engine work waits for SPD-01.

### SPD-01 · Storage-engine spike: SQLite packaging, crash and scale — **L**
- [ ] **Status** — todo

The maintainer accepted embedded SQLite WAL (ADR-005) subject to this spike proving it is
practical inside a mod. Build the smallest possible NeoForge 1.21.1 or plain-JVM harness that
opens a bundled SQLite database in WAL mode under a save directory, commits grouped
transactions while a producer runs, and is killed at arbitrary points. Verify native-library
loading and packaging inside a mod jar on Windows and Linux; measure jar-size cost,
insert/extract throughput, commit latency, strict-versus-group commit cost, reopen/recovery and
cold directory load for 10k / 100k / 1M (and if feasible 10M) synthetic types with small and
large keys; watch heap and WAL growth. If SQLite specifically fails packaging or performance,
document why and evaluate a pure-Java embedded alternative under the same criteria. Record
hardware and raw numbers in [`PERFORMANCE.md`](PERFORMANCE.md) or an appendix; set the commit
window/queue bounds for ADR-007.

**Acceptance:** a documented go/no-go with measured evidence and a packaged-dependency method
that works in the real mod environment. "Works in a plain main method with an unbundled jar"
is not enough.

### SPD-02 · Item identity round-trip spike — **M**
- [ ] **Status** — todo

Verify canonical encoding of ItemStacks in 1.21.1 with count excluded: plain items, damage,
enchantments in different orders, custom names, written books, potions, containers with
contents, and synthetic modded components. Confirm encode → store bytes → decode preserves
exact identity and distinguishes every different stack; confirm the same logical stack always
produces identical bytes; define how registry-aware data and an unresolvable key (missing mod)
are handled. Update ADR-008 with what is actually guaranteed.

**Acceptance:** a round-trip and canonicality test set that includes failure/opaque cases, or a
written finding that changes the identity design.

### SPD-03 · I/O boundary spike — **M**
- [ ] **Status** — todo

Prototype the virtual-slot item handler over a fake engine with one type per slot, as the
future I/O block would expose it. Exercise it with a vanilla hopper-like caller and at least
one real pipe/storage-bus style automation mod available for 1.21.1 (candidates: Pipez, AE2
storage bus, RS importer; confirm availability before promising one). Test insertion of a new
type, insertion of an existing type, types appearing/removing during iteration, extraction of
more than one stack, simulation, stacks with max size 1, and rate-limited calls returning
partial results. Compare capped-per-call stacks against saturated-int stacks (Q-06). Record
what third-party loops actually do and per-call cost.

**Acceptance:** observed behaviour with real automation, a chosen slot/insertion contract and
an honest statement of what generic automation can and cannot read cheaply.

### SPD-04 · Confirm the remaining design choices with the maintainer — **S**
- [ ] **Status** — todo

Walk through the still-open questions Q-06 (automation boundary), Q-12 (how copying is
triggered and its default), Q-13 (I/O modes and rate details), Q-14 (Extender topology and
invalidation scope) and Q-15 (delete/give confirmation). Accept, amend or delegate each; update
ADR statuses. Q-06 need not block the main block; Q-13 and Q-14 must be settled before their
blocks are implemented. This is a discussion milestone, not coding.

**Acceptance:** every question has a recorded answer, an accepted recommended default, or an
explicit decision to defer it past the phase it gates.

---

## Phase 2 — Scaffold and walking skeleton

**Goal:** a loadable mod with the real main block, recipe and test infrastructure, but only a
stub of storage. Everything here is proven to build and run before engine work fills it in.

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

Register the main block and block item, a creative tab entry, translations in `en_us` and
`zh_cn`, placeholder model/texture, blockstate, loot table and the shaped recipe (eight chests
around one crafting table) via data generation. The block entity exists but stores only its
binding state. All art and text original.

**Acceptance:** craftable in-game in a dev run, places and breaks, appears correctly in both
language files; recipe is generated from a provider rather than hand-edited output.

### SKL-03 · Block entity binding and lifecycle skeleton — **M**
- [ ] **Status** — todo

Implement placement/break binding against a small record-id abstraction according to ADR-010:
constant-size block entity data; dropped item carries the id; breaking in survival and creative
retains the record; a fresh crafted block creates a new empty record. Contents are not
implemented yet; the abstraction is replaced by the real engine record in Phase 3. Add game
tests for break and replace, creative break, chunk unload/reload with a sentinel proving no
inventory enters NBT. Copying and full commands come in Phase 5.

**Acceptance:** game tests pass; saved chunk data shows only a fixed small binding, never items
or counts; creative break does not delete the record.

### SKL-04 · Test tiers and CI harness — **M**
- [ ] **Status** — todo

Set up the two automated tiers the maintainer's other mod uses: plain JUnit unit tests for
engine/serialisation logic, and headless game tests for anything needing a level. Wire both
into build and CI. Establish the rule that a negative test is seen to fail before it is
trusted. Engine property tests from ENG-05 live in the unit tier; block/menu/capability tests in
the game-test tier.

**Acceptance:** both commands run green locally and in CI on a trivial real assertion;
deliberately breaking that assertion turns the run red.

---

## Phase 3 — Storage engine core

**Goal:** the single authority: correct under adversarial operations and crashes, with the cost
shape in [`PERFORMANCE.md`](PERFORMANCE.md). Longest and most important phase; mostly testable
without Minecraft.

### ENG-01 · Canonical type keys and compact directory — **L**
- [ ] **Status** — todo

Implement the chosen identity encoding from SPD-02, collision-safe lookup (fingerprint plus
full-key confirmation), on-disk key payload storage, and the bounded in-memory directory with
handles. Materialise a stack/key only for a requested type. Handle unresolvable types as opaque
preserved entries.

**Acceptance:** identity and canonicality tests pass for the SPD-02 corpus; a million synthetic
entries do not store full payloads in heap; lookup never treats a fingerprint as sufficient.

### ENG-02 · Operation semantics and 64-bit arithmetic — **M**
- [ ] **Status** — todo

Implement insert, extract, transfer (including whole-amount bulk transfer as a single count
change), simulate and compound atomic reservation on signed 64-bit amounts (ADR-009). Refuse
overflow and return exact remainders; extracting more than exists yields only what exists;
simulating never mutates anything observable. No operation partially applies.

**Acceptance:** differential tests against a trivial reference model over long-random
sequences, including zero, max-stack, Long.MAX_VALUE and overflow boundaries; simulate followed
by real run matches exactly; a bulk transfer's cost does not scale with quantity.

### ENG-03 · SQLite schema, transactions and group commit — **L**
- [ ] **Status** — todo

Implement the persistence layer per ADR-005/007 and the SPD-01 result: versioned schema and
forward migrations, WAL, single writer thread, grouped transactions, bounded queue,
back-pressure, checkpoint scheduling, clean flush on save/shutdown, recovery with integrity
checks. A write failure puts the record into unavailable state; nothing falls back to NBT.
Persist key payloads and deltas without cloning whole state. Implement the strict synchronous
mode as well as the group-commit default.

**Acceptance:** all writes go through the writer; crash injection at many points never yields
a partial transaction, duplicate or lost committed data; strict mode loses no confirmed
operation; a newer schema is refused without modification; bounds hold under a stalled writer.

### ENG-04 · Record lifecycle: async load, readiness, eviction — **L**
- [ ] **Status** — todo

Implement record creation, lookup by id and asynchronous loading of the directory, explicit
loading/ready/unavailable states, eviction of idle or unloaded records and reload on demand.
No server-thread disk reads. Expose readiness to menus and adapters so "empty" and "not ready"
are never confused. Define idempotent recovery on restart. A record is never deleted for being
unreferenced or empty-looking.

**Acceptance:** game/integration tests show open/placement never blocks on disk; eviction then
reload preserves exact contents; operations during loading return defined not-ready outcomes
and are never silently dropped.

### ENG-05 · Engine correctness suite: model, crash and concurrency — **L**
- [ ] **Status** — todo

Own the automated proof that the engine is trustworthy: long-running randomised model tests
across insert/extract/transfer/craft-style compound ops, restart between operations,
kill-at-every-step recovery tests, overflow and missing-mod opaque keys, failed writes, calls
from unexpected threads. Assert invariants (no items created or destroyed except by explicit
operations, no negative/zero residue, no duplicate types). Written alongside ENG-01..04.

**Acceptance:** suite runs in unit/CI, catches deliberately introduced bugs (remove a guard and
see red), deterministic with recorded seeds.

### ENG-06 · Engine scale benchmark and published budgets — **M**
- [ ] **Status** — todo

Run the measurement plan in [`PERFORMANCE.md`](PERFORMANCE.md) against the real engine at the
agreed scales; record hardware, workload, raw numbers, memory per type, recovery time and
limits. Set numeric budgets and state the supported scale. If the compact directory cannot meet
memory targets, evaluate the disk-backed index option before proceeding and record a decision.

**Acceptance:** a written performance report with reproducible method and updated targets that
later phases are held to.

---

## Phase 4 — Main block interface and crafting

**Goal:** the main block is pleasant and safe to use, opening never stalls the server, and
crafting is correct and atomic. Depends on Phase 3. No automation capability is added here.

### GUI-01 · Menu, paged queries and server-authoritative intents — **M**
- [ ] **Status** — todo

Implement the server menu and network protocol for the main block (and later Extenders): request
a page by sort/search/cursor, receive only that page with exact 64-bit amounts and a view
version; player transfers as validated intents; affected-row deltas; bounded packet sizes;
throttling/coalescing of scroll and search. **No distance/reach gate** when opening or
validating the menu (ADR-019): remote-click mods must work from anywhere, including another
dimension. Menu validity comes from the binding, not proximity. Search/sort must not full-scan
on the tick thread (ADR-011).

**Acceptance:** protocol and game tests for page boundaries, stale versions, oversized
requests, move-to/from-player including full inventories, no client mutation without server
validation, and opening/using from far away and another dimension.

### GUI-02 · Client screen and item interactions — **M**
- [ ] **Status** — todo

Build the terminal screen following the interaction and search patterns players know from AE2
and Refined Storage — searchable, sortable, paged list with icons and exact amounts, familiar
take/put gestures, loading/unavailable/error states. Implementation, art and text are original
(ADR-020). Client holds only visible rows; scroll and search are debounced. Keep layout and
hit-testing arithmetic in a client-free helper for unit tests. All text in both language files.

**Acceptance:** manual dev-client checklist passes; unit tests cover geometry; opening a large
cold storage shows loading without a tick stall; no full list is ever received; a visual review
confirms no copied assets or distinctive layout.

### CRA-01 · Ghost 3×3 grid, recipe resolution and preview — **M**
- [ ] **Status** — todo

Per ADR-012: present a ghost crafting grid in the terminal, resolve vanilla/mod/datapack crafting
recipes through the server recipe manager, show result and craftable count from stored amounts
without consuming anything, and handle recipes that cannot be ghost-crafted honestly. Recipe
lookup indexed/cached so modpack-sized tables do not lag the UI; measure it.

**Acceptance:** game tests for shaped/shapeless, components-sensitive ingredients, recipe
remainders, insufficient ingredients, unknown/modded recipes; preview never mutates storage.

### CRA-02 · Atomic crafting execution and bounded batch crafting — **M**
- [ ] **Status** — todo

Consume ingredients and produce result plus container remainders as one engine operation with
exact simulation. Shift-craft in bounded, cancellable batches with progress; concurrent
automation (once I/O exists) cannot spend the same ingredients twice; disconnecting or closing
mid-batch leaves a consistent state with no items in limbo. All user text translated.

**Acceptance:** game tests race crafting against direct engine extraction, force failure
mid-operation and close the menu; items are conserved, never duplicated; a request for a huge
batch yields as predicted and does not freeze a tick.

**Milestone gate — main block verified.** Before Phase 6 starts, the main block must build and
pass its engine, GUI, crafting and lifecycle tests in a dev run. This is the maintainer's
explicit order: the I/O and Extender blocks wait until the main block functions are made and
verified.

---

## Phase 5 — Records, commands and copying

**Goal:** the maintainer's data-retention model is complete: records survive everything except
explicit deletion; administrators can see and manage them; configurable copies let one storage
exist in several places. Depends on Phase 3/4; does not require I/O.

### REC-01 · Persistent record registry, bindings and size accounting — **M**
- [ ] **Status** — todo

Maintain a durable registry of records and known block references (which record each placed
block binds to, by dimension/position, updated on place/break and reconciled on load) so the
system can answer what exists, whether it is currently bound, and how much data each record
occupies. A record's existence never depends on a live block reference. Size accounting may be
an estimate from stored key/row sizes; label it as such if SQLite cannot attribute exact file
bytes.

**Acceptance:** tests show records remain listed after every block is broken or chunks
unloaded; sizes/type counts match engine data; binding references update on break/place and
never cause deletion.

### REC-02 · Administration commands: list, inspect, give existing id — **M**
- [ ] **Status** — todo

Per ADR-010 and Q-15: permission-gated commands to list records with summary and data size,
inspect one record's binding state/type count/amount of a named type, and give a storage block
item bound to an existing id only. Unknown ids refused; no command creates a record; no whole
inventory is printed. Translations in both languages.

**Acceptance:** command tests for permissions, unknown/malformed ids, successful recovery of an
unbound existing record, and no creation path. Output stays bounded for a record with many
types.

### REC-03 · Explicit record deletion and space reclamation — **M**
- [ ] **Status** — todo

Implement deletion only through an explicit confirmed administrative command, per Q-15: refuse
non-empty without confirmation, refuse bound records unless forced with warning, make bound
blocks invalid rather than rebinding them. Deletion removes the record's data atomically; SQLite
file shrinkage is maintenance, not promised immediately. Never invoked automatically.

**Acceptance:** tests for confirmation, forced bound deletion, data really gone and unreachable,
other records untouched, no automatic deletion path exists.

### REC-04 · Configurable copying and multi-location binding — **M**
- [ ] **Status** — todo

Implement the copying config switch and the copy mechanics decided in Q-12 (recommended:
creative pick-block with the switch on, default off). With copying on, placing multiple blocks
bound to one record is allowed; every bound main block opens/uses the same record. With it off,
a second active binding placement is refused visibly and the item stays in hand. Turning it off
later leaves existing copies working. Binding becomes record → set of blocks.

**Acceptance:** game tests for copy creation per chosen mechanic, multi-location shared view,
config off refusal without item loss, turning config off with existing copies, record not
deleted when copies lost. Updates ADR-016 mechanics if the maintainer chooses differently.

---

## Phase 6 — I/O block: the sole automation gateway

**Goal:** other mods can reliably use the storage without the main block ever being exposed.
Only starts after the main block is verified. Depends on Q-06 and Q-13 decisions and SPD-03.

### AUT-01 · I/O block, attachment and inert states — **M**
- [ ] **Status** — todo

Register the I/O block/item with original assets and translations, recipe decided in milestone,
constant-size block entity holding only small direction/rate settings and attachment state.
It attaches by face adjacency to a valid main (and later an Extender) and acts on that
structure's record. Unattached, ambiguous or invalid attachment is inert/not-ready: holds nothing,
creates no record, returns remainder/no extraction. It exposes no storage contents on its own
and never becomes a second store. No distance restriction applies to its settings UI.

**Acceptance:** game tests for direct attachment to main, unattached inert behaviour, break main
while I/O remains, reload, and no item data in I/O block entity NBT.

### AUT-02 · Standard item-handler capability on the I/O block — **M**
- [ ] **Status** — todo

Implement the capability view decided in Q-06 over the engine: virtual slots for all resolvable
types, extraction/reads by slot, insertion routed by stack identity, exact simulation, chosen
per-call stack-size behaviour, stable view semantics, readiness handling, no held items.
Register on I/O faces; main and Extenders expose none. Include unresolvable types' placeholder
behaviour and long-aware public API (exact 64-bit queries) for addons/adapters.

**Acceptance:** contract tests plus game tests with a hopper and at least one external
automation mod; new types can be inserted; overflow never wraps; removing/loading/invalidating
leaves no orphaned items; main block capability is absent.

### AUT-03 · Direction settings, adjustable speed and config ceiling — **M**
- [ ] **Status** — todo

Implement Q-13's accepted choices: block-level direction (recommended input / output / both,
default both), per-block adjustable input/output speed through its settings UI, and a server
config capping the maximum with default unlimited. Rate accounting is exact: passive inserts
accept up to remaining allowance and return the rest; extracts yield up to remaining; simulate
consumes nothing; allowance refills per tick and does not bank; one direction does not starve
the other. Player terminal and crafting are not throttled. Bulk engine transfer remains O(1);
capability calls stay int/stack-bounded. If the maintainer requires active pull/push in Q-13,
add that mode here under the same limits and per-tick work bound; otherwise record it as
deferred.

**Acceptance:** tests for default unlimited, finite limits both directions, 0 pause, separate
budgets, partial returns, simulate no consumption, config ceiling clamping per-block values,
unlimited still not looping per item. GUI settings persist in small block data, not items.

### AUT-04 · Automation compatibility matrix and honest limits — **L**
- [ ] **Status** — todo

Test the I/O block with representative automation available for 1.21.1: vanilla hopper/dropper,
at least one pipe/logistics mod, and AE2 storage bus or RS importer/exporter. Record mod and
version tested, observed behaviour (full scans, oversized stacks, direction handling), and
per-call cost at scale. Write capability limits for users. Native AE2/RS adapters remain parked
unless separately promoted by a decision.

**Acceptance:** a compatibility table with real runs and pinned versions linked from docs; any
unsupported behaviour documented rather than hidden.

### AUT-05 · I/O load and stress verification — **M**
- [ ] **Status** — todo

Drive the I/O block in a running server with synthetic large storages and concurrent automation:
simultaneous input and output, finite rates, default unlimited, multiple I/O blocks on one
record, main broken/replaced mid-transfer, invalidation. Measure tick percentiles, throughput
and heap; confirm idle I/O does no inventory work, no O(N) on tick, no packet/log growth,
items conserved. Publish results and supported-scale statement.

**Acceptance:** measured results meet budgets from ENG-06 or gap is documented and fixed before
moving on; conservation model matches final state under stress.

---

## Phase 7 — Extender block

**Goal:** one storage structure can be extended across many blocks, with interaction and I/O
attachment through Extenders and unambiguous failure when two mains meet. Only starts after the
I/O block is verified. Depends on Q-14.

### EXT-01 · Extender block and structure graph — **M**
- [ ] **Status** — todo

Register the Extender block/item (original assets, translations, recipe decided in milestone).
It has no items and no record id. Build face-adjacency connectivity over main+Extender blocks;
a component with exactly one main is valid, zero mains dormant, two or more mains invalid.
Evaluate on place/break/neighbour change/chunk load; cache result and notify members; no
per-tick traversal. Breaking an Extender drops an ordinary Extender item and never touches a
record.

**Acceptance:** game tests for chains, branches, loops, disconnected Extenders, chunk
load/unload, break mid-chain; topology recomputes correctly and record data untouched.

### EXT-02 · Extender as a proxy for interaction and I/O attachment — **M**
- [ ] **Status** — todo

Make a valid Extender behave as the main block for player interaction and I/O attachment:
right-click opens the same terminal (no distance gate), I/O blocks adjacent to it attach to the
same record exactly as when touching the main. The menu knows which record it targets from the
structure, not from an Extender-owned id. Opening UI on an invalid Extender shows structure
invalid; it never guesses a main.

**Acceptance:** game tests open the terminal through an Extender at various distances,
transfer items and craft through it; I/O adjacent to Extender transfers to/from the same record;
no duplicate inventory or Extender-owned state.

### EXT-03 · Conflict invalidation and dynamic changes — **M**
- [ ] **Status** — todo

Implement conflict handling per Q-14: a component touching two physical main blocks (including
copies of one record) makes the Extender structure invalid. Recommended: Extenders and I/O
attached through them become inert; each main remains independently usable at its own position.
An I/O block adjacent to blocks of two different structures is invalid/inert; an I/O touching
multiple blocks of one valid structure is fine. Structure becoming invalid stops transfers with
defined outcomes (remainder returned, extraction nothing); becoming valid again resumes. No
Extender ever chooses a winner or services both storages.

**Acceptance:** game tests for main–Extender–main, copies, I/O between two structures, I/O
touching multiple blocks of one structure, invalidation and recovery during transfer, and
items never in limbo.

### EXT-04 · Extender scale, memory and persistence checks — **S**
- [ ] **Status** — todo

Measure structure evaluation and memory for long chains and wide trees; confirm no per-tick
structure traversal and bounded update work on changes; confirm chunk save/load of Extenders
contains no inventory data and no record leaks; verify removal of all blocks leaves record
registry intact.

**Acceptance:** measurements and tests recorded in docs; no unbounded tick cost at the chosen
structure limits or a documented limit is enforced.

---

## Phase 8 — Hardening, scale and release

**Goal:** safe to put in a real world with valuable items.

### HRD-01 · Integrated load tests in a running server — **L**
- [ ] **Status** — todo

Drive the real mod in a dev server with synthetic large storages, many copies and I/O blocks,
active players and automation: terminal open/scroll/search, crafting, capability calls, finite
and unlimited rates, saves and checkpoints. Measure tick percentiles and heap; confirm no O(N)
work on tick/open/save, no packet or log growth. Publish results and supported-scale statement.

**Acceptance:** measured results meet budgets set in ENG-06 or the gap is documented and fixed
before release.

### HRD-02 · Crash, power-loss and backup drill — **L**
- [ ] **Status** — todo

Kill a running dev server at many points during heavy mutation and during a checkpoint; restart
and verify the model-checked committed state, no duplicates and no loss beyond the declared
window, strict mode with no loss of confirmed operations, and correct unavailable behaviour on
a deliberately corrupted file. Verify copying the save folder while stopped (or with a
consistent backup method) carries the storages and restoring gives identical contents; document
the backup/restore steps that actually work.

**Acceptance:** a written test record with reproducible steps and results; corruption of the
main file is either recoverable through SQLite/WAL or reported clearly without silent partial
data.

### HRD-03 · Failure UX and observability review — **M**
- [ ] **Status** — todo

Review every failure state end-to-end (loading, unavailable, corrupt, queue full, unknown type,
schema too new, invalid Extender structure, inert I/O, deleted bound record, refused copy):
log once with ids and cause, show clear UI message, refuse rather than lose, never crash the
server or silently return empty. Check no unexpected exception is swallowed; rate-limit repeated
log paths.

**Acceptance:** a failure-injection checklist with observed logs and UI for each row; no path
silently discards or duplicates items.

### HRD-04 · Documentation, config and migration readiness review — **M**
- [ ] **Status** — todo

Write down the durable facts a future maintainer needs: config options and defaults (copy
switch, I/O maximum speed), database location/backup, schema version/migration policy,
commands/permissions, supported scale, known limits (third-party scan cost, per-call int/stack
limits, default durability window vs strict mode), and how the I/O/Extender structure behaves.
Root README stays the maintainer's; provide facts they need. Review config names and defaults
for simplicity (cheap, minimal resource cost).

**Acceptance:** docs consistent with implemented behaviour; config and commands match docs;
migration/backup steps rehearsed.

### REL-01 · Release checklist — **S**
- [ ] **Status** — todo

When implementation is stable: version and tag, changelog, final build through the wrapper with
all tests green, reproducible release artifact, statement of supported NeoForge/MC versions and
known limitations. Maintainer writes the public storefront text; agents supply facts and open
risks.

**Acceptance:** reproducible release artifact, docs updated, all gates and tests green,
maintainer has facts and open risks.

---

## Parking lot

Ideas deliberately **not** committed. Each needs its own decision before work starts.

- **Active I/O push/pull mode** if Q-13 chooses passive-only for the first I/O cut; can be added
  later on the same block under the same speed limits and a per-tick work bound.
- Native AE2/RS network integration for long-aware access without virtual-slot scanning; only
  after base capability and benchmarks show a need; compile-only optional bridges.
- Pattern-based auto-crafting / crafting CPU with recursive ingredient trees, missing-item
  calculation and crafting stock. Large separate design.
- Fluids, gases, chemicals or energy storage — explicitly not planned now.
- Multiple different records connected as one logical network; cables, channels, power or
  wireless terminals.
- Per-face opt-in filters/visibility restrictions on I/O for automation.
- Recipe-viewer (JEI/EMI) transfer integration, recipe book support, favourite/pinned items.
- Import/export or scheduled backup commands, storage statistics, Prometheus-style metrics.
- Port to other Minecraft lines; database schema migration and a new reference audit required.

## Decision log

Decisions are recorded in [`DECISIONS.md`](DECISIONS.md). Roadmap items reference `ADR-nnn`;
open choices reference `Q-nn` in [`OPEN-QUESTIONS.md`](OPEN-QUESTIONS.md).
