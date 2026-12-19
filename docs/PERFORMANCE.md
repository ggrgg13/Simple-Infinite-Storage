# Performance model

> **Status: design targets, not measurements.** No prototype exists yet. Nothing here is a
> benchmark result. Numeric budgets are set after the feasibility spikes; the *shapes* of the
> costs below are commitments of the accepted baseline architecture and should be challenged with
> evidence if a spike contradicts them. Updated after the second design review: external mods
> never enumerate stored contents; output is active and selector-driven.

## The things that must never happen

1. **A tick, chunk save, menu open or world save doing work proportional to stored contents.**
   Amount magnitude and total units are irrelevant. Distinct type count N may be unavoidable
   for operations that genuinely enumerate or load all types, but those run off the server
   thread, are paged/bounded, or are an explicit incremental job — never an automatic per-tick
   or per-open cost.
2. **Unbounded memory or queues.** A player inserting a million differently-componented items,
   or automation creating/placing very many storage blocks, must not grow an unbounded
   structure. Memory per loaded type is compact; persistence backlog is bounded with
   back-pressure.
3. **An unbounded output loop.** Even with speed set to unlimited, one I/O block must not spin
   without limit in a tick because a target appears to accept endless stacks or a filter
   matches a huge part of the store.

## Scaling axes

| Symbol | Meaning | Why it matters |
|---|---|---|
| N | distinct stored types in one record | Hard axis for scans, filters, directory memory |
| A | amount of one type, up to the 64-bit maximum | Must **not** affect operation cost. A billion cobblestone is not heavier than two |
| S | total units across all types | Must not affect any operation; a sum of A values |
| V | visible page / requested types | The only size an interactive or network operation should depend on |
| T | automation calls per tick | Per-call cheap paths plus bounded persistence batching |
| R | number of storage records in the save | Many empty records from automated placement must stay cheap; no per-tick scan over R |
| M | loaded records and their total types | Memory scales with loaded non-empty directories; idle/unloaded records are evictable |
| K | active I/O blocks and Extender structure size | Structure maintenance event-driven; idle blocks do no inventory work |

## Cost expectations of the baseline design

"Expected" for hashing means average over a good hash with confirmed equality; worst-case
hash flooding is handled by hash choice/randomisation, not ignored.

| Path | Cost | Notes |
|---|---|---|
| Insert one offered stack into storage | Expected O(1) directory work plus persistence amortised over a group commit | Independent of N, A, S. Encoding/confirming the incoming key is proportional to that stack's own data. Rate check O(1) |
| Insert a brand-new type | Expected O(1) directory append plus one queued key row | No re-sorting of existing types |
| Bulk direct transfer inside the engine (terminal whole-amount, crafting large batch) | O(1) amount arithmetic per type | One old amount, one new amount, one small delta. No per-item loop or per-item persistence |
| Exact single-item output lookup | Expected O(1) fingerprint lookup, full-key confirmation, key materialisation for the emitted stack | No scan |
| "All items" output | Fair cursor over directory entries; work proportional to what is emitted/attempted | Does not copy or sort the whole list; over many ticks visits types fairly |
| Tag / list output | Resolve to item ids, then item-id grouping returns only stored types of those items | Proportional to matching types, not all N |
| Basic composite filter (first version) | Uses the same directory/item-id/amount indexes; candidates bounded by the indexed parts | No deep component scan in the first version |
| Future arbitrary predicate (deferred) | May examine all N | O(N) only incrementally across ticks with fair cursor and cancellation, never one blocking scan |
| Candidate refused by target | Target simulation/insertion attempt per candidate; bounded by tick work budget, with backoff when nothing accepts | No storage change on refusal; no hot spin |
| GUI open / page turn | O(V) rows serialised plus bounded index lookup | Server never materialises full list or keys beyond the visible window |
| Search | Indexed query, or cancellable off-thread job with streamed results | Substring search over all types is O(N) without an index; never on tick thread or blocking menu |
| Sort | Index-backed ordering or explicit cancellable job | No re-sort of all types per keystroke |
| I/O rate check per call / allowance refill | O(1) | No per-item tokens. Idle or fully blocked I/O does no inventory work |
| Placing a fresh main block (new record) | O(1) memory bookkeeping, one small queued record row | Empty record has no entries/directory; batched commit, not one fsync each |
| Crafting a copy / placing a copy | Crafting: no database work. Placing: O(1) binding update to an existing loaded record | Copies never copy entries |
| Extender structure evaluation | Event-driven, proportional to affected connected component; cached | No per-tick traversal. Load-state changes trigger re-evaluation |
| Clean world save / flush | Proportional to pending uncommitted work and dirty pages, not N or R | Committed state not re-encoded; SQLite checkpoints dirty pages off-thread |
| Record load after eviction/restart | O(N) on I/O side to rebuild compact directory, off-thread | Visible loading state; cold-load latency is a spike question |
| Admin list/size | Paginated over records; O(page) output; size aggregation measured | Explicit command only; never dumps inventories |
| Idle main block / idle I/O / idle Extender | No inventory work | No ticking over contents, no periodic full save |

