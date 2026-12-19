# Performance model

> **Status: design targets, not measurements.** No prototype exists yet. Nothing here is a
> benchmark result. The numbers to enforce are to be set after the feasibility spikes; the
> *shapes* of the costs below are commitments of the proposed architecture and should be
> challenged with evidence if a spike contradicts them.

## The two things that must never happen

1. **A tick, a chunk save, a menu open or a world save doing work proportional to the
   storage's contents.** Amount magnitude and total item count must be irrelevant. Distinct
   type count may be unavoidable for operations that genuinely enumerate or load all types,
   but those operations run off the server thread, are paged/bounded, or are the caller's
   explicit request — never an automatic per-tick or per-open cost.
2. **Unbounded memory or queues.** A player dropping a million different NBT items, or a pipe
   hammering transfers faster than the disk commits, must not grow an unbounded structure.
   Memory per loaded type is compact and accounted for; persistence backlog is bounded and
   applies back-pressure.

## Scaling axes

| Symbol | Meaning | Why it matters |
|---|---|---|
| N | distinct stored types in one storage record | The hard axis. Payloads can be large and varied; keys can be big; a scan touches N items |
| A | amount of one type, up to the chosen maximum | Must **not** affect the cost of an operation. A billion cobblestone is not heavier than two |
| S | total units across all types | Must not affect any operation; it is just a sum of A values |
| V | visible page / requested types | The only size an interactive or network operation should depend on |
| T | concurrent automation calls per tick | Handled by cheap per-call paths and bounded persistence batching |
| M | loaded records | Memory scales with their total types; idle/unloaded records are evictable |

## Cost expectations of the proposed design

"Expected" for hashing means average over a good hash with confirmed equality; worst-case
hash flooding is handled by the hash choice/randomisation, not ignored.

| Path | Cost | Notes |
|---|---|---|
| Insert / extract / simulate one type | Expected O(1) in the directory, plus persistence work amortised over a group commit | Independent of N, A, S. Building the key from the incoming stack is proportional to the stack's own data size |
| Read one virtual slot's type and amount | O(1) directory access | Used by both the capability view and extraction |
| Add a new type | Expected O(1) directory append plus an inserted key record | No re-sort of existing types; the directory grows by one compact entry |
| GUI open, page turn | O(V) rows serialised plus a bounded index lookup for position | Server never materialises the full list or key material for the page beyond the visible window |
| Search | Indexed query, or a cancellable off-thread job with streamed results | A substring search over all types is inherently O(N) unless an index exists; it must never run on the tick thread or block the menu |
| Sort | Index-backed ordering or explicit cancellable job | "Sort everything again on every keystroke" is a full scan and is not acceptable |
| Clean world save / flush | Proportional to pending uncommitted work and dirty pages, not to N | Already committed state is not re-encoded. SQLite checkpoints write dirty pages and bound the WAL; a checkpoint must be scheduled off the server thread |
| Record load after eviction / restart | O(N) on the I/O side to rebuild the compact directory, off-thread | This is the cost that cannot be O(V) without a disk-backed index. It is visible as loading state; its latency and memory are a spike question |
| External caller scanning every slot | O(N) **in the caller** | Our per-slot cost stays O(1). We cannot make the caller's loop free; see below |
| Idle tick | O(1) / no work | No per-storage ticking for contents, no periodic full save, no iteration over types |

## Memory

The dangerous memory costs are: keeping every full encoded key and payload in the heap;
duplicating the map for persistence; per-request copies of the list; and unbounded queues.
The proposed countermeasures:

- Store full keys and payloads **on disk**; keep a compact directory entry per type in memory
  (fingerprint, amount, handle). Materialise an ItemStack or key bytes only when a specific
  type is requested.
- One directory per loaded record, not one copy per menu, adapter or capability query. Views
  are cursors/snapshots of bounded size over it.
- Do not build a second full map to persist. Mutations go to the writer as small deltas; the
  engine's state is not cloned on save.
- Bound persistence queue depth and batch size; when the queue is full, back-pressure at the
  operation boundary rather than growing.
- Evict idle or unloaded records after a defined idle policy. The database is the durable
  home, so eviction is always safe.

**Honest scaling limit.** A compact directory still costs memory per distinct type, so a
single record with tens of millions of types has a real heap cost while loaded. Fingerprints
are not the full key; the entry is tens of bytes, not the size of the item NBT. Whether that
constant is small enough at the target scales is exactly what the benchmark spike must
measure. If it is not, the options are a disk-backed ordered index with O(log N) slot access or
a bounded working set with explicit ready/not-ready states — not pretending memory is free.

## Why external automation cannot be made free

Generic automation sees an inventory as a list of slots. To "read everything", a third-party
mod iterates all slots of every inventory it is attached to, possibly every tick. If our
storage has N types, that loop is N iterations of the other mod's code, plus N capability
calls into ours. We control only the second part: each call is a cheap read with no I/O, no
allocation beyond what the returned stack requires, and no scanning. Native integrations with
AE2/RS can do better because those mods query a keyed storage abstraction with long amounts
rather than enumerating slots; they are the recommended path for large-scale automation once
implemented. Filters or per-face visibility restrictions could reduce what generic pipes
enumerate, but they would conflict with "everything is visible" as a default; if offered, they
must be opt-in.

This limit must be stated in user-facing documentation too, so "full visibility" is not
misunderstood as "any pipe can scan ten million types without cost".

## Network

- Only bounded pages and changed rows cross the wire. Amounts are 64-bit; the full count is
  shown in the UI without sending everything.
- No full-inventory NBT in block-entity update tags, item stacks, chat or logs. A storage with
  many types must never be serialised into a single packet or log line.
- The external capability is server-side; nothing about it goes to clients unless a client
  mod asks through the normal capability mechanism.

## Chunk-ban defence (performance view)

The chunk-safety argument is in ADR-004. From a performance standpoint:

- Block entity saved data is constant size; chunk save cost does not depend on contents.
- Chunk load does not synchronously read the database. Loading a record is scheduled and is a
  visible state; automation is told not-ready rather than receiving a lie.
- Chunk unload can evict the in-memory directory with no data write beyond already pending
  deltas; the next load reads the database.
- Crash recovery time grows with the WAL that needs replaying, not with total stored items;
  checkpointing keeps that bounded.

## Measurement plan (to be run, not assumed)

A spike and later the hardening phase must produce numbers for:

1. **Scales:** N = 10 thousand, 100 thousand, 1 million, and 10 million distinct synthetic
   types where hardware and time allow; amounts of 1, 64 and near the maximum; large component
   payloads as well as small ones.
2. **Interactive:** cold open, warm open, page turn, search, sort, inventory move, craft
   preview and shift-craft batching. Measure both time-to-interactive and worst server tick
   contribution.
3. **Throughput:** single inserts/extracts, new-type inserts, simulated capability calls,
   mixed T-per-tick automation, clean flush and checkpoint under load. Record operations per
   second and tick-time percentiles.
4. **Memory:** heap after loading N types, per-type directory cost, peak during flush/checkpoint,
   cache behaviour after eviction.
5. **Disk:** database and WAL size, growth per operation, checkpoint duration, recovery time
   after a killed process at many injection points.
6. **Correctness under stress:** every load run checks the final amounts against a trivial
   reference model; a fast wrong number is a failure.

Acceptance shape: no blocking disk I/O and no O(N) work on the server thread on the interactive
or automation hot paths; tick cost while idle independent of N; per-slot capability access
independent of N and amount; memory linear with a measured small constant and evictable;
graceful save cost independent of N. Numeric budgets and the supported-scale statement will
be written here after the first measurements, along with the hardware used.
