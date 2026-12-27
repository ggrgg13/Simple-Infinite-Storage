# Roadmap

This is the live progress tracker for Simple Infinite Storage: NeoForge 1.21.1, a storage block
with unlimited item capacity/types and a crafting table, backed by a save-scoped database, with
automation only through a dedicated I/O block and reach extended by Extender blocks. The first
implementation is in place and under verification/hardening; twenty-one items below have passed
their acceptance criteria. Unchecked items remain work, not implied delivery.

Read [`ARCHITECTURE.md`](ARCHITECTURE.md) for the system shape, [`DECISIONS.md`](DECISIONS.md)
for accepted decisions and [`OPEN-QUESTIONS.md`](OPEN-QUESTIONS.md) for the resolved-question
index. Newly discovered engineering gaps Q-18/Q-19 are recorded there as open.

## Dashboard

| Phase | Theme | Items | Done | Status |
|---|---|---|---|---|
| 0 | Planning baseline | 4 | 4 | **Done** |
| 1 | Feasibility spikes & decisions | 4 | 2 | In progress — packaging/scale/crash and identity pass; Linux run and real-pipe breadth open |
| 2 | Scaffold & walking skeleton | 4 | 3 | In progress — build/assets/lifecycle pass; GitHub Actions build/tests green; deliberate red-run acceptance open |
| 3 | Storage engine core | 7 | 5 | In progress — core/persistence/lifecycle/measured baseline pass; broader adversarial and block-burst stress open |
| 4 | Main block interface & crafting | 4 | 0 | Implemented; protocol/live UI/batch/race acceptance tests open |
| 5 | Records, commands & copying | 4 | 3 | Admin list/inspect/give/delete pass on live dispatcher; copy-burst link to ENG-07 open |
| 6 | I/O block (dedicated ungated gateway) | 6 | 3 | In progress — selector model, port persistence, insert-only input, bounded output and ADR-039 independence from the direct-inventory type limit pass embedded tests; third-party pipe/stress open |
| 7 | Extender block | 4 | 0 | Implemented; full topology/chunk-transition/scale tests open |
| 8 | Hardening, scale & release | 5 | 1 | In progress — operations guide and offline backup rehearsal done; load/crash/failure UX/release open |
| — | **Total** | **42** | **21** | |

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
after the first design review to add the I/O block, Extenders, copying, record commands, no
distance gate and the originality rule. Revised again after the second review: insert-only
unconditional input, active selector-driven output with no readable inventory for other mods,
creative and survival crafting copy mechanisms, loaded-main-only Extender validity, and the new
[`STORAGE-ENGINE.md`](STORAGE-ENGINE.md) data-structure analysis.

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
to Q-01..Q-11 and the new I/O block / Extender requirements into the revised plan; incorporated
the second review's answers and new data-structure and burst-placement analysis.

---

## Phase 1 — Feasibility spikes and remaining decisions

**Goal:** retire the risky unknowns cheaply before committing to implementation. The spikes are
throwaway or test-only code, not the mod's architecture. Each ends with a written result, a
decision update and a recommendation.

**Gates:** planning is frozen and all design questions are resolved. Phase 2 may start once
SPD-01 and SPD-02 have a viable direction; SPD-03 and SPD-04 are already on the path to the
I/O milestone. Full engine work waits for SPD-01. Remaining unknowns in this phase are
engineering measurements, not decisions waiting for the maintainer.

### SPD-01 · Storage-engine spike: SQLite packaging, crash and scale — **L**
- [ ] **Status** — todo (Windows real-jar, scale, crash and packaging pass; Linux execution still unverified)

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
window/queue bounds for ADR-007. Also validate the logical schema in
[`STORAGE-ENGINE.md`](STORAGE-ENGINE.md) enough to catch a fundamental flaw: batched record
creation, key dictionary + entry rows, and 64-bit boundary writes.

**Acceptance:** a documented go/no-go with measured evidence and a packaged-dependency method
that works in the real mod environment. "Works in a plain main method with an unbundled jar"
is not enough.

Evidence (2026-12): built jar bundles sqlite-jdbc 3.55.0.0 and started a real installed
NeoForge server on Windows with only the jar in `mods/`; 10k/100k/1M small-key and 100k
large-key measurements plus force-kill recovery are in [`PERFORMANCE.md`](PERFORMANCE.md).
Linux native execution was unavailable (Q-19), so this row remains open for cross-platform
acceptance despite the Windows go result.

### SPD-02 · Item identity round-trip spike — **M**
- [x] **Status** — done (2026-12: embedded-server identity corpus green)

