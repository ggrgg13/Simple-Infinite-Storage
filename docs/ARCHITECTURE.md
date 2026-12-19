# Architecture

> **Status: proposal for discussion.** Nothing in this repository is implemented or measured yet.
> The maintainer's requirements are listed in [`../AGENTS.md`](../AGENTS.md). Decisions marked
> **Accepted** in [`DECISIONS.md`](DECISIONS.md) come from those requirements; everything marked
> **Proposed** is this document's recommendation and may change after discussion or after a
> feasibility spike. This file explains the shape of the system and why; it deliberately avoids
> class layouts, method signatures and schema definitions.

## The idea in one paragraph

The block is a **window onto a storage record**, not a container. All items of a record live in a
world-save-scoped database and are reachable only through a server-authoritative **storage
engine**. The block entity, the menu and every automation adapter are thin clients of that
engine. The engine knows a stored item by its complete identity and keeps a 64-bit amount per
identity, with no capacity and no type limit. Players see one page at a time, crafting consumes
through the same engine, and other mods are served through a capability view whose per-slot cost
does not depend on how many other types exist or how large the counts are.

Keeping the data out of the block entity is what makes large contents harmless to chunks. Keeping
every path behind one engine is what makes reliability and optimisation tractable: there is only
one place that mutates items, one place that persists them, and one place that defines what a
read is allowed to cost.

## Scope

**In scope for the first usable version (proposed).**

- One block, crafted from eight chests around a crafting table.
- Unlimited item capacity and unlimited distinct item types per block.
- Player interface: item list with search/sort, amount display, insert from player inventory,
  extract to player inventory, and a crafting-table mode.
- Other mods and automation: insert, extract, simulate and enumerate through NeoForge's
  standard item capability; exact counts through a long-aware interface.

**Not in scope for the first version (proposed — revisit later).**

- Fluids, gases, energy or other non-item resources.
- A network of multiple storages, cables, channels, power or wireless terminals.
- Pattern-based auto-crafting, processing recipes, craftable stock and recursive crafting trees.
  The first version provides a crafting table, not an AE2 crafting CPU.
- Cross-save or server-wide shared storage, or cloud/storage of the database outside the save.
- Moving contents between two Simple Infinite Storage blocks as a dedicated UI feature
  (inserting via automation covers it).

