# Architecture

> **Status: accepted architecture baseline, now implemented and under verification.** This file
> keeps the requirement-level shape and reasons from planning freeze; concrete implementation
> amendments are in ADR-024, measured results in [`PERFORMANCE.md`](PERFORMANCE.md), and newly
> found gaps Q-18/Q-19 in [`OPEN-QUESTIONS.md`](OPEN-QUESTIONS.md). It deliberately contains no
> class layout, method signatures or schema definitions.

## The idea in one paragraph

A **storage record** is the durable thing: an unbounded collection of item types and amounts
living in a database in the world save. Blocks are **views onto records**, never containers.
The main storage block gives a player a paged terminal and a crafting table. Under ADR-039 it
also directly exposes a standard item inventory to automation on every face while the record is
ready and at or below `automation.maxSearchableTypes` (default 10000, `-1` disables); a valid
**Extender** proxies that same view. At the inclusive ceiling existing types remain accessible
but a new type is refused, and above it the direct view exposes zero slots until the count
returns. A separate **I/O block** is never bound by that limit: other mods may push items into
it unconditionally, and output happens only when **our** I/O block chooses what to send under a
selector/filter and finds a target inventory willing to accept it. The I/O block itself never
lets other mods enumerate stored contents. Every path goes through one server-authoritative
**storage engine**, which is the only component allowed to change items.

Keeping item payloads out of blocks is what makes contents harmless to chunks. Keeping every
path behind one engine is what makes reliability and performance tractable. The direct facade
provides ordinary pipe/hopper interoperability for practical record sizes, with an explicit
type-count ceiling accepted by the maintainer. The dedicated I/O block remains the
insert-only/selector-driven gateway for any record size, including those above the direct
ceiling.

## Scope and delivery order

**First milestone — the main block, implemented and verified on its own (historical delivery
baseline; direct automation exposure is amended by ADR-039).**

- One storage block, crafted from eight chests around a crafting table.
- Unlimited item capacity and unlimited distinct item types per record.
- Player terminal: paged item list, search, sort, exact amounts, transfer to/from the player
  inventory; opens without a distance check.
- Crafting-table mode: ghost 3×3 grid, recipe preview, atomic crafting with remainders.
- Durable record identity: breaking the block, including in creative, never deletes data;
  commands inspect/list records, give a block bound to an existing id, and delete a record only
  on explicit confirmation.
- A freshly crafted block has no id until placed. Config-switchable copying: creative
  pick-block returns a bound copy; survival copying crafts a fresh unbound block with a bound
  block into two bound blocks of the same id.
- No automation capability on the storage block in the first delivery. No I/O block or Extender
  yet. ADR-039 later adds the gated direct inventory described above.

**Second milestone — the I/O block (accepted behaviour and first-version scope).**

- A separate block is the dedicated gateway for push-only automation input and our active
  selector-driven output, never bound by the direct inventory's type ceiling.
- **Input is unconditional and insert-only from automation's point of view.** Items offered to
  it go straight into the storage, with no filter and no exposure of what is stored. Only a
  64-bit overflow can prevent acceptance; the excess is refused rather than deleted.
- **Output is decided only by our I/O block.** First-version built-in selectors: single exact
  type, all items, live item tag, explicit list (optional exclusions/simple amount
  conditions), and basic AND/OR/NOT composites over item id/tag/exact type/amount thresholds.
  Arbitrary deep component predicates and Create-style filters are deferred to later optional
  work. The only thing checked on the other side is whether the target inventory accepts an
  item. The I/O block itself publishes no readable or extractable stored contents.
- Adjustable transfer speed per block; a global config sets the maximum, default unlimited.
  Active output is still bounded per tick by target acceptance and an internal work budget.

**Third milestone — the Extender block (accepted behaviour).**

- Extenders connect to one main block and act as its extension: they can be interacted with
  like the main block, I/O blocks can connect to them, and they proxy the main's gated direct
  item inventory while the structure is valid.
- Only **loaded** main blocks count. An Extender structure with exactly one loaded main is
  valid; zero or two or more loaded mains make Extenders and their I/O invalid. Main blocks
  themselves are never disabled. Connectivity is face adjacency.

