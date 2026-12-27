# Decision log

Important decisions and the reasoning behind them, especially the parts that will not be
visible from the code later. This file is the project's memory: read it before reopening a
settled question, and record new decisions here rather than only in a commit message.

## How to read and maintain this log

- **Accepted** — agreed with the maintainer, or a direct consequence of a stated requirement.
  Code and plans must follow it.
- **Proposed** — the current recommendation, written down so it can be discussed and tested.
  It is not a promise and must not be presented to the maintainer as settled.
- **Superseded by ADR-nnn** — kept for history. Do not rewrite or delete the old entry; add a
  new one that explains what changed and why. Where the maintainer has explicitly replaced a
  proposed rule (for example exclusive binding), the entry is rewritten to the accepted rule
  with a note saying what it replaced, so the current rule is unambiguous.
- Open choices are in [`OPEN-QUESTIONS.md`](OPEN-QUESTIONS.md); resolved ones are listed there
  with the deciding ADR.
- Decisions from the first design review (I/O block, Extenders, copying, commands, no distance
  gate, originality) were given directly by the maintainer. They are Accepted here even where
  implementation details remain open in a separate question.

---

## ADR-001 · Target NeoForge on Minecraft 1.21.1

**Status:** Accepted (maintainer requirement)

**Decision.** The mod targets Minecraft 1.21.1 on NeoForge, Java 21, and must work on a
dedicated server as well as in single-player. It is not a client-only mod.

**Consequences.** All item data, recipe resolution and mutations are server-side; the client
renders what it is sent and sends intents. The planned toolchain is ModDevGradle with the
1.21.1 NeoForge line; exact pins are confirmed when the project is scaffolded. 1.21.1 requires
metadata to declare the Java FML loader explicitly — a missing loader makes the client reject
the mod at load time even though the build succeeds.

---

## ADR-002 · One storage block first; I/O and Extender later; items only; no power cost

**Status:** Accepted (maintainer requirements and answers to Q-08, Q-09)

**Decision.** The product is one storage block with unlimited item capacity and types plus
crafting-table functionality, delivered and verified first. Two additional blocks follow as
separate milestones: a dedicated I/O block (the only automation gateway) and an Extender block
that extends a main block's structure. They are not part of the main block's first
implementation.

Only items are supported for now; fluids, gases, energy and chemicals are not planned for the
releasable feature set. There is no power, upkeep, channel or per-use resource cost: the recipe
is the cost. The goal is to minimise resource hassle, not to add another consumable.

**Consequences.** The engine's identity is item-specific; no speculative generic-resource
framework. One authoritative record per storage; the I/O block and Extenders are ports and
structure, never separate stores. The first usable milestone is the main block alone; the
"fully usable by automation" requirement completes at the I/O milestone.

---

## ADR-003 · Recipe: eight chests in a ring around a crafting table

**Status:** Accepted (maintainer requirement)

**Decision.** A shaped 3×3 recipe with every outer slot a chest and the centre a crafting
table produces the main storage block.

**Consequences.** Generated recipe data, not hard-coded logic. Default ingredient is the
vanilla chest item exactly as requested; accepting modded chests via a tag is a small later
choice if wanted. The recipe grants an unbound block; id-carrying blocks come only from an
existing record via breaking/copying/command (ADR-010, ADR-016). Recipes for the I/O and
Extender blocks are decided in their own milestones.

---

## ADR-004 · Contents live in a save-scoped database, never in chunk or block-entity data

**Status:** Accepted (maintainer requirement; confirmed again in the review)

**Decision.** All stored item data lives in a database under the world save's own folder.
Chunk data and block-entity saved data contain no items, counts or type lists. The main block
entity holds only a fixed-size record id and binding state; Extenders hold none; I/O blocks
hold neither.

**Why this is stronger than "like AE2".** AE2 does not keep ME contents in an external
database: the 1.21.1 source serialises each storage cell's contents into that cell item's data
components, and the drive holds the cells. Refined Storage 2 in the version studied keeps
storages in a world-scoped `SavedData` repository, still one NBT world-data file. Both
decouple logical storage from the drive block; neither removes the payload from item data or a
world data file. Evidence: [`REFERENCES.md`](REFERENCES.md).

**Consequences.**

- Chunk save/load/unload cost and chunk size are independent of inventory size. Primary
  chunk-ban defence.
- Copying/backing up a save must include the database folder; deleting the save deletes its
  storages; another save never sees them. One save has one database shared across dimensions.
- The block entity cannot reconstruct contents alone; it asks the engine by record id and must
  handle not-loaded and unavailable honestly.
- No fallback writes items into chunk NBT when the database fails.

---

## ADR-005 · Use embedded SQLite in WAL mode as the storage engine

**Status:** Accepted after design review (Q-02; maintainer delegated the choice between database and RS-style persistence). Still subject to the packaging/benchmark spike as a go/no-go on SQLite specifically.

**Decision.** Bundle a SQLite JDBC driver and keep one SQLite database per world save in WAL
mode. Transactions and indexes; full keys and amounts live on disk; a compact directory of
loaded records lives in memory.

**The question asked: is a database necessary, or is Refined Storage's storage approach
enough?** Two things were conflated and are separated here.

- **Logical data structure:** a keyed map from complete item identity to a 64-bit amount, plus
  indexes for search/sort, is the right model and does not itself require a database. Refined
  Storage's abstraction for this (typed resources with long amounts, separate view / insert /
  extract contracts, storage decoupled from the block) is enough as an idea. Our engine uses
  that shape.
- **Persistence:** RS 2.0.10's actual persistence is one world-scoped `SavedData` whose codec
  decodes the whole `UUID → storage` map on load and encodes the whole map on save
  (`StorageRepositoryImpl`; evidence in `REFERENCES.md`). That is fine at ordinary network
  scale but not for this project's requirements of unlimited distinct types with no open/save
  lag and reliable per-operation durability. It materialises every type in memory as NBT
  objects, grows memory and save time linearly with all stored data, rewrites one world-data
  file each save, and has no per-operation transaction journal.

So: **the database is needed for persistence, not for the data model**, and an embedded
database is the practical way to get transactions, crash recovery and indexed paging without
writing a storage engine from scratch. SQLite is chosen over a custom file format or a
pure-Java store for maturity and WAL/ACID properties.

**Costs and risks proven by spike, not assumed away.**

- The JDBC driver ships native libraries, adds roughly ten to twenty megabytes to the jar (to
  measure), and must load on Windows/Linux/macOS and supported architectures inside a mod jar.
- It is a bundled third-party dependency; licence notices must ship; packaging (`jarJar`)
  belongs to the build.
- SQLite allows one writer; our single-writer design makes that an advantage, but the database
  must be private to the engine and never opened by a second connection/process.
- Behaviour and throughput at a million-plus types are unmeasured until SPD-01. If SQLite
  specifically fails packaging or benchmarks, a new decision may choose a pure-Java embedded
  store evaluated on the same criteria — not a silent fallback to SavedData or chunk NBT.

---

## ADR-006 · Rejected persistence substrates

**Status:** Accepted (follows from ADR-004 and the performance requirements)

| Substrate | Why not |
|---|---|
| Block-entity NBT inventory | Violates ADR-004; chunk payload grows with contents; the chunk-ban failure mode we must avoid. |
| Item stack NBT / data components, as AE2 storage cells | The database would be an item stack: copied with the item, limited by NBT/packet size, lost with item destruction, two copies would be two databases. Wrong for a fixed block. |
| One world-scoped `SavedData` NBT map, as RS 2.0.x | Whole map decoded and encoded on every load/save; memory and save stall grow with all stored data; NBT object overhead and practical limits; no per-operation transaction journal. See ADR-005. |
| In-memory only, saved at world save | Loses everything since last save on crash; save becomes an O(N) pause. Not reliable. |
| Custom append-only log / flat file | Requires correct indexing, torn-write detection, compaction, checksums and recovery. Only if the embedded-database spike fails; never a first choice. |

---

## ADR-007 · One authoritative engine, with an explicit durability boundary

**Status:** Accepted (Q-03 delegated to the architect; planning freeze). Exact commit interval and queue bounds are set from measurement.

**Decision.** The engine is the only component that changes stored contents and is
authoritative on the server. Loading is asynchronous and visible as a state. A single writer
persists with group commit: operations apply in memory when accepted and become durable in
batches; a clean world save and shutdown flush everything. A configurable strict mode commits
synchronously before an operation returns.

**The maintainer's requirement:** do not lose items easily, while keeping high I/O throughput.
Group commit is the default balance; strict mode is the zero-loss option.

**What is guaranteed in plain terms.**

- Each insert, extract, transfer or craft is one atomic transaction.
- A committed batch survives any crash or power loss and is fully recovered together.
- A crash can lose only a suffix of very recent accepted-but-not-yet-flushed operations. It
  never leaves a partial transaction, never creates a duplicate, and never leaves random holes
  in committed data. The loss window is bounded by the flush policy and queue limit and is
  kept small; its exact value is measured in SPD-01.
- Clean shutdown and world save lose nothing accepted.
- Strict mode removes the window for accepted operations at the cost of waiting for disk per
  operation. It is documented, configurable and tested on the same crash harness.

**Why this balance.** A raw fsync on every pipe call on the server thread can turn automation
bursts into stutters, which conflicts with the performance requirement. Batching one disk
commit over many operations keeps throughput high. An unbounded queue would merely postpone the
stall and make loss unpredictable, so the queue is bounded and applies back-pressure. Because
one bulk transfer is a single count delta, a huge logical amount does not create huge
persistence work — the delta is small regardless of quantity.

---

## ADR-008 · A stored type is the whole item stack identity

**Status:** Accepted architecture principle (planning freeze); canonical encoding details are verified by the identity spike before implementation

**Decision.** Identity is item plus all data components, count excluded. Keys are compared by
canonical encoded bytes. Hashes/fingerprints only accelerate lookup; a fingerprint match is
confirmed against the full key.

**Why.** In 1.21.1 an ItemStack carries enchantments, custom names, potion contents, book
pages, damage, container contents and modded components. Storing by item id would merge
different stacks and corrupt both. A hash alone is unsafe as final identity because a
collision would silently mix items.

**Consequences.** Keys can be large and belong on disk, not duplicated in every directory
entry. Encoding must be canonical and round-trip exactly. Unresolvable keys (removed mod) are
kept opaque, not deleted (ADR-004). Tests include parameterised and modded stacks. Amount is
never part of the key.

**Implementation guarantee after SPD-02 (2026-12).** Identity bytes are `SISK` magic + format
version 1 + a canonical NBT compound produced from the 1.21.1 single-item codec
(`ItemStack.SINGLE_ITEM_CODEC`) with count removed. Compound keys are written in sorted
lexicographic order at every nesting level; list order is preserved because ordered components
(lore, book pages) are semantic. Floats/doubles preserve IEEE bit patterns. The item id and all
data components known to the running registry participate. `ItemIdentityTest` confirms equal
bytes for count-only differences and enchantment insertion order, and different bytes for
damage, custom names, potion variants, book page order, container contents and a synthetic
modded component; decode restores the same identity. Registry-aware values and missing-mod
ids may fail to resolve later: decode then returns empty, the canonical bytes stay in the key
dictionary untouched, and opaque types are not merged or deleted. The 128-bit fingerprint is a
SHA-256 truncation used only for lookup; the directory compares full cached bytes and reports
a cold miss rather than pretending a fingerprint is enough.

---

## ADR-009 · Amounts are 64-bit, overflow-safe

**Status:** Accepted (maintainer answer to Q-01: 64-bit is sufficient)

**Decision.** Each type has one amount independent of the item's max stack size, stored as a
signed 64-bit integer. Insert adds only what fits without overflowing and returns the rest.
Extraction, consumption and comparison never truncate or wrap. "Unlimited" means no configured
capacity with a practical ceiling around 9.2×10^18 units of one type.

**Consequences.** Amount size does not affect operation cost. Stack limits are presentation and
per-call transfer limits only: an unstackable item can have amount one million. At the
capability boundary 64-bit counts do not fit int or ItemStack; ADR-013 defines the conversion.
Tests cover Long.MAX_VALUE arithmetic, add-to-overflow and extract-all. Arbitrary-precision
amounts are not wanted.

---

## ADR-010 · Records outlive blocks; commands inspect, recover and explicitly delete

**Status:** Accepted (maintainer answers to Q-04 and Q-10)

**Decision.**

- Every storage record has a unique id independent of position. Breaking its block — by a
  player in any game mode including creative, or by any other cause — never deletes the
  record; the dropped block item carries the id so the same storage can be placed again.
- A freshly crafted block has **no id**; it is just an unbound block. Its record id is
  generated only when it is placed, so two fresh blocks placed separately are two records.
- A command can give a storage block bound to an existing id only. It cannot create a new
  record. Unknown ids are refused. This recovers a storage whose binding item was lost.
- Records are never automatically deleted: not when no block remains, not when chunks unload,
  not when the record looks empty, not on failed load or config change. The maintainer's
  reason: it is not feasible to verify that every block has truly been destroyed.
- Commands can list all records and their data size so an administrator can identify what
  exists and delete what is genuinely not needed.
- Deleting a record is an explicit administrative action with confirmation. It is the only
  bulk deletion path.

**Replaces.** The earlier proposed rule that a record is bound to at most one active block.
Multiple deliberate bindings are now allowed when copying is enabled (ADR-016); the exclusive
rule survives only as the behaviour when copying is disabled.

**Consequences.** The database keeps orphans until an administrator deletes them, so a record
registry and size accounting are required, not optional. Logs and listing output must stay
summary-level and never dump whole inventories. Deleting a record that blocks still point to
makes those blocks invalid; they must not silently bind another record. Administration rules
(maintainer accepted the recommendations in the third review):

- `list` is an explicit, paginated admin command showing each record id, type count, logical
  data size estimate and best-effort binding count; never whole inventories.
- `give <player> <id>` requires administrator permission, refuses unknown ids and never
  creates a record; it works whether or not the record is currently bound. Placement still
  obeys the copying switch, so the command is not a bypass.
