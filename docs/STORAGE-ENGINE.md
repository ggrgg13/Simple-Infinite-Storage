# Storage engine data structures

> **Status: accepted logical baseline (ADR-023), now implemented.** This records *what* is
> stored, *how it is grouped and reached*, and why; exact DDL, page sizes and Java structures
> live in code. Implementation amendments (durable key ids retained for selectors, read-only
> reader connection, tick/Save flush, measured directory memory) are in ADR-024 and
> [`PERFORMANCE.md`](PERFORMANCE.md); the ~200 byte/type measured constant versus the planning
> "tens of bytes" note is open as Q-18. Output remains driven only by our I/O block; no external
> mod enumerates stored contents.

## What the storage layer has to hold

Three kinds of things live in the one save-scoped SQLite database:

1. **Item data** — the unbounded part: for every record, which complete item identities exist
   and their 64-bit amounts.
2. **Small metadata** — which records exist, their creation order, and best-effort knowledge
   of which placed blocks reference them.
3. **I/O configuration** — direction, speed limits, output faces and selector/filter
   definitions for each I/O block. Filters can contain long item lists or nested conditions,
   so they are *not* stored in block-entity NBT.

Nothing here is ever serialised into chunk data. The block entity holds a record id or a port
id; the number of stored types and the size of a filter never enter a chunk or a network packet
in full.

## Logical tables

Names are descriptive; the final names are an implementation detail.

| Logical table | What one row means | Key and important columns |
|---|---|---|
| schema metadata | The database format version and compatibility information | One row; refuses newer schema, drives migrations |
| `records` | One storage record exists | record id (128-bit) primary key; creation sequence; optional maintained type count |
| `keys` | One complete item identity known anywhere in the database | integer key id primary key; 128-bit fingerprint; item id (for indexing only); canonical encoded key bytes |
| `entries` | Record R holds amount A of key K | primary key (record id, key id); amount signed 64-bit, always > 0 |
| `bindings` | Last known placed block reference for a record | (dimension, position) → record id; best-effort, not the source of truth for whether a record exists |
| `io_ports` | Settings of one I/O block instance | port id primary key; direction/face/target settings; speed limits; versioned filter/selector definition |

### `keys`: one canonical identity, stored once

A key is the full item identity — item plus all components, count excluded (ADR-008). The
canonical bytes are the truth. Several records holding the same enchanted sword share one
`keys` row and therefore one copy of its potentially large component payload; each record has
its own amount in `entries`. This dictionary is global to the save, not global to the machine.

- `fingerprint` is a lookup accelerator, never proof of identity. It is not declared unique;
  lookup finds candidate rows by fingerprint and then compares the full encoded bytes. A
  128-bit fingerprint collision therefore costs an extra comparison, not corrupted items.
- `item_id` is the namespace/id string (or an interned numeric alias) kept separately so the
  engine can find "all stored types of this item" without decoding every key. It is an index,
  not the identity: two stacks of the same item with different components are separate keys
  under the same item id.
- `encoded_key` is the canonical blob used to materialise an ItemStack when output actually
  needs one. It is never loaded for every type at once.
- An item whose mod is currently missing still has its key row; its item id may no longer
  resolve in the registry. The bytes and amount stay until an administrator explicitly deletes
  the record.

### `entries`: the only unbounded item table

One row per (record, type) with its amount. This is the whole content of a storage.

- The primary key clusters a record's rows together, so loading or streaming one record is a
  contiguous indexed range, not a scan of the whole database.
- Amount is a signed 64-bit integer (ADR-009), always positive; zero or negative rows are
  never valid stored state. When an amount reaches zero the row is removed. There are no
  tombstones and no persistent per-type slot indices: after the second design review no
  external inventory view needs slot numbers to stay stable, so churn can cleanly delete rows.
- **Arithmetic is done by the engine in checked 64-bit arithmetic before writing.** SQLite
  stores signed 64-bit integers, but an overflowing SQL addition converts to a floating-point
  value instead of refusing. Therefore no unchecked `amount + delta` is ever issued in SQL.
  The engine computes the new amount with an overflow check, refuses the excess, and writes
  the resulting integer. This is a correctness rule, not an optimisation.
- Updating an amount is an update of one row; inserting a new type is one key lookup/insert
  plus one entry row. A bulk transfer of any size is still one row change. Total units stored
  is never a stored column: it could exceed 64 bits when summed over many types and is not
  needed for any operation.
