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
  new one that explains what changed and why.
- One decision per entry: context, decision, consequences, and alternatives that were
  rejected. If a fact later turns out to be wrong, correct the entry in place and note the
  correction; do not quietly reverse the decision.
- Open choices that still need the maintainer are in [`OPEN-QUESTIONS.md`](OPEN-QUESTIONS.md);
  each proposed entry below names the question that can turn it into an accepted one.

---

## ADR-001 · Target NeoForge on Minecraft 1.21.1

**Status:** Accepted (maintainer requirement)

**Decision.** The mod targets Minecraft 1.21.1 on NeoForge, Java 21, and must work on a
dedicated server as well as in single-player. It is not a client-only mod.

**Consequences.** The client/server split matters from the first line of code: item data,
recipe resolution and all mutations are server-side; the client only renders what it is sent
and sends intents. The planned toolchain is ModDevGradle with the 1.21.1 NeoForge line; its
exact pins are confirmed when the project is scaffolded. 1.21.1 predates NeoForge's default
mod-loader declaration, so metadata must declare the Java FML loader explicitly — a missing
loader makes the client reject the mod at load time even though the build succeeds.

---

## ADR-002 · First version is one item-storing block with a crafting table

**Status:** Accepted scope from requirements; "items only, no network/power" is **Proposed**

**Decision.** The player gets a single block that stores items without capacity or type
limits and includes crafting-table functionality. The first version is not a storage network
and does not add fluids, energy, channels, power or pattern auto-crafting.

**Consequences.** The design can stay focused on one authoritative store per block and one
interface. The engine's item identity is item-specific; a generic resource abstraction is not
built speculatively. If other resources or a network are wanted later, they get their own
decision and, where necessary, their own schema migration.

---

## ADR-003 · Recipe: eight chests in a ring around a crafting table

**Status:** Accepted (maintainer requirement)

**Decision.** A shaped 3×3 recipe with every outer slot a chest and the centre a crafting
table produces the block.

**Consequences.** This is a data-generated recipe, not hard-coded crafting logic. Whether the
chest ingredient is the vanilla chest item or a chest tag accepting modded chests is a small
implementation choice; the default is the vanilla item exactly as requested. The recipe
grants an unbound block; how a block that already carries a storage id is obtained and moved
is ADR-010.

---

## ADR-004 · Contents live in a save-scoped database, never in chunk or block-entity data

**Status:** Accepted (maintainer requirement)

**Decision.** All stored item data lives in a database under the world save's own folder.
Chunk data and block-entity saved data contain no items, counts or type lists. The block entity
holds only a fixed-size reference and binding state.

**Why this is stronger than "like AE2".** AE2 does not keep its ME contents in an external
database: the 1.21.1 source studied serialises each storage cell's contents into that cell
item's data components, and the drive holds the cells. Refined Storage 2 in the version studied
keeps storages in a world-scoped `SavedData` repository, still one NBT world-data file. Both
decouple logical storage from the drive block, which is the lesson worth taking. Neither
removes the payload from item data or a world data file, which is what our requirement needs.
Evidence: [`REFERENCES.md`](REFERENCES.md).

**Consequences.**

- Chunk save/load/unload cost and chunk size are independent of inventory size. This is the
  primary chunk-ban defence.
- Copying or backing up a save must include the database folder; deleting the save deletes its
  storages; another save can never see them.
- The block entity cannot reconstruct contents on its own. It asks the engine by record id, and
  must handle "not loaded yet" and "unavailable" honestly.
- There is no fallback that writes items into chunk NBT when the database fails. A fallback
  would violate this decision and hide the failure.

---

## ADR-005 · Use embedded SQLite in WAL mode as the storage engine

**Status:** Proposed — depends on the storage-engine spike; see Q-02

**Decision.** Bundle a SQLite JDBC driver with the mod and keep one SQLite database per world
save in WAL mode. The engine uses transactions and indexes; the full key payloads and amounts
live on disk, with a compact in-memory directory for loaded records.

**Why SQLite rather than a world-data file.**

- ACID transactions, a write-ahead log and crash recovery are exactly the reliability features
  required; SQLite is the most widely deployed embedded engine that provides them.