- `delete <id>` requires administrator permission; a non-empty record needs explicit
  confirmation; a record with known bound blocks is refused unless forced, with a warning that
  those blocks become invalid. Never automatic. Deletion is logical; physical SQLite file
  shrinkage is optional off-thread maintenance.
- Sizes are logical estimates (key bytes, entry rows, overhead share); exact per-record page
  attribution is not claimed. Commands are namespaced and translated in both languages.

---

## ADR-011 · The menu is paged; the client is never sent the whole inventory

**Status:** Accepted (planning freeze; direct consequence of the performance requirement)

**Decision.** Open, scroll, search and sort are queries for bounded pages. Amounts travel as
64-bit values. Client actions are intents executed on the server; replies are affected rows
plus player slot updates tied to a view version. No packet enumerates all types; no save path
serialises live maps into NBT.

**Consequences.** Open cost is bounded by page size, not N. Search/sort need server-side
indexes or bounded query work; sorting all types per keystroke is a full scan and must become
an index or an explicitly asynchronous, cancellable job. The client cannot compute
authoritative amounts or recipe results alone. Payload changes are protocol changes.

---

## ADR-012 · Crafting is an engine operation on a ghost grid

**Status:** Accepted (maintainer answer to Q-05: follow the recommendation)

**Decision.** First version offers a crafting-table mode in the terminal with a ghost 3×3 grid,
vanilla plus datapack/mod-provided crafting recipes from the server recipe manager, result and
craftable-count preview, bounded cancellable shift-crafting, and atomic consumption of
ingredients with remainder handling. It is not pattern auto-crafting and provides no crafting
CPU or crafting stock.

**Why ghost slots.** Real stacks in a grid would take items out of the store into a temporary
inventory that must be saved with the menu or refunded on every disconnect/crash — a second
place where items live. Ghost slots keep every item in the engine until the craft happens.

**Consequences.** Ingredients are reserved and consumed in the same server-side operation that
produces the result; simulation reports exactly what would be consumed/produced. Remainders
(buckets, bottles, modded containers) are handled or the recipe refused, never silently voided.
Repeated crafting runs in bounded batches with cancellation. Recipe lookup must not scan every
recipe per keystroke. Recipes needing a real catalyst in the grid cannot be ghost-crafted and
must be reported honestly. Recipe book/JEI/EMI integration is a later optional item.

---

## ADR-013 · Automation capability is a virtual-slot view, located on the I/O block

**Status:** Superseded for the I/O block by ADR-022 — historical entry only. ADR-039 later deliberately revives a gated direct virtual inventory on main blocks and valid Extenders, not on the I/O block; the "no automation inventory on main/Extenders" survival clause below is therefore also superseded.

**Superseded in substance by ADR-022 (second design review).** The readable virtual-slot view
described below is **not** the design. It is kept to explain why the first proposal was
rejected. What survives: the main block and Extenders expose no automation inventory; the I/O
block is the only place automation touches. What is gone: one readable slot per stored type,
generic extraction and third-party enumeration. Input is now insert-only and output is driven
only by our I/O block's own selectors.

**Decision.** The main storage block and Extenders expose no item-handler capability. The I/O
block provides NeoForge's standard item-handler capability on its faces as a stateless adapter
over the engine. The view offers one virtual slot per stored type. Insertion is routed by the
offered stack's identity regardless of slot; extraction and reads address the type shown at
that slot. Recommended per-call amounts leaving the capability are capped at what the item's
own maximum stack size can carry, so nothing is returned wrapped, truncated or as an oversized
stack. Full 64-bit counts remain available through the mod's own long-aware API; optional
native adapters for long-aware mods are parked.

**Why this shape.** Generic automation knows how to push into any slot and pull from a named
slot, but has no notion of a type not yet occupying a slot. Slot-routed insertion would make
it impossible for a pipe to introduce a new type. Wrapping 64-bit amounts into int would
corrupt counts or hand out stacks a pipe cannot move. AE2's comparable adapter saturates to a
large int stack; our recommendation is more conservative at that boundary, and Q-06 asks the
spike to compare both against real automation.

**Consequences.** A third-party consumer scanning every slot still pays for its own O(N) scan;
we make each access cheap and never scan ourselves. A caller wanting more than a stack calls
again. Slot identity/change notification, not-ready behaviour and unresolvable-type visibility
must be defined and tested with a hopper-like caller and real pipe/storage-bus automation.
Native AE2/RS adapters are optional later work and never a prerequisite. The earlier "every
face of the main block" is replaced by "I/O block only".

---

## ADR-014 · `docs/` is the engineering record, not a code mirror

**Status:** Accepted (maintainer requirement and established habit)

**Decision.** Track `docs/` in git. It holds requirements, roadmap, decisions and reasoning,
open questions, reference pins and verified lessons — material a reader cannot recover from
code. It does not hold code, API signatures or class-by-class design.

**Consequences.** Completed roadmap items stay in place with status rather than being deleted.
Superseded decisions stay with a pointer to the replacement. Root `README.md` is the
maintainer's and is never created or edited by agents. Reasons live in docs and in code
comments where code exists.

---

## ADR-015 · Reference mods are shallow clones in the shared workspace `_references/`

**Status:** Accepted (maintainer requirement; cloning convention from the existing mod)

**Decision.** Reference repositories are cloned outside this repository, into the workspace's
existing `_references/` folder beside the project. Clones are shallow, single-branch, at a
branch/tag relevant to 1.21.1, never committed or added to the build. Pins and verified
findings are recorded in [`REFERENCES.md`](REFERENCES.md).

**Consequences.** The folder is shared with the maintainer's other mod; names must not collide.
The commit hash recorded at clone time is the evidence. References are third-party code under
their own licences and must not be edited. A new Minecraft line means re-checking pins and
findings.

---

## ADR-016 · One storage can be copied to several locations behind a config switch

**Status:** Accepted feature, copy mechanisms and default (maintainer answers in the second and third reviews): the switch is **enabled by default**.

**Decision.** A freshly crafted block item carries no id. A placed block item carries a record
id. When the copying config is enabled, placing an id-bearing item while the record already
has active blocks creates another main block bound to the same record. Several placed blocks
in different locations then all read and write the same storage through the engine. The
previous exclusive-binding rule is replaced by this configurable behaviour; with the switch
off, exclusive binding applies and duplicate placement is visibly refused.

Two player-facing copy mechanisms are accepted:

1. **Creative-mode pick-block** on a bound block gives an item carrying the same record id.
2. **Survival crafting copy:** a fresh, never-placed block (no id) crafted together with a
   bound block (with id) yields **two bound blocks with that same id**. The pair becomes a pair
   of copies; the id-bearing original is not destroyed, and no new record is created. This is
   a custom recipe matching the id component, implemented in the copying milestone.

The config switch governs both mechanisms and is **enabled by default** (maintainer decision),
because survival copying is a required feature. Servers that want strict exclusive binding can
turn it off.

**Why it is coherent.** There is still one record and one authority. Copies are additional
views, not replicas; there is no synchronisation and no chance of divergence. Copies in
different chunks unload independently; the record lives in the database.

**Consequences.** Binding is record → set of block references, not a single owner. The
retention rule is unchanged: losing any or all copies never deletes the record. A copied item
is a genuine duplication vector by design only when the config allows it; with the switch off
it cannot be used to open a second path. Turning the switch off later stops new copies but
does not break, delete or split existing ones. Crafting a copy touches no database state;
only placing a resulting block adds a binding. The existing-id give command is administrator
recovery tooling, not the survival copy mechanic. Extender validity counts **loaded** main
blocks, so two loaded copies adjacent to one Extender structure still invalidate that
Extender structure (ADR-018).

---

## ADR-017 · The I/O block is the sole automation gateway, bidirectional with adjustable speed

**Status:** Superseded in part by ADR-039 (2026-12): main blocks and valid Extenders now expose a direct item inventory while within the configured type limit. The I/O block remains a dedicated ungated gateway with adjustable speed; refined by ADR-021 (input) and ADR-022 (output). First-version selector scope and deferred parts are recorded in ADR-022.

