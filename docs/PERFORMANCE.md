# Performance model

> **Status: design targets, not measurements.** No prototype exists yet. Nothing here is a
> benchmark result. Numeric budgets are set after the feasibility spikes; the *shapes* of the
> costs below are commitments of the proposed architecture and should be challenged with
> evidence if a spike contradicts them.

## The two things that must never happen

1. **A tick, chunk save, menu open or world save doing work proportional to the storage's
   contents.** Amount magnitude and total item count must be irrelevant. Distinct type count
   may be unavoidable for operations that genuinely enumerate or load all types, but those
   run off the server thread, are paged/bounded, or are a caller's explicit request — never an
   automatic per-tick or per-open cost.
2. **Unbounded memory or queues.** A player inserting a million differently-componented items,
   or a pipe hammering transfers faster than the disk commits, must not grow an unbounded
   structure. Memory per loaded type is compact and accounted for; persistence backlog is
   bounded and applies back-pressure.

## Scaling axes

| Symbol | Meaning | Why it matters |
|---|---|---|
| N | distinct stored types in one record | The hard axis. Payloads and keys can be large and varied; a full scan touches N items |
| A | amount of one type, up to the 64-bit maximum | Must **not** affect operation cost. A billion cobblestone is not heavier than two |
| S | total units across all types | Must not affect any operation; it is a sum of A values |
| V | visible page / requested types | The only size an interactive or network operation should depend on |
| T | automation calls per tick through I/O blocks | Cheap per-call paths plus bounded persistence batching |
| M | loaded records | Memory scales with their total types; idle/unloaded records are evictable |
| K | active I/O blocks and Extender structure size | Structure maintenance is event-driven; an idle I/O block ticks no inventory work |

## Cost expectations of the proposed design

"Expected" for hashing means average over a good hash with confirmed equality; worst-case
hash flooding is handled by hash choice/randomisation, not ignored.

| Path | Cost | Notes |
|---|---|---|
| Insert / extract / simulate one type | Expected O(1) directory work plus persistence amortised over a group commit | Independent of N, A, S. Building a key from an incoming stack is proportional to that stack's own data size, not to the store |
| Transfer a bulk amount (e.g. the whole 64-bit count) directly to/from the engine | O(1) amount arithmetic | One old amount, one new amount, one delta. **No loop over items and no per-item persistence** |
| Read one virtual slot's type and amount | O(1) directory access | Same for capability reads and extraction |
| Add a new type | Expected O(1) directory append plus one inserted key record | No re-sorting of existing types |
| GUI open / page turn | O(V) rows serialised plus a bounded index lookup for position | Server never materialises the full list or keys beyond the visible window |
| Search | Indexed query, or a cancellable off-thread job with streamed results | Substring search over all types is inherently O(N) without an index; it must never run on the tick thread or block the menu |
| Sort | Index-backed ordering or explicit cancellable job | "Sort everything on every keystroke" is a full scan and is not acceptable |
| I/O rate check per automation call | O(1) | Subtract from a per-tick allowance; no scan, no per-item tokens |
| I/O allowance refill per tick | O(1) per active I/O block, bounded work; no storage contents involved | Idle/blocked/invalid I/O does nothing; terminal/GUI transfers are not throttled by it |
| Active I/O push/pull, if added (Q-13) | Per tick bounded by rate allowance **and** by destination capacity and stack size | "Unlimited" must not become an unbounded loop; see below |
| Extender structure evaluation | Event-driven, proportional to the affected connected component; cached | No per-tick traversal of a multiblock. I/O attachment follows the cached result |
| Clean world save / flush | Proportional to pending uncommitted work and dirty pages, not to N | Committed state is not re-encoded. SQLite checkpoints write dirty pages and bound the WAL, scheduled off the server thread |
| Record load after eviction / restart | O(N) on the I/O side to rebuild the compact directory, off-thread | The cost that cannot be O(V) without a disk-backed index. Visible as loading state; latency and memory are a spike question |
| External caller scanning every slot | O(N) **in the caller** | Our per-slot cost stays O(1); see below |
| Idle main block / idle I/O block | No inventory work | No ticking over contents, no periodic full save, no iteration over types |

## Unlimited I/O speed is a logical bound

The I/O block's speed is adjustable; the configurable maximum defaults to unlimited and the
hard ceiling is the data structure's 64-bit amount. That must be implemented as *absence of an
artificial throttle*, not as a promise to materialise that many stacks in one tick:

- **Direct storage operations** (insertion into the store, extraction from it, terminal
  transfers, crafting consumption) operate on amounts. A huge amount is one count change and
  one small durable delta; cost is constant in A.
- **Calls through the standard item-handler capability** are bounded by the int/stack contract
  and by what the calling pipe offers or requests per call. Unlimited removes our rate check;
  the caller still calls repeatedly for more stacks, and each call is cheap.
- **Active transfer to another inventory**, if implemented, can only move what the destination
  accepts, in stacks it can hold. A chest takes a bounded number of stacks; a push loop ends
  when the destination refuses or the tick's work budget is spent. The engine side of moving a
  huge count into a *storage-to-storage direct* operation would be O(1), but a generic
  container is not a count-based store.
- **Where a configured finite rate applies**, it is an allowance in items per tick, refilled
  each tick, checked in O(1). A transfer larger than the remaining allowance is truncated to
  it for passive calls (remainder returned / extraction limited) and chunked across ticks for
  active calls. No per-item loop is needed on the storage side for a single bulk logical
  change; only materialising stacks for a destination costs per stack, which is inherent.