- A B-tree index gives point lookup, ordered iteration and paging without loading every record.
  Nothing needs to encode or decode the whole inventory at save time.
- One file plus its WAL/SHM companions is easy to back up and carry with a save. WAL suits
  many small mutations followed by occasional checkpoints.
- It is mature on Windows, Linux and macOS, including the platforms dedicated servers use.

**Costs and risks that must be checked by a spike, not assumed away.**

- The JDBC driver ships native libraries, adds roughly ten to twenty megabytes to the jar (to
  be measured), and must load its native part on every supported OS and architecture. This is
  normally handled by the driver's own extraction, but it must be verified inside a NeoForge
  mod jar on Windows and Linux at minimum.
- It is a bundled third-party dependency and its licence notices must ship. `jarJar` may be
  involved; the exact packaging method belongs to the build, not this log.
- SQLite permits one writer at a time. Our single-writer design turns that into an advantage
  (no lock contention), but a stray second connection from another thread or a second process
  opening the same save is a hazard. The database is private to the mod's engine.
- Throughput for the expected workloads and behaviour at a million-plus types are unmeasured
  until the spike. If SQLite fails the spike, the fallback is a pure-Java embedded store
  evaluated on the same acceptance criteria — not a hand-rolled file format by default.

---

## ADR-006 · Rejected persistence substrates

**Status:** Proposed as rejections; they follow from ADR-004 and the performance requirements

These were considered and are not the plan. They are recorded so a future reader does not
"simplify" the mod back into one of them.

| Substrate | Why not |
|---|---|
| Block-entity NBT with an inventory inside the block | Violates ADR-004 outright. Chunk payload grows with contents; the block cannot survive large contents; it is the chunk-ban failure mode we were asked to avoid. |
| Item stack NBT / data components, as AE2 storage cells do | The database would be an item stack. It is copied with the item, limited by NBT/packet size, vulnerable to item destruction, and two copies of a stack would be two copies of the database. Wrong tool for a fixed block with a store larger than any stack. |
| One world-scoped `SavedData` NBT file, as RS 2 uses | Proven for ordinary scales, and better than chunk data. But the whole stored map is decoded into memory and encoded back into one tag; save cost and temporary memory are linear in total stored data, with a second full copy held by the world data file. It also has the classic single-file rewrite exposure on crash. Our requirement explicitly includes very large distinct-type counts; this design is the scaling bottleneck we are avoiding. |
| In-memory only, saved at world save | Loses everything since the last save on crash; save itself becomes an O(N) pause. Not reliable. |
| Custom append-only log / flat file | Attractive for write throughput, but requires implementing indexing, torn-write detection, compaction, checksums and recovery correctly. Only justified if the embedded-database spike fails; it is not a first choice. |

---

## ADR-007 · One authoritative engine, with an explicit durability boundary

**Status:** Proposed — durability window is Q-03

**Decision.** The engine is the only component that may change stored contents, and it is
authoritative on the server. Loading is asynchronous and is a visible state. Persistence is
done by a single writer using group commit: operations are applied in memory as they are
accepted and flushed as durable transactions in batches, with a full flush on clean world save
and shutdown. A strict synchronous mode is kept as the reliability-first alternative.

**What "accepted" means for durability.** It does not mean "already on disk". It means the
engine's in-memory state has changed and the operation will be flushed. An operation is
durable only when its transaction commits. On a crash, committed transactions are recovered;
the in-memory operations of the last unflushed window may be lost. The window is bounded by
the flush policy and queue capacity, and the loss is always a suffix of recent operations, not
a partial transaction and not a random hole.

**Why not fsync every operation by default.** Dedicated-server ticks and automation can issue
hundreds of transfers per tick. Waiting for a durable commit on each one on the server thread
is a latency hit and a stutter source. Batching one fsync over many operations amortises it.
Why not asynchronous-without-a-bound: an unbounded queue just postpones the stall and risks
data loss the user cannot reason about. Back-pressure and a bounded window are part of the
decision, not an optimisation to add later.

**Consequences.** The guarantee is testable: kill the process at any point, reopen, and the
state must equal a valid committed prefix. If the maintainer prefers zero loss of any accepted
operation, strict mode becomes the default and the performance targets are re-evaluated
accordingly.