**Decision.** Automation cannot insert into or extract from a storage block directly; the
main block exposes no item capability for it. A dedicated I/O block attaches to a valid main
or Extender structure and handles both input and output and the operations automation needs.
Its transfer speed is adjustable. A server config caps the maximum speed; the default maximum
is unlimited (bounded only by the data structure's 64-bit amount and by the caller/destination).
The I/O block is delivered after the main block is implemented and verified.

**Second-review clarification.** "Both input and output" does not mean a readable inventory.
Input is an unconditional insert-only endpoint for items pushed to us (ADR-021). Output is an
active operation of our I/O block using our own selectors/filters, checking only whether the
target inventory accepts the offered stack; no other mod reads or pulls arbitrary stored
contents (ADR-022). Transfer speed is adjustable per I/O block, separate proposed input and
output allowances in items per tick, with a config ceiling default unlimited. Unlimited means
no item-rate throttle; output loops are still bounded per tick by target acceptance and an
internal tick work budget, and never loop once per stored item for a bulk logical amount.

**Consequences.** One adapter location to test for insert compatibility, target acceptance
and rate limiting; the main block's terminal is not an automation inventory and its transfers
are not throttled. Idle or fully blocked I/O does no unbounded work. First-version filter
kinds are in ADR-022. Active auto-pull for input is deferred until after the first I/O version
(ADR-021). Invalid attachment or conflict puts the I/O block in an inert/not-ready state: it
never creates a record, exposes a stored inventory, or falls back to direct storage access.

---

## ADR-018 · Extenders form a single-main structure; two mains make it invalid

**Status:** Accepted (maintainer answers in the second review; Q-14 resolved)

**Decision.** Extender blocks connect to a main block and to each other to form one structure.
An Extender acts as an extension of its main: it can be interacted with like the main block
(opens the same terminal) and I/O blocks can attach to it exactly as to the main. Extenders
hold no items or record id of their own.

**Connectivity** is face adjacency only; corners and diagonals do not connect.

**Validity depends only on loaded main blocks.** In a connected component of main+Extender
blocks:

- exactly one **loaded** main → Extenders are valid and proxy that main;
- zero loaded mains (including a main present but in an unloaded chunk) → Extenders are
  invalid;
- two or more loaded mains → Extenders are invalid and can never choose between them.

An unloaded main block is ignored even if it physically touches the structure. If two mains
meet at an Extender and only one is loaded, the loaded one is used. Loading the other chunk
then makes the Extender invalid; unloading one later leaves the other as the unique loaded
main. The maintainer explicitly accepts any confusion this causes and it is not the mod's
responsibility. There is never a tie-break between two loaded mains.

**On conflict only Extenders and I/O are prohibited, never main blocks.** Extenders in an
invalid or dormant component are inert; an I/O block attached through them is inert. Each
main block remains independently usable at its own position: its terminal works, and an I/O
block touching that main directly still works. An I/O block adjacent to blocks of more than
one structure is likewise inert rather than guessing.

**Consequences.** Structure membership is derived by graph connectivity and load state, then
cached; no per-tick traversal. Events that change it: block place/break, neighbour changes,
chunk load and chunk unload. Cached Extender→record mappings are invalidated/recomputed on
those events so the unique-loaded-main rule always decides. Breaking an Extender only changes
topology and drops an ordinary Extender item; no data is affected. I/O whose structure becomes
invalid stops transferring with honest remainder/no-extract outcomes until valid again.

---

## ADR-019 · No distance limit on opening or using the storage UI

**Status:** Accepted (maintainer requirement)

**Decision.** The mod adds no "player must be within N blocks" check to opening or using the
storage terminal, on a main block or an Extender. Other mods implement remote block clicking;
a distance gate here would make their legitimate remote access fail. The server accepts the
terminal request regardless of distance or dimension and validates correctness and authority
instead: valid player/menu, the target block still exists and belongs to the record, the
record is ready, and each mutation is authorised and executed server-side. The menu is kept
valid by binding, not by proximity; its validity check must not use a reach/distance test.

**Consequences.** No `withinReach`/distance gate in the open or menu-validation path. This is
not a claim that any player may do anything: server-side validation remains, and spectators
remain read-only for mutations unless decided otherwise. Protection/permission hooks a server
administrator deliberately installs are separate from our own distance rule. A block in an
unloaded chunk may still show loading/unavailable; that is a readiness state, not a distance
refusal. Remote access makes packet validation and rate limiting of scroll/search more
important, since clients can issue requests without being nearby. Tests must open and use the
UI from far away and another dimension.

---

## ADR-020 · Original implementation; references are for ideas and verification only

**Status:** Accepted (maintainer requirement; non-negotiable)

**Decision.** Simple Infinite Storage must not plagiarise other mods. AE2, Refined Storage and
any other reference may be studied for concepts, behaviour and interaction patterns only. No
source code, class/method text, mixins, algorithms copied line by line, data generators,
assets, textures, models, sounds, language strings, recipes or distinctive layouts may be
taken from them. Implementation is written independently from our own architecture notes.
Reference checkouts stay outside the repo and are never bundled.

**Consequences.** `REFERENCES.md` stores behavioural findings with evidence for verification,
not implementation to transcribe. When coding, work from `ARCHITECTURE.md`, not side-by-side
with upstream source. Public API calls needed for optional interoperability are fine; copying
their implementation is not. UI follows AE2/RS interaction and search *patterns* for
familiarity, with original implementation and art. If a design would be indistinguishable from
another mod's distinctive expression, change our design. This rule is repeated in
[`../AGENTS.md`](../AGENTS.md) and applies to every contributor and agent.

---

## ADR-021 · Input is unconditional and insert-only; overflow is refused, not deleted

**Status:** Accepted (maintainer answers in the second review); direct main/Extender inventory is added separately by ADR-039. The I/O block's own insert-only overflow and remainder rules below are unchanged.

**Decision.** Other automation pushes items into the I/O block through an insert-only
endpoint. Every offered stack is stored under its exact identity with no filter, whitelist or
capacity check. The I/O block does not publish the stored types or amounts. If adding an
amount would exceed the signed 64-bit ceiling (ADR-009), only the addable part is accepted and
the excess is returned as remainder; the stored amount is unchanged. The maintainer allowed
either refusing or deleting the excess by lower cost; **refusing** is chosen because it is
equally O(1) — the overflow-safe arithmetic already computes the legal remainder — and never
destroys an item. Input is throttled only by the adjustable input speed allowance; a refused
allowance is returned, not deleted. Loading/unavailable/invalid attachment returns the
remainder. The first I/O version is **push-only** from automation's side; active auto-pull from
a source inventory is deferred until later (maintainer decision, third review) and is not part
of the first I/O implementation.

**Consequences.** Input handler compatibility is much simpler than exposing storage: a pipe
only needs a place to insert. The spike must verify how hoppers/pipes treat an insert-only
handler that reveals no stored stacks. Input never reads or enumerates the storage's type set
beyond locating the same key for amount addition. Terminal transfers and crafting are not
subject to this automation input allowance.

---

## ADR-022 · Output is active and selector-driven by our I/O block only

**Status:** Accepted for the I/O block (maintainer answers in the second and third reviews); the exclusive-no-direct-inventory part is superseded by ADR-039. **Supersedes ADR-013 in substance for the I/O block.** First-version selector scope is fixed below.

**Decision.** No mod, pipe or storage bus is given an extraction or content-listing inventory
for the infinite storage. The main block, Extenders and I/O block expose no readable view of
stored types or amounts. Output is performed by our I/O block: our own selector chooses what
to send and how, and the only external check is whether the configured target inventory accepts
the offered stack.

**First I/O version selector scope** (maintainer accepted the recommendation in the third
review): built-in selectors only —

1. single exact stored type (item plus components);
2. all stored types;
3. by live item tag;
4. an explicit item/tag/type list with optional exclusions and simple amount conditions;
5. basic composites AND / OR / NOT over item id, tag, exact type and amount thresholds.

Deferred beyond the first I/O version: arbitrary deep component predicates and Create-style
filter conditions. Create support is a later optional compatibility adapter, with exact
supported conditions verified against the pinned Create source and no copied implementation.
The selector model is versioned and extensible; deferred kinds must fit the same internal
predicate model and tick budget when added.

**Why.** Letting other mods inspect an unlimited type set makes their scan loops an unbounded
external performance cost we cannot control. Inverting the direction — external mods only
offer items in or accept concrete stacks out — bounds their interaction to what they push or
accept. It also avoids handing other mods a semantics-breaking pseudo-inventory where amounts
exceed int/stack limits. The trade, accepted by the maintainer, is that external automation
cannot pull an arbitrary type on demand; output must be configured on our I/O block.

**Consequences.** The engine's directory/item-id grouping must serve selector queries
(ADR-023, `STORAGE-ENGINE.md`). Single-item selection is a direct lookup; tag/list selection
uses item-id grouping and live game tags; "all" is a fair cursor; basic composites use the
same indexes. Any future arbitrary predicate may be O(N) and must run incrementally across
ticks. Output pushes only into targets that accept the
offered stack in simulation/insertion; storage is decremented only for what is delivered. The
output loop is bounded per tick by speed allowance, target acceptance and an internal work
budget; "unlimited" is not an unbounded tick loop. Active pull from our storage by an external
mod is rejected, not merely unsupported. Optional native adapters that would let other mods
read contents are parked and would contradict this decision unless explicitly superseded.

---

## ADR-023 · Logical database structure and many-record creation

**Status:** Accepted baseline for implementation (planning freeze). Details in [`STORAGE-ENGINE.md`](STORAGE-ENGINE.md). Exact physical tuning (indexes, page sizes, batching constants) follows measurements and is recorded as amendments, not as silent drift.

**Decision.** One save-scoped SQLite database with a small fixed set of logical tables:
records (one tiny row per storage record); a global key dictionary (canonical identity bytes
stored once, with fingerprint and item id for lookup/indexing); entries keyed by
(record, key) holding the signed 64-bit amount; best-effort binding references; and I/O port
settings including selector definitions. Amounts are updated by engine-computed checked
arithmetic, never unchecked SQL addition. Zero amounts remove their entry row; no virtual slot
indices are needed. Loaded records keep a compact in-memory directory (fingerprint, amount,
key/item handles) built asynchronously; full keys stay on disk.

**Many records.** Rapid crafting/placing does not create a record during crafting of copies;
only placing a fresh block allocates one. Allocation is O(1) single-threaded 128-bit id plus a
small queued row insert, batched by group commit, with no inventory load for an empty record.
Copies share one record and only add a best-effort binding. Record creation is flushed with or
before the world save that persists the block reference. No operation iterates all records on
a tick. Empty records are retained by policy (ADR-010) and removed only explicitly.

**Consequences.** Burst creation cost is bounded by batched small writes and Minecraft's own
blocks, not by item payloads or per-record files. The design has to be measured (SPD-01,
ENG-07). Key dictionary garbage collection is limited to rows no entry references. Admin
size reporting is logical/estimated because SQLite page allocation is not per-record exact.

---

## ADR-024 · Measured durability boundary and storage implementation details

**Status:** Accepted (engineering amendment allowed by ADR-007/023; measurements in
[`PERFORMANCE.md`](PERFORMANCE.md))

**Decision.** The first implementation fixes these concrete choices:

- Group-mode writer: bounded queue 4096 batches, batch up to 512 deltas, 2 ms linger,
  SQLite `synchronous=FULL` with WAL and periodic passive checkpoints. Strict mode waits for
  each operation's commit; group mode returns after in-memory apply.
- The server flushes dirty group work at the end of each tick and on `ChunkDataEvent.Save`
  (before chunk bytes are written). This bounds the ordinary process-crash loss window to a
  suffix of the current tick and ensures a record id is durable before a chunk naming it.
- A second internal **read-only** connection on the same WAL database serves asynchronous
  directory/key reads so they do not block commits. It is owned by the engine and never shared
  as an external/write connection. The earlier wording "never opened by a second connection"
  is amended to "never opened by another process or external writer".
- Key dictionary rows are retained when a record is deleted. Selectors may refer to exact types
  by durable key id; reusing an id after deletion could match a different new type. The cost is
  small unreferenced key rows; dictionary GC is deferred (ADR-023 allowed this).
- `PRAGMA quick_check` runs on open; a non-ok result refuses the database. Schema version and
  migrations remain transactional and a newer schema is never modified.

**Why.** The measured 1M-type workload needs no per-operation fsync in default mode, while the
tick/Save flush makes the plain-language loss guarantee easy to reason about. The read-only
reader is necessary for asynchronous cold loads without stalling writer commits. Retaining key
ids removes a selector correctness hazard for negligible space.

**Rejected alternatives.** Blocking server-thread reads on one connection (violates no
blocking disk on tick/open); unbounded queues (memory loss risk); deleting key rows eagerly
(breaks durable exact-type selectors); relaxing SQLite synchronous in default mode (weaker
power-loss claim than ADR-007 states).

---

## ADR-025 · Shaped recipes use item tags for every ingredient

**Status:** Accepted (maintainer instruction, 2026-12; implemented in `ModRecipeProvider`)

**Decision.** All shaped survival recipes are generated from item tags rather than hard-coded
item ids. The storage block uses `c:chests` for its eight chests and
`c:player_workstations/crafting_tables` for the centre; the I/O port uses `c:ingots/iron`,
`c:dusts/redstone` and our `simple_infinite_storage:hoppers` tag; the Extender uses
`c:ingots/iron` and our `simple_infinite_storage:storage_blocks` tag. Our two owned tags ship
with the vanilla defaults (hopper; our storage block) so recipes work out of the box, and
datapacks or mods can add members without replacing the recipes. The special storage-copy
recipe is unchanged: it is a dynamic recipe over bound storage blocks, not a shaped recipe
with replaceable ingredients.

**Why.** Modded chests, workstations, ingots and dusts commonly join the NeoForge `c:` tags;
hard-coded vanilla ids would silently exclude them. Owned tags cover the two categories with
no established cross-mod tag so pack authors still have an extension point.

**Rejected alternatives.** Keeping vanilla item ids (breaks the maintainer's requirement);
making up `c:hoppers` without an ecosystem convention (would claim compatibility that most
mods do not implement); rewriting recipes at runtime (datagen tags already resolve through
the normal recipe manager and datapack reload).

---

## ADR-026 · Terminal is a real vanilla container menu with AE2-style storage clicks

**Status:** Accepted (maintainer GUI feedback, 2026-12; implemented and live-verified on a
Windows graphical client; third-party interaction-mod verification remains open)

**Decision.** The terminal is an `AbstractContainerScreen` backed by a real
`AbstractContainerMenu`. The menu holds 45 virtual storage rows plus 36 ordinary player
inventory slots. Player slots, the carried stack, vanilla pickup/split/swap/drop/drag and
third-party mods that hook container screens use the ordinary slot path. The server intercepts
clicks on the virtual rows and applies the following AE2-aligned storage actions:

| Input on a storage row | Action |
|---|---|
| Left-click, hand empty | Extract up to one max stack onto the cursor |
| Right-click, hand empty | Extract half of the available stack (rounded up) onto the cursor |
| Left-click holding a stack | Deposit the whole held stack into storage, on any storage cell including an empty one |
| Right-click holding a stack | Deposit exactly one item |
| Shift-left-click | Move up to one max stack directly into the player inventory |
| Shift-right-click | Pick up one item onto a matching, non-full cursor stack |
| Middle-click (pick-item) | Add the stored type to our ghost crafting grid |
| Number keys, Q, double-click pickup-all, drag distribution | Not a storage action; same as AE2 ignoring them on network slots |
| Shift-left-click a player inventory stack | Deposit that whole stack into storage |

The client keeps only a bounded page. Display stacks and 64-bit amounts arrive in the paged
side-channel; row-key routing is committed only after a `PageAck` confirms that page is on
screen, so an in-flight vanilla click can never be resolved against a newer search/sort page.
Ghost crafting uses the same authoritative preview that echoes the server's nine-cell grid.

Presentation follows the maintainer's direction: the silhouette is terminal-like (narrow
left control rail, title and search header, item grid, crafting bay below, player inventory at
bottom), while colours and bevels are original artwork built from the vanilla container
palette. Storage amounts are drawn on the icon as compact labels with no exact-amount tooltip
line. The world is dimmed without menu blur because `AbstractContainerScreen` uses vanilla's
transparent container background. Search is focused on open, retains a visible hint, clears on
right-click and releases focus on Enter. Sorting uses rail buttons with an active direction
arrow; paging uses rail buttons and mouse-wheel scrolling over the grid, with page status in
the panel. The 1.21.1 AE2 source pinned in `REFERENCES.md` was read for semantics only; no code,
text or art was copied.

**Why.** A plain custom `Screen` reimplemented mouse handling and bypassed `Slot`/`Menu`, so
vanilla gestures and mods such as Mouse Wheelie/Mouse Tweaks could not see or safely interact
with it. A real menu fixes the contract rather than special-casing one mod. The acknowledge
boundary and authoritative ghost echo close the stale-row and optimistic-UI races the old
screen had.

**Rejected alternatives.** Keeping custom click packets on a plain screen (incompatible with
vanilla slot hooks); a server-driven cursor stack outside the menu (duplicates vanilla
carried state); copying AE2's texture or widget code (violates ADR-020 and the maintainer
asked for vanilla-style original art).

**Open part.** Mouse Wheelie's current releases are Fabric-only (pinned evidence in
`REFERENCES.md`), so they cannot load natively on this NeoForge 1.21.1 instance. Native
container hooks are in place and the vanilla menu path is live-verified; a native NeoForge
slot-interaction mod has not yet been run against the terminal. Block textures and final art
direction are still for maintainer discussion; this ADR fixes the UI foundation only.

---

## ADR-027 · Real crafting grid and compact scrolling terminal supersede ghost crafting

**Status:** Accepted (maintainer direction, 2026-12). Supersedes ADR-012 and amends ADR-026's
paging/compact-layout details.

**Decision.** Drop the ghost crafting grid. The terminal menu now owns a real vanilla 3×3
`TransientCraftingContainer`, a vanilla `ResultSlot` and the ordinary recipe-manager result
refresh. Items taken from storage or player inventory are real stacks on the cursor and in the
grid; placement, splitting, dragging, result pickup, remainders and shift-crafting use stock
container logic. Shift-clicking the result crafts repeatedly into the player inventory;
shift-clicking grid stacks returns them to the player inventory; shift-clicking player stacks
deposits to storage. A compact rail button `C` clears the real grid back to storage. Closing
returns grid items to storage first, then player inventory, then drop; items are never voided.

The screen is compact and caption-free: no Storage Terminal title, Crafting, Inventory or
ghost hint labels. Search is left-aligned at the top of a narrower 214×286 body; the storage
viewport shows 63 rows (nine columns by seven) and renders only those fixed rows. Navigation is
a proportional draggable scrollbar beside the grid plus mouse-wheel scrolling over the grid;
the server returns a clamped window starting at the requested row. The real 3×3 crafting grid
occupies the middle rows aligned with the storage grid's left edge, with its result to the
right. The player inventory keeps its unchanged nine-column, three-row-plus-hotbar structure.

The approved art direction is implemented: original plain oak cabinetry for the main storage
block with a horizontal front (iron latch), a plain spruce joiner's crate for Extender, and a
wooden I/O housing with a small iron port and horizontal front. The I/O settings editor uses
the same vanilla grey container palette and sharp background as the terminal, with a compact
non-overlapping form layout.

**Why.** The maintainer identified ghost-slot interactions as incompatible with vanilla and
AE2 crafting expectations, and asked for denser original vanilla-style UI with bounded
rendering and a scrollbar instead of pages.

**Verification.** Automated: real menu click tests cover pickup→place→result, cake bucket
remainders, repeated shift-craft, grid shift-return, and close fallback; geometry tests cover
the compact layout, fixed 63-row viewport, scrollbar thumb/drag math and wheel clamping.
Live in-game layout/crafting hand-testing is intentionally left primarily to the maintainer.

### ADR-027 amendment — responsive rows, row scrolling and per-block preferences