Each of these is a separate decision, not a promised feature. They are parked in
[`ROADMAP.md`](ROADMAP.md#parking-lot).

## Component boundaries

```
                    ┌──────────────────────────── player / automation ───────────────────────────┐
                    │                                                                            │
             menu + crafting                                                      capability view
             (paged reads, intents)                                              (virtual slots)
                    │                                                                            │
                    └──────────────────────────┬─────────────────────────────────────────────────┘
                                               ▼
                                    ┌──────────────────────┐
                                    │    storage engine    │   one authority per server
                                    │  identity · amounts  │   mutations · simulation · queries
                                    │  index · transactions│
                                    └───────┬──────┬───────┘
                                            │      │
                              persistence   │      │   lifecycle
                              (writer thread)│      │   (bind / load / evict)
                                            ▼      ▼
                                   ┌─────────────┐  ┌──────────────┐
                                   │  database   │  │ block entity │
                                   │ WAL + pages │  │ id only      │
                                   └─────────────┘  └──────────────┘
```

| Component | Owns | Must never do |
|---|---|---|
| Block and block entity | A small, fixed-size binding to one storage record | Hold stacks, counts, type lists or cached pages |
| Storage engine | Authoritative contents, identity, amount arithmetic, in-memory directory, transaction semantics, recovery | Let callers mutate its collections behind its back |
| Persistence worker | Writing durable state, group commit, checkpointing, loading, integrity checks | Decide game rules or mutate the live view directly |
| Menu and crafting | Turn player intent into engine operations and render returned pages | Cache the whole inventory or treat its local view as authoritative |
| Capability view | Present engine operations in the shape other mods expect | Keep its own items, or lose/duplicate items at the int boundary |
| Compatibility adapters (later) | Translate a specific mod's native storage contract to the engine | Become required for the block to work |

## Data model

These are the concepts every part of the system agrees on. Their names in code are not fixed by
this document.

- **Storage record** — one independently addressable collection of items, identified for its whole
  life by a stable id. A placed block binds to one record. Records live in the save's database,
  not in the block.
- **Stored type (key)** — a complete item identity: the item plus all of its components, with the
  count excluded. Enchantments, custom names, potion contents, written-book pages, damage and
  mod-specific data all participate. Identity is exact; there is no fuzzy matching and no
  merging by item id. The key's canonical encoded form, not a hash of it, is authoritative. Hashes
  and fingerprints are only index accelerators; a fingerprint match is always confirmed against
  the full key.
- **Amount** — how many units of one type are stored, independent of the item's maximum stack
  size. One enchanted book with unique components is one type with amount one; a million
  identical cobblestone is one type with amount one million. The proposed representation is a
  signed 64-bit integer, the same order of magnitude AE2 and Refined Storage use. Adding never
  wraps: anything that would overflow is refused and returned to the caller as remainder.
- **Operation** — insert, extract, or a compound operation such as crafting consumption.
  Every mutating operation has an exact simulation that changes nothing, and a real execution
  that either applies the whole operation or none of it. Partial success is expressed honestly:
  an insert that can accept less than offered returns the unaccepted remainder; it never reports
  success for items it did not store.
- **Virtual slot** — the automation-facing view of a stored type. A virtual slot is not a
  container slot and has no capacity of its own. Its index lets a caller name a type for
  reading or extraction; it is not where the items physically live.

## The storage engine

### One authority

Every insert, extraction and crafting consumption goes through the engine, whether it comes
from the menu, from a capability call, or from a later compatibility adapter. The engine owns the
authoritative contents and the only allowed transition from "requested" to "applied". No other
component holds a writable copy. A player moving an item from the crafting grid to inventory
and a pipe extracting that same type in the same tick are serialised by the engine; the second
one sees the result of the first.

The game-side operations are executed under the server's authority. Persistence runs separately
so that a slow disk never becomes a stalled tick. The split is deliberate: the engine decides
*what* the state is, the persistence worker only makes an already-decided change durable and
loads state back after a restart. It does not interpret game actions twice.

### Loading is a state, not an assumption

A storage record is not necessarily in memory. It is loaded when its block becomes relevant and
may be evicted when idle or when the chunk unloads, because the database — not the block entity —
is the durable home. While a record is loading or unavailable, reads must not pretend it is
empty and writes must not be silently dropped. The UI shows a loading or unavailable state.
Automation receives a defined not-ready outcome: an attempted insert returns its remainder, an
extraction returns nothing. The engine exposes readiness separately from emptiness so callers
that can wait or retry know the difference. The first menu open must not trigger
synchronous disk work on the server thread.

The proposed in-memory footprint is a **compact directory for the loaded records only**:
fingerprint, amount and a location handle per type, with full keys and payloads kept on disk.
That keeps point access and virtual-slot access direct while avoiding holding every encoded key
in the heap. It is still linear in the number of distinct types of loaded storages; no honest
design can make random access to all N types free of at least O(N) memory or O(log N) disk work.
Keeping that linear part small, bounded and evictable is the goal; see [`PERFORMANCE.md`](PERFORMANCE.md).

### Persistence and reliability

The proposed engine is an embedded transactional database, **SQLite in WAL mode**, shipped with
the mod, stored in a dedicated folder inside each world save. The reasons and rejected
alternatives are in [`DECISIONS.md`](DECISIONS.md) (ADR-005, ADR-006).

What the user is promised, in plain terms:

- **No chunk data.** Chunk saves and loads never serialise the contents. A chunk containing this
  block has the same size whether the storage holds zero items or ten billion items across a
  million types. Chunk unload does not lose or rewrite the items.
- **Atomic changes.** A transfer is committed as one transaction. A crash cannot leave an insert
  half-applied, create items, or consume ingredients without producing the craft result.
- **Crash recovery.** The write-ahead log is replayed on open. A torn or incomplete tail is
  discarded as uncommitted, not interpreted as data. SQLite's own integrity checks plus engine
  invariants are run at startup; failure puts the storage into an unavailable state instead of
  starting with a "best effort" guess.
- **Durability has a stated boundary.** With the proposed group commit, an operation is applied
  in memory immediately and becomes durable when its batch is flushed; clean world save and
  shutdown flush everything. A process crash or power loss can lose the most recent
  not-yet-flushed operations, but never previously committed ones and never leaves a partial
  transaction. The maximum loss window is a configuration/design decision, not an accident —
  see Q-03. A strict synchronous mode is the fallback if the maintainer wants every
  acknowledged operation durable before returning, at the cost of disk latency per operation.
- **Migrations are one-way and announced.** The database carries a schema version. A newer
  database is never opened read-write by an older mod; the storage reports unavailable and logs
  why. Migrations run as transactions and keep a backup or are restartable. Downgrade is not
  promised.
- **Modded items survive missing mods.** Keys are stored as self-contained encoded item data.
  If an item or component cannot be resolved at load time — for example a mod was removed — its
  bytes and amount are kept as an opaque stored type. It is not deleted, merged or voided; it
  simply cannot be materialised into a stack until the providing mod is installed again. The UI
  can mark it unknown. Losing an item quietly because a mod is temporarily absent would be data
  loss.

The database file lives under the save's own root, not under a dimension's region files and not
under a machine-global directory. Copying, backing up or deleting the save therefore carries
the storage with it. Multiple dimensions of one server share the same save-scoped database but
own disjoint records.

### Failure is a first-class state

| Situation | Behaviour (proposed) |
|---|---|
| Loading in progress | Reads report not ready, not "empty"; inserts return remainder; UI shows loading |
| Database unavailable, locked past timeout, or corrupt | Record marked unavailable; every mutation refused; loud log with the storage id and cause; no fallback to writing chunk NBT |
| Persistence falls behind | Queue is bounded; further work is back-pressured or refused rather than growing until out of memory; a persistent failure is reported |
| Unknown/unresolvable stored type | Preserved opaquely with its amount; not shown as a usable stack; restored when resolvable again |
| Amount overflow | Excess returned to caller; stored amount unchanged; never wraps or saturates silently |
| Block broken while items remain | Record is not deleted; binding and retrieval are described below |
| Server crash / kill | Reopen recovers committed state; uncommitted tail is discarded; integrity check runs |

"Refuse rather than lose" is the governing rule. A refused operation the caller can retry is
always better than an acknowledged operation that vanished or forked into a duplicate.

## Block identity and lifecycle

The block entity's saved data is tiny and constant-size: at most a schema marker and the
record id it is bound to. Everything else is derivable from the database.

- **Placing** the block creates a new empty record, or binds to the existing record named by the
  block item when that record is not already bound to an active block.
- **Breaking** the block drops the block item carrying the record id. The record and its items
  stay in the database. Placing that item again rebinds the same record, so moving a storage
  does not move items through the chunk and does not lose them. A plain crafted block has no id
  and starts a fresh record.
- **Copies of a bound item** (creative pick-block, commands, modded duplication) must never let
  two active blocks drive one record. The proposal is that binding is exclusive: a record
  already bound to an active block is not bound a second time, and the attempted placement is
  refused or treated as unbound according to Q-04. It never silently forks or shares contents.
- **Orphaned records** — items lost, binding item destroyed or world edited — remain in the
  database. An administrative recovery/rebind path is planned so items are not held hostage by
  a lost item. Automatic deletion of non-empty orphans is never acceptable. Garbage collection
  is limited to records that are provably empty and unbound.

Pistons, explosions and other block-movement paths must go through the same break/place logic;
the block should probably not be piston-movable at all. This is an implementation hazard to
test, not a decision that changes the architecture.

## How the contents are exposed

### To players: pages and intents

The menu is a window, not a mirror. On open and on every scroll, search or sort change, the
client asks the server for a page (a bounded number of rows) and renders only that. Sorting and
filtering happen on the server against its index; the client never holds the full type list.
Amounts travel as 64-bit values and are formatted for display without losing exactness.

Player actions are intents: "move up to this many of this type between storage and my
inventory", "take this craft result this many times". The server validates and executes them
through the engine and sends back only the affected rows and the player's changed slots. The
client does not subtract from a local inventory model as if that were the truth. Incremental
deltas are tied to the page version so an out-of-date client cannot apply them to the wrong
rows.

### Crafting

Crafting is a second way into the same engine, not a separate inventory. The proposed first
version is a **ghost crafting grid** in the terminal: ingredient slots hold references to
types, not real stacks. The server resolves recipes against its recipe table, shows the result
and how many times it can be crafted from what is stored, and on "take result" atomically
consumes the ingredients from the storage and produces the result. Container remainders (for
example an empty bucket after a cake or the leftover item of a recipe with a remainder) are
returned to the storage in the same logical operation. Shift-crafting repeats a craftable
recipe as many times as the stored ingredients allow, in bounded batches per tick so a request
for a huge number cannot freeze the server; the work is cancellable and progress is visible.

This is deliberately more than a vanilla crafting table's real item grid and less than AE2
auto-crafting. Which behaviour the maintainer wants is Q-05. Whatever is chosen, the atomicity
rule does not change: ingredients and result move in one transaction, simulated exactly, and
recipes are always taken from the server's recipe manager, including recipes added by other
mods' datapacks. Recipes that depend on a specific crafting grid size or on a real-world
catalyst need explicit decisions; they are not silently approximated.

### To other mods: a capability view, and its honest limits

NeoForge mods and most automation discover inventories through the item-handler capability.
Our block will provide it on every face. The full adapter contract is summarised here because
its semantics are not derivable from a slot array.

- **All stored, resolvable types are visible and extractable.** A type is not hidden because
  its count is large, because there are many other types, or because it is unstackable.
  Unresolvable types (missing mod) take a slot but read as empty to a capability caller until
  the type resolves again.
- **A virtual slot is stable enough to be used.** The exact stability window (within a tick,
  until the view version changes, or persistent per type) is an implementation decision under
  Q-06. What matters here is that a caller that reads a slot and then extracts or inserts
  against it cannot hit a different type because unrelated types were added in between.
- **Insertion is routed by identity, not by destination slot.** A generic pipe trying to push
  a new type has no pre-existing slot for it. The view therefore accepts an insert through any
  virtual slot and stores the stack under its own type; the slot argument is not a container
  the stack must fit into. An extract call, in contrast, always names the type currently shown
  at that slot. Simulation is exact and side-effect free for both.
- **Counts are long inside, int at the standard boundary.** The item-handler contract counts
  with 32-bit ints and returns ItemStacks. Our engine's amounts are 64-bit. The proposed view
  never truncates or wraps: a read or per-call extract returns at most what fits the item's
  own maximum stack size, and a caller that wants more calls again. This is the conservative
  choice; AE2's comparable adapter instead returns a saturated int count in one stack, which is
  the other option in Q-06. Exact amounts above that boundary are available through the
  mod's own long-aware API and, later, native AE2/RS adapters.
- **The capability view is stateless glue.** It holds no items. Removing the block, unloading
  the chunk or invalidating the view cannot destroy items; at worst a stale handle reports
  not-ready.

**The limit that cannot be engineered away:** if another mod reads every slot of every
inventory every tick, its own work grows with the number of types. Our per-slot cost can be
constant and our memory compact, but we cannot make a third-party O(N) scan free. What we
guarantee is that *our* code never initiates an O(N) scan on a tick, open or save, and that
the slot reads a scanner performs are as cheap as possible. For heavy automation, the
intended path is native integration: AE2 and Refined Storage both define keyed storage APIs
with long amounts and let a storage bus/importer work through that abstraction. Optional
adapters to those APIs are planned after the core works, not in the first milestone.
Exact integration shapes must be verified against the pinned sources before being promised.

## Alternatives considered

Full reasoning and consequences are in [`DECISIONS.md`](DECISIONS.md). The short version:

- **Block entity NBT, capability inventory inside the block:** rejected by requirement 7. One
  chunk NBT grows without bound and the chunk can no longer be loaded or saved.
- **Item NBT, as AE2 storage cells do:** rejected for this mod. The data would live on an item
  stack, bounded by packet and NBT limits, copied on every inventory sync, and lost with the
  item's destruction. It is a valid design for portable cells; ours is a block with a backing
  store.
- **A single world `SavedData` NBT file, as Refined Storage 2 does in the version studied:**
  simpler and proven at moderate scale, but the whole map is decoded into memory and encoded
  back on save. That is O(N) per save and duplicates the entire payload in the world data file,
  which is exactly the scaling behaviour we must avoid for millions of types.
- **A hand-rolled flat file or append-only log only:** possible, but reimplements durability,
  indexing, partial writes, checksums and recovery that a proven embedded database already
  provides. A custom format is only justified if bundled SQLite fails a spike.
- **Keeping everything in RAM and "saving later":** loses data on crash and makes memory
  proportional to all stored payloads; not reliable.

## What this architecture does not decide yet

The implementation choices still open are collected in
[`OPEN-QUESTIONS.md`](OPEN-QUESTIONS.md), with the recommended default for each. The
feasibility spikes in [`ROADMAP.md`](ROADMAP.md) exist to answer the ones that cannot be
settled on paper — above all database packaging and measured cost at large type counts.