---

## ADR-008 · A stored type is the whole item stack identity

**Status:** Proposed — architecture principle, not yet tested against all component edge cases

**Decision.** Identity is item plus all data components, with count excluded. Keys are compared
by their canonical encoded bytes. Hashes or fingerprints only accelerate lookup; a fingerprint
match is confirmed against the full key.

**Why.** In 1.21.1 an ItemStack is far more than an item id: enchantments, custom names, potion
contents, written-book pages, damage, container contents and modded components all distinguish
two stacks players expect to be different. Storing by item id would merge them and corrupt
both. Even a strong hash alone is unsafe as the final identity because collisions, while rare,
would silently mix items.

**Consequences.** Keys can be large; they belong on disk, not duplicated in every directory
entry. Some components may contain registry-aware or non-canonical data; the encoding must be
canonical and round-trip exactly. A key that cannot be resolved after a mod is removed is kept
opaque rather than deleted (ADR-004 consequences). Test coverage must include parameterised
and modded stacks, not just plain vanilla items. A stack's count is never part of the key.

---

## ADR-009 · Amounts are 64-bit, with overflow-safe arithmetic

**Status:** Proposed — see Q-01

**Decision.** Each type has one amount, independent of the item's max stack size, stored as a
signed 64-bit integer. Insert adds only what fits without overflowing; the remainder is
returned. Extraction, crafting consumption and comparisons never truncate. Under this model
"unlimited" means no configured capacity, with a practical ceiling around 9.2×10^18 units of
one type — the same order AE2 and Refined Storage use. Going beyond requires arbitrary-precision
amounts, which is the alternative in Q-01.

**Consequences.** Amount size does not affect operation cost. Stack limits are presentation
and per-call transfer limits only: an unstackable item can have amount one million. At the
capability boundary 64-bit counts do not fit `int` or an ItemStack; ADR-013 defines the safe
conversion. Tests must cover Long.MAX_VALUE arithmetic, add-to-overflow and extract-all.

---

## ADR-010 · The record outlives the block; binding is exclusive

**Status:** Proposed — exact break/reclaim behaviour is Q-04

**Decision.** A storage record has an id independent of its block position. The block item
dropped on break carries the id; replacing it rebinds the same record. Contents are never
deleted just because the block was broken. A record is bound to at most one active block;
copies of a bound item cannot drive the same record concurrently.

**Why.** The data is worth more than the block. Dropping items into the world or deleting
them on break is impossible at infinite scale. Keying by position alone would also make a
moved block lose access. Binding an id to an item makes the storage movable without touching
item payloads.

**Consequences and hazards.** Creative pick-block and commands can duplicate an id-bearing
item; exclusive binding must be enforced server-side. A placement attempt against an already
active record must fail visibly or be assigned a fresh record according to Q-04; it must never
open a second path to live contents. If the binding item is destroyed, an admin reclaim path
is needed. Empty unbound records can be garbage-collected; non-empty ones never are
automatically. The block item's own components must stay small: an id, not the contents.

---

## ADR-011 · The menu is paged; the client is never sent the whole inventory

**Status:** Proposed (direct consequence of the performance requirement)

**Decision.** Open, scroll, search and sort are queries for bounded pages. Amounts are sent
as 64-bit values. Client actions are intents executed on the server; responses are affected
rows plus player slot updates, tied to a view version. No packet ever enumerates all types,
and no save path serialises the live maps into NBT.

**Consequences.** Opening cost is bounded by page size, not by N elements. Search and sort
need server-side indexing or bounded query work; a sort over all types per keystroke is a
full scan and must be replaced by an index or an explicitly asynchronous, cancellable job.
The client cannot compute recipes or authoritative amounts on its own. The protocol is
versioned with the mod; a payload change is a compatibility event.

---

## ADR-012 · Crafting is an engine operation on a ghost grid

**Status:** Proposed — scope is Q-05

**Decision.** The first version offers a crafting-table mode with a ghost 3×3 grid, vanilla
plus datapack/mod-provided crafting recipes from the server's recipe manager, a result and
craftable-count preview, bounded shift-crafting, and atomic consumption of ingredients with
remainder handling. It is not pattern auto-crafting and does not provide a crafting CPU or
crafting stock.