- Secondary indexes are deliberately few because every one adds write cost. The primary key
  covers per-record load and streaming. An index to support ordering by amount for the UI or
  by item id for filtering is reconsidered after benchmarks; the compact in-memory view can
  provide those orderings for loaded records without extra durable indexes. The `keys(item_id)`
  index is the main one needed for cold indexed queries.

### `records` and `bindings`

- A record row is tiny (id, creation order, optional counters). It exists from placement
  semantics: every placed main block that starts a new storage creates its record; that record
  is never auto-deleted even if it is empty and orphaned. Deleting records is only the explicit
  administrative command.
- Records are independent: no record owns another, and adding a record never rewrites an
  existing one. A fresh record has zero `entries` rows, so it costs one small row and no
  directory memory.
- `bindings` is for administration and display: "which placed blocks do we last remember
  pointing at this record". It is updated in memory on place/break/copy and flushed lazily
  with the same batching as other small changes. It is explicitly best-effort: chunks that
  were never loaded, world edits, or a crash can make it stale. Record existence, retention
  and deletion never depend on it. The force-delete confirmation handles stale bindings.
- Copies of one record are several binding rows pointing at one record, not several records.
  Breaking one copy removes only that reference.

### `io_ports`

I/O settings are not item data, but they can be large: a list filter of hundreds of items or
nested conditions, a Create-style filter item reference, per-face target settings. Keeping
them in block-entity NBT would make chunk data grow with user configuration and risk the same
chunk problem in miniature. One database row per I/O block, referenced by a small port id in
the block entity, keeps chunks constant-size and lets selectors be versioned.

- Contents: direction enable flags, per-direction speed limits (or "unlimited"), output face
  or target configuration, selector/filter definition and its format version.
- Not contents: no cached item stacks, no output cursor that is required for correctness.
  Cursors and rate allowances are volatile and may be rebuilt after reload; an output may repeat
  a check or resume from another type, but it must never lose or duplicate items.
- What happens to a port row when the I/O block is broken is an implementation decision for
  the I/O milestone (reuse if placed again, or drop with the block item). It is never part of
  the storage record's existence.

## In-memory view for loaded records

Persistence is on disk; responsive operations need memory. For each record that is loaded, the
engine keeps a **compact directory**, built asynchronously from `entries` joined with the
fingerprint and item id from `keys`:

- per stored type: fingerprint, key id, amount, and a small interned item-id handle;
- no full encoded key bytes and no decoded ItemStack in the directory;
- a bounded hot-key cache for recently materialised keys, used to confirm identity on exact
  lookup and to build output stacks;
- an optional compact item-id grouping (lists of entry references per item id) so "all stored
  types of these item ids / this tag / this list" can be answered without scanning unrelated
  types. The grouping is derived from the directory on load and maintained on insert/remove.

Why the directory is still worth its memory: inserts, simulation, single-type extraction and
exact lookup must be immediate; loading N rows from disk on every operation is not acceptable.
After the second design review it no longer needs a stable slot array or a full decoded key per
type, which makes it smaller than the original plan. Its cost is still linear in the distinct
types of **loaded** records — roughly tens of bytes per type, to be measured, not zero. Empty
records have an empty directory and cost nothing per type. Eviction releases it; the database
is the durable home.

The directory is authoritative for live amounts while loaded; the writer turns accepted
changes into committed rows. A cold exact lookup needs the stored key bytes to confirm the
fingerprint; that fetch goes through the bounded key cache / disk path and must not stall the
tick thread (readiness or queued insertion semantics per the I/O milestone).

## Access paths the structure must serve

| Need | Path | Cost shape |
|---|---|---|
| Insert a known type | fingerprint lookup in directory, confirm key via hot cache when needed, update amount | O(1) expected; independent of N, amount |
| Insert a brand-new type | key bytes come from the incoming stack; append a directory entry, create key row once | O(1) expected plus key size |
| Exact single-item output / lookup | fingerprint → candidate → full key bytes compare → directory amount | O(1) expected; no scan |
| "All items" output | fair cursor over directory entries; stream candidates, materialise each only when the target can take it | Work proportional to what is actually emitted/attempted, not a full materialised list |
| Tag / item list output | resolve tag or list to item ids in the running game; use item-id grouping to get only stored types of those items | Proportional to matching types, not all N |
| Complex predicate over item id/tag/amount | compile to predicate; use indexes/grouping for the parts they cover | Bounded by candidates when indexable |
| Arbitrary predicate over components/deep data | may have to examine every stored type | O(N) **incrementally**, chunked across ticks with a fair cursor and cancellation; never one blocking scan |
| GUI page, search, sort | server-side query over directory/grouping for loaded records, or indexed disk query for cold data; keyset paging | Proportional to page and index work; no full-row transfer to client |
| Admin record listing and sizes | paginated query over `records` plus aggregated entry/key sizes; size is a logical estimate | Proportional to page; never dumps inventories |