Maintainer GUI-scale-4 feedback showed fixed seven rows overflow a short logical screen. The
viewport now chooses 1–12 visible rows from the actual logical screen height (`rowsForScreenHeight`)
and negotiates that count with the server, which rebuilds the menu/slot positions with matching
generated per-row textures. Bottom bevel padding is included in the fit calculation.
Scrolling is measured in whole visual rows of nine items, not individual entries. The wheel is
consumed only over the item-free scrollbar; over item/inventory slots it is passed to vanilla
and third-party gesture mods. Item tooltips are explicitly rendered after the container.
`Clear grid` moved beside crafting. Rail toggles `F` (auto-focus search, default off) and `R`
(storage-first crafting auto-refill, shift-craft capped at one normal result stack) plus sort
mode/direction are stored per main storage block entity. Search input intercepts all keys
except Escape while focused, releases focus on outside click and Enter. Sort tooltips were
shortened. Auto-test suite at this amendment: 53 green; the new interactive combinations still
need maintainer client verification.

### ADR-027 amendment — crafting controls beside the result and storage item id tooltip

The `R` crafting auto-refill toggle left the left rail and now sits in the crafting bay beside the
grid-clear action. Both actions are square 20×20 vanilla buttons in a right-aligned row to the
right of the result slot: `C` clears the real grid, `R` toggles auto-refill (`R*` while active),
and each has a localized tooltip. The left rail keeps the three sort buttons and `F`. Button
positions move with the dynamic row count just like the crafting slots.

The Infinite Storage Block item appends its registry id `simple_infinite_storage:storage_block`
as a dark-grey tooltip line for every variant, including bound and copied stacks. This is the
item id used by commands and recipe viewers, not the storage record id.

Automated verification at this amendment: 56 tests green, including item tooltip id coverage
and square-action geometry across rows 1–12. Live visual confirmation is still with the
maintainer.

---

## ADR-028 · Six independent I/O faces, passive input and visual output classification

**Status:** Accepted and implemented (maintainer design review, 2026-12). Supersedes the
single-input/single-target and JSON-selector UI parts of ADR-021/ADR-022; their core
non-readable-gateway and tick-budget rules remain. The editor dimensions/geometry, ghost
left-click removal and block-art/name decisions below are amended by ADR-029; the face model,
classification semantics and real-menu guarantees remain.

**Faces.** Version-2 port settings contain six independent endpoints (`up`, `down`, `north`,
`east`, `south`, `west`), each with `enabled`, `inputEnabled`, `outputEnabled` and its own output
classification. All enabled faces participate concurrently; output faces have independent
allowances, cursors and backoff. `All on/off` changes only the six face masters, preserving each
face's channel and classification configuration. Fresh ports enable passive input on all faces
and disable output. Version-1 rows migrate: old input switches all faces, old output applies to its
target face, and simple ALL/ITEM/TAG selectors become equivalent text terms; unsupported legacy
compound selectors safely start empty and log a warning.

**Input.** Input is only external push through an insert-only per-face capability. There is no
pulling loop, no `inputSpeed`, no `maxInputSpeed` config and no per-tick input allowance. A
disabled face or one with input off refuses everything; an enabled one accepts up to the engine's
64-bit ceiling, remaining atomic and returning only the unaccepted remainder. Output speed remains
a separate port-level allowance and each output tick stays bounded by the scan/offer budgets.

**Output classification UI.** The compact 320×232 vanilla-grey editor has no drawn title. A
persistent six-button selector sits left (top-centre Up; West/North/East; bottom-left Down,
bottom-centre South), with selected outline and input/output markers showing every face state.
Face enabled plus All on/off share one row; Accept input and Enable output share the next.
Each ghost row has square `N` (match NBT/components), `D` (exact damage) and `W`/`B`
(whitelist/blacklist) buttons on its left; active `N*`/`D*` and hover tooltips expose state.
Two rows of nine ghost targets and one text field follow, without the removed title/passive
labels. A two-line legend explains `space = AND`, `| = OR`, `! = exclude` and the term prefixes.
Apply & save moves into the left column below the face buttons and serializes all six faces.

The lower inventory is a real 36-slot `AbstractContainerMenu`, not a ghost copy: vanilla pickup,
split, swap, drag and shift-transfer work normally. Carrying a real stack onto a ghost slot
copies its prototype without consuming or moving the carried stack; right-click clears a ghost.
The menu makes JEI's normal ingredient/bookmark overlay render beside the editor. JEI ghost
dragging uses its typed handler as a compile-only optional bridge; without JEI the same editor
still works from the real inventory. Each row independently toggles component and durability
matching as specified above; count is ignored.

**Rule semantics.** Whitelist rows and the text expression form a positive union; blacklist rows
are global vetoes applied after the union. Empty rows and an empty text expression contribute
nothing; bare `*` explicitly selects all items. The text expression and terminal search share
one parser: whitespace=AND, `|`=OR, leading `!`=NOT on the next term, higher precedence than AND,
which is higher than OR. Terms are bare display name, `@mod`, `#tag`, `*item id`, `$tooltip`.
`!` is our extension; pinned AE2 supports the other prefixes and precedence. Output expressions
accept only server-stable `#`, `*`, `@modid`; bare names and `$tooltip` are terminal-only because
they depend on language/client mods. Terminal `$` uses server-reconstructible tooltip text only.

**Performance boundary.** Parsing happens on apply, never per candidate. Output scans remain
budgeted and cursor-based per face, read only resident keys and decode concrete candidates;
opaque keys are preserved. Exact ghost/ID/tag terms reuse item-id/composite-key lookups available
in the directory; restrictive `*`/negation streams under the same budget instead of copying the
whole matching set. Terminal queries remain incremental, debounced and cancellable. No benchmark
claim is made yet beyond the existing bounded-loop tests.

**Verification.** Automated suite: 63 tests green, including search precedence/negation and
output-only validation, ghost NBT/durability/blacklist semantics and JSON round-trip, per-face
passive input refusal, multi-face independent output in one tick, legacy row migration and
conservation checks. Live client smoke test verified the bright untinted vanilla panel, JEI
overlay visible, real inventory pickup returning the stack to its original slot, carried-stack
copy into a ghost slot without consumption, and Apply & save's six-face success notice.
Actual JEI drag gesture and full multi-scale interaction remain for maintainer verification.

## ADR-029 · Remodeled stateless block art, compact I/O editor and record-ID tooltip

**Status:** Accepted and implemented (maintainer approved the texture draft, 2026-12; save
button shape and Extender localization are amended by ADR-030). Amends
the ADR-028 editor geometry/art and supersedes its registry-ID tooltip wording and the older
plain-wood art described in ADR-027. Registry ids and all storage semantics are unchanged.

**Original block art.** `scripts/generate_block_textures.py` draws four new original 16×16
RGBA textures from explicit palettes and hand-directed patterns; nothing is sampled from
Minecraft or another mod. All three blocks share a two-pixel dark chest-style walnut frame with
a warm upper-left lip and lower-right shadow. The main storage block has an original oak 3×3
crafting lattice on its top: nine recessed dark wells and a raised warm-oak grid inside the dark
frame. Its other five faces share one honey-oak grain vortex: two grain arms curl around a
near-black core. The Extender maps one staggered horizontal oak-board texture to all six faces.
The I/O port maps one cold-steel, top-down funnel texture to all six faces: a single lit rolled
lip, a turned descending cone, a dark throat and four domed rivets. This resolves the wording
"all faces identical": the main block has no horizontal front, its four sides and underside
are identical, while its top is distinct; Extender and I/O are fully `cube_all`.

**Stateless blocks and models.** `MainStorageBlock` and `IoBlock` no longer define or rotate a
horizontal `facing` property; `ExtenderBlock` was already stateless. Datagen emits a plain
`cube` model for the main block (top = crafting lattice, the other five faces = vortex) and
`cube_all` for Extender and I/O. Resource cleanup removes the obsolete front/bottom/IO texture
variants; the canonical mod ids `storage_block`, `extender_block` and `io_block` do not change.
The existing disposable world, whose blocks were saved before the property removal, loaded and
rendered correctly in the live client.

**Display names and tooltip.** Both locales display `Infinite Storage Block`,
`Infinite Storage Extender`, `Infinite Storage IO Port` (the last two renamed from Storage
Extender and Storage I/O Port); the I/O screen translation uses the same new name. A bound
`StorageBlockItem` now appends its 32-lowercase-hex-digit `RecordId` from the `record_id`
component to the tooltip instead of the item registry id. A fresh unbound item has no database
record by policy and therefore shows no added id line until placement allocates one. JEI's own
advanced debug overlay may still list an item's registry key; that third-party diagnostic is
not our tooltip.

**Compact editor.** The vanilla-grey I/O screen is now 314×232 (was 320×232), with the right
control column shifted six pixels left to x=80. The face cross swaps North to the top position
and Up to the middle position; West/East flank Up, Down is lower-left and South lower-centre.
The vertical divider moves from x=80/81 to x=75/76, directly beside the face-button cluster.
`Apply & save` shrinks from 74 to 70 pixels wide (x=2, y=92). A first draft at 66 pixels clipped
the leading `A` in the live client, so the final width keeps the full label visible while still
meeting the narrower brief. Its success/error notice wraps in a 66-pixel left column.
The 36 real inventory slots move from x=79 to x=76 to stay centred in the narrower window;
the two ghost rows move from x=148 to x=142 and the JEI hit-rectangle helper follows them.

**Ghost gestures.** Left-click on a ghost with an empty cursor now clears that ghost, just as
right-click clears with any cursor. With a real stack on the cursor, left-click still copies
its prototype into the ghost without consuming or moving it, preserving the ADR-028 gesture.
Dragging from a real inventory slot and releasing over a ghost still copies the held prototype.
The player inventory remains a real `IoMenu`; only the two classification rows are ghost slots.

**Verification.** `build` passes with 64 tests, zero failures/errors/skips. The added stateless
block test asserts all three default block states have no properties; the revised tooltip test
asserts a bound item contains its record id and never the registry item id, and a fresh item
does not claim an id. The live Prism `link test` client running the deployed jar rendered all
new textures on existing placed blocks and the final compact editor with JEI visible, N above U,
the divider beside the buttons and the full `Apply & save` label readable. Empty-hand
left-click removed the occupied ghost; picking a real hotbar stack and clicking the ghost
copied it while the carried stack remained on the cursor, and clicking the original slot
returned it. Apply & save showed the green all-six-faces notice without crossing the divider.
A stack bound via `/give` to `RecordId` `00000000075bcd15000000003ade68b1` displayed that exact
hex line in its live tooltip; a fresh creative item did not. Actual JEI drag, pipe automation,
JEI rendering on other scales and non-Windows execution remain outside this verification.

## ADR-030 · Floppy save action, whole-port redstone gate, wood mining and refreshed recipes

**Status:** Accepted and implemented (maintainer follow-up, 2026-12). Amends the save control
and Extender localization in ADR-029, and supersedes the ADR-022/027/028-era input-speed,
selector-editor and recipe details that conflict with the current build. ADR-031 supersedes
the Extender/I/O recipe ingredients and output wording in this record.

**Save action.** The text button is replaced by a 20×20 square vanilla-style button at (26, 92)
in the left column. Its original 16×16 transparent glyph (`textures/gui/save_icon.png`, drawn
by the GUI generator) is a blue floppy disk with metal shutter, cream label and coral stroke.
The button carries no visible label; hovering it shows `Apply & Save` in English and
`应用并保存` in Simplified Chinese. Clicking still serializes and saves the complete settings
document; the notice moves below the redstone control.

**Redstone gate.** `RedstoneMode` has `ON`, `OFF` and `IGNORE`, persisted as `redstoneMode` in
settings format version 3. Version 1 and 2 rows migrate with `IGNORE`, preserving old behavior;
version 3 requires an explicit valid value. A 70×30 two-line button in the left column at
(2, 116) shows `Redstone` plus the current mode (`On`, `Off`, `No effect`; Chinese `红石` plus
`开`, `关`, `无影响`). Clicking cycles `IGNORE -> ON -> OFF -> IGNORE`. Like the other controls,
the change is local until the floppy button saves it. Its hover tooltip explains the current
mode and the cycle.

Semantics: `IGNORE` leaves every configured `Face enabled` master alone regardless of power.
`ON` forces every face master on while any adjacent redstone signal powers the port and off
without power. `OFF` is the inverse: powered forces every face master off, unpowered forces
them on. This is one whole-block override, not six separate redstone controls. For all modes,
each face's `Accept input` / `Enable output` channel switches and output classification still
apply underneath; the gate can enable a face whose configured master is off, but it cannot turn
on a disabled input or output channel. Passive input checks the live signal on every call;
active output checks once per runtime tick before any face is processed. Power is read with
`ServerLevel.hasNeighborSignal`; no per-tick rate allowance is added, and settings stay in the
database row, never block-entity NBT beyond the fixed port id.

**Localization and inventory tooltips.** Simplified Chinese now names the Extender
`无限存储扩展方块`; its English name and registry id stay `Infinite Storage Extender` and
`extender_block`. The IO Port retains the approved `Infinite Storage IO Port` name and
`io_block` id. The real-inventory tooltip bug was a client render omission, not missing data:
in Minecraft 1.21.1 `AbstractContainerScreen.render` does not itself call `renderTooltip` for
slots (vanilla `InventoryScreen` calls it explicitly). `IoScreen.render` now calls
`renderTooltip(gui, mouseX, mouseY)` after `super.render`, restoring vanilla item tooltips on
the 36 real player-inventory slots, ghost stack tooltips, and the bound record-id line.

**Mining and particles.** All three blocks now use `strength(2.0F, 3.0F)` and no
`requiresCorrectToolForDrops`, matching oak planks' hardness 2.0, explosion resistance 3.0 and
unrestricted drops. A generated block tag adds all three ids to `minecraft:mineable/axe`, so
axes apply the standard wooden-block mining speedup. The purple main-block break particles
came from a missing model particle alias: the plain `cube` parent references six directional
textures but no `particle`, while `cube_all` supplies one. Datagen now emits the main block's
explicit `particle = simple_infinite_storage:block/storage_block_side`; Extender and I/O inherit
their `#all` particle from `cube_all`. The maintainer confirmed in game that break particles
are now correct.