**Why ghost slots rather than a real item grid.** Real stacks in a grid would take items out of
the store into a temporary inventory that must be saved with the menu or refunded on every
disconnect/crash, creating a second place where items live. Ghost slots keep every item in
the engine until the craft happens, so there is one owner and one atomic transition.

**Consequences.** Ingredients are reserved and consumed in the same server-side operation as
the result is produced; simulation reports exactly what would be consumed and produced.
Remainders (buckets, bottles, modded containers) must be handled or the recipe refused, never
silently voided. Repeated crafting runs in bounded batches with cancellation so "craft as many
as possible" with millions of ingredients cannot lock the server. Recipe lookup must not scan
every recipe on each keystroke at large modpack sizes; measurement belongs to the crafting
milestone. Recipes needing a real catalyst item in the grid cannot be ghost-crafted and must
be reported honestly.

---

## ADR-013 · Automation uses a virtual-slot capability; long counts get a long-aware path

**Status:** Proposed — boundary semantics are Q-06 and need an empirical spike

**Decision.** Provide NeoForge's standard item-handler capability on every face as a stateless
adapter over the engine. The view offers one virtual slot per stored type. Insertion is routed
by the offered stack's identity regardless of slot; extraction and reads address the type
shown at that slot. Per-call amounts that leave the capability are capped at what the item's
own maximum stack size can carry, so nothing is ever returned wrapped, truncated or as an
invalid oversized stack. Full 64-bit counts remain available to the mod's own API, the UI, and
later native adapters for mods that have a long-aware storage abstraction (AE2 and Refined
Storage both do; their exact integration points must be read from the pinned sources first).

**Why this shape.** Generic automation knows how to push into any slot and pull from a named
slot, but it has no notion of a type that does not yet occupy a slot. Slot-routed insertion
would make it impossible for a pipe to introduce a new type. Conversely, wrapping a 64-bit
amount into an int would corrupt counts or hand out stacks larger than a pipe can move.
AE2's comparable adapter is informative: it exposes generic storage as an item handler and
uses a saturated int cast; our recommendation is deliberately more conservative at that
boundary and preserves the exact count elsewhere.

**Consequences.** A third-party consumer that inspects every slot still pays for its own scan;
we make each access cheap and never scan ourselves (see the honest limit in ARCHITECTURE).
A caller wanting more than a stack keeps calling; the engine remains the authority on how
many calls succeed. View identity and change notification must be defined and tested against
real automation, including a hopper-like consumer and at least one pipe/storage-bus style mod.
Native AE2/RS adapters are optional, later work and never a prerequisite for the block to
function; their failures must not crash or disable the base capability.

---

## ADR-014 · `docs/` is the engineering record, not a code mirror

**Status:** Accepted (maintainer requirement and established habit)

**Decision.** Track `docs/` in git. It holds requirements, roadmap, decisions and their
reasoning, open questions, reference pins and verified lessons — material a reader cannot
recover from code. It does not hold code, API signatures or class-by-class design.

**Consequences.** Completed roadmap items stay in place with their status rather than being
deleted. Superseded decisions stay with a pointer to the replacement. Root `README.md` is the
maintainer's and is never edited by agents. Details that belong in code comments are written
there when code exists; if a reader needs the *why*, it belongs in both places only if the code
cannot carry it.

---

## ADR-015 · Reference mods are shallow clones in the shared workspace `_references/`

**Status:** Accepted (maintainer requirement; cloning convention from the existing mod)

**Decision.** Reference repositories are cloned outside this repository, into the workspace's
existing `_references/` folder beside the project. Clones are shallow, single-branch, at a
branch/tag relevant to 1.21.1, and never committed or added to the build. Pins and verified
findings are recorded in [`REFERENCES.md`](REFERENCES.md).

**Consequences.** The workspace folder is shared with the maintainer's other mod, so clone
directory names must not collide with existing entries. SHA pinning: the commit hash recorded
at clone time is the evidence; the clone itself may later be refreshed. References are
third-party code under their own licences and must not be edited. Moving to a new Minecraft
line means re-checking pins, not assuming old findings still hold.