A note on honesty: a finite rate in items per tick can be astronomically large (up to the
64-bit ceiling). If an active transfer mode is chosen, extremely large finite limits still
need a per-tick work budget or they become loops of billions of stack insertions; the rate is
a throttle, not a guarantee that the destination can absorb the number. This will be stated in
I/O documentation and measured in the I/O milestone.

## Memory

Dangerous costs: keeping full encoded keys and payloads in the heap; duplicating the map for
persistence; per-request copies of the list; unbounded queues. Proposed countermeasures:

- Full keys and payloads stay **on disk**; a compact directory entry per type lives in memory
  (fingerprint, amount, handle). Materialise a stack or key bytes only for a requested type.
- One directory per loaded record, not one copy per menu, I/O block or query. Views are
  bounded cursors/snapshots over it.
- Never build a second full map to persist. Mutations go to the writer as small deltas; the
  engine state is not cloned on save.
- Bound persistence queue depth and batch size; when full, apply back-pressure at the
  operation boundary rather than growing.
- Evict idle or unloaded records after a defined policy. The database is the durable home, so
  eviction is always safe.

**Honest scaling limit.** A compact directory still costs memory per distinct type, so one
record with tens of millions of types has a real heap cost while loaded. Fingerprints are not
the full key; an entry is tens of bytes, not the size of the item NBT. Whether that constant is
small enough at the target scales is exactly what the benchmark spike must measure. If not, the
options are a disk-backed ordered index with O(log N) slot access or a bounded working set
with explicit ready/not-ready states — not pretending memory is free.

## Why external automation cannot be made free

Generic automation sees an inventory as a list of slots. To "read everything", a third-party
mod iterates all slots of every inventory it is attached to, possibly every tick. If an I/O
block exposes N types, that loop is N iterations of the other mod's code plus N capability
calls into ours. We control only the second part: each call is a cheap read with no I/O, no
scanning, and minimal allocation beyond the returned stack. Native integrations with AE2/RS
could do better because those mods query keyed storage with long amounts rather than
enumerating slots; they are parked optional work. Opt-in per-face filters could reduce what a
pipe enumerates but would conflict with "everything visible" as a default; not in the plan.

The dedicated I/O block already limits exposure: the main storage block and Extenders are never
enumerated by pipes at all. Only storages that a player deliberately attaches an I/O block to
are exposed, and an idle or invalid I/O block advertises nothing usable.

This limit must be stated in user-facing documentation too, so "full visibility" is not
misunderstood as "any pipe can scan ten million types without cost".

## Network

- Only bounded pages and changed rows cross the wire. Amounts are 64-bit; the full count is
  shown in the UI without sending everything.
- No full-inventory NBT in block-entity update tags, item stacks, chat or logs. A storage with
  many types must never be serialised into one packet or log line.
- The automation capability is server-side; nothing about it goes to clients unless a client
  mod asks through the normal capability mechanism.
- No distance gate means a client can send terminal requests without being nearby; scroll and
  search requests are coalesced/debounced and rate-limited server-side so remote access cannot
  flood the server. This is request throttling, not a proximity restriction.

## Chunk-ban defence (performance view)

The chunk-safety argument is ADR-004. From a performance standpoint:

- Main block and Extender saved data are constant/zero size regarding contents; chunk save
  cost does not depend on inventory. The I/O block stores only small settings/attachment hints,
  never items.
- Chunk load does not synchronously read the database. Loading a record is scheduled and is a
  visible state; automation gets not-ready rather than a lie.
- Chunk unload may evict the in-memory directory with no data write beyond pending deltas; the
  next load reads the database. Copies of one record in several chunks share the one record and
  directory when loaded.
- Extender structure membership may be recomputed when its chunks load, proportional to the
  structure size, off the main transfer path where possible and never proportional to items.
- Crash recovery time grows with the WAL that needs replaying, not with total stored items;
  checkpointing keeps it bounded.

## Measurement plan (to be run, not assumed)

A spike and later the hardening phase must produce numbers for:

1. **Scales:** N = 10 thousand, 100 thousand, 1 million, and 10 million distinct synthetic types
   where hardware and time allow; amounts of 1, 64 and near the maximum; large component
   payloads as well as small ones.
2. **Interactive:** cold open, warm open, page turn, search, sort, inventory move, craft preview
   and shift-craft batching. Measure time-to-interactive and worst server tick contribution.
3. **Throughput:** single inserts/extracts, new-type inserts, bulk transfers of huge counts,
   simulated capability calls through an I/O block, finite rate limits, default unlimited,
   mixed T-per-tick automation, clean flush and checkpoint under load. Record operations per
   second and tick-time percentiles.
4. **Structure:** Extender chains and wide structures, neighbour updates, conflict detection,
   I/O attachment changes. Confirm idle structures cost nothing per tick.
5. **Memory:** heap after loading N types, per-type directory cost, peak during
   flush/checkpoint, cache behaviour after eviction.
6. **Disk:** database and WAL size, growth per operation, checkpoint duration, recovery time
   after a killed process at many injection points.
7. **Correctness under stress:** every load run checks final amounts against a trivial
   reference model; a fast wrong number is a failure.

Acceptance shape: no blocking disk I/O and no O(N) work on the server thread on interactive or
automation hot paths; idle tick cost independent of N and A; per-slot capability access
independent of N and amount; bulk engine transfer independent of amount; memory linear with a
measured small constant and evictable; graceful save cost independent of N. Numeric budgets
and the supported-scale statement are written here after the first measurements, with the
hardware used.