Verify canonical encoding of ItemStacks in 1.21.1 with count excluded: plain items, damage,
enchantments in different orders, custom names, written books, potions, containers with
contents, and synthetic modded components. Confirm encode → store bytes → decode preserves
exact identity and distinguishes every different stack; confirm the same logical stack always
produces identical bytes; define how registry-aware data and an unresolvable key (missing mod)
are handled. Update ADR-008 with what is actually guaranteed.

**Acceptance:** a round-trip and canonicality test set that includes failure/opaque cases, or a
written finding that changes the identity design.

Evidence (2026-12): `ItemIdentityTest` covers count exclusion, damage, custom name, enchantment
insertion order, potions, written books, container contents, synthetic modded component and an
opaque missing-mod key. ADR-008 records the exact canonical byte guarantee.

### SPD-03 · I/O boundary spike — **M**
- [ ] **Status** — todo

Prototype the reversed I/O boundary over a fake engine. (a) **Insert-only endpoint:** a
standard item handler shaped so pipes/hoppers can push any stack into our I/O without ever
reading stored types or amounts; get a hopper-like caller and at least one real pipe mod
available for 1.21.1 to push new and existing types, including rate-limited partial acceptance
and max-stack-1 items. Confirm what slot count/placeholder contents different callers need and
that none of them can extract a stored type. (b) **Output target check:** have a small active
output loop offer stacks to real target inventories (chest, hopper, a modded storage) and
verify acceptance/refusal behaviour, remainder handling and that targets are never asked to
list our storage. Record observed behaviour and per-call cost.

**Acceptance:** observed behaviour with real automation for push-in and push-out, an
insert-only handler contract that works without exposing contents, and an honest statement of
what external mods can and cannot do at the I/O boundary.

### SPD-04 · Confirm the remaining design choices with the maintainer — **S**
- [x] **Status** — done (planning freeze)

Maintainer answered the last open questions: Q-12 copying switch default **enabled**; Q-15
admin command rules accepted as recommended; Q-16 first I/O version does built-in basic
selectors only (single exact, all, tag, list with optional exclusions/simple amount conditions,
basic AND/OR/NOT composites over item id/tag/exact type/amount thresholds) with deep component
predicates and Create filters deferred; Q-17 input is push-only for the first I/O version with
active auto-pull deferred. All remaining Proposed entries were accepted or recorded as
deferred; see [`OPEN-QUESTIONS.md`](OPEN-QUESTIONS.md) for the full resolved table.

**Acceptance:** every question has a recorded answer, an accepted recommended default, or an
explicit decision to defer it past the phase it gates.

---

## Phase 2 — Scaffold and walking skeleton

**Goal:** a loadable mod with the real main block, recipe and test infrastructure, but only a
stub of storage. Everything here is proven to build and run before engine work fills it in.

### SKL-01 · Scaffold the NeoForge 1.21.1 project — **S**
- [x] **Status** — done (2026-12)

Generate the Gradle project with the dedicated scaffolding tool, not by hand. Set mod id
`simple_infinite_storage`, display name, package, MC 1.21.1, NeoForge pin, ModDevGradle,
Gradle wrapper and Java 21. Confirm the 1.21.1 metadata declares the Java FML loader. Record
final pins in [`../AGENTS.md`](../AGENTS.md); add `.gitignore` for Gradle, run directories and
local database files; add a minimal CI job for build/tests if desired. No optional mod
dependencies yet.

**Acceptance:** clean build through the wrapper produces the jar; dev server starts with the
mod listed and no loader errors.

### SKL-02 · Block, item, recipe and placeholder client assets — **S**
- [x] **Status** — done (2026-12)

Register the main block and block item, a creative tab entry, translations in `en_us` and
`zh_cn`, placeholder model/texture, blockstate, loot table and the shaped recipe (eight chests
around one crafting table) via data generation. The block entity exists but stores only its
binding state. All art and text original.

**Acceptance:** craftable in-game in a dev run, places and breaks, appears correctly in both
language files; recipe is generated from a provider rather than hand-edited output.

### SKL-03 · Block entity binding and lifecycle skeleton — **M**
- [x] **Status** — done (2026-12)

Implement placement/break binding against a small record-id abstraction according to ADR-010:
constant-size block entity data; dropped item carries the id; breaking in survival and creative
retains the record; a fresh crafted block creates a new empty record. Contents are not
implemented yet; the abstraction is replaced by the real engine record in Phase 3. Add game
tests for break and replace, creative break, chunk unload/reload with a sentinel proving no
inventory enters NBT. Copying and full commands come in Phase 5.