**Recipes.** Extender keeps the four-iron cross around a storage-block-tag core but now yields
8 per craft instead of 2. I/O Port is now shaped ` I / ISI / H` on a 3×3 grid: three iron
ingots at top, left and right, an Infinite Storage Block core in the centre, and one hopper
directly below. `I`, `S`, `H` are tags `c:ingots/iron`,
`simple_infinite_storage:storage_blocks` and `simple_infinite_storage:hoppers`; the old
redstone-dust ingredient is gone. Generated recipe, recipe advancement and item tags were
refreshed via `runData`.

**Verification.** Final `build` passes 68 tests with zero failures/errors/skips and no new
compiler warnings. Added coverage checks JSON round-trip of the redstone mode, strict refusal
of missing/unknown modes, v1/v2 migration to `IGNORE`, all cycle transitions and truth-table
outcomes; an embedded-server integration test places a real redstone block beside a real
I/O block and proves global override of configured face masters for both passive input and
ticked output under ON/OFF plus restored delivery on power return. Other tests assert all
three blocks' statelessness, oak-plank destroy speed/resistance/tool policy, runtime
`mineable/axe` membership, the explicit particle alias, generated recipes' outputs (8 and 1)
and new Chinese/English strings. The live Prism client (Chinese locale) showed the square
floppy icon with localized tooltip, the two-line redstone button cycling through all three
modes, green six-face save notice below it, and persisted ON after closing and reopening the
port before being reset to IGNORE. Hovering a real player backpack/hotbar stack inside the I/O
editor then displayed its item tooltip normally. The final deployed jar was relaunched and
loaded the saved world cleanly. Physical axe break timing and redstone power in the graphical
client were not separately stopwatch-tested; they are covered by the runtime properties/tag
and embedded-server redstone integration test above.

## ADR-031 · Safe station recipes, IO Port Chinese name and output speed/frequency fields

**Status:** Accepted and implemented (maintainer follow-up, 2026-12). Supersedes ADR-030's
Extender/I/O recipe ingredients and IO Port localization; extends the ADR-022/028 output-speed
model with a tick frequency.

**Why the recipes changed.** A placed or copied storage block carries a bound record id and may
hold items. Using storage blocks as ingredients could destroy such a record through an ordinary
crafting click. Extender and I/O Port are now ordinary stations built from non-record-bearing
items only. Both are shaped recipes whose every symbol resolves to a tag:

| Result | Pattern (top to bottom) | Tags | Count |
|---|---|---|---|
| Infinite Storage Extender | `PIP / ICI / PIP` | `P=minecraft:planks`, `I=c:ingots/iron`, `C=c:player_workstations/crafting_tables` | 8 |
| Infinite Storage IO Port | `PIP / IHI / PIP` | `P=minecraft:planks`, `I=c:ingots/iron`, `H=simple_infinite_storage:hoppers` | 1 |

The four planks occupy the corners, the four iron ingots the cross edges, and the centre is a
crafting table or hopper respectively. Neither recipe references the
`simple_infinite_storage:storage_blocks` tag or any item id. Existing modded planks, ingots,
workstations and hoppers still participate through conventional tags. The storage block and
copy recipes are unchanged.

**Localization.** `zh_cn` now displays `无限存储输入输出端口` for both the I/O block item and its
screen title. The English brand name remains `Infinite Storage IO Port` and the id remains
`io_block`. Extender stays `无限存储扩展方块` / `Infinite Storage Extender` / `extender_block`.

**Settings and UI.** Settings format version 4 adds top-level `outputFrequencyTicks`, a
positive 64-bit integer defaulting to `1`. Versions 1-3 migrate to frequency 1, preserving
their every-tick output cadence; version 4 requires the field. `outputSpeed` remains items per
active output tick for each output face, `-1` unlimited, validated as `-1` or non-negative and
still bounded by `automation.maxOutputSpeed` and the internal work budget. Two numeric EditBoxes
use the previously empty lower-right column at x=241, width 62: `Output speed` (y=150, default
`-1`) sits below the tag filter, and `Frequency` (y=181, default `1`) sits immediately below
it, parallel to the real inventory without overlapping any slot. Chinese labels are `输出速度`
and `输出频率`; both fields show explanatory hover tooltips with units. Speed accepts only
digits with an optional minus sign, frequency only digits, both up to 19 characters. Clicking
the floppy save button parses them as longs before sending; non-numeric text, speed below -1,
or frequency below 1 shows a red notice and sends no packet. Valid values become part of the
same full settings save as face filters and redstone mode.

**Runtime semantics.** Output frequency is a whole-port interval measured in server ticks. When
an output pass actually starts, every eligible output face is visited under its existing
independent cursor/backoff/allowance rules. If at least one eligible face was attempted, the
runtime then waits `outputFrequencyTicks - 1` server ticks before another pass may start. Thus
frequency 1 runs every tick as before, frequency 2 runs every other tick, and frequency 20 runs
once per second. Per-face backoff still counts down each server tick during the cooldown. At a
pass, each output face can deliver up to its `outputSpeed` allowance (or the stricter config
ceiling); unused allowance is not banked across ticks. Under saturating demand average per-face
throughput is therefore approximately `outputSpeed / outputFrequencyTicks` items per tick,
further limited by target acceptance and internal budgets. Applying settings resets cooldown,
cursors and allowances; redstone gating and face output switches are evaluated before a pass is
attempted. A blocked/disabled gate does not accumulate missed passes.

**Verification.** Final `build` passes 68 tests, zero failures/errors/skips. Settings tests cover
round-trip of frequency 7, v1/v2/v3 migration to frequency 1, strict rejection of a missing or
zero frequency in v4, and existing redstone/mode checks. The embedded-server rate test now also
proves speed 5 with frequency 3 delivers 5, emits nothing for exactly two cooldown ticks, then
delivers another 5 on the following tick (15 -> 20 chest total, storage 4985 -> 4980). Recipe
tests verify the new plank/iron/crafting-table and plank/iron/hopper grids assemble the right
items with counts 8 and 1, every ingredient is only a tag, and generated Extender/I/O recipes
contain no storage-block ingredient. Resource assertions cover all new Chinese strings and both
output-field labels/tooltips. The final deployed Prism client loaded the saved world and its
live I/O editor was observed rendering `输出速度` with value `-1` and `输出频率` with value `1`
in the lower-right column, including the frequency tooltip, below the unchanged tag filter.
Typing replacement values in that live window was not independently exercised in this pass;
the parsing/filter path is implemented in the screen and the saved value/runtime paths are
covered by the tests above.

## ADR-032 · Optional JEI crafting recipe transfer with bounded, on-demand storage supply

**Status:** Accepted and implemented (maintainer request, 2026-12). Extends ADR-027's real
crafting terminal and ADR-020's optional compile-only JEI bridge. Does not bundle JEI or make it
a hard runtime dependency of the mod. The default-candidates-only storage limitation below is
superseded by ADR-033, which also sets the crafting auto-refill policy.

**Dedicated server environment.** JEI is not purely decorative for this integration: the
`link-test` dedicated server now has `jei-1.21.1-neoforge-19.76.1.484.jar` and its
`mezz_config-1.21.1-neoforge-0.7.3-standalone.jar` dependency alongside the earlier AE2 and
GuideME network-channel alignment. The restarted server log lists `Just Enough Items
19.76.1.484 (jei)`, loads `Simple Infinite Storage 0.1.0`, starts the engine and accepts the
non-development Prism client; the client remains unable to join when server-side network
channels are missing.

**Client bridge.** `JeiIoPlugin` keeps its optional ghost-drag registration for `IoScreen` and
now also registers a `RecipeTypes.CRAFTING` transfer handler for `TerminalMenu` /
`ModMenus.TERMINAL`. The handler is active regardless of whether ingredients are available
(including partial recipes), so JEI shows its `+` recipe-transfer button whenever the terminal
screen is the active container. With JEI absent the plugin class is never loaded and ordinary
manual crafting is unchanged. A real click implements JEI 19.76's context-aware
`transferRecipe(context, doTransfer)` path (plus the deprecated abstract method for binary/API
compatibility) and sends a bounded `TerminalPayloads.RecipeTransfer` containing only the
session id and recipe id (UTF <=256). No inventory, stored rows or ingredient list travels
from client to server; `maxTransfer` is intentionally treated as one recipe set, never an
unbounded batch.

**Server planning.** `TerminalService.handleRecipeTransfer` validates the live session, active
`TerminalMenu` and session id, requires a READY record, resolves the id in the server recipe
manager and accepts only a `CraftingRecipe`. Existing real grid contents are returned through
the normal storage/player/drop path first. `RecipeTransferPlanner` maps shaped recipes by
width/height into the top-left of the 3x3 grid (shapeless/other crafting recipes sequentially)
with at most nine required cells. It first runs maximum bipartite matching from real player
main-inventory/hotbar stacks to recipe cells, respecting stack counts and `Ingredient.test`, so
player items are used first and in the maximum number of cells. Only then does it consider the
storage record.

**No whole-store scan.** Storage supply is queried only for concrete `ItemStack` candidates
returned by the missing ingredients (`Ingredient.getItems()`), each encoded to its canonical
key and read with exact `StorageEngine.getAmount(record,key)`. At most nine units per candidate
are needed and no directory listing, selector evaluation or full snapshot is used. Identical
candidate keys are deduplicated across cells. A cold key returns NOT_READY after requesting the
engine's normal bounded prefetch; that candidate is skipped and, if cells remain missing and a
key was cold, the client receives the existing loading notice. A later click can use the now
warm key. This deliberately does not discover arbitrary stored variants of the same item that
are not among the recipe's advertised default candidates; plain/default tagged items and
alternatives such as all plank types work through their normal candidate lists. Extending
candidate enumeration to item-group variants would be a separate performance tradeoff.

**Mutation and fallback.** After planning, the server verifies planned player decrements
against live slots, shrinks those real stacks, extracts each planned stored unit by exact key,
and applies the resulting stacks to the real `TransientCraftingContainer`. A failed extraction
leaves only that cell empty; player cells already planned remain placed. Missing ingredients
are never fabricated. The normal vanilla result refresh then shows a result only if the
actually placed pattern is craftable. `C`/closing still returns grid contents safely. No new
duplication path exists: every filled cell is backed by exactly one removed player unit or one
extracted canonical storage unit.

**Verification.** `build` passes **70 tests**, zero failures/errors/skips. New
`RecipeTransferPlannerTest` cases with the real `minecraft:wooden_pickaxe` shaped recipe and a
temporary engine prove: two planks and both sticks come from player stacks before a stored birch
plank fills only the remaining third plank cell; empty non-recipe cells stay empty; with only
one player plank and no stored ingredients exactly that one cell is filled and all others stay
empty without reporting a cold-key wait. `compileJava` passes against the compile-only JEI API.
Live on the dedicated server with the final jar, the Prism terminal opened normally, JEI's
localized item list filtered for `扩展` and showed `无限存储扩展方块`, and a JEI crafting recipe
overlay displayed active `+` transfer buttons beside the terminal. Clicking `+` on a recipe
whose ingredient was absent returned to the terminal with the grid empty and no server error,
matching the always-allowed/leave-missing-empty fallback. A positive storage-supplied click in
the graphical client was not independently observed in this pass; it is covered by the planner
tests above. Actual arbitrary third-party recipe types beyond crafting, Shift max-transfer and
terminal-side recipe book integration remain outside this change.

## ADR-033 · Variant-aware recipe supply, plain-data preference and special-data auto-refill ban

**Status:** Accepted and implemented (maintainer follow-up, 2026-12). Supersedes ADR-032's
default-candidates-only storage limitation. Player inventory still has absolute priority over
storage as accepted in ADR-032.

**Wider detection without a whole-store scan.** When JEI stocks missing recipe cells from
storage, the planner now collects the distinct item ids named by the remaining ingredients'
candidate stacks, then asks `StorageEngine.storedVariantsForItemIds(record, itemIds, 1024)` for
positive-amount entries only in the directory's existing item-id groups. Unrelated item groups
are never visited. Each returned canonical key is either read from the bounded hot cache or
scheduled through the existing off-thread `readKeys` batch; decoded `ItemStack`s are tested with
the actual `Ingredient.test`, so renamed, enchanted, damaged, written/container-filled and
modded-component variants qualify whenever the recipe predicate accepts them. Opaque/mod-absent
keys that cannot decode are skipped safely.

The whole search is capped at **1024 stored variant entries per transfer click**. If more
variants exist for the referenced item ids, only the deterministic directory-prefix subset is
considered; missing fallback cells remain empty rather than growing into an unbounded scan.
The cap is intentionally far below the default 4096-key cache so a cold prefetch batch cannot
evict its own first keys. A cold click sends the existing loading notice, returns without
mutating player/storage/grid except for the already-safe return of old grid contents, and the
same click automatically retries on the server thread when its bounded read completes.
`Session.transferToken` invalidates stale retries if the player clicks again; already-requested
cold ids are not requested in a loop. Disk loads remain off the server thread.

**Plain-data priority.** A stored stack is "plain" exactly when its canonical key equals the
canonical key of a fresh `new ItemStack(item)` with default components; this is stricter and
more reliable than guessing from item id or display name. For recipe transfer, storage supplies
are stably partitioned plain-first. All available plain units are matched before any special
variant is used; special variants fill only the remaining gap after plain stock is exhausted.
The cell position is an artefact of maximum bipartite matching and does not change the
consumption order: the counts prove plain units are consumed first. Player main-inventory/hotbar
stacks remain first overall, including a special stack the player deliberately placed there;
their items are never skipped in favour of storage.

Concrete examples from tests: with two plain birch planks and three renamed "Old Master's
Planks" in storage, a wooden pickaxe takes both plain planks and only one renamed plank for the
third cell. With only renamed oak planks stored, those are still found after cold-key prefetch,
so convenience for explicit crafting is preserved when no plain alternative exists.