## Output selectors and tick safety

The full behaviour is in [`ARCHITECTURE.md`](ARCHITECTURE.md) and ADR-022; the performance
rules are:

- **Selection cost depends on selector kind.** Single exact item: O(1). Tag/list: bounded by
  matching stored types through the item-id grouping. All items: streaming with a fair cursor.
  Basic AND/OR/NOT composites over item id, tag, exact type and amount thresholds use the same
  indexes. Arbitrary deep component predicates are deferred beyond the first version; if
  added they may be O(N) per pass and must be incremental, cancellable and budgeted per tick.
  No selector is allowed to perform an unbounded pass in one server tick.
- **Work is bounded even when speed is unlimited.** "Unlimited" removes the user-configured
  item-rate throttle. It does not remove two physical bounds: (a) a stack can only be delivered
  if the target accepts it, and (b) each tick has an internal work budget for candidate checks
  and stack insertions. When the budget is spent, output resumes next tick from a fair
  position. This prevents a target that accepts arbitrarily many stacks, or a filter matching
  millions of types, from freezing the tick. The budget is measured and tuned in the I/O
  milestone.
- **No per-item engine loop for a logical bulk amount.** Direct changes of an amount are one
  count update. Output to another inventory necessarily materialises stacks one at a time
  because the target's contract is stacks; that per-stack cost is inherent and bounded by the
  destination and tick budget, not by the total stored amount.
- **Rate accounting is O(1).** Baseline: separate input and output allowances in items per
  tick, refilled each tick, unused allowance not banked. Input accepts at most remaining
  allowance and returns the rest; output emits at most remaining allowance. A blocked input or
  output does not starve the other direction.
- **Fairness over strict order.** A cursor rotates through candidates so a blocked or busy
  type cannot starve later types forever, and a target that accepts nothing triggers backoff
  instead of a hot loop. After reload the cursor may restart elsewhere: this can change when a
  type is output, never whether an item is lost or duplicated.
- **Deferred Create-style filters or other complex predicates**, when tackled later, must
  compile to the same internal selector model and obey the same budget; they do not get a
  special unbounded execution path.

## Memory

Dangerous costs: keeping full encoded keys and payloads in the heap; duplicating the map for
persistence; per-request copies of the list; unbounded queues. Baseline countermeasures:

- Full keys and payloads stay **on disk**. A loaded record's directory entry holds a compact
  fingerprint, amount, key handle and item-id handle; no full key bytes or decoded ItemStack.
  Materialise a stack or key bytes only for a requested type; keep a bounded hot-key cache.
- One directory per loaded record, shared by all menus, copies and I/O blocks using it. A
  record copied to ten locations still has one directory. Bounded cursors/snapshots for views.
- Empty records have an empty directory. Many freshly placed blocks therefore cost only small
  record rows and binding references, not per-type memory.
- Never build a second full map to persist. Mutations go to the writer as small deltas; the
  state is not cloned on save.
- Bound persistence queue depth and batch size; when full, back-pressure at operation boundary.
- Evict idle or unloaded records after a defined policy. The database is the durable home.

**Honest scaling limit.** A compact directory costs memory per distinct type of loaded records.
Fingerprints are not full keys; see [`STORAGE-ENGINE.md`](STORAGE-ENGINE.md) for the per-entry
components. Whether the constant is small enough at target scales is exactly what the benchmark
spike must measure. If not, options are a disk-backed ordered index or a bounded working set
with explicit ready/not-ready states — not pretending memory is free.

## Many storage blocks created quickly

