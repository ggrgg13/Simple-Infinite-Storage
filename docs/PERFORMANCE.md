# Performance model

> **Status: design targets plus first implementation measurements (2026-12).** The sections
> below preserve the planning cost model; the measured report at the end records what the real
> NeoForge 1.21.1 / SQLite 3.55.0.0 implementation actually did. Where measurement disagrees with
> a planning target it is called out, not hidden. Tick-percentile measurements in a live server
> and 10M-type runs are still unverified.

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
| Direct inventory `getSlots` / stored-slot read | O(1) type count plus O(1) directory index; representative stack is O(1) from the bounded projection | Projection is warmed off-thread; a miss falls back to one cached engine key decode or non-blocking prefetch; never blocks on disk |
| Direct inventory insert or extract | Expected O(1) key lookup/confirmation for one offered stack plus amortised persistence | Per call moves one concrete stack at most; amounts remain 64-bit. At the ceiling a new-type insert also does one exact presence lookup |
| Direct exact output (full-identity whitelist ghost or legacy exact stored type) | Expected O(1) fingerprint lookup and full-key confirmation per candidate key | No directory scan; cold resident keys prefetch then retry on a later tick |
| "All items" and other search-based output rules | Fair cursor over directory entries; at most 256 candidate examinations per face per tick | Does not copy or sort the whole list; currently tag/text/composite/inexact ghost rules share this scan path |
| Candidate accepted by target | One target simulation/insertion offer; at most 16 offers and 256 target slots per offer per output tick | Bounded by tick work budget; no per-unit target loop beyond materialised stacks |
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

- **Selection cost depends on the active output path.** A direct exact candidate (full-identity
  whitelist ghost with component and durability matching both enabled, or migrated legacy exact
  stored type) uses canonical-key lookup with no directory scan and is independent of N. Every
  other current classification (wildcard/all, `#tag`, `*item`, `@mod`, amount/composite, or an
  inexact ghost row) shares the fair cursor scan: at most 256 directory candidates decoded and
  tested per face per tick. Those rules do not yet use the indexed shortcuts in the original
  planning notes. No rule performs an unbounded pass in one server tick.
- **I/O output has no type-count admission guard.** ADR-039 removed ADR-035's pause. Search
  output always uses the bounded fair cursor above, and direct exact output keeps its
  canonical-key fast path as an efficiency choice. `automation.maxSearchableTypes` applies
  only to the direct item inventory on main blocks and valid Extenders.
- **Direct-inventory admission guard.** `automation.maxSearchableTypes` (historical key name;
  default 10000 distinct types per record, `-1` disables) is checked per direct-handler call
  against O(1) `typeCount`. At or below the inclusive limit the handler exposes `N` virtual
  type slots plus one empty insertion slot (`N + 1` total) as documented in OPERATIONS. At the ceiling existing
  identities remain readable/top-up-insertable/extractable while a new identity is refused;
  above it the facade returns zero slots and refuses every operation without touching the
  engine. The accepted external cost is that a third-party pipe may enumerate up to the limit's
  virtual slots at its own polling cadence; there is no periodic content scan while idle, and
  the separate I/O block remains fully available above the limit. A guard transition causes no
  database work.
- **Bounded direct-inventory projection (ADR-040).** Eligible records are warmed once when a
  main binds/loads. Each tick reads at most 512 missing canonical keys off-thread until the
  record is covered; decoded count-one representative stacks enter a server-wide
  access-ordered cache capped at **16,384 identities**. That is a hard entry bound, not a heap
  measurement: each entry holds a canonical key copy and one ItemStack, and the engine's
  measured 4096-key hot cache is deliberately unchanged. Cache hits add no engine or disk
  work. Eviction or a cold miss returns to ordinary lazy prefetch and requeues the record.
  The projection is volatile, cleared on stop, and skipped for non-ready, over-limit or
  over-budget records; unbounded exposure (`-1`) does not raise its 16,384-entry cap.
- **Client discovery probe and shared Extender views (ADR-041).** A client-level capability
  query for a direct-storage block returns one shared zero-slot probe: O(1), no level or
  record reference, no engine access, no projection access, and no storage I/O. Server
  `DirectStorageHandler` instances are small per-query views. Every face, chained Extender,
  and main block resolving the same record uses the one service engine and one service-wide
  decoded-key projection; extra Extenders add only structure-resolution cache lookups, not
  another load of the stored contents. The probe fixes Jade's client discovery filter without
  adding a per-block inventory mirror. ADR-042's `ExtenderBlockEntity` is an empty, unticked
  marker with no serialized fields, record, engine or projection reference; it costs one
  ordinary loaded block-entity instance per Extender and no storage work.