**Out of scope for now (accepted):** fluids, gases, energy or other non-item resources;
multiple different storages connected as one logical network; cables, channels, power or
wireless terminals; pattern-based auto-crafting or a crafting CPU; cross-save shared storage;
moving the database to an external service. These are parked in [`ROADMAP.md`](ROADMAP.md#parking-lot).

## Component boundaries

```
   player terminal / crafting      other mods: direct inventory       other mods: push items in
              │                    main / valid Extender only,              │
              │                    gated by type ceiling                    │ insert-only
              ▼                                 │                           ▼
   ┌─────────────────────┐          ┌───────────┴───────────┐   ┌───────────────────────────┐
   │ menu + crafting     │          │ direct inventory view │   │         I/O block         │
   │ (server-side)       │          │ gated per operation   │   │ input: unconditional      │
   └──────────┬──────────┘          └───────────┬───────────┘   │ output: our selectors     │
              │                                 │               │ rate + tick work budget   │
              │                                 │               └──────┬─────────────┬──────┘
              │                                 │                      │             │ active output
              └─────────────────────────────────┼──────────────────────┘             ▼
                                                ▼                            target inventories
                                     ┌──────────────────────┐                (any mod's container;
                                     │    storage engine    │                 checks acceptance only)
                                     │ identity · amounts   │  one authority per server
                                     │ directory · journal  │  insert · extract · craft · ordered
                                     └───────┬──────┬───────┘  atomic operations
                      persistence            │      │   lifecycle / binding
                      (writer)               ▼      ▼
                                     ┌────────────┐  ┌──────────────────────────────┐
                                     │  database  │  │ main block · extenders       │
                                     │ WAL + data │  │ record id / structure state  │
                                     └────────────┘  └──────────────────────────────┘
```

| Component | Owns | Must never do |
|---|---|---|
| Main storage block | A fixed-size binding to one record; terminal/crafting entry point; gated direct item-handler facade over the engine | Hold stacks, counts, type lists or cached pages in its block entity; keep the direct facade usable above the type ceiling |
| Extender block | Structure membership only, derived from connected main/other extenders; terminal and valid direct-inventory proxy | Hold items or a record of its own; proxy inventory or I/O when invalid or for two mains |
| I/O block | Attachment to one valid structure, input acceptance, output selectors/speed, insertion checks on targets | Hold items as a second store, let outsiders enumerate storage, or operate when its attachment is invalid |
| Storage engine | Authoritative contents, identity, amount arithmetic, in-memory directory, transactions, recovery | Let any caller mutate its state behind its back |
| Persistence worker | Durable commits, group commit, checkpointing, loading, integrity checks | Decide game rules or mutate the live view directly |
| Menu and crafting | Turn player intent into engine operations and render returned pages | Cache the whole inventory or treat a local copy as authoritative |
| Input face | Accept offered stacks into the engine unconditionally on enabled faces | Expose stored contents or hold items of its own |
| Direct inventory facade | Translate standard item-handler reads/inserts/extractions on a main or valid Extender into engine operations while within the type ceiling | Own items or amounts, exceed one normal stack per call, or stay usable above the ceiling |
| Output engine | Choose candidates by selector, ask target inventories to accept stacks, respect rate and tick budget | Let a target or pipe drive selection, or spin without bound |
| Optional compatibility adapters (later) | Translate a specific mod's native contract to the engine | Be required for the block or I/O to work |

## Data model

- **Storage record** — one independently addressable collection of items with a unique,
  permanent id for its lifetime. A main block binds to one record. Several placed main blocks
  may bind to the same record when copying is enabled (ADR-016). A record exists whether or
  not any block currently points to it.
- **Stored type (key)** — complete item identity: item plus all data components, count
  excluded. Enchantments, custom names, potion contents, written-book pages, damage and
  modded components all participate. Identity is exact; no fuzzy matching, no merging by item
  id. Canonical encoded bytes are authoritative; fingerprints/hashes only accelerate lookup
  and are always confirmed against the full key.
- **Amount** — how many units of one type are stored, independent of the item's maximum stack
  size. Signed 64-bit (accepted, ADR-009). Adding never wraps: anything that would overflow is
  refused and returned to the caller as remainder. One type has one amount; there is no
  per-record capacity.
- **Operation** — insert, extract or a compound operation such as crafting consumption or a
  bulk transfer. Engine mutations have an exact simulation that changes nothing and a real
  execution that applies wholly or not at all. Where an external boundary can accept only
  part of an offer (a nearly full inventory, a 64-bit overflow, a rate allowance), the
  unaccepted remainder is returned honestly, never reported as success.
- **Output selector** — our I/O block's own description of which stored types it may output
  and how they are chosen: single item, all items, item tag, item list, composite predicates,
  later Create-style conditions. It is evaluated by our engine/I/O; it is not an inventory
  interface shown to other mods.
- **Structure** — a connected component of main and Extender blocks considered together.
  Details of connectivity and invalidity are below.
- **I/O attachment** — the valid structure an I/O block is face-adjacent to. The I/O block is
  a port into that structure's record, not a member with its own contents.

## The storage engine

### One authority

Every insert, extraction, crafting consumption and I/O transfer goes through the engine. The
engine owns the authoritative contents and the only allowed transition from "requested" to
"applied". No other component holds a writable copy. A player crafting and a pipe extracting
the same type in the same tick are serialised by the engine; the second sees the result of the
first. Game-side operations run under server authority; persistence runs separately so a slow
disk never stalls a tick. The engine decides *what* the state is; the writer only makes an
already-decided change durable and loads it back after restart.

A bulk transfer of a huge amount is a **single count change**, not a loop over items. Moving
nine quintillion cobblestone costs the same engine work as moving one: one old amount, one new
amount, one small durable delta. This is what makes an "unlimited" I/O setting meaningful at
all — the limit is on logical quantity, not on how many stack objects get created.

### Loading is a state, not an assumption

A record need not be in memory. It is loaded when its block becomes relevant and may be
evicted when idle or its chunk unloads, because the database — not the block entity — is the
durable home. While a record is loading or unavailable, reads must not pretend it is empty and
writes must not be silently dropped. The UI shows loading/unavailable. Automation gets a
defined not-ready outcome: insertion returns its remainder and output pauses. The engine
exposes readiness separately from emptiness.

The in-memory baseline is a **compact directory for loaded records only**:
fingerprint, amount, key handle and item-id handle per type; full keys and payloads stay on
disk. Point access is direct and the item-id handle lets tag/list filters reach only matching
types. The directory does not persist stable slot indices or full key bytes: the direct
inventory maps a caller's virtual slot index to the record's current directory order when
queried, and the I/O block keeps its own volatile fair cursors. Memory is still linear in the
number of distinct types of loaded records — so the per-type constant must be small, bounded
and evictable. Empty records have an empty directory. The database tables, in-memory layout and access paths are detailed in
[`STORAGE-ENGINE.md`](STORAGE-ENGINE.md); [`PERFORMANCE.md`](PERFORMANCE.md) treats the
cold-load cost as a spike question, not as solved.

### Persistence: why a database, and why not Refined Storage's way

**Decision (accepted after review, ADR-005/006): use an embedded database, SQLite in WAL mode,
bundled with the mod, one database per save.** A database is not required to *model* the
contents: the logical model is a keyed map of type → 64-bit amount plus indexes, and Refined
Storage's abstraction for that is sound. What needs more than an in-memory map is *durability
at scale*.

RS 2.0.10 stores its storages in a world-scoped `SavedData` repository: a codec for the whole
`UUID → SerializableStorage` map, decoded in full on load and encoded in full on save. That is
simple and sufficient for an ordinary network with moderate contents. It is not sufficient for
this project's stated requirements:

- loading decodes every stored type into a heap object graph before anything can be used;
- saving re-encodes the whole map and rewrites one NBT world-data file — cost and temporary
  memory grow with all stored data, producing exactly the save-time stall we must avoid;
- large component-rich keys are expensive as NBT objects held for every type, and NBT has
  practical size limits;
- it is not a per-operation transactional store; reliability rests on whole-file save
  rotation, not on an atomic journal of changes.

SQLite gives per-operation transactions, a write-ahead log for crash recovery, B-tree indexes
for point access and paging, and page-granular writes so a save does not re-encode untouched
data. It is an embedded library and a file, not a database server or a network service. No
external process is needed. The cost — a bundled JDBC driver with native libraries, roughly
ten to twenty megabytes of jar (to be measured), licence notices and packaging work — is why
the storage-engine spike must prove it inside a real mod jar on Windows and Linux before the
engine is built on it. RS's *logical* separation of storage from the block is an idea we adopt;
its whole-map NBT persistence is the part we deliberately do not copy. Full evidence is in
[`REFERENCES.md`](REFERENCES.md); rejected alternatives are in ADR-006.

### Reliability in plain terms (ADR-007, accepted direction)

The maintainer's priority is: **do not lose items, while still allowing high I/O throughput.**
The selected balance is:

- **No chunk data.** Chunk size and chunk save/load time are independent of contents. Chunk
  unload neither loses nor rewrites items.
- **Atomic.** One insert, extract, transfer or craft is one transaction. A crash cannot leave a
  transfer half-applied, create items from nothing, or consume ingredients without producing
  the result.
- **Committed means recoverable.** Once a batch is committed, any crash or power loss recovers
  it. A torn or incomplete tail is discarded as uncommitted, never interpreted as data.
  Integrity checks run on open; a failure makes the record unavailable rather than guessing.
- **Small, bounded loss window by default, zero-loss option.** Operations apply in memory when
  accepted and are made durable in batches (group commit). Clean world save and shutdown flush
  everything. After a process crash or power loss, the state recovered is a valid committed
  prefix: committed operations survive, and at most the last not-yet-flushed operations are
  lost — no random holes, no duplicates. The window is kept small and bounded; its exact bound
  comes from measurement. A configurable **strict mode** commits synchronously before an
  operation returns, for users who prefer "never lose anything I was told succeeded" over
  peak throughput. The maintainer delegated this timing choice; group commit is the default
  and strict mode is the documented alternative.
- **Migrations are announced and one-way.** The database carries a schema version. A newer
  database is never opened read-write by an older mod; the record reports unavailable and logs
  why. Migrations are transactional; downgrade is not promised.
- **Missing mods do not delete items.** Keys are stored as self-contained encoded item data. If
  an item or component cannot be resolved (for example its mod was removed), the bytes and
  amount are kept as an opaque stored type. It is not deleted, merged or voided; it cannot be
  materialised into a stack until the provider returns. The UI can mark it unknown.

The database lives under the save's own root, not under a dimension's region files and not in
a machine-global directory. One save has one database shared across its dimensions (Q-07);
records are addressed by id, not by dimension.

### Failure is a first-class state

| Situation | Behaviour |
|---|---|
| Loading in progress | Reads report not ready, not "empty"; inserts return remainder; UI shows loading |
| Database unavailable, locked past timeout, or corrupt | Record marked unavailable; every mutation refused; loud log with record id and cause; no fallback to chunk NBT |
| Persistence falls behind | Queue bounded; further work back-pressured or refused instead of growing until out of memory; persistent failure reported |
| Unknown/unresolvable stored type | Preserved opaquely with amount; not usable as a stack; restored when resolvable |
| Amount overflow | Excess returned; stored amount unchanged; never wraps or saturates silently |
| Record deleted while blocks still point to it | Explicit admin action only; those blocks become invalid/empty with a clear state, never silently rebound to a different record |
| Server crash / kill | Reopen recovers committed state; uncommitted tail discarded; integrity check runs |

"Refuse rather than lose" is the governing rule. A refused operation the caller can retry is
better than an acknowledged operation that vanished or forked into a duplicate.

## Block identity, retention and commands (accepted, ADR-010 / ADR-016)

The main block entity's saved data is tiny and constant-size: binding state and the record id
it points to. Everything else is in the database. A **freshly crafted block item carries no
id at all**; it is just an unbound storage block. An id comes into existence only when such a
block is placed.

- **Placing a fresh block** generates a new unique record id, creates the empty record and
  binds the block to it. Two fresh blocks placed separately get two different records.
- **Placing a block item that already carries an id** binds that existing record — this is how
  a storage is moved, restored or deliberately copied.
- **Breaking**, by a player in any game mode including creative, or by any other cause, drops
  the block item carrying the record id. The record and its items stay in the database. There
  is no "creative break deletes contents" path. (The exact tool/loot behaviour for explosions,
  pistons and commands is an implementation detail for the block phase; the data-retention
  rule is not.)
- **Records are never automatically deleted.** Not when the last block breaks, not when no
  chunk is loaded, not when the record looks empty, not when a config changes. Verifying that
  every block is truly gone is not reliably possible; the maintainer explicitly chose that the
  database contents stay.
- **A command can give a storage block bound to an existing id, and only an existing id.** It
  never creates a record. An unknown or malformed id is refused. This is the recovery path
  when a binding item was lost. Administrator permission required.
- **Commands can list all records and their data size** (bytes on disk attributable to each
  record, its type count and binding state), so an administrator can see what exists and what
  it costs. They must not dump whole inventories to chat or logs; querying one type's amount is
  a separate explicit lookup.
- **Administration commands** (ADR-010): `list` is paginated, showing id, type count, logical
  size estimate and best-effort binding count, never whole inventories. `give` requires admin
  permission and only produces an item for an existing id; placement still obeys the copying
  switch. `delete` requires admin permission, needs explicit confirmation for a non-empty
  record, and is refused for a known-bound record unless forced with a warning that those
  blocks become invalid rather than rebound. It is the only path that removes stored items in
  bulk, never automatic. File shrinkage is optional off-thread maintenance. Sizes are logical
  estimates, not exact per-record SQLite pages.

### Copying a storage to several locations (accepted feature, config-gated, ADR-016)

The maintainer requires that a storage block can be copied so the same storage exists in
multiple places simultaneously, controlled by a config switch. A copied block carries the same
record id; every copy reads and writes the same record. There is still one record and one
engine authority, so "two blocks" never means two inventories that must be synchronised.
Two player-facing ways to copy are accepted:

1. **Creative mode pick-block** on a placed, bound storage block yields a block item carrying
   that same record id.
2. **Survival copying by crafting:** a fresh, never-placed block (no id) crafted together with
   a bound block (has an id) produces **two bound blocks with that same id**. The bound
   original is not consumed into a single result; the recipe turns the pair into a pair of
   copies. Two fresh blocks do not copy anything — placing them later makes two new records.
   A bound item with other ingredients/recipes is not implied. This is a custom recipe that
   matches the presence of the id component, to be implemented and tested when copying is
   built. Crafting the pair does not touch the database; only placing a result binds a block.

The previous draft's rule "a record is bound to at most one active block" is therefore
**replaced**: exclusive binding is only the behaviour when copying is disabled. With copying
enabled, multiple active main blocks may bind the same record deliberately. When copying is
disabled, an attempt to place a copied id-bearing item while another block already binds that
record is refused visibly and the item remains in hand; it never silently creates a new record
or forks contents. The config switch governs both copy routes and is **enabled by default**
(maintainer decision); turning it off gives strict exclusive binding. Turning the switch off
later stops new copies being made; existing copies are not destroyed or turned into separate
stores. The give-existing-id command (ADR-010) is administrator recovery tooling and is not
the survival copy route.

## Player interface and crafting (accepted direction, ADR-011 / ADR-012 / ADR-019)

### Terminal

The menu is a window, not a mirror. The terminal is a genuine vanilla `AbstractContainerMenu`
and `AbstractContainerScreen` (ADR-026/027): 63 visible virtual storage rows, a real 3×3
crafting grid with vanilla result slot, and the player's ordinary inventory slots. Searching,
sorting and the scrollbar request a bounded window by first row; the client renders only that
fixed window and never receives the full type list. Sorting and filtering run server-side.
Amounts travel as 64-bit values and are drawn as compact labels on item icons. Row-to-key
click routing is committed only after the client acknowledges the displayed page, so a click
already in flight is handled against the page the player actually saw.

ADR-043 makes the open window follow external writers such as the I/O block. Each loaded
engine slot carries volatile content and topology revisions; the terminal ticks after I/O in
the same server tick. If membership is unchanged and the window is sorted by name or item id,
changed 64-bit amounts are pushed as a tiny keyed patch for the displayed rows only (at most
once per server tick; the client applies it on its next frame). New/removed types,
amount-sorted windows and non-ready states use a bounded full query. External full queries
never cancel an in-flight scan and start at most once per two ticks per session; query
completion records the revisions of the snapshot it actually sent, so changes during key
reads remain visible on the following tick. No per-frame network stream, full-store resend,
blocking disk read or client-side authoritative count exists.

Player inventory slots use vanilla container behaviour. Clicks on storage rows are intercepted
server-side and use AE2-aligned storage actions (take a stack, take half, deposit all, deposit
one, shift-move one stack, shift-pick one) executed by the storage engine; held-stack deposits
work on any storage cell, including cells with no current row. Middle-click/pick-item adds a
stored type to the ghost grid. This is why the screen extends the real container contract
rather than reimplementing gestures on a plain `Screen`: it preserves vanilla gestures and
gives interaction mods real menu slots to hook. Mouse Wheelie is Fabric-only at the pinned
release; native third-party compatibility is still open (Q-20).

**Interaction, search and layout follow the patterns players know from AE2 and Refined
Storage** — a searchable item grid, familiar take/put gestures, amounts on the icons, ghost
crafting in the same window. The terminal's silhouette is a narrow left control rail beside a
light container with a search header, item grid and lower crafting bay. Colours, bevels, icons
and composition are original, built from the vanilla container palette; no upstream code,
text, icons or textures are copied (ADR-020, ADR-026). The maintainer approved the final
art direction (Q-21, ADR-029): a compact vanilla chest-UI silhouette, original dark-chest-framed
blocks (oak crafting-lattice top and oak-grain vortex, oak-board Extender, iron-funnel I/O)
and a vanilla-grey non-blurred editor. These are implemented and observed in the live client.
ADR-037 gives the mod a matching original store/mod-list icon: the honey-oak side texture
scaled with crisp pixels on a flat muted blue-green square, with a single cream infinity mark
in front. It deliberately uses a small palette, hard shadow and no gradients or glow.
ADR-032 adds optional recipe-transfer bridges for the terminal's real crafting grid, extended
by ADR-036 to the official JEI, EMI and REI APIs. Each client handler is gated by its own
viewer's plugin loader and sends only a bounded recipe id through one shared request helper.
The server
matches the recipe's ingredients against real player inventory stacks first, then enumerates
only directory groups for item ids named by the recipe (at most 1024 variants per click), reads
their canonical keys asynchronously when cold, decodes and tests them with the real ingredient
predicate so renamed/enchanted/component variants qualify. It never lists the whole storage
directory. Default-component ("plain") variants are used before special ones; only the gap after
plain stock is exhausted falls back to special variants. Player inventory remains first overall.
Automatic crafting refill never pulls special-component variants from storage. Missing
ingredients leave empty cells and transfer remains usable for partial crafts.

### No distance gate (accepted, ADR-019)

Opening and using the storage UI must not check whether the player is within a fixed distance
of the block. Other mods provide remote block clicking/interaction; a proximity check here would
make their legitimate remote access fail. The server therefore does not reject a terminal
request merely because the player is far away or in another dimension. It still validates
everything that protects correctness: the player and menu are valid, the target block still
exists and belongs to the record it claims, the record is ready, and every mutation is
authorised and executed server-side. Closing or invalidating the menu on block removal uses
the binding, not distance. Protection/permission hooks that a server deliberately installs are
a separate matter; our own distance rule is removed.

### Crafting

ADR-027 replaces ADR-012's ghost grid with a real vanilla crafting matrix in the menu. Items
on the server-side grid are real stacks taken from storage/player inventory; vanilla recipe
matching computes the result and handles remainders and shift-crafts. Grid contents are
session-only; `C` or closing returns them to storage, with player-inventory/drop fallback.
There is no ghost preview, pattern autocrafting or background crafting batch in this version.

## Automation: direct inventory and the dedicated I/O block

### Main blocks and valid Extenders expose a gated direct inventory

ADR-039 supersedes the original "no direct inventory" rule. Every face of a ready main storage
block provides NeoForge's standard `IItemHandler` capability; a valid Extender resolves and
proxies the unique loaded main in its component per operation. An unbound main, invalid
Extender or unavailable record exposes zero slots. The capability facade itself stays live and
self-gating, so a pipe that cached it cannot keep using it after the structure becomes invalid
or the record crosses the ceiling.

The view has one virtual slot per stored type in directory order plus a trailing empty
insertion slot. A stored slot shows a decoded representative ItemStack of the full identity,
with its visible count saturated at `Integer.MAX_VALUE` (the `IItemHandler` count is an int
and may legally exceed the item's maximum stack size). `getSlotLimit` reports the same
saturated ceiling. Insertion into any valid slot
is routed by the offered full identity to the engine; it does not have to match the displayed
slot. Extraction removes at most one normal maximum stack of that slot's identity. These are
transfer views only: the engine keeps authoritative signed 64-bit amounts and fixed-size
block-entity data is unchanged.

Directory order is not a user-facing sorted order. Newly seen types are appended in order of
their monotonically increasing key ids; a fresh database load rebuilds the same ascending
key-id order. Removing the last unit of a type uses O(1) swap-with-last compaction inside the
directory, so before the next reload the former last entry can occupy the removed entry's
position. Amount changes never move an entry. Terminal name/amount/item-id sorting and the
I/O block's fair output cursors are separate views over this directory. A vanilla hopper
using the direct inventory, however, walks the virtual slots from index 0 and drains the
earliest non-empty type before later ones; it has no fair rotation across types. Once that
type is emptied, swap-with-last can change which type appears next, and a reload returns to
key-id order. This changes extraction fairness/order only, never identity, amounts or
conservation.

ADR-040 adds a bounded, volatile synchronous read projection so display and stock-scanning
mods do not see cold-key placeholders on their first scan after a restart. Eligible loaded
records are queued when a main binds/loads; missing canonical keys are read in batches of at
most 512 off-thread through the engine's read-only path, then decoded on the server thread
into count-one representative stacks. An access-ordered cache holds at most 16,384 decoded
identities across the service. It is not persisted, never contains authoritative amounts,
and is discarded at stop. A cache miss falls back to non-blocking prefetch and requeues the
record; only that fallback can return a transient empty/no-movement result until warm. The
engine's measured 4096-entry hot-key cache is unchanged. Above the int ceiling the generic
view saturates rather than fabricating a longer `ItemStack`; exact long amounts remain in the
engine and terminal. This projection adds no Create-specific adapter or native stock-network
integration; the live observation below is recorded rather than an upstream per-slot limit
being claimed.
The maintainer's live test on Create 6.0.10 showed Stock Ticker reading the exposed items with
no 64-per-slot cap in that setup; the earlier inference from upstream issues is not a current
behaviour claim here.

ADR-041 adds a client-only discovery probe for capability query protocols such as Jade's.
Jade decides on the client whether to request inventory data by checking the block capability,
then collects actual stacks from the server data provider. A `ClientLevel` capability query for
a main block or Extender returns one shared zero-slot probe that reads empty and refuses all
transfers. It is a presence marker only, holds no level/position/record/engine reference, and
loads no record. Real slots and contents remain on the server-side `DirectStorageHandler` and
its projection. The probe also covers Extenders, so Jade can discover and then request the
inventory proxied through them. Every main block, face, and valid Extender resolves the same
record id and shares the service's single engine and decoded projection; adding Extenders
does not load the stored contents again per block. This is logical capability extension, not
a physical multiblock: no controller block or formation state is needed. A future physical
multiblock, if requirements demand one, can reuse the same record and projection behind a
controller.

ADR-042 gives every Extender an empty marker `ExtenderBlockEntity` with no saved fields,
record id, items, engine or projection reference. Create 6.0.10's Packager attaches its
target inventory with a filter that rejects a null target block entity before querying the
item-handler capability. The main block already had a block entity; Extenders did not, so
Create skipped them even though their capability worked for hoppers and Jade. The marker
satisfies that generic discovery filter without storing or loading anything: the Extender's
capability still resolves the unique loaded main through `StructureService` and shares that
record's engine and projection. Existing placed Extenders get the marker when their block
entity is created; no storage migration or block-state change is required.

The direct view is available while the record is ready and its distinct type count is at or
below `automation.maxSearchableTypes` (historical key name; default 10000, `-1` disables).
At the inclusive ceiling existing types remain readable, top-up-insertable and extractable,
but inserting a new identity is refused with the whole stack returned as remainder. If
terminal/crafting, I/O input, commands or any other path increase the record above the
ceiling, every direct-view operation is refused with zero slots until the count drops back to
the ceiling. The dedicated I/O block is independent of this limit at every count.

### I/O input: unconditional, insert-only, never exposes stored contents

Other automation may **push** items into the I/O block. From its side the block is an
insert-only endpoint: offer a stack, get back only the remainder that could not be stored.
It does not publish the storage's types, counts or a readable inventory. How many empty
placeholder slots a standard item handler must report to satisfy pipes is an implementation
detail to verify in the I/O boundary spike; no slot ever exposes a stored type or amount.

- **No filter on input.** Every item offered is accepted under its exact complete identity,
  whatever it is and whether or not it was already stored. Input does not read, enumerate or
  compare against the stored set beyond locating the same type to add to its amount.
- **Only the 64-bit ceiling can refuse anything.** If adding a stack would pass the chosen
  maximum for that type, the excess is refused and returned as remainder; the stored amount
  does not change (ADR-021). Refusing is O(1) — the engine already computes the legal
  addable amount for overflow-safe arithmetic — and destroys nothing. Deleting the excess
  would also be O(1) but would silently void items, so it is rejected as the default. This
  case is practically unreachable.
- **Input speed limit** is the configured input allowance in items per tick, separate from
  output. An insert accepts at most the remaining allowance and returns the rest. A finite
  limit never deletes the refused part. Default unlimited performs no rate refusal.
- **Not-ready is honest.** If the record is loading, unavailable, or the I/O attachment is
  invalid, the insert returns its offered remainder. It never acknowledges items into a void
  or fabricates success.
- **Pushing is the only input path in the first I/O version.** Active auto-pull from a source
  inventory is deferred until later; if added, it is an optional mode on the same block under
  the same input allowance and tick budget, without changing the insert semantics above.

> **ADR-028 amendment (current build):** each of the six faces is an independent endpoint.
> Input is passive only, has no allowance/config ceiling and may be enabled per face. Output has
> a per-face classification: whitelist rows and text form a positive union, blacklist rows veto,
> empty selects nothing and bare `*` selects all. Output still pushes only concrete stacks and
> each face retains bounded fair cursors, allowances and backoff. The older single-target and
> input-speed wording below is historical. ADR-030 adds one whole-port redstone gate in front
> of the six faces: its persisted mode is Ignore (per-face masters decide), On (powered forces
> all face masters on, unpowered forces them off), or Off (the inverse). Face input/output
> channels and classification remain authoritative underneath the gate.
> ADR-031 keeps the per-output-face allowance (`outputSpeed` items per active output tick,
> `-1` unlimited, still capped by config and internal budgets) and adds a whole-port tick
> frequency: after an output pass, the next pass waits `outputFrequencyTicks - 1` ticks.

### Output: only our I/O block chooses what to send

The I/O block itself offers **no extraction or content-listing capability** to other mods.
There is no virtual-slot mirror on this block. Readable direct inventory is a separate facade
on main blocks and valid Extenders under ADR-039; it gates itself on record type count, while
the I/O block's input and selector-driven output remain available at any count.

Output is an active operation of our I/O block:

1. **Selector.** Our own configuration decides which stored types are eligible and how they
   are chosen. A single I/O block is configured with one versioned selector (ADR-022
   first-version scope):
   - a **single item** (one exact stored type, including its components);
   - **all items** (no filter; every stored type is eligible, fairly over time);
   - **by item tag** (for example all items in a tag; resolved against the running game's
     item tags, so datapack/mod tag changes are respected);
   - **by list** (an explicit allow-list of items/types, optionally with blacklist or amount
     conditions);
   - **basic composite filters** — AND / OR / NOT over item id, tag, exact type and amount
     thresholds. Arbitrary deep component predicates and Create-style filter conditions are
     **deferred beyond the first I/O version**. Create support, when tackled later, is an
     optional compatibility adapter whose exact supported conditions are verified against the
     pinned Create source; no Create code is copied, and absence of Create disables only that
     kind.
2. **Candidates from the engine.** The rule is evaluated inside our engine/I/O over stored
   entries, never by exposing entries to a third party. The current output engine has two
   paths. An exact full-identity whitelist ghost (both component and durability matching
   enabled), or a migrated legacy exact stored type, is converted to a canonical key and
   resolved by exact-key lookup without enumerating stored types. Every other positive rule
   currently uses a fair directory cursor: at most 256 candidate examinations per output face
   per tick, decoding and matching only that bounded slice. Inexact ghosts, text searches,
   tags, wildcards and composites are therefore search-based; they do not yet use the
   indexed shortcuts described in older planning notes. The search path is never paused by
   the direct-inventory type ceiling; its only bounds are the per-face scan/offer budgets.
   Any future arbitrary predicate must likewise run incrementally, never as one blocking scan.
3. **Target acceptance is the only external question.** For a candidate, our I/O block asks the
   configured target inventory (a face or set of faces pointing at another block's item
   handler) whether it can take the stack, using normal simulated insertion where the target
   supports it, and actually inserts only when it accepts. If the target refuses that type or
   is full, nothing is extracted from storage for it; the engine amount changes only for items
   the target actually accepted. The target mod is never asked what we store — only to accept
   a concrete stack we offer. Player inventory is not an output target unless explicitly
   configured as one.
4. **Amount, rate and tick safety.** For each acceptable candidate the engine extracts the
   simulated accepted count, the target receives that exact bounded stack, and any remainder
   is refunded to the same exact key. ADR-044 queues a refund in a service-level FIFO if the
   engine temporarily refuses it; new output pauses while a refund is pending, so remainder
   cannot be logged away. A target that throws after a partial insert or returns a malformed
   remainder is reconciled against a bounded before/after count of the offered identity; only
   truly undelivered units are refunded/queued. Output speed is the configured output
   allowance in items per tick. Separately, the output loop has a bounded per-tick work budget
   so that a target which appears to accept unlimited stacks (or a huge filtered set) cannot
   freeze a tick: work done this tick stops at the budget and resumes next tick from a fair
   cursor. "Unlimited" speed means no user-configured item-rate throttle; it cannot mean an
   unbounded loop per tick. The exact budget is set from measurements (SPD-01/ENG-06/AUT-06).
   Partial stack acceptance returns a remainder; contract-compliant and tested misbehaving
   targets conserve storage plus target counts. A handler that both mutates and hides its
   slots is treated as accepting the offer and logged, to avoid duplication.

Output order is fair rather than "always start from the first type": a busy or temporarily
blocked type cannot starve every later type forever, and an interruption or reload may resume
from another type, which changes only *when* something is output, never *whether* an item is
lost or duplicated. A target that refuses everything is retried with backoff, not in a hot
spin. Rate allowances and cursors are volatile, not correctness state.

> **ADR-039 type ceiling (current build):** the I/O block is never bound by
> `automation.maxSearchableTypes`. Passive input, bounded fair search output and the exact
> canonical-key fast path all run at any stored type count. The limit gates only the direct
> item inventory on main blocks and valid Extenders: at the inclusive ceiling existing types
> remain usable but a new identity is refused; above it that direct facade exposes zero slots.
> The exact fast path remains an efficiency choice (no unrelated directory scan), not an
> admission exception.

### What the two automation surfaces cost

The I/O block's own surface has no third-party scan loop: insertion is bounded by what the
caller pushes, and output is bounded by our selector, target acceptance and tick budgets.
The direct inventory deliberately trades that isolation for ordinary pipe/hopper
interoperability: while a record is at or below the ceiling, a third-party mod can enumerate
its virtual slots at its own polling cost. That cost is bounded by the default 10000-type
ceiling and disappears when the record grows beyond it; the I/O block still works above the
ceiling and remains the path for selector-driven output. Neither surface lets a third party
own or write stored contents directly; both end at the same engine.

### Settings and persistence

Direction enable flags, speeds and selectors are settings of the I/O block, stored as a small
port record in the database keyed by a port id, not in the block entity's chunk data — filter
lists and nested conditions can be arbitrarily long. See [`STORAGE-ENGINE.md`](STORAGE-ENGINE.md).
The main block, the player terminal and crafting are not throttled by the I/O speeds.

## Extenders: loaded mains decide (accepted behaviour, second review)

- **Connectivity is face adjacency only**, accepted. An Extender connects to a face-adjacent
  main block or Extender; corners and diagonals do not connect. Extenders do not form a storage
  on their own.
- **Only loaded main blocks count.** For each connected component of main+Extender blocks, look
  at how many *loaded* main blocks it contains:
  - exactly one loaded main → every Extender in the component is valid and is an extension of
    that main;
  - zero loaded mains (including a component whose main block exists in an unloaded chunk) →
    all Extenders in it are invalid;
  - two or more loaded mains → all Extenders in that component are invalid.
  A main block that is not loaded is ignored completely for this count, even if it physically
  touches the structure. The maintainer accepts the resulting behaviour: if two mains meet at
  an Extender structure and only one is loaded, the loaded one is used; when the other chunk
  loads too, the Extender becomes invalid; if one unloads later and exactly one remains
  loaded, the remaining one is used. Any confusion from this is explicitly not the mod's
  responsibility. There is still no arbitrary tie-break among two *loaded* mains — that is the
  invalid case.
- **Only Extenders and I/O are disabled on conflict, never main blocks.** The maintainer
  accepts disabling Extenders and any I/O attached through them, but each main block remains
  independently usable at its own position: its terminal works and an I/O block touching that
  main directly still works. A misplaced Extender cannot lock two existing storages.
- **Extender interaction.** A valid Extender can be right-clicked to open the same storage UI
  as its main, from any distance (ADR-019). An invalid Extender shows structure invalid /
  not-connected rather than guessing. An I/O block face-adjacent to an Extender uses the
  record of the structure's single loaded main; if the structure is invalid or attaches to
  more than one structure the I/O is inert (ADR-018, accepted with Q-14).
- **Structure changes are event-driven.** Place/break, neighbour updates, chunk load and chunk
  unload trigger re-evaluation of the affected component and cached result. No per-tick scan
  of the multiblock. An I/O block whose structure becomes invalid stops transferring with
  honest remainder/no-extract outcomes until valid again. A cached Extender→record mapping is
  invalidated whenever membership or main load state changes, so the loaded-main rule is
  always what decides.
- Extenders hold no items, no record id and no independent binding. Breaking an Extender drops
  an ordinary Extender item and only changes topology; storage data is never affected.
- Extenders are delivered after the main block and its I/O, in their own milestone.

## Originality (accepted, ADR-020)

The maintainer requires that this mod must not be plagiarism; reference mods are for learning
and comparison only. This architecture borrows *ideas*: keyed storage with long amounts, a
storage abstraction separate from blocks, a paged searchable terminal, a ghost crafting grid.
It does not copy code, algorithms line by line, textures, models, sounds, translations, data
generators, recipes or distinctive screen layouts. See the originality section in
[`../AGENTS.md`](../AGENTS.md); it is binding on every contributor. References under
`_references/` stay outside the repository and are never compiled into or shipped with the mod.

## Alternatives considered (short form; reasons in DECISIONS.md)

- **Block-entity inventory:** rejected by the chunk-safety requirement.
- **Item NBT, as AE2 storage cells:** wrong for a fixed block with data larger than a stack;
  contents would be copied with the item and limited by NBT/packet size.
- **One world SavedData NBT map, as RS 2.0.x:** sufficient at ordinary scale, rejected here
  because whole-map decode/encode makes load, save and memory grow with all stored data.
- **A custom log/flat file:** only if SQLite fails its spike; reimplementing recovery and
  indexing is not a first choice.
- **Exposing the main block's inventory directly:** originally rejected in favour of the
  dedicated I/O block. Reversed deliberately by ADR-039 for main blocks and valid Extenders
  only while at or below the distinct-type ceiling; the I/O block remains ungated and
  selector-driven above that ceiling.
- **Two blocks for import and export:** rejected; the maintainer requires one I/O block that
  handles both directions and all automation needs.
- **Readable virtual-slot item handler on the I/O block:** the first draft's design; reversed
  after the second review. It would let any pipe scan every stored type and decide extraction
  itself, which is the external performance problem the maintainer wants excluded. Output is
  now active and selector-driven; only input is an insert-only external capability.
- **Deleting overflow items to make input cheap:** rejected as default; refusing the excess is
  equally O(1) and never destroys an item.
- **Extender choosing the nearest or first loaded main block:** rejected; with two loaded mains
  the structure is invalid, and only the case of exactly one loaded main is resolved.
- **Extender conflict disabling main blocks too:** rejected by the maintainer; only Extenders
  and I/O attached through them are prohibited, main blocks stay usable.