**Acceptance:** game tests pass; saved chunk data shows only a fixed small binding, never items
or counts; creative break does not delete the record.

### SKL-04 · Test tiers and CI harness — **M**
- [ ] **Status** — todo (two local tiers green; GitHub Actions build and tests passed on Ubuntu after restoring `gradlew`'s executable bit, run 51366132818; deliberately breaking an assertion to prove CI turns red remains unverified)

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
- [x] **Status** — done (2026-12; memory gap tracked as Q-18)

Implement the chosen identity encoding from SPD-02, collision-safe lookup (fingerprint plus
full-key confirmation), on-disk key payload storage, and the bounded in-memory directory with
key/item handles and compact item-id grouping for selector candidates. Materialise a stack/key
only for a requested type. Handle unresolvable types as opaque preserved entries. The logical
layout is in [`STORAGE-ENGINE.md`](STORAGE-ENGINE.md); no stable slot indices are needed since
no readable external inventory exists.

**Acceptance:** identity and canonicality tests pass for the SPD-02 corpus; a million synthetic
entries do not store full payloads in heap; lookup never treats a fingerprint as sufficient.

### ENG-02 · Operation semantics and 64-bit arithmetic — **M**
- [x] **Status** — done (2026-12)

Implement insert, extract, transfer (including whole-amount bulk transfer as a single count
change), simulate and compound atomic reservation on signed 64-bit amounts (ADR-009). Refuse
overflow and return exact remainders; extracting more than exists yields only what exists;
simulating never mutates anything observable. No operation partially applies.

**Acceptance:** differential tests against a trivial reference model over long-random
sequences, including zero, max-stack, Long.MAX_VALUE and overflow boundaries; simulate followed
by real run matches exactly; a bulk transfer's cost does not scale with quantity.

### ENG-03 · SQLite schema, transactions and group commit — **L**
- [x] **Status** — done (2026-12; crash/strict/schema/back-pressure evidence in PERFORMANCE.md)

Implement the persistence layer per ADR-005/007/023, [`STORAGE-ENGINE.md`](STORAGE-ENGINE.md)
and the SPD-01 result: versioned schema and forward migrations, global key dictionary, entries
(record, key, amount) with engine-checked arithmetic (never unchecked SQL addition), records,
best-effort bindings and I/O port settings; WAL, single writer thread, grouped transactions,
bounded queue, back-pressure, checkpoint scheduling, clean flush on save/shutdown, recovery
with integrity checks. A write failure puts the record into unavailable state; nothing falls
back to NBT. Persist key payloads and deltas without cloning whole state. Implement strict
synchronous mode as well as the group-commit default.

**Acceptance:** all writes go through the writer; crash injection at many points never yields
a partial transaction, duplicate or lost committed data; strict mode loses no confirmed
operation; a newer schema is refused without modification; bounds hold under a stalled writer.

### ENG-04 · Record lifecycle: async load, readiness, eviction — **L**
- [x] **Status** — done (2026-12)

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
- [x] **Status** — done (2026-12; raw numbers and budgets published; Q-18 memory shortfall recorded)

Run the measurement plan in [`PERFORMANCE.md`](PERFORMANCE.md) against the real engine at the
agreed scales; record hardware, workload, raw numbers, memory per type, recovery time and
limits. Set numeric budgets and state the supported scale. If the compact directory cannot meet
memory targets, evaluate the disk-backed index option before proceeding and record a decision.

**Acceptance:** a written performance report with reproducible method and updated targets that
later phases are held to.

### ENG-07 · Many-record burst behaviour: rapid crafting and placing — **M**
- [ ] **Status** — todo

Answer the maintainer's question with evidence: what happens when automation crafts and places
very many storage blocks quickly? Implement and test O(1) 128-bit record id allocation, queued
batched record-row creation, empty-record fast path (no inventory load, empty directory),
best-effort lazy binding updates, and no per-tick iteration over records. Build stress cases:
scripted bursts placing fresh blocks (dense and spread out), place/break churn, many copies of
one record across chunks, simultaneous bulk item mutations. Verify record creation is durable
with/before the world save that persists block references under kill injection; a crash may
leave an extra empty record but never a saved block whose id was not persisted. Measure tick
percentiles, commit latency, heap and database growth; record results in
[`PERFORMANCE.md`](PERFORMANCE.md). Adjust batching/back-pressure or schema if the measurements
require it and record the decision.

**Acceptance:** measured evidence that fresh placement/copying/placing copies do not perform
inventory-sized work or per-record fsync, tick cost does not scale with total record count, and
a crash never loses a committed reference. No arbitrary cap on how many blocks may exist.

---

## Phase 4 — Main block interface and crafting

**Goal:** the main block is pleasant and safe to use, opening never stalls the server, and
crafting is correct and atomic. Depends on Phase 3. No automation capability is added here.

### GUI-01 · Menu, paged queries and server-authoritative intents — **M**
- [ ] **Status** — todo (2026-12: real `AbstractContainerMenu` + `PageAck` routing and AE-style storage clicks implemented, ADR-026; now windowed by whole visual rows for the responsive 1–12-row scrollbar viewport under ADR-027, protocol cap 108 slots. Automated/layout checks and earlier live take/deposit checks pass; complete stale/oversize/remote/manual acceptance and third-party slot-mod runtime remain open.)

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
- [ ] **Status** — todo (2026-12: compact caption-free vanilla-grey terminal implemented under ADR-027: left-aligned search, responsive 1–12-row viewport, row-based draggable/wheel scrollbar, real crafting grid with square `C` and `R` buttons beside the result, unchanged player inventory, on-icon amounts, no blur; approved original dark-chest-framed block art and compact I/O editor implemented under ADR-029; a bound storage item's tooltip shows its 32-hex-digit database record id, while fresh items have no id until placement. ADR-030 turns save into a floppy-icon square with tooltip, restores the Extender's Chinese name, fixes real-inventory tooltips, adds the persisted whole-port redstone gate, sets all three blocks to oak-plank mining properties with axe acceleration, and fixes main-block break particles. ADR-031 gives I/O Port its Chinese name, moves both station recipes to non-storage-block tag frames, and adds lower-right numeric output speed and tick-frequency settings. ADR-032 adds optional JEI crafting recipe transfer: the + button is active for crafting recipes, the server fills real player inventory items first, then stored recipe candidates, and leaves missing cells empty without scanning the whole store. ADR-033 widens candidate detection to all stored variants in directory groups for item ids named by the recipe (up to 1024 per click), async cold-key prefetch/retry, real decoded Ingredient.test; renamed or special-component storage items now qualify, but plain default-component stacks are consumed before special ones and special variants only cover the gap after plain stock is exhausted. Automatic crafting refill refuses special-component templates from storage. Earlier terminal UI observed in live client; full interaction hand-testing, including the latest control placement and viewport handshake, remains open.)

Build the terminal screen following the interaction and search patterns players know from AE2
and Refined Storage — searchable, sortable, paged list with icons and exact amounts, familiar
take/put gestures, loading/unavailable/error states. Implementation, art and text are original
(ADR-020). Client holds only visible rows; scroll and search are debounced. Keep layout and
hit-testing arithmetic in a client-free helper for unit tests. All text in both language files.

**Acceptance:** manual dev-client checklist passes; unit tests cover geometry; opening a large
cold storage shows loading without a tick stall; no full list is ever received; a visual review
confirms no copied assets or distinctive layout.

### CRA-01 · Ghost 3×3 grid, recipe resolution and preview — **M**
- [ ] **Status** — won't do as written (superseded by maintainer direction and ADR-027: ghost crafting removed in favour of a real vanilla 3×3 grid with live recipe result). See replacing real-grid work in ADR-027 and `TerminalCraftingTest`.

Per ADR-012: present a ghost crafting grid in the terminal, resolve vanilla/mod/datapack crafting
recipes through the server recipe manager, show result and craftable count from stored amounts
without consuming anything, and handle recipes that cannot be ghost-crafted honestly. Recipe
lookup indexed/cached so modpack-sized tables do not lag the UI; measure it.

**Acceptance:** game tests for shaped/shapeless, components-sensitive ingredients, recipe
remainders, insufficient ingredients, unknown/modded recipes; preview never mutates storage.

### CRA-02 · Atomic crafting execution and bounded batch crafting — **M**
- [ ] **Status** — won't do as written (superseded by ADR-027: crafting uses real vanilla slot/result consumption, remainders and repeated shift-craft, not engine ghost batches; `C`/close return grid items safely). Open checklist items are tracked under GUI-01/GUI-02.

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
- [x] **Status** — done (2026-12)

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
- [x] **Status** — done (2026-12)

Per ADR-010 (accepted rules from Q-15): permission-gated commands to list records with summary and logical data size estimate,
inspect one record's binding state/type count/amount of a named type, and give a storage block
item bound to an existing id only. Unknown ids refused; no command creates a record; no whole
inventory is printed. Translations in both languages.

**Acceptance:** command tests for permissions, unknown/malformed ids, successful recovery of an
unbound existing record, and no creation path. Output stays bounded for a record with many
types.

### REC-03 · Explicit record deletion and space reclamation — **M**
- [x] **Status** — done (2026-12)

Implement deletion only through an explicit confirmed administrative command, per ADR-010: refuse
non-empty without confirmation, refuse bound records unless forced with warning, make bound
blocks invalid rather than rebinding them. Deletion removes the record's data atomically; SQLite
file shrinkage is maintenance, not promised immediately. Never invoked automatically.

**Acceptance:** tests for confirmation, forced bound deletion, data really gone and unreachable,
other records untouched, no automatic deletion path exists.

### REC-04 · Configurable copying and multi-location binding — **M**
- [ ] **Status** — todo

Implement ADR-016 as accepted in the second review. Freshly crafted block items carry no id.
Placing a fresh block allocates a unique record id and binds it. With the copying switch
enabled: (a) creative-mode pick-block on a bound block yields an item with the same id;
(b) survival crafting of a fresh unbound block together with a bound block yields two bound
blocks of that same id through a custom id-component-aware recipe. Crafting the pair performs
no database write; placing each result binds another main block to the same record. With the
switch off both copy routes are unavailable, a second active binding placement is refused
visibly and the item stays in hand. Turning it off later leaves existing copies working and
does not delete or split records. Binding becomes record → set of blocks. The switch default
is **enabled** (accepted from Q-12).

**Acceptance:** game tests for fresh id allocation on placement only; creative copy; survival
recipe consuming bound+fresh into two bound items and not working on two fresh items; two
copies sharing one record across locations; config off refusal without item loss and disabled
recipe leaving inputs untouched; turning config off with existing copies; losing copies never
deletes the record. Automation-crafted copy bursts are covered in ENG-07.

---

## Phase 6 — I/O block: the dedicated ungated automation gateway

> **Current amendment (ADR-039):** main blocks and valid Extenders now separately expose a
> standard direct item inventory while a record is at or below `automation.maxSearchableTypes`
> (default 10000; `-1` disables), with existing types still usable at the ceiling and the whole
> direct facade closed above it. The I/O block is never bound by this limit: passive input,
> bounded fair search output and exact output work at every type count. Statements below that
> the main block or Extenders expose no item handler, or that automation can only use the I/O
> block, describe the superseded ADR-017/022 baseline and are kept as history.
>
> **ADR-040 refinement:** direct-inventory reads are backed by a volatile bounded projection
> (16,384 decoded identities per service, warmed in 512-key off-thread batches when a main
> binds/loads) so synchronous display scans after restart see representative stacks instead
> of cold empty placeholders. Counts read up to the `Integer.MAX_VALUE` handler ceiling while
> extraction stays one normal stack per call. SQLite remains authoritative and the engine's
> measured 4096-key hot-cache baseline is unchanged. The maintainer's live test on installed
> Create 6.0.10 showed Stock Ticker reading the storage without a 64-per-slot limit in that
> setup; no native Create adapter is included. ADR-041 adds a zero-slot client discovery probe
> so Jade requests server inventory data for main blocks and Extenders; actual stacks still
> come from the server view and shared projection. The maintainer later confirmed Jade reads
> both main blocks and Extenders.
>
> **ADR-042 refinement:** Extenders now carry an empty marker block entity so Create 6.0.10's
> Packager/Stock Ticker discovery accepts them before querying the item-handler capability.
> The marker saves nothing and still shares the main record, engine and projection; live
> Create Stock Ticker confirmation for Extenders after deployment is pending a client restart.
>
> **ADR-043/044 refinement:** the terminal now follows external I/O writers by revision-driven
> push: amount-only keyed patches once per server tick for stable windows, and one bounded
> coalesced full query for membership/amount-sort changes. I/O output refunds refused by engine
> backpressure enter a service-level retry queue that pauses new output, and target exceptions
> or malformed remainders are reconciled against target before/after counts. Live GUI
> responsiveness with active I/O remains for the maintainer to confirm after deployment.

> **Current amendment (ADR-028, UI/art/gate amended by ADR-029/ADR-030/ADR-031):** the gateway now has six independent faces, passive input
> with no speed limit, and per-face visual output classification (two ghost rows plus an
> AE-style text expression). The older single-target/JSON-editor wording below is historical;
> legacy rows are migrated. ADR-029 swaps North/Up button positions, narrows the editor to
> 314×232 with a narrower Apply & save button and a left-shifted divider, and makes empty-hand
> left-click clear a ghost. Automated coverage and live smoke tests (bright UI, JEI overlay,
> real inventory pickup/copy/return, empty-hand left-click removal, six-face save notice) pass;
> actual JEI drag and full manual interaction remain todo. ADR-030 replaces the text Apply
> button with a floppy icon whose tooltip is `Apply & Save` / `应用并保存`, and adds the
> persisted whole-port redstone mode button (`On` / `Off` / `No effect`) that overrides every
> face master for both input and output while preserving per-face channel switches. ADR-031
> adds the numeric output speed and whole-port tick frequency boxes at lower right and makes
> both station recipes tag-only wooden frames that never consume a storage block.

**Goal:** other mods can reliably use the storage without the main block ever being exposed.
Only starts after the main block is verified. Uses the accepted semantics ADR-021 (input) and
ADR-022 (output); depends on SPD-03 and the accepted first-version selector scope.

### AUT-01 · I/O block, attachment and inert states — **M**
- [x] **Status** — done (2026-12: direct attach, unattached inert, main removal, port-row reload and fixed NBT covered)

Register the I/O block/item with original assets and translations, recipe decided in milestone,
constant-size block entity holding only a small port id and attachment state. Direction,
speed limits, target and selector/filter definitions live in the database `io_ports` row, not
in chunk NBT (filters can be long). It attaches by face adjacency to a valid main (and later
an Extender) and acts on that structure's record. Unattached, ambiguous or invalid attachment
is inert/not-ready: holds nothing, creates no record, input returns remainder, output pauses.
It exposes no storage contents and never becomes a second store. No distance restriction
applies to its settings UI.

**Acceptance:** game tests for direct attachment to main, unattached inert behaviour, break main
while I/O remains, reload, settings survive block reload via port row, and neither item data
nor filter lists live in I/O block entity NBT.

### AUT-02 · Input: unconditional insert-only endpoint — **M**
- [x] **Status** — done (2026-12: real hopper, new/existing types, max-stack-1, Long.MAX refusal and no-extract covered; ADR-028 removes the input allowance and adds per-face enable/input and six-face passive acceptance)

Implement ADR-021: an automatable insert-only surface on the I/O block that lets hoppers/pipes
push any stack into the attached record with no filter, under the exact complete identity.
It must not expose stored types, amounts, extraction or a readable inventory; the handler
holds no items of its own. Accept the offered stack fully or return only the unaccepted
remainder: overflow past the signed 64-bit ceiling is refused (O(1)) and never wraps or
deletes; finite input speed allowance refuses/returns the excess; loading/unavailable/invalid
attachment returns the whole remainder. Main block and Extenders expose no item handler.
Active auto-pull from a source inventory is deferred beyond the first I/O version (Q-17
decision) and is not built here.

**Acceptance:** game tests and real pipe/hopper tests push new and existing types, max-stack-1
items, and rate-limited/loading/invalid cases; an insert at Long.MAX_VALUE refuses the excess without
change; no external caller can read or extract a stored type; nothing is voided, duplicated or
acknowledged into a void.

### AUT-03 · Output engine: target acceptance, delivery and tick safety — **L**
- [ ] **Status** — todo (chest accept/partial/full refusal, unstackable delivery, removal/replacement, finite-rate no-banking, per-face independent allowance/cursor, two-face output in one tick, 16-offer tick budget and 250-step random conservation pass; hopper/modded target variants and visual/JEI runtime remain unverified)

Implement the active output loop of ADR-022 over a selector result. For each candidate it
offers a concrete stack to the configured target inventory and learns only whether the target
accepts it (simulated insertion where available, actual insertion when accepted). Storage is
decremented only for what was actually delivered; a target that is full or refuses a type
causes no extraction for that offer. Partial acceptance returns remainder. The loop is bounded
per tick by output speed allowance, target acceptance and an internal tick work budget;
finish/continue next tick from a fair round-robin cursor. Refusing targets use backoff, not a
hot spin. No target is ever asked to list our storage and no external mod can pull arbitrary
contents. Selector evaluation is pluggable; start with single exact type and "all" to prove
the loop, then AUT-04 adds the other built-ins.

**Acceptance:** game tests with chests/hoppers/modded target handlers for accept all, nearly
full, refuse all, max-stack-1 items and target removed mid-transfer; items conserved exactly
(storage + targets) over long random runs; a target that always accepts cannot hold a tick
hostage beyond the work budget; rate limit honoured; default unlimited still bounded per tick.

### AUT-04 · Built-in output selectors: single, all, tag, list, composite — **M**
- [x] **Status** — done (2026-12; unit corpus + versioned port JSON round-trip). ADR-028 replaces the user-facing JSON selector with visual ghost rows and shared AE-style text; see AUT-03/ADR-028 for new verification.

Implement the first-version selector model accepted in Q-16/ADR-022: single exact stored type
(components included); all stored types; by live item tag; by explicit item/tag/type list with
optional exclusions and simple amount conditions; basic AND/OR/NOT composites over item id,
tag, exact type and amount thresholds. Deep arbitrary component predicates and Create-style
filters are deferred beyond this version. Selector definitions are versioned, stored in the
port row and editable through the I/O settings UI with both language files. Single exact uses
direct lookup; tag/list/composites use item-id grouping and indexes; all uses the fair cursor.
Tag reload invalidates cached candidates. Unresolvable types are never matched by a resolved
item tag/list and never cause deletion.

**Acceptance:** unit/game tests for every first-version selector kind and nested basic
composites, exact component-sensitive single/list entries, tag changes, lists with exclusions
and amount conditions, unsatisfiable composites; saved definitions round-trip and version
correctly; no first-version selector performs an unbounded tick scan.

### AUT-05 · Create-style filter conditions (deferred, optional compatibility) — **M**
- [ ] **Status** — todo (deferred beyond the first I/O version; tackle only after AUT-06 passes)

This is a later optional extension, not part of the first I/O release. When tackled, study the
pinned Create source for the filter conditions the maintainer wants (for example
filter item / attribute filter / list behaviour available in 1.21.1; exact supported items and
APIs confirmed before promising them) and implement an optional compatibility adapter that
compiles those conditions into our selector model. Follow ADR-020: learn semantics, call
public APIs where suitable, copy no Create code or assets. Absence of Create or an incompatible
version simply disables this selector kind with an explanatory log/UI message; base selectors
and the I/O block work without it. If some Create condition cannot be represented safely or
verified, document the unsupported part honestly instead of approximating silently.

**Acceptance:** with Create installed, the chosen filter conditions select the expected stored
types and obey tick budget/fairness; without Create everything else works and the kind is
unavailable; optional-mod failure never crashes or disables base I/O.

### AUT-06 · I/O compatibility, selector stress and fairness verification — **L**
- [ ] **Status** — todo

Test with representative automation for 1.21.1: vanilla hopper/dropper and at least one
pipe/logistics mod pushing into the insert-only input; chests/hoppers and at least one modded
container as output targets (AE2/RS may be targets if available, not content readers). Drive
the I/O block with synthetic large storages: simultaneous input and output, finite rates,
default unlimited + tick budget, multiple I/O blocks on one record, identical/overlapping
selectors, large tags, long lists, expensive predicates, target refusing everything or
accepting endlessly, main broken/replaced mid-transfer, invalidation. Measure tick percentiles,
throughput, fairness (no type starved), heap, and confirm idle I/O does no inventory work, no
O(N) tick stalls, no packet/log growth, items conserved. Publish results, compatibility table
with pinned versions and honest limits.

**Acceptance:** measured results meet budgets from ENG-06/measurement plan or gap is documented
and fixed before moving on; conservation model matches final state; compatibility table and
known limits written in docs.

---

## Phase 7 — Extender block

**Goal:** one storage structure can be extended across many blocks, with interaction and I/O
attachment through Extenders, decided by loaded main blocks. Only starts after the I/O block
is verified. Uses the accepted rules in ADR-018.

### EXT-01 · Extender block and structure graph — **M**
- [ ] **Status** — todo

Register the Extender block/item (original assets, translations, recipe decided in milestone).
It has no items and no record id. Build face-adjacency connectivity over main+Extender blocks;
count only **loaded** main blocks in each component: exactly one loaded main is valid, zero
loaded mains (including an unloaded main) dormant/invalid, two or more loaded mains invalid.
An unloaded main is ignored even if physically present. Evaluate on place/break/neighbour
change/chunk load/chunk unload; cache result and notify members; no per-tick traversal.
Breaking an Extender drops an ordinary Extender item and never touches a record.

**Acceptance:** game tests for chains, branches, loops, disconnected Extenders, chunk
load/unload of a main, break mid-chain; topology recomputes correctly and record data untouched.

### EXT-02 · Extender as a proxy for interaction and I/O attachment — **M**
- [ ] **Status** — todo

Make a valid Extender behave as the main block for player interaction and I/O attachment:
right-click opens the same terminal (no distance gate), I/O blocks adjacent to it attach to the
same record exactly as when touching the main. The menu knows which record it targets from the
structure's unique loaded main, not from an Extender-owned id. Opening UI on an invalid
Extender shows structure invalid; it never guesses when two loaded mains are present.

**Acceptance:** game tests open the terminal through an Extender at various distances,
transfer items and craft through it; I/O adjacent to Extender transfers to/from the same record;
no duplicate inventory or Extender-owned state.

### EXT-03 · Conflict invalidation and dynamic changes — **M**
- [ ] **Status** — todo

Implement ADR-018 exactly. Two or more **loaded** main blocks in one connected component
(including loaded copies of one record) make Extenders in it invalid; zero loaded mains also
invalid. Only Extenders and I/O attached through them become inert; each main block remains
independently usable at its own position, including an I/O block attached directly to the main.
If two mains meet at an Extender and only one is loaded, the Extender proxies the loaded one.
When the other chunk loads, the Extender becomes invalid; when one unloads and exactly one
remains loaded, that remaining one is used. Invalidate cached Extender→record mappings on every
such transition so output never keeps targeting a stale record. The confusion this can cause
is accepted by the maintainer and is not the mod's responsibility. An I/O block adjacent to
blocks belonging to two different structures is inert; one touching several blocks of the one
valid structure is fine. Invalid structure stops I/O transfers honestly (input remainder,
output pauses); valid again resumes with no lost items.

**Acceptance:** game tests for main–Extender–main both loaded; one main unloaded → uses loaded
one; loading the second flips to invalid; unloading again re-selects the remaining one; copies
of one record count as two loaded mains; main blocks still open/use directly during conflict;
I/O directly on main unaffected; Extender I/O pauses correctly; items never in limbo.

### EXT-04 · Extender scale, memory and persistence checks — **S**
- [ ] **Status** — todo

Measure structure evaluation and memory for long chains and wide trees; confirm no per-tick
structure traversal and bounded update work on changes; confirm chunk save/load of Extenders
contains no inventory data and no record leaks; verify removal of all blocks leaves record
registry intact. Stress repeated chunk load/unload of competing mains and verify cached
bindings always follow the unique-loaded-main rule.

**Acceptance:** measurements and tests recorded in docs; no unbounded tick cost at the chosen
structure limits or a documented limit is enforced.

---

## Phase 8 — Hardening, scale and release

**Goal:** safe to put in a real world with valuable items.

### HRD-01 · Integrated load tests in a running server — **L**
- [ ] **Status** — todo

Drive the real mod in a dev server with synthetic large storages, many copies and I/O blocks,
active players and automation: terminal open/scroll/search, crafting, insert pushes, selector
output at finite and unlimited rates, burst crafting/placing (ENG-07), saves and checkpoints.
Measure tick percentiles and heap; confirm no O(N) work on tick/open/save, no packet or log
growth. Publish results and supported-scale statement.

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
- [x] **Status** — done (2026-12: OPERATIONS.md, generated config verified, offline backup/restore tested)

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

- **Active auto-pull input** from a source inventory, deferred by the Q-17 decision until after
  the first I/O version; same input allowance and per-tick work bound.
- **Deep arbitrary component predicates** in output selectors, deferred beyond the first
  version; must run incrementally under the tick budget.
- **Multiple output rules per I/O block** with priorities/faces or per-type amount limits; the
  first selector model is one versioned rule per port, extensible later.
- Pattern-based auto-crafting / crafting CPU with recursive ingredient trees, missing-item
  calculation and crafting stock. Large separate design.
- Fluids, gases, chemicals or energy storage — explicitly not planned now.
- Multiple different records connected as one logical network; cables, channels, power or
  wireless terminals.
- Native AE2/RS readable network adapters are **not planned**: exposing stored contents for
  those mods to enumerate would contradict ADR-022. They would require an explicit reversal.
- Recipe-viewer transfer integration for JEI, EMI and REI is implemented as optional
  compile-only bridges (ADR-036); recipe book support and favourite/pinned items remain
  deferred. Original NEI has no NeoForge 1.21.1 release and is not a native target.
- Import/export or scheduled backup commands, storage statistics, Prometheus-style metrics.
- Port to other Minecraft lines; database schema migration and a new reference audit required.

## Decision log

Decisions are recorded in [`DECISIONS.md`](DECISIONS.md). Roadmap items reference `ADR-nnn`;
open choices reference `Q-nn` in [`OPEN-QUESTIONS.md`](OPEN-QUESTIONS.md).