**Automatic crafting consumption.** `TerminalService.refillCraftingStack` (the `R*` shift-craft
auto-refill path that automatically withdraws from storage after a craft consumes a grid item)
now returns zero unless its template is plain under the same canonical default-component test.
Thus automatic refill never pulls renamed, enchanted, damaged, container-filled or other
special-component stacks out of storage. Plain templates already used exact-key extraction and
therefore cannot consume a special variant. Manual terminal take/deposit gestures and the
explicit JEI transfer fallback may still move special variants; only automatic crafting
consumption is restricted. Returning grid items to storage and closing the terminal are
deposits, not consumption, and are unchanged.

**Performance tradeoff.** Cost is no longer constant in the number of stored variants of the
referenced item ids. For ordinary recipes/items with a handful of variants, the extra work is a
few dictionary lookups and canonical decodes per click, not per tick, and should be
imperceptible. It grows in CPU and transient memory with the number of distinct stored variants
of those item ids: cold keys require asynchronous SQLite key reads, warm keys require canonical
decode + component construction + `Ingredient.test`. The 1024 cap bounds one click to at most
that many variants; there is no scanning of other item groups or relation to total item count
in the record. No server tick loop, storage tick, passive input, output pacing or redstone path
was made more expensive. The first cold click may visibly wait a few ticks; warm clicks do the
bounded variant work synchronously on the server thread. For extreme collections of thousands
of distinct NBT variants of the exact recipe ingredient, this one-off cost can be noticeable,
which is the accepted tradeoff for finding special data; lowering the cap would bound latency
further at the cost of missing late variants.

**Verification.** `build` passes **72 tests**, zero failures/errors/skips. New tests cover:
renamed oak planks stored alone are initially cold after engine reopen, `coldKeyIds` triggers
`readKeys`, and the warm retry fills all three plank cells while preserving the custom name;
with plain birch inserted after special renamed oak, all plain units are consumed before any
special variant, the special only covers the leftover gap, and `isPlainStack` distinguishes
both. The final jar is deployed to client/server and the dedicated server restarted with JEI
and the final mod loaded. Positive special-variant fill through the graphical JEI click was not
separately observed live in this pass; it is verified by the engine-backed planner tests.

## ADR-034 · Single-source mod release version with packaged metadata verification

**Status:** Accepted and implemented (maintainer request, 2026-12).

**Decision.** `mod_version` in `gradle.properties` is the only mod release version a
maintainer edits. `build.gradle` reads it once, uses it as `project.version` (which sets the
archive version and jar filename), writes it to the manifest's `Implementation-Version`, and
expands it into `META-INF/neoforge.mods.toml`, whose checked-in source keeps the placeholder.
No Java class or generated resource holds a second release-version literal. `processResources`
declares the version as a task input, because the source metadata template itself does not
change when only the value does; without that declaration Gradle could reuse an old expanded
file. The new `verifyModVersion` task is a dependency of `check` (and therefore `build`);
after the jar is assembled it verifies the archive filename, manifest value and the single
metadata version line all equal `mod_version`. A mismatch fails the build instead of
publishing mislabelled metadata.

**Scope.** Minecraft/NeoForge compatibility versions, dependency versions (SQLite/JEI), build
tool versions and data format versions remain independent decisions. In particular
`PersistenceWorker.SCHEMA_VERSION`, `IoPortSettings.FORMAT_VERSION`, the canonical key format
and the network view version describe data/protocol compatibility and must never change just
because the mod release changes. Historical mentions of an actual earlier artifact (for
example `0.1.0` in ADR-032 or the SPD-01 measurement) stay as written; they are evidence, not
version templates. The maintainer-owned root README is outside this mechanism.

**Verification.** `build` passes 72 tests with zero failures/errors/skips, and its
`verifyModVersion` check passes for the 0.1.0 release artifact. A temporary command-line
override of `mod_version` (without editing the source value) rebuilt the jar under the new
filename and produced matching manifest and embedded metadata values; the final standard
build restored 0.1.0 artifacts. The packaged filename, manifest and embedded metadata were
also inspected directly.

## ADR-035 · Separate direct exact I/O extraction from search with a configurable type limit

**Status:** Superseded by ADR-039 (2026-12). The direct exact canonical-key output fast path below remains as an efficiency choice; the I/O search pause and `maxSearchableTypes` guard no longer exist. Kept as history.

**Context.** Reviewing the pinned AE2 and Refined Storage 2 sources showed the useful split:
their configured exporters target a concrete resource key (extended only by an explicit fuzzy
path), imports walk only the adjacent bounded inventory, and simulated transfers reserve the
destination before committing extraction. Create's reference checkout carries a
no-AI-source-reading policy, so it was not used further. Our I/O block already had the
simulate/commit/refund discipline and no third-party readable inventory, but its output loop
still used one directory scan for every rule, including exact targets. We therefore separated
the direct path before adding the requested large-record admission guard.

**Direct exact extraction.** An output rule is direct when it is a migrated legacy exact stored
type (`legacyKeyId`), or when its positive side is solely whitelist ghost rows with items and
both component matching and durability matching enabled, with no text search. Each such ghost
is the complete canonical identity of one stack (count excluded). The direct path encodes those
stacks to canonical keys, deduplicates them, applies any blacklist ghost rows to each concrete
candidate, and uses `StorageEngine.getAmount` / `extract` / `insert` with that exact key. It
never advances the directory scan cursor or decodes unrelated stored types. Legacy exact types
use `typeView` plus the key cache; a cold resident key requests the existing asynchronous
prefetch and yields no candidate until warm, so ticks never block on disk. Direct exact rules
run this way at every type count, not only above the limit.

**Search guard.** `automation.maxSearchableTypes` is an integer config value with default
**10000** and allowed range `-1..Integer.MAX_VALUE`; `-1` disables the guard. It counts distinct
stored types (item plus complete components) in the record, never total item units. At exactly
the configured value search is still allowed; when `typeCount > maxSearchableTypes`, every
output face whose rule is not direct returns before target lookup, candidate examination or
mutation. The face logs one message on entering the paused state and one when it resumes;
repeated skipped ticks do not spam the log. The value is read on every attempt, so once the
effective config is reloaded/restarted with a higher value or the record's types drop back to
the allowed range, subsequent ticks resume without migration. A mixed positive rule containing
any search term or inexact ghost row is paused as a whole; it is never silently reduced to a
direct subset that would change its output meaning. Total amounts remain irrelevant to the
check.

**Unaffected work.** Passive input always accepts its concrete keys, regardless of type count
or the limit. Player terminals/search, crafting and explicit JEI recipe transfers also keep
their existing behaviour; the guard covers only automatic output by our I/O blocks. Search
below the limit keeps the existing bounded budgets (at most 256 scanned directory candidates,
16 target offers and 256 target slots per offer per tick). This config is an administrative
safeguard for very large records, not a substitute for those budgets. Pure exact extraction
uses a bounded direct candidate list (at most the 18 ghost slots, or one legacy key), so it
does not become an unbounded loop above the threshold.

**Why 10000.** Cost grows with distinct types, and the original baseline already treats 10k,
100k and 1M as distinct scale points. A default ceiling of 10k keeps every ordinary record
fully searchable while pausing expensive general-output searches on records that have grown
far beyond typical play. It is a tunable policy default, not a claim that 10k is a measured
latency boundary. Administrators who want search on larger records can raise it; those who do
not need general output search can lower it or set `-1` to preserve prior unlimited behaviour.

**Verification.** `build` passes **74 tests**, zero failures/errors/skips. New
`OutputClassificationTest` cases prove empty rules select nothing, exact whitelist ghosts are
eligible, blacklists remain candidate-level vetoes, ignoring durability or components makes a
positive term search-based, text search requires scanning, and legacy exact types take the
separate direct path. The embedded-server `GameFeaturesTest` sets the limit to 4 with exactly
four stored types and observes a wildcard/item search deliver gold; it then adds two more types
and proves a text-search iron rule leaves all 64 stored iron untouched while passive input
still accepts 16 lapis through the real capability. Replacing that rule with one exact iron
ghost stack immediately extracts all 64 iron on the direct path above the limit. The test run
logged the search face pausing at six stored types and restored the original configured value
afterward.

## ADR-036 · Native optional EMI and REI recipe transfer and full release version

**Status:** Accepted and implemented (maintainer request, 2026-12). Extends ADR-032 and
ADR-033 without changing their server authority, priority or safety rules.

**Release identity.** `mod_version` is now the full artifact version `1.21.1-0.1.0`, still
edited only in `gradle.properties`. The single-source pipeline from ADR-034 therefore produces
`simple_infinite_storage-1.21.1-0.1.0.jar`, manifest `Implementation-Version` and embedded
NeoForge metadata `version="1.21.1-0.1.0"` together; `verifyModVersion` checks all three.
The maintainer-authored root README and initial CHANGELOG were committed unchanged first as
`805fea0`; the changelog heading was then corrected from `## #` to `##` for the full version.

**Reference selection.** Only established publishers were used: the official EMI API and
repository (`emilyploszaj`, over 32 million Modrinth downloads) and the official REI API and
Maven (`shedaniel`, over 28 million Modrinth downloads). REI `16.0.729` is the same release
line AE2 uses. Original NEI has no NeoForge 1.21.1 release. A third-party “Unoffical NEI
rewrite” repository was found with negligible public adoption; it was not cloned, integrated
or advertised as a supported native target. No viewer source or assets are copied.

**Shared protocol.** `RecipeViewerRequests` is the one packet boundary for JEI, EMI and REI.
It accepts a terminal session id and a non-null recipe id whose string form is at most 256
characters, then sends the existing `TerminalPayloads.RecipeTransfer`. No viewer adapter sends
stacks, inventory contents, storage rows or selector data. The server still validates session,
menu, READY record and an actual `CraftingRecipe` in the live recipe manager, then uses the same
planner: existing grid safely returned, real player inventory first, stored plain variants
before special variants, at most 1024 stored candidate entries for named item ids, cold-key
asynchronous prefetch with safe retry, and real `Ingredient.test`. A click is one recipe fill,
not a max-craft batch. Missing ingredients remain empty and partial fill remains allowed.

**EMI adapter.** `EmiIoPlugin` is annotated `@EmiEntrypoint`, EMI's documented NeoForge plugin
discovery mechanism, and registers a typed `EmiRecipeHandler<TerminalMenu>` for
`ModMenus.TERMINAL`. It supports only the vanilla crafting category with a non-null backing
`RecipeHolder` whose value is a `CraftingRecipe`, and always exposes the fill button for such
recipes. `canCraft` and `craft` accept only the explicit `FILL_BUTTON` context, so clicking
the recipe's fill button sends the request. Sidebar `CRAFTABLE`/instant-craft and destination
shortcuts are intentionally not claimed. Its local `EmiPlayerInventory` is empty because the
server resolves storage supply on click; returning true from `canCraft` enables partial fills
without requiring the client to know warehouse contents.

**REI adapter.** `ReiIoPlugin` is annotated `@REIPluginClient` and implements
`REIClientPlugin.registerTransferHandlers` with a `TransferHandler`. A context is applicable
only for a `TerminalMenu` showing REI's built-in crafting category
`minecraft:plugins/crafting` with a data-pack display location (recipe id). Preview returns a
successful blocking result, enabling the fill button without client-side ingredient checks.
An actual transfer sends the same bounded request through `RecipeViewerRequests`; REI's
`TransferHandler` contract explicitly requires client handlers to sync to the server.

**Optionality and scope.** `emi_version=1.1.22+1.21.1` (API classifier) and
`rei_version=16.0.729` are `compileOnly` dependencies from their official repositories and are
never bundled, jar-in-jarred or needed at startup. Tests run without either viewer installed,
confirming absence does not load adapter classes or break the base mod. The adapters cover
terminal crafting recipe transfer only. JEI's existing optional I/O ghost dragging is
unchanged; EMI/REI do not get ghost dragging from this change. Recipe-book automation,
instant craft-from-sidebar and third-party NEI forks remain outside this decision.

**Verification.** The exact official APIs compile cleanly with no new compiler warnings.
Bytecode inspection confirmed EMI's class-level `@EmiEntrypoint` annotation and REI's
runtime-retained `@REIPluginClient` annotation are emitted on the public plugin classes.
`RecipeViewerRequestsTest` verifies the shared payload carries the exact session id and recipe
id and rejects missing or over-256-character ids. The full suite passes **75 tests**, zero
failures/errors/skips, both with the adapters compiled and without viewer runtime jars on the
test runtime. `verifyModVersion` passes for the new `1.21.1-0.1.0` artifact name, manifest and
embedded metadata. Live graphical button clicks in EMI-only and REI-only clients were not
performed in this pass; source-level API conformance and optional loading are verified as
above.

## ADR-037 · Original flat pixel-art mod icon

**Status:** Accepted and implemented (maintainer request, 2026-12).

**Requirements and publishing standard.** The icon should be simple and not look
AI-generated: a plain background, the Infinite Storage Block as the subject and an infinity
symbol in front. A 512x512 opaque RGB PNG is the common denominator for distribution:
CurseForge requires a square 1:1 PNG of at least 400x400 (larger images are downscaled),
Modrinth accepts PNG icons up to 256 KiB, and NeoForge reads `logoFile` from the resource/JAR
root for the mod list. Square framing avoids platform-dependent cropping, and the opaque
background avoids light/dark theme fringes. A 512 master also downsamples acceptably to the
32–64 px sizes used in menus.

**Art direction.** Flat muted blue-green `#244048` fills the whole square. The single subject
is the existing original `storage_block_side.png` honey-oak vortex texture enlarged 24x with
nearest-neighbour sampling to 384x384 at (64,64), preserving its 16-pixel grid instead of
inventing new illustration. A hard-edged offset rectangle in `#192b2f` gives one restrained
shadow, with no blur. In front, one geometric lemniscate is stroked in warm cream `#f5dfae`
with a dark walnut outline `#1b110d`. There are no gradients, glow, sparkles, particles,
glossy bevels, extra glyph shadows, text, mockup frame or external/AI-generated image assets.
The limited palette, flat fill and deliberately pixelated block are the intended hand-authored
look.