The filter engine and its cost model are described in [`PERFORMANCE.md`](PERFORMANCE.md) and
ADR-022. This document only fixes which indexes must exist to make the common selectors cheap.

## Rapid automated crafting and placing many storages

The maintainer asked what happens if automation crafts and places very many infinite storage
blocks quickly. Sources of cost and the design's answers:

| Possible cost | Design answer |
|---|---|
| One fsync or one transaction per placed block | Record creation goes through the same writer and group commit as item changes. Many creations in a burst are one batched transaction, not one disk flush each. Strict mode is the only mode that waits per operation. |
| Loading an inventory for each new block | A fresh record is empty: one small `records` row, zero `entries`, zero directory entries. There is nothing inventory-sized to load. |
| Copying duplicates data | Copying never copies entries or keys. It creates another item/block reference to the same record id. Crafting a bound item does not touch the database at all until a block is placed. Placing another copy only records another binding to the one loaded directory. |
| Duplicate ID generation under a burst | Single-threaded ID allocation with a 128-bit random id; uniqueness enforced by the primary key. Collision probability is negligible; a collision is detected and reallocated, never merged. |
| Each placed block ticking | The main block has no item ticker. Contents do no work while idle. Extenders/I/O are event-driven or bounded separately. |
| Scans proportional to the number of records | Nothing iterates all records on a tick or on placement. Registry listing is an explicit paginated admin query. The engine loads a record by id on demand. |
| Binding bookkeeping dominating writes | Bindings are best-effort, batched/lazy metadata, not a synchronous write per place/break. They never gate record existence. |
| Unbounded empty records from spam | Empty records are deliberately retained (ADR-010) and are tiny. A large number is a disk/registry-size issue, not a per-tick cost. Administrators can list and delete unneeded ones explicitly. No automatic garbage collection of records. |
| Crash between record creation and block persistence | Record creation is flushed with/before the world save that persists the block entity. A crash can leave an extra empty record (harmless, retained) but must not leave a saved block whose id was never persisted. Exact save ordering is an implementation test with kill injection. |

Expected shape: placing a fresh block is O(1) memory bookkeeping plus one queued small row;
crafting copies is pure item work with no database write; placing copies is O(1) binding
update to an already-known record. None depends on N, A or S. The remaining real costs are
Minecraft's own block entities/chunks and SQLite committing the batched rows; both are to be
measured, not assumed negligible.

**Planned stress cases (ENG-07):** scripted bursts of crafting the copy recipe and placing the
results; N fresh blocks placed in a small area and spread out; repeated place/break churn;
many copies of one record across chunks. Measure tick-time percentiles, commit latency, heap,
database growth and registry listing cost.

## Deletion and key garbage collection

- Deleting a record (explicit admin action) removes its `records` row, all its `entries`,
  and its binding rows in one transaction. Its key rows become unreferenced.
- Unreferenced `keys` rows may be removed by maintenance or lazily during later writes; this
  is dictionary garbage collection and never deletes any stored amount, because no entry
  references them. If it is deferred, it is not a correctness issue.
- SQLite does not return freed file pages to the operating system immediately. Record deletion
  frees pages for reuse; shrinking the database file is an optional maintenance operation
  (checkpoint/VACUUM-style) that runs off the server thread, never on a tick. Admin size
  reporting should distinguish logical record bytes from physical file size.

## What the spike must confirm

- Measured per-type memory of the compact directory and hot-key cache at 10k–10M types.
- SQLite row/key/index sizes for small and large keys, and write throughput of batched entry
  and record inserts.
- Whether `keys` deduplication across records pays for its lookup in the intended workloads.
- Cold load latency for a large record and whether directory loading fits the ready-state UX.
- Burst placing/crafting costs (ENG-07) and any point where batching or back-pressure needs
  tuning. Numbers go into [`PERFORMANCE.md`](PERFORMANCE.md); schema choices that change get a
  new decision entry.