- **Revision-driven terminal sync (ADR-043).** Each server tick compares two O(1) volatile
  counters per open terminal session. An amount-only name/item-id-sorted change sends one
  compact packet with at most one 64-bit value per changed visible row (window <= 108 rows),
  requiring only in-memory keyed directory lookups; there are no stack payloads, key decodes,
  disk reads, menu rebuilds or per-frame network stream. Membership/amount-sort rebuilds use
  the existing bounded asynchronous query, allow only one in flight per session and start at
  most once per two server ticks; completion cannot spin because it never cancels itself.
- **I/O output reconciliation and refunds (ADR-044).** For an offer after simulation, the
  target identity count is snapshotted across the same bounded <= 256 target slots already
  used by insertion; the extra slot reads are bounded per offer (<= 16 offers per output face
  per tick). Reconciliation runs only on an exception or malformed return. A pending-refund
  queue holds at most one remainder per port pass because output pauses while non-empty and is
  drained before output each tick, so it cannot grow under continuous backpressure.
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
- **Rate accounting is O(1).** Output has a per-face allowance in items per tick, refilled
  each tick, unused allowance not banked; it emits at most the remaining allowance. Passive
  input has no rate allowance under ADR-028 and accepts offered stacks while enabled. Output
  and input remain independent directions.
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

## Measured results — 2026-12 implementation baseline

### Environment and method

- Hardware: AMD Ryzen 7 9700X (8 cores / 16 threads), 31.2 GiB RAM, Windows 11 Pro build
  26200, NTFS local disk. Runtime: Oracle JDK 21.0.10, benchmark JVM max heap 3072 MiB.
- Reproduce through the committed wrapper: `engineBench -PbenchArgs="build/engineBench
  10000:128,100000:128,1000000:128,100000:2048,2000:128:strict 5000,10000,20000"`.
  The task is a standalone engine workload, not part of the correctness suite. Raw console
  output is the source of the tables below.
- Each row opens a fresh save-scoped SQLite WAL file, creates one record, inserts N distinct
  canonical keys of the stated payload size with amount 1, flushes, closes, reopens and loads
  that record asynchronously. "Loaded heap" is used heap after three explicit GCs minus the
  same measurement before opening the engine; it includes directory objects, maps, interning,
  pending JVM/library overhead, so small-N rows are dominated by noise. The 1M row is the
  meaningful per-type figure. Disk size is DB + WAL + SHM after close.
- Group mode is the default (`queueCapacity=4096`, `maxBatch=512`, linger 2 ms, SQLite
  `synchronous=FULL`, WAL). The benchmark retries an insert that receives BACKPRESSURE so it
  measures sustained throughput; the retry count is reported, not discarded.

| Mode | Key bytes | Types | Accepted inserts/s | Durable wall s | Writer commits | Back-pressure retries | Loaded heap MiB | Bytes/type | Cold reload s | Disk MiB |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| group | 128 | 10,000 | 7,549 | 1.451 | 21 | 59 | 18.4 | noise | 0.024 | 2.70 |
| group | 128 | 100,000 | 21,004 | 5.123 | 196 | 2,252 | 43.3 | noise | 0.099 | 27.02 |
| group | 128 | 1,000,000 | 9,000 | 111.626 | 1,954 | 54,225 | 191.5 | **200.8** | 0.851 | 273.34 |
| group | 2,048 | 100,000 | 13,219 | 8.040 | 196 | 3,523 | 21.4 | noise | 0.474 | 400.93 |
| strict | 128 | 2,000 | 290 | 6.894 | 2,002 | 0 | 1.0 | noise | 0.007 | 0.58 |

The group 1M run was repeated once before fixing the benchmark's queue retry and produced
111.116 s accepted / 9000 inserts/s, 1954 commits, 193.9 MiB heap after insert, 191.5 MiB after
reload, 200.8 bytes/type, 0.851 s reload and 273.34 MiB disk; the consistent repeat is
evidence the shape is stable. Strict mode pays one synchronous commit per acknowledged
operation (about 3.45 ms per operation here), while group mode amortised 1,000,000 new types
over 1,954 commits with back-pressure resisting unbounded memory.