Automation may craft copy blocks and place them in bursts. The detailed analysis is in
[`STORAGE-ENGINE.md`](STORAGE-ENGINE.md#rapid-automated-crafting-and-placing-many-storages);
the cost summary:

- Crafting a copy recipe produces two items with the same id; it performs **no** database work.
  Placing a copy only registers another best-effort binding to one existing record.
- Placing a fresh unbound block allocates a record id and queues one tiny insert row. There is
  no inventory to load for an empty record, no per-record file, and no synchronous disk flush in
  default mode. Many creations batch into group commit like item mutations.
- No tick or save loops over all records. The registry is queried only by explicit admin
  commands, paginated.
- Retained empty records are tiny but are not free on disk; deliberate policy (ADR-010) keeps
  them until explicit deletion. Disk growth from extreme spam is a storage/registry-size matter,
  not a per-tick stall.
- Minecraft's own cost for many block entities/chunks is outside this mod and not improved by
  it. Tests measure our marginal cost.

## External automation

Since ADR-022 no third-party mod receives a readable inventory of stored types. The previous
"third-party O(N) scan" problem is designed out:

- **Input:** a pipe/hopper only pushes stacks into an insert-only endpoint. Its cost is
  proportional to what it pushes; our per-stack insert is O(1) expected and amount-independent.
- **Output:** a target inventory only answers whether it accepts a concrete stack. It never
  enumerates our storage. Our selector and output loop bear the listing cost under the bounds
  above.
- No native AE2/RS readable adapters are planned as part of the core; they would reintroduce
  exactly the external enumeration this decision removes. Generic compatibility now means
  insert targets/sources and target inventories with standard capabilities.

## Network

- Only bounded pages and changed rows cross the wire. Amounts are 64-bit; full counts are shown
  in the UI without sending everything. No full-inventory NBT in block updates, items, chat or
  logs.
- No distance gate means a client can send terminal requests without being nearby; scroll and
  search requests are coalesced/debounced and rate-limited server-side so remote access cannot
  flood the server. This is request throttling, not proximity restriction.
- I/O selector editing screens (if any) send only bounded selector/config data, not storage
  contents.

## Chunk-ban defence (performance view)

- Main block, Extender and I/O block saved data are constant-size regarding contents; selectors
  and speed settings live in database port rows, not chunks. Chunk save cost does not depend
  on inventory or filter size.
- Chunk load does not synchronously read the database. Loading a record is scheduled and is a
  visible state; input returns remainder and output pauses rather than lying.
- Chunk unload may evict the in-memory directory; next load reads the database. Copies in
  several chunks share one record/directory while loaded.
- Extender structure membership is recomputed on chunk load/unload and topology changes,
  proportional to structure size, never proportional to items.
- Crash recovery time grows with WAL replay, not total stored items; checkpointing bounds it.

## Measurement plan (to be run, not assumed)

1. **Scales:** N = 10k, 100k, 1M and 10M distinct synthetic types where feasible; A = 1, 64,
   near maximum; small and large component payloads.
2. **Interactive:** cold/warm open, page turn, search, sort, inventory move, craft preview,
   shift-craft batches; time-to-interactive and worst tick contribution.
3. **Input/throughput:** pushes through insert-only handler, new-type inserts, rate-limited
   partial acceptance, default unlimited, mixed T-per-tick automation, clean flush/checkpoint.
4. **Output:** single item, all, tags (small/large tags), long lists, arbitrary predicate,
   target that refuses all, target that accepts everything, nearly full target; finite rates
   and unlimited with tick budget; tick percentiles, throughput, fairness across types.
5. **Many records:** scripted bursts of crafting the copy recipe and placing results; N fresh
   blocks in a small area and spread out; place/break churn; many copies of one record across
   chunks. Measure tick percentiles, commit latency, heap, DB growth, admin listing.
6. **Structure:** Extender chains/wide trees, load/unload of competing mains, I/O invalidation;
   confirm idle cost zero per tick.
7. **Memory/disk:** heap per loaded type, peak during flush/checkpoint, key cache behaviour
   after eviction, WAL/DB growth, recovery time after kill at many points.
8. **Correctness under stress:** every run checks final amounts against a trivial reference
   model and item conservation across targets; a fast wrong number is a failure.

Acceptance shape: no blocking disk I/O or O(N) work on the server thread in interactive or
automation hot paths; idle tick cost independent of N, A and R; per-insert cost independent of
N and amount; bulk engine transfer independent of amount; output loops bounded by rate, target
acceptance and tick budget; memory linear in loaded non-empty types with a measured small
constant and evictable; graceful save independent of N and R. Numeric budgets and supported
scale statement are written here after measurements, with hardware used.