**Reproducible source.** `scripts/generate_mod_icon.py` derives the icon solely from the
existing block texture and the fixed geometry/palette above. The infinity layer stamps round
strokes along a parametric lemniscate at 3x and downsamples once for clean antialiasing;
this replaced an initial polyline attempt that left seams and was discarded before commit.
Output is `src/main/resources/icon.png`, 512x512 opaque RGB PNG, 25,580 bytes.

**Verification.** The master and 32/48/64 px downscaled previews were inspected visually:
the block silhouette and infinity mark remain distinct, and the icon has no transparency.
`neoforge.mods.toml` declares `logoFile="icon.png"`; the final build embeds the same PNG at
the JAR root. Live in-game mod-list rendering was not separately observed in this pass.

## ADR-038 · MIT project licence and packaged licence text

**Status:** Accepted and implemented (maintainer request, 2026-12).

**Decision.** Simple Infinite Storage is released under the standard MIT License with
copyright held by `ggrgg`, year 2026. The canonical, unmodified MIT text is in the repository
root `LICENSE`. `mod_license=MIT` is the single metadata source and expands into
`license="MIT"` in `META-INF/neoforge.mods.toml`; the release `jar` task also copies `LICENSE`
to the JAR root so recipients receive the permission notice and warranty disclaimer with the
binary.

**Scope.** MIT covers the original project source, documentation, generated textures, icon and
other original assets. SQLite JDBC is bundled through Jar-in-Jar under its own Apache-2.0
licence and keeps its own embedded notices; optional JEI, EMI and REI APIs are compile-time
only and are not redistributed by this project. Referenced upstream mods were used for study
only and none of their code or assets are included. The maintainer-owned root README remains
unchanged by this decision.

**Verification.** The final build expands NeoForge metadata to `license="MIT"` and embeds the
root `LICENSE` byte-for-byte in `simple_infinite_storage-1.21.1-0.1.0.jar`; the existing
75-test suite and `verifyModVersion` remain green. During verification a first build reused
old expanded resource output and still contained `All Rights Reserved`; `processResources` now
declares every expanded metadata field (not only version) as an input, and `verifyModVersion`
checks the packaged licence string and compares embedded `LICENSE` bytes with the root file.
The corrected JAR reports `license="MIT"`, `version="1.21.1-0.1.0"`,
`logoFile="icon.png"`, and a matching 1,062-byte `LICENSE`.

## ADR-039 · Direct main/Extender item inventory gated only by the distinct-type limit

**Status:** Accepted and implemented (maintainer clarification and boundary choice, 2026-12).
Refined by ADR-040 for synchronous reads and wide display counts.
**Supersedes ADR-035 in full and the no-direct-inventory exclusivity of ADR-017/022.**

**Context.** ADR-035 read `automation.maxSearchableTypes` as a pause on our I/O block's
search-based output and kept main blocks and Extenders entirely invisible to item handlers.
The maintainer corrected that intent: the main storage block, and through it every valid
Extender, must directly expose an automation inventory so ordinary pipes and hoppers can
insert and extract until the configured type ceiling. The dedicated I/O block must never be
bound by that limit. This is a deliberate reversal of the earlier direct-exposure ban, not an
unregistered capability fix.

**Direct inventory exposure.** `Capabilities.ItemHandler.BLOCK` is registered for the main
storage block and the Extender block on every side. The main facade resolves its live bound
record; an Extender facade resolves the unique loaded main of its face-connected component on
each operation. Unbound mains, invalid Extenders and unavailable records expose zero slots.
The facade is always returned for those block types and gates itself on every call, so a pipe
holding the handler across a topology change or a type-count crossing never retains a stale
usable view.

**Slot and transfer contract.** A ready record at or below the ceiling exposes `typeCount + 1`
slots: one virtual slot per stored type in directory order, then a trailing empty insertion
slot so pipes that only fill empty slots can still add items. Reading a stored slot decodes a
representative stack of that exact item-plus-components identity and shows its count saturated
at `Integer.MAX_VALUE` (ADR-040; normal extraction still returns at most one maximum stack).
Insertion into any valid slot is routed to the engine under
the offered stack's complete identity, never by matching the displayed slot. Extraction from
a stored slot removes at most one normal maximum stack of that slot's type. The engine still
holds signed 64-bit amounts and remains the sole authority; no ItemStack is the stored truth
and no amount is truncated. A cold canonical key requests the existing asynchronous prefetch
and reads/extractions return empty/no movement until warm, so handlers never block the server
thread on disk. ADR-040 adds proactive warming for records eligible for direct exposure and
keeps decoded representatives in a bounded volatile projection, so the first post-restart
display scan normally sees content synchronously.

**Ceiling semantics.** `automation.maxSearchableTypes` keeps its key name for configuration
compatibility but now applies only to this direct inventory. Its default remains **10000**,
range `-1..Integer.MAX_VALUE`, and `-1` disables the ceiling. It counts distinct full
identities, never total units. At the inclusive ceiling (`typeCount == limit`) existing types
remain readable, can be topped up and can be extracted, while insertion of a new identity is
refused with the whole offered stack returned as remainder. Below the ceiling any identity may
be inserted through the facade. If another path (terminal/crafting, I/O block input, commands)
takes the record above the ceiling, the direct inventory exposes zero slots and refuses all
reads, simulations, insertions and extractions, including through a handler obtained earlier;
it recovers automatically once extraction through another permitted path lowers the count back
to the ceiling. Config value `0` permits no new type; the trailing slot accepts nothing.

**I/O block independence.** The type-limit check and its pause/resume log were removed from the
I/O output loop. The I/O block's passive insert-only input, its bounded fair search output
and its exact-whitelist/legacy output all work regardless of record type count. It still
offers no readable or extractable inventory of stored contents; ADR-021/022/028/030/031 rules
for its faces, remainders, rate and tick budgets are unchanged. The exact canonical-key path
remains only because it avoids scanning, not because of any type admission gate.

**Why.** Standard automation can now interact with the main storage as an ordinary item
inventory while records are of practical size. The accepted cost is that third-party scans
may enumerate up to the ceiling's virtual slots; above it they see none. Refusing new
identities at the ceiling keeps the direct facade from pushing itself over its own limit.
The separate I/O block stays available for large records and for selector-driven delivery.

**Verification.** Full `build` passes **78 tests**, zero failures/errors/skips, including three
new embedded-server cases in `DirectInventoryGameTest` and the updated `GameFeaturesTest`.
They cover simulation versus real read/insert/extract, identity routing through the trailing
slot, per-call stack caps, refusal of a new type at the inclusive ceiling while existing-type
top-up and extraction still succeed, immediate self-gating and recovery of an already-held
handler across an external insertion/removal, `-1` unlimited mode, main and chained Extender
proxies, revalidation when a second main creates a conflict, and real vanilla hopper insertion
through an Extender plus hopper extraction from the main block. The updated I/O test sets the
limit to 4 with six stored types and confirms search output, passive input and exact output
all still deliver. Covered by the embedded NeoForge test server; no third-party pipe mod was
run in a live client/server in this pass.

## ADR-040 · Bounded synchronous read projection for the direct inventory

**Status:** Accepted and implemented (maintainer direction following live Jade/Create
testing, 2026-12). Refines ADR-039; the SQLite engine and its measured hot-key cache stay
unchanged. Refined by ADR-041 for Jade's client-side capability discovery.

**Problem found in live use.** The generic capability was visible to AE2 and vanilla hoppers,
but Jade showed no inventory and Create's Stock Ticker listed nothing. The tested save had 53
types with a maximum amount of 128, far below the direct-exposure ceiling, and logs contained
no exceptions. Inspection of Jade 15.11.0 confirmed it reads the plain `IItemHandler` and
synchronously sums `getStackInSlot().getCount()`. Our facade returned an empty placeholder
whenever a canonical key was not resident and only then requested asynchronous prefetch.
Display mods and one-shot stock scanners treat that placeholder as an empty slot and can cache
the empty result; the engine warmed keys only after a consumer had already looked. Our previous
per-slot cap at one normal stack also showed 65 or 128 items as only 64 to display consumers.

**Decision.** Keep SQLite as the only durable authority and the engine's 4096-entry hot-key
cache at its measured baseline. Add a separate, volatile `DirectInventoryProjection` owned by
the server's `StorageService`:

- When a main block binds or loads, its record is queued for idempotent warming. Each server
  tick examines queued records. Only records that are READY, have at most the configured
  `automation.maxSearchableTypes` limit, and fit the projection budget are warmed.
- Missing canonical keys are read off-thread through the engine's existing asynchronous
  `readKeys` path in batches of at most 512. Completion is posted to the server thread, where
  bytes are decoded through the item codec into count-one representative stacks and immutable
  canonical keys. No disk read blocks a tick or a synchronous handler call.
- Decoded identities live in an access-ordered server-wide cache with a hard cap of **16,384
  entries** (`DirectInventoryProjection.MAX_CACHED_TYPES`). This is independent of the
  configurable exposure ceiling, which may be raised or disabled; beyond the bound, reads fall
  back to ordinary lazy prefetch and may briefly return empty on cold keys. Cache entries are
  representative identities only, never amounts and never a second inventory authority. Every
  count and mutation still reads the engine; the cache is cleared at server stop and never
  saved to disk or chunk NBT.
- `getStackInSlot` serves the projection first, then a resident engine key, then falls back to
  non-blocking prefetch and re-queues the record. `getSlotLimit` returns `Integer.MAX_VALUE`
  for a valid virtual slot and displayed counts are `min(amount, Integer.MAX_VALUE)`.
  `IItemHandler` explicitly permits a returned stack count above the item's maximum; this lets
  display mods see wide counts up to the interface's int ceiling without changing the signed
  64-bit amounts in the engine or the extraction contract. `extractItem` still returns at most
  one normal maximum stack per call. Above `Integer.MAX_VALUE`, the generic view saturates;
  exact long amounts remain available through the terminal and engine APIs.

**Why this shape.** It fixes the cold synchronous read for ordinary practical records without
moving the database, changing engine durability, or making server ticks block on disk. Memory
is explicitly bounded by identity count and evictable; the cost applies only to records that
are actually eligible for direct exposure. It is a read-model/cache pattern, not a new source
of truth.

**Limits and non-goals.** This does not make an arbitrarily large record synchronously
enumerable: records over the configured exposure limit stay closed, and records above the
16,384-identity projection bound get only best-effort lazy reads. It does not make standard
`IItemHandler` express signed 64-bit counts exactly; the int saturation is documented. It
does not add a native Create adapter or mixin. An earlier draft inferred from upstream issues
#8056 and Sophisticated Storage Create Integration #3 that Create Stock would still cap each
slot at one normal stack. The maintainer's live test on the installed Create 6.0.10 after
deploying this build showed Stock Ticker reading the storage and no 64-per-slot cap in that
setup, so that inference is retracted there. Jade's item list was not enabled by this change
alone: its client-side capability discovery returned early before any server data request, a
separate cause fixed by ADR-041.

**Verification.** Full `build` passes **80 tests**, zero failures/errors/skips. New embedded
tests prove that counts 65, 128 and `Integer.MAX_VALUE + 5` are displayed as 65, 128 and
`Integer.MAX_VALUE` while extraction remains 64 per call; and that after clearing both the
projection and the engine's hot-key cache to simulate a restart, asynchronous projection
warmup yields real first-read stacks for all stored types without any blocking read. The 78
tests existing at ADR-039 remain green, including the projection's extension of its direct,
Extender and I/O cases. The upward bound itself is enforced by the access-ordered map's
eviction rule and covered by inspection rather than a 16,384-entry integration fixture. Live
confirmation after deploying this build found that Create Stock Ticker reads the storage;
Jade still showed no inventory, which led to ADR-041. Live Jade confirmation after ADR-041 is
pending a client restart with the new build.

## ADR-041 · Client discovery probe for Jade's direct-inventory request

**Status:** Accepted and implemented (maintainer live report: Create reads, Jade still shows
no inventory and Extenders must be readable too, 2026-12). Refines ADR-039/040 without changing
the storage engine, projection contents, or server-side gate.

**Problem and root cause.** Jade 15.11.0 asks the client to filter server data providers in
`BlockAccessorClientHandler.shouldRequestData`. For inventory it calls
`ItemStorageProvider.Extension.shouldRequestData`, which goes through
`CommonProxy.hasDefaultItemStorage` and queries `Level.getCapability(Capabilities.ItemHandler.BLOCK, ...)`
on the accessor's level. That check runs on the client, with a `ClientLevel`. Our
`DirectStorageHandler.getCapability` returned null whenever the level was not a `ServerLevel`,
so Jade concluded the block had no item storage and never sent the server data request at all.
There was no exception in the logs because the capability was intentionally absent on that
side. Create Stock reads on the server, so the projection fixed Create but could not affect
Jade's earlier client-side null check. Extenders used the same provider and had the same
discovery failure before the server view could be consulted.

**Decision.** On a client level, `getCapability` returns one shared, immutable
`ClientDiscoveryProbe` for the registered main-storage and Extender block types. The probe
implements `IItemHandler` with zero slots, empty reads, `getSlotLimit == 0`, `isItemValid ==
false`, inserts returning the offered stack unchanged, and empty extractions. It is only a
presence signal for capability discovery; it exposes no contents and accepts no transfers.
It holds no level, position, record id, engine reference, or cached stack, so it cannot keep a
chunk loaded and performs no storage access. On a `ServerLevel` the existing live
`DirectStorageHandler` is still returned and remains the only path that reads, inserts, or
extracts. Jade then requests data and its server data provider collects the real stacks from
that server view and its projection. No Jade classes or dependency are referenced by the mod.

**Extenders and loading cost.** Extenders were already registered for the same capability and
the server view already resolves a valid Extender to its unique loaded main's record. The
client probe makes them discoverable to Jade as well. Extending access does not require a
second inventory or record load: every handler is a small stateless view created per query;
all faces and every valid Extender in a component resolve the same record id; the server has
one engine per service and one service-wide decoded projection keyed by canonical key id.
Warming is idempotent per record, so chaining more Extenders adds structure resolution, not
another copy of stored contents or another database load. `StructureService` caches
face-connected component resolution per dimension and invalidates it on block placement or
removal. An Extender holds no record id, items, or projection.