### Record creation burst

Fresh records are tiny rows with no entries and no directory content. Group-mode bursts:

| Fresh records | Accepted loop ms | Durable flush ms | Commits | Disk MiB |
|---:|---:|---:|---:|---:|
| 5,000 | 20.86 | 77.21 | 10 | 0.32 |
| 10,000 | 91.21 | 138.28 | 20 | 0.60 |
| 20,000 | 206.78 | 252.09 | 40 | 1.15 |

No record performs its own fsync and no inventory is loaded; the queue bound can refuse new
placements under extreme instantaneous bursts (the benchmark retries until space is available).
That is honest back-pressure, not a record limit: records already created are never dropped.

### Packaging and runtime evidence

- SPD-02 item identity tests pass on an embedded NeoForge server for plain items, count
  exclusion, damage, custom names, enchantment insertion order, potions, written books,
  shulker-container contents, a synthetic modded data component, and an opaque missing-mod id.
- SPD-01 Windows: the release jar (`simple_infinite_storage-0.1.0.jar`, ~12.64 MB) contains
  `META-INF/jarjar/sqlite-jdbc-3.55.0.0.jar` with Windows/Linux/macOS native images. Installing
  NeoForge 21.1.249 with the official installer into a clean directory, placing only the built
  jar in `mods/`, and starting the real dedicated server logged the mod in the Mod List and
  `storage engine ready at .\world\.simple_infinite_storage\storage.db`; the native SQLite
  library loaded from Jar-in-Jar on Windows.
- Linux native libraries are present in the bundled driver but a Linux runtime was not
  available on the build machine; real-jar Linux loading remains unverified (Q-19).
- Database quick integrity check runs on open; WAL mode is asserted at open. Newer schema is
  refused without modification (tested).

### Durability and concurrency evidence

- `PersistenceCrashTest` force-kills child JVMs performing atomic A→B unit transfers at varied
  delays (four runs: two group, two strict). Reopen restored A+B=1000 every time, never split a
  transaction, strict recovered every acknowledged operation, and group lost only an
  uncommitted/accepted suffix above the last flushed prefix. Deterministic random seed is fixed
  in the test; details of individual kill counts are not printed and are therefore not claimed.
- The engine flushes pending group-mode work at the end of a dirty server tick and on
  `ChunkDataEvent.Save`, which fires before chunk NBT bytes are written. This makes record
  creation durable with or before the chunk that references it. A crash may leave an extra
  empty record, never a saved block whose id was never committed.
- The read path uses a second internal read-only SQLite connection on WAL snapshots so a cold
  directory load does not block commits; it is private to the engine, not an external writer.

### Implemented numeric budgets and supported scale

- Supported and measured: one loaded record with **1,000,000 distinct small (128-byte) types**
  at about **200.8 bytes/type heap** (~191.5 MiB measured including baseline libraries) and
  ~273 MiB disk, cold reload **0.851 s** off-thread. Performance scales linearly by design;
  10M types were **not run** and are not claimed.
- **Gap vs planning:** the planning note hoped for "roughly tens of bytes per type"; measured
  is ~200 bytes/type because the first directory uses Java objects/HashMaps plus interning.
  Full key payloads are not stored per entry (that would add at least 128 bytes/type for the
  1M row), and the hot-key cache is bounded at 4096 keys. Optimising the directory to primitive
  arrays or a disk-backed index is tracked as Q-18, not silently declared solved.
- Server tick cost: I/O output examinations are capped at 256 directory candidates and 16
  target offers per loaded port per tick, with at most 256 target slots examined per offer.
  Input and output allowances are separate items/tick values; -1 means no user throttle, not
  no work budget. GUI queries decode at most 128 keys per asynchronous step and return at most
  45 rows. Persistence batch ≤512 operations per transaction; queue bound 4096 batches.
- Group durability window: pending accepted work is flushed each dirty server tick, so a
  process crash can lose only a suffix of the current tick's not-yet-committed operations and
  never a partial transaction. Strict mode removes that window.

### Still unmeasured

Live-server tick percentiles under GUI scrolling/search, many copies and simultaneous I/O;
10M-type memory/time; real third-party pipe target compatibility; Linux execution; actual
power-loss behaviour (only process force-kill is tested); client manual checklist. These are
why HRD-01/02, AUT-06 and parts of Phase 2–7 remain unchecked in the roadmap.