**Alternatives and why not.** A physical multiblock controller would add formation state,
sync, and lifecycle failure modes while still exposing the same `IItemHandler` at the
controller. It is unnecessary for the requested "reach this storage from other blocks"
behaviour. The current design is a logical capability proxy over a face-connected component:
one loaded main plus any number of Extenders, with exactly one loaded main required. A client
mirror of the inventory was rejected because it would duplicate authoritative data, need
invalidation traffic, and could go stale; returning the probe only for discovery and letting
Jade's server provider gather data keeps one server authority. A Jade-specific plugin was
rejected because the generic capability contract is sufficient and avoids an optional
dependency. If a future requirement adds physical constraints (fixed shape, shared ports,
overheating, etc.), a multiblock controller can be introduced later while reusing the same
record and projection.

**Limits.** The probe deliberately reports no client-side slots; client code that expects to
enumerate an inventory locally must use a server data request (as Jade does) or the existing
terminal. Jade still applies its own scan/page caps and rendering; this change only makes it
request and receive the direct inventory. The server-side readiness, type-count gate, cold-key
fallback, and 16,384-entry projection bound are unchanged. The probe does not make Jade read
an unbound main or invalid Extender: the server view returns zero slots for those.

**Verification.** Full `build` passes **81 tests**, zero failures/errors/skips. The new
embedded test pins the probe's zero-slot, read-empty, insertion-refusal, and extraction-refusal
contract; the existing 80 tests (including projection cold-start, wide counts, main/Extender
proxying, structure invalidation, and vanilla hopper paths) remain green. The root-cause path
was verified by disassembling the installed Jade 15.11.0 client/common classes; actual Jade
tooltip rendering after this change requires restarting the client with the new JAR and has
not been observed by the agent yet. Create's live 64-limit observation came from the
maintainer's test before this change and is not a new automated test.

## ADR-042 · Empty Extender marker block entity for Create Packager discovery

**Status:** Accepted and implemented (maintainer live report: vanilla hoppers, Applied
Energistics and Jade all read the storage; Create Stock Ticker reads the main storage block but
not an Extender, 2026-12). Refines ADR-039/041; no storage format, record, amount, or direct
inventory semantics change.

**Problem and root cause.** The direct capability was reachable through Extenders for hoppers,
AE2 and Jade, so the remaining failure was in the third-party target discovery path, not in
the proxied stacks. Inspection of the installed Create 6.0.10 classes showed that a Packager
attaches its target inventory with `InvManipulationBehaviour.withFilter(...)`, using the
packager's `supportsBlockEntity(BlockEntity)` check. That check returns false when the target
`BlockEntity` is null (and also rejects Create's portable storage interface). In
`CapManipulationBehaviourBase.findNewCapability()`, Create first reads the target block
entity, applies that filter, and returns before querying the item-handler capability if the
filter fails. The main storage block has a block entity, so the filter passes and Create reads
its direct inventory. Extenders had no block entity at all, so Create rejected them before it
ever asked for their valid capability. This is why hoppers and Jade worked while Create Stock
Ticker did not list the Extender's items.

**Decision.** Give `ExtenderBlock` a normal block-entity type with an empty marker
`ExtenderBlockEntity`, registered as `simple_infinite_storage:extender_block`. The marker
extends `BlockEntity`, stores no fields, saves no NBT, has no record id, no inventory, no
items, no engine/projection reference, and does no ticking or loading. `ExtenderBlock` now
extends `BaseEntityBlock`, provides its codec, `newBlockEntity`, and a model render shape. The
existing `Capabilities.ItemHandler.BLOCK` registration and per-call `DirectStorageHandler`
proxy are unchanged, so the marker only makes third-party discovery consider the position;
actual inventory data still resolves the unique loaded main and its record through
`StructureService`. The empty marker survives ordinary block placement/removal lifecycle
without adding persistent data. Existing placed Extenders in saves acquire the marker the
next time their block entity is created; block-state ids and stored records are unchanged.

**Why this shape.** Create's filter is a generic block-entity presence requirement, not an
inventory or record requirement. A marker block entity is the smallest standards-compatible
way to satisfy it, works with Create's existing Packager/Stock Link path, and needs no
Create-specific dependency, mixin, or copied code. Bypassing the filter with a mixin or
reimplementing Create's descriptor registry would be narrower and version-fragile, and
registering only an `InventoryIdentifier` would not help because the filter runs before the
capability query. The marker has no storage cost beyond the normal block-entity slot and does
not cause a second storage load: the Extender's capability still shares the main's record,
engine, and service-wide projection.

**Limits.** This does not make an Extender store items independently or become a valid main
block; it still requires exactly one loaded main in its face-connected component and closes
when that structure becomes invalid. It does not guarantee every third-party mod will follow
Create's or NeoForge's capability contract; it fixes the verified Create Packager filter path.
The marker adds a block entity to Extenders in chunk data structures, though it serializes no
payload beyond the standard empty block-entity shell.

**Verification.** Full `build` passes **81 tests**, zero failures/errors/skips. The existing
Extender test now also asserts both chained Extenders have the marker block entity after
placement, while its capability tests still insert, read, extract, invalidate on a second
loaded main, and recover after conflict removal; main and Extender handler behavior is
otherwise unchanged. The installed Create 6.0.10 filter path was verified by bytecode
inspection (`supportsBlockEntity` and `CapManipulationBehaviourBase.findNewCapability`). Live
Create Stock Ticker confirmation for the Extender after deploying this build requires a client
restart and has not yet been observed by the agent.

## ADR-043 · Revision-driven terminal sync with amount patches and coalesced rebuilds

**Status:** Accepted and implemented (maintainer request: while I/O runs, the storage GUI
updates too slowly; update with I/O or each frame without causing lag, 2026-12).

**Problem.** The terminal sent a page only for an explicit search/sort/scroll/craft action or
when its state was not READY (ten-tick poll). I/O and other external engine writers changed
amounts without notifying the open session, so displayed counts could remain stale until the
player interacted again. Simply re-running the full snapshot/search/key-read query every frame
or every mutation would restart bounded scans on large records and add unnecessary packets and
GC pressure.

**Decision.** Track two O(1) volatile counters on each loaded engine slot: `revision` (every
successful content/membership change) and `topologyRevision` (only key additions/removals).
Simulations, refused writes and no-op compounds do not advance them; a deleted slot keeps its
counters so deletion remains observable. The terminal ticks after I/O in the same server tick
and maintains at most one query in flight per session.

- **Same window, amount-only changes:** when topology is unchanged and rows are sorted by
  display name or item id, search membership and order cannot change. The server sends a small
  `terminal_amounts` packet once per server tick with only the changed 64-bit amounts for the
  already displayed key ids. The client updates those rows in place. No stacks, page request,
  slot routing, acknowledgement or menu rebuild is involved; click routing remains valid.
- **Membership, amount-sorted views or a non-ready state:** a full bounded query is scheduled.
  External ticks never cancel an in-flight scan; completion records the snapshot revisions it
  actually contains, so mutations that happened during key reads are detected next tick and
  produce a patch or another refresh. Full rebuilds from external churn are limited to at most
  one start per two server ticks per session; amount patches still run every tick. Local user
  actions keep replacing the query immediately for familiar response.

**Why server-tick push rather than per-frame packets.** I/O itself advances on the 20 Hz server
tick. Coalescing all changes of a tick into one update gives bounded latency (at most a few
frames in wall time; typically the same or next tick), avoids flooding 60+ redundant
packets per second, and the client renders the new amount on its next frame. Work per patch is
O(visible rows), at most 108 keyed lookups and no disk/key decoding. Heavy full scans remain
asynchronous and bounded exactly as before.

**Verification.** Full `build` passes **87 tests**: new revision tests cover amount-only,
topology, compound and deletion transitions; pure sync-policy tests cover when patches are
allowed and keyed in-place row updates. A live visual check after deployment is still required.

## ADR-044 · I/O output conservation audit and hardening

**Status:** Accepted and implemented (maintainer request to inspect the whole I/O path for
loss/duplication while I/O runs; hard process interruption excluded, 2026-12).

**Audit result.** Input is a single engine insert; extraction returns the exact unaccepted
remainder and never mutates on simulation. Output follows simulate -> extract exact accepted
count -> real target insert -> refund remainder, all on the server thread, and every committed
engine change goes through one authoritative slot under backpressure/overflow checks. The
normal and randomized conservation tests were already green. Two edge paths could still lose
or duplicate items:

1. **Refund refused after extraction.** If the engine write queue filled between extraction
   and refund, `insert` returned BACKPRESSURE; the code only logged an error, losing the
   undelivered remainder even though the target never accepted it.
2. **Target throws after partial acceptance.** The old catch returned the pre-call remainder
   unchanged, so units the target had already accepted inside the throwing call were refunded
   as well, duplicating them; a malformed remainder could similarly misstate delivery.

**Decision.** Keep the one-authority transfer order and add:

- A service-level FIFO of pending refunds (`recordId`, exact canonical key, amount). A refused
  or partial refund is queued rather than logged away; every server tick retries it before
  output, and a pending refund pauses only new output (input, terminal and other records keep
  working). The queue lives on `IoService`, not a block runtime, so breaking the port does not
  discard already-extracted items. It cannot grow while output is paused. It is intentionally
  volatile; hard process interruption is outside this guarantee.
- Before extracting, snapshot the total count of the offered identity in the target's bounded
  first 256 slots. On a target exception or malformed remainder, reconcile accepted units from
  the target's readable after-state and refund only the truly undelivered amount. Simulation
  exceptions cause no extraction; normal returns validate identity and count.

**Limits.** A malicious/broken `IItemHandler` that both mutates and throws while making its
slots unreadable cannot be reconciled locally; that case logs an error and treats the whole
offer as delivered so it is never duplicated back into storage. Contract-compliant handlers
and the tested mutate-then-throw/malformed-remainder cases conserve exactly. Clean shutdown
stops the server thread; crash interruption, database corruption and external target code
destroying items outside its handler return are excluded per maintainer scope.

**Verification.** Full `build` passes **87 tests**, zero failures/errors/skips, including the
existing 250-step randomized conservation test plus new adversarial target tests: partial
acceptance followed by throw, malformed wrong-item remainder, and normal partial insertion.
Each proves accepted target count plus returned remainder equals the offer. The refund-queue
retry under a deliberately saturated engine queue is enforced by inspection and bounded-flow
design rather than a separate fault-injection test.

## ADR-045 · Release 1.21.1-0.2.0 and maintainer-owned release notes

**Status:** Accepted and implemented (maintainer direction, 2026-12).

**Decision.** Bump the single source `mod_version` in `gradle.properties` from
`1.21.1-0.1.0` to `1.21.1-0.2.0`. The generated artifact name, manifest
`Implementation-Version` and expanded NeoForge metadata follow that value through the existing
verification task; no Java or metadata version literal is edited. This release packages the
direct main/Extender inventory and bounded projection, Jade/Create/Extender compatibility,
revision-driven terminal updates and the I/O conservation hardening. Storage schema, settings
schema, canonical key format and save data are unchanged, so existing saves remain compatible.

**Ownership correction.** The maintainer had already edited root `README.md` and
`CHANGELOG.md` for 0.2.0 in the worktree. Those files are maintainer-owned and must never be
edited by the agent. Earlier agent commits `a981cb3`, `6821286` and `28b1f1c` had modified
`CHANGELOG.md`, which violated that rule; history is not rewritten here. The current
maintainer edits are included byte-for-byte unchanged in this release commit as required by
the project rule, and no agent edit touches either root file.

**Verification.** Full `build` passes 87 tests with the 0.2.0 jar name, manifest and embedded
metadata verified by `verifyModVersion`.

## ADR-046 · Trim bundled SQLite native libraries for smaller release jars

**Status:** Accepted and implemented (maintainer asked why the jar is ~12 MB and whether it
can be reduced, 2026-12).

**Cause.** The mod's own classes and assets total only about 0.36 MB compressed. The remaining
~12.6 MB is the embedded `sqlite-jdbc-3.55.0.0.jar`, which itself contains native SQLite
libraries for 20 OS/architecture combinations (Windows x86/x86_64/armv7/aarch64, macOS
x86_64/aarch64, Linux x86/x86_64/arm/armv6/armv7/aarch64/ppc64/riscv64, Linux-Musl
x86/x86_64/aarch64 and FreeBSD x86/x86_64/aarch64). Each compressed native is roughly
0.53-0.71 MB, so unused embedded/legacy platforms dominate the download.

**Decision.** Keep SQLite embedded (no external/system-driver requirement and no runtime
download) but post-process the output of the normal `jar` task: inside the nested SQLite jar,
retain only the desktop platforms relevant to Minecraft/NeoForge: Windows x86_64/aarch64,
macOS x86_64/aarch64, Linux x86_64/aarch64 and Linux-Musl x86_64 (seven libraries). All
SQLite Java classes, service metadata, manifest and the nested jar path are unchanged. The
`jar` task declares the platform list as an input so changing it re-runs trimming. Custom
distributions can override the list with `-PsqliteNativePlatforms=Windows/x86_64,Mac/aarch64`
and may add back FreeBSD or 32-bit platforms; an empty or malformed list fails the build.

**Result.** Release jar falls from about 12.78 MB to about 5.05 MB (5,046,455 bytes in the
final rebuilt artifact, ~60.5% smaller), with the nested SQLite jar ~4.64 MB and seven native
libraries. The database format, SQLite
version 3.55.0.0, storage semantics and mod code are unchanged.

**Verification.** `mc_gradle build` passes all 87 tests and `verifyModVersion` with the
trimmed 0.2.0 artifact. The nested jar was inspected to contain the SQLite loader classes,
manifest and exactly the seven allowed native paths. A standalone Java runtime smoke test
using only the extracted trimmed nested jar on Windows x86_64 created a SQLite database,
inserted/queried a row, reported SQLite 3.55.0 and `PRAGMA journal_mode=WAL` returned `wal`.
Other kept platforms were not executed on this machine; the original upstream native
libraries for those paths are preserved unchanged.
