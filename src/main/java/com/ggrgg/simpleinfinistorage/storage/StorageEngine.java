package com.ggrgg.simpleinfinistorage.storage;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The single authority for stored contents. Game code calls the synchronous methods on the
 * server thread; disk reads happen on a separate I/O executor and durable writes on the single
 * database writer. Operations apply wholly or not at all and never block on disk in group mode.
 */
public final class StorageEngine implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger("SimpleInfiniteStorage/Engine");
    private static final AtomicInteger ENGINE_IDS = new AtomicInteger();

    public record EngineConfig(int queueCapacity, int maxBatch, long lingerMillis, int keyCacheCapacity,
                               boolean strict) {
        public static EngineConfig defaults(boolean strict) {
            return new EngineConfig(4096, 512, 2L, 4096, strict);
        }
    }

    public enum State {
        LOADING,
        READY,
        UNAVAILABLE,
        /** The record id is unknown or was explicitly deleted. */
        MISSING
    }

    /** Directory metadata for one stored type, sufficient for paging without loading its key. */
    public record TypeView(long keyId, long amount, String itemId) {
    }

    private static final class Slot {
        final RecordId id;
        volatile State state = State.LOADING;
        volatile Directory directory;
        volatile Throwable failure;
        int pins;
        int pendingWrites;
        long lastAccessNanos = System.nanoTime();
        /**
         * Monotonic in-memory change counters for server-driven views. They are deliberately
         * volatile-only: a reload starts a fresh observable baseline, and no database schema or
         * durable payload changes. {@code revision} covers any amount/membership change;
         * {@code topologyRevision} covers only key additions and removals.
         */
        long revision;
        long topologyRevision;

        Slot(RecordId id) {
            this.id = id;
        }
    }

    private record LoadedRecord(boolean exists, List<SqliteReader.PersistedEntry> entries) {
    }

    private final EngineConfig config;
    private final PersistenceWorker worker;
    private final SqliteReader reader;
    private final ExecutorService ioExecutor;
    private final KeyCache keyCache;
    private final ItemIdInterner itemIds = new ItemIdInterner();
    private final Map<RecordId, Slot> slots = new HashMap<>();
    private final ConcurrentLinkedQueue<Runnable> completions = new ConcurrentLinkedQueue<>();
    private final Set<Long> prefetchingKeys = new HashSet<>();
    private long nextKeyId;
    private long lastCreatedAt;
    private volatile boolean closed;

    private StorageEngine(Path database, EngineConfig config) throws SQLException, IOException {
        this.config = config;
        this.keyCache = new KeyCache(config.keyCacheCapacity());
        this.worker = new PersistenceWorker(database, config.queueCapacity(), config.maxBatch(), config.lingerMillis(),
                new PersistenceWorker.Listener() {
                    @Override
                    public void onBatchesCommitted(List<PersistBatch> batches) {
                        completions.add(() -> batchesCommitted(batches));
                    }

                    @Override
                    public void onBatchesFailed(List<PersistBatch> batches, Throwable cause) {
                        completions.add(() -> batchesFailed(batches, cause));
                    }
                });
        SqliteReader opened = null;
        ExecutorService executor = null;
        try {
            opened = new SqliteReader(database);
            nextKeyId = opened.maxKeyId() + 1L;
            executor = Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "SimpleInfiniteStorage-IO-" + ENGINE_IDS.incrementAndGet());
                thread.setDaemon(true);
                return thread;
            });
        } catch (SQLException | RuntimeException e) {
            if (opened != null) {
                try {
                    opened.close();
                } catch (SQLException suppressed) {
                    e.addSuppressed(suppressed);
                }
            }
            worker.close();
            throw e;
        }
        this.reader = opened;
        this.ioExecutor = executor;
        this.lastCreatedAt = System.currentTimeMillis();
    }

    public static StorageEngine open(Path database, EngineConfig config) throws SQLException, IOException {
        return new StorageEngine(database, config);
    }

    public EngineConfig config() {
        return config;
    }

    // ------------------------------------------------------------------
    // Lifecycle and record states
    // ------------------------------------------------------------------

    /**
     * Requests asynchronous loading. Repeated calls do not start duplicate reads. The return
     * value is the state at request time; readiness is always observed separately from emptiness.
     */
    public synchronized State loadRecord(RecordId id) {
        ensureOpen();
        Slot existing = slots.get(id);
        if (existing != null) {
            existing.lastAccessNanos = System.nanoTime();
            if (existing.state == State.MISSING) {
                // An explicit deletion is final even if the writer has not removed the row yet.
                return State.MISSING;
            }
            if (existing.state == State.UNAVAILABLE) {
                return State.UNAVAILABLE;
            }
            if (existing.state == State.LOADING) {
                return State.LOADING;
            }
            return existing.state;
        }
        Slot slot = new Slot(id);
        slots.put(id, slot);
        scheduleLoad(slot);
        return State.LOADING;
    }

    private void scheduleLoad(Slot slot) {
        ioExecutor.execute(() -> {
            LoadedRecord loaded = null;
            Throwable failure = null;
            try {
                if (!reader.recordExists(slot.id)) {
                    loaded = new LoadedRecord(false, List.of());
                } else {
                    loaded = new LoadedRecord(true, reader.loadRecord(slot.id));
                }
            } catch (Throwable t) {
                failure = t;
            }
            LoadedRecord result = loaded;
            Throwable error = failure;
            completions.add(() -> finishLoad(slot, result, error));
        });
    }

    private void finishLoad(Slot slot, LoadedRecord loaded, Throwable error) {
        if (slots.get(slot.id) != slot) {
            return;
        }
        if (error != null) {
            slot.failure = error;
            slot.state = State.UNAVAILABLE;
            LOGGER.error("record {} could not be loaded; it is unavailable", slot.id, error);
            return;
        }
        if (loaded == null || !loaded.exists()) {
            slot.state = State.MISSING;
            return;
        }
        Directory directory = new Directory();
        for (SqliteReader.PersistedEntry persisted : loaded.entries()) {
            int itemGroup = itemIds.intern(persisted.itemId());
            Directory.Entry entry = directory.add(persisted.keyId(), new Fingerprint(persisted.fpHigh(), persisted.fpLow()),
                    itemGroup);
            entry.amount = persisted.amount();
        }
        slot.directory = directory;
        slot.state = State.READY;
        slot.lastAccessNanos = System.nanoTime();
    }

    public synchronized State stateOf(RecordId id) {
        Slot slot = slots.get(id);
        return slot == null ? State.LOADING : slot.state;
    }

    public synchronized Optional<Throwable> failureOf(RecordId id) {
        Slot slot = slots.get(id);
        return slot != null && slot.state == State.UNAVAILABLE ? Optional.ofNullable(slot.failure) : Optional.empty();
    }

    /** Pins a loaded directory for a menu or active I/O block so idle eviction skips it. */
    public synchronized void retain(RecordId id) {
        Slot slot = slots.get(id);
        if (slot != null) {
            slot.pins++;
            slot.lastAccessNanos = System.nanoTime();
        }
    }

    public synchronized void release(RecordId id) {
        Slot slot = slots.get(id);
        if (slot != null && slot.pins > 0) {
            slot.pins--;
            slot.lastAccessNanos = System.nanoTime();
        }
    }

    public synchronized void touch(RecordId id) {
        Slot slot = slots.get(id);
        if (slot != null) {
            slot.lastAccessNanos = System.nanoTime();
        }
    }

    /**
     * Evicts idle, unpublished directories. Pending writes must be durable first so a later load
     * cannot read an older snapshot. The database remains the only durable home.
     */
    public synchronized int evictIdle(long maxIdleNanos) {
        long now = System.nanoTime();
        int evicted = 0;
        Iterator<Map.Entry<RecordId, Slot>> iterator = slots.entrySet().iterator();
        while (iterator.hasNext()) {
            Slot slot = iterator.next().getValue();
            if (slot.state == State.READY && slot.pins == 0 && slot.pendingWrites == 0
                    && now - slot.lastAccessNanos >= maxIdleNanos) {
                iterator.remove();
                evicted++;
            }
        }
        return evicted;
    }

    /**
     * Allocates a fresh empty record and queues one tiny row. No inventory load happens: caller
     * already knows the record is new and empty.
     */
    public synchronized boolean createRecord(RecordId id) {
        ensureOpen();
        if (slots.containsKey(id)) {
            return false;
        }
        Slot slot = new Slot(id);
        slot.directory = new Directory();
        slot.state = State.READY;
        slot.lastAccessNanos = System.nanoTime();
        long createdAt = Math.max(System.currentTimeMillis(), lastCreatedAt + 1L);
        PersistBatch batch = new PersistBatch(List.of(new WriteOp.CreateRecord(id, createdAt)), Set.of(id),
                config.strict(), false, new CompletableFuture<>());
        if (!worker.submit(batch)) {
            return false;
        }
        slots.put(id, slot);
        lastCreatedAt = createdAt;
        slot.pendingWrites++;
        if (config.strict() && !awaitStrict(slot, batch.completion())) {
            return false;
        }
        return true;
    }

    public synchronized RecordId createNewRecord() {
        for (int attempts = 0; attempts < 8; attempts++) {
            RecordId candidate = RecordId.random();
            if (createRecord(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("could not allocate a unique record id");
    }

    /**
     * Explicit administrator deletion. The caller has already enforced confirmation and binding
     * checks. The id becomes MISSING immediately and its data is removed in one transaction.
     */
    public synchronized boolean deleteKnownRecord(RecordId id) {
        ensureOpen();
        Slot tombstone = new Slot(id);
        tombstone.state = State.MISSING;
        Slot previous = slots.put(id, tombstone);
        if (previous != null) {
            tombstone.revision = previous.revision;
            tombstone.topologyRevision = previous.topologyRevision;
        }
        PersistBatch batch = new PersistBatch(List.of(new WriteOp.DeleteRecord(id)), Set.of(id),
                config.strict(), false, new CompletableFuture<>());
        if (!worker.submit(batch)) {
            if (previous == null) {
                slots.remove(id);
            } else {
                slots.put(id, previous);
            }
            return false;
        }
        if (config.strict() && !awaitStrict(tombstone, batch.completion())) {
            return false;
        }
        markChanged(tombstone, true);
        return true;
    }

    // ------------------------------------------------------------------
    // Single-type operations
    // ------------------------------------------------------------------

    /**
     * Inserts as much of {@code requested} as fits without overflowing Long.MAX_VALUE. On
     * overflow the accepted part is applied and the exact excess returned as remainder. Other
     * refusals accept nothing and return the whole requested amount.
     */
    public synchronized AmountResult insert(RecordId id, CanonicalKey key, long requested) {
        ensureOpen();
        if (requested <= 0L) {
            throw new IllegalArgumentException("requested amount must be positive");
        }
        Slot slot = slots.get(id);
        if (slot == null) {
            loadRecord(id);
            return AmountResult.refused(OperationStatus.NOT_READY, requested);
        }
        OperationStatus refusal = usable(slot);
        if (refusal != null) {
            return AmountResult.refused(refusal, requested);
        }
        slot.lastAccessNanos = System.nanoTime();
        Directory directory = slot.directory;
        Directory.Find find = directory.find(key.fingerprint(), key.bytesUnsafe(), keyCache);
        if (find.cold()) {
            prefetchKey(find.coldKeyId());
            return AmountResult.refused(OperationStatus.NOT_READY, requested);
        }
        if (find.entry() == null) {
            long keyId = nextKeyId;
            int group = itemIds.intern(key.itemId());
            Directory.Entry entry = directory.add(keyId, key.fingerprint(), group);
            entry.amount = requested;
            List<WriteOp> ops = List.of(new WriteOp.PutKey(keyId, key.fingerprint(), key.itemId(), key.bytes()),
                    new WriteOp.SetEntry(id, keyId, requested));
            PersistBatch batch = newBatch(ops, id);
            SubmissionResult submitted = submit(slot, batch);
            if (submitted == SubmissionResult.REJECTED) {
                directory.remove(entry);
                return AmountResult.refused(OperationStatus.BACKPRESSURE, requested);
            }
            if (submitted == SubmissionResult.FAILED) {
                return AmountResult.refused(OperationStatus.UNAVAILABLE, requested);
            }
            nextKeyId++;
            keyCache.put(keyId, key.bytesUnsafe());
            markChanged(slot, true);
            return new AmountResult(OperationStatus.OK, requested, 0L, requested);
        }
        Directory.Entry entry = find.entry();
        long old = entry.amount;
        long addable = Long.MAX_VALUE - old;
        long accepted = Math.min(requested, addable);
        if (accepted == 0L) {
            return new AmountResult(OperationStatus.OK, 0L, requested, old);
        }
        long updated = old + accepted;
        entry.amount = updated;
        PersistBatch batch = newBatch(List.of(new WriteOp.SetEntry(id, entry.keyId, updated)), id);
        SubmissionResult submitted = submit(slot, batch);
        if (submitted == SubmissionResult.REJECTED) {
            entry.amount = old;
            return AmountResult.refused(OperationStatus.BACKPRESSURE, requested);
        }
        if (submitted == SubmissionResult.FAILED) {
            return AmountResult.refused(OperationStatus.UNAVAILABLE, requested);
        }
        markChanged(slot, false);
        return new AmountResult(OperationStatus.OK, accepted, requested - accepted, updated);
    }

    /** Predicts insert acceptance without applying or enqueueing anything. */
    public synchronized AmountResult simulateInsert(RecordId id, CanonicalKey key, long requested) {
        ensureOpen();
        if (requested <= 0L) {
            throw new IllegalArgumentException("requested amount must be positive");
        }
        Slot slot = slots.get(id);
        if (slot == null) {
            loadRecord(id);
            return AmountResult.refused(OperationStatus.NOT_READY, requested);
        }
        OperationStatus refusal = usable(slot);
        if (refusal != null) {
            return AmountResult.refused(refusal, requested);
        }
        Directory.Find find = slot.directory.find(key.fingerprint(), key.bytesUnsafe(), keyCache);
        if (find.cold()) {
            prefetchKey(find.coldKeyId());
            return AmountResult.refused(OperationStatus.NOT_READY, requested);
        }
        long old = find.entry() == null ? 0L : find.entry().amount;
        long accepted = Math.min(requested, Long.MAX_VALUE - old);
        return new AmountResult(OperationStatus.OK, accepted, requested - accepted, old + accepted);
    }

    /**
     * Extracts up to {@code requested}; asking for more than exists yields exactly what exists.
     * Simulation performs the same identity confirmation and arithmetic without any mutation.
     */
    public synchronized AmountResult extract(RecordId id, CanonicalKey key, long requested, boolean simulate) {
        ensureOpen();
        if (requested <= 0L) {
            throw new IllegalArgumentException("requested amount must be positive");
        }
        Slot slot = slots.get(id);
        if (slot == null) {
            loadRecord(id);
            return AmountResult.refused(OperationStatus.NOT_READY, requested);
        }
        OperationStatus refusal = usable(slot);
        if (refusal != null) {
            return AmountResult.refused(refusal, requested);
        }
        slot.lastAccessNanos = System.nanoTime();
        Directory directory = slot.directory;
        Directory.Find find = directory.find(key.fingerprint(), key.bytesUnsafe(), keyCache);
        if (find.cold()) {
            prefetchKey(find.coldKeyId());
            return AmountResult.refused(OperationStatus.NOT_READY, requested);
        }
        if (find.entry() == null) {
            return new AmountResult(OperationStatus.OK, 0L, requested, 0L);
        }
        Directory.Entry entry = find.entry();
        long old = entry.amount;
        long taken = Math.min(old, requested);
        if (simulate || taken == 0L) {
            return new AmountResult(OperationStatus.OK, taken, requested - taken, old);
        }
        long updated = old - taken;
        List<WriteOp> ops = updated == 0L ? List.of(new WriteOp.RemoveEntry(id, entry.keyId))
                : List.of(new WriteOp.SetEntry(id, entry.keyId, updated));
        if (updated == 0L) {
            directory.remove(entry);
        } else {
            entry.amount = updated;
        }
        PersistBatch batch = newBatch(ops, id);
        SubmissionResult submitted = submit(slot, batch);
        if (submitted == SubmissionResult.REJECTED) {
            if (updated == 0L) {
                Directory.Entry restored = directory.add(entry.keyId, entry.fingerprint, entry.itemGroup);
                restored.amount = old;
            } else {
                entry.amount = old;
            }
            return AmountResult.refused(OperationStatus.BACKPRESSURE, requested);
        }
        if (submitted == SubmissionResult.FAILED) {
            return AmountResult.refused(OperationStatus.UNAVAILABLE, requested);
        }
        markChanged(slot, updated == 0L);
        return new AmountResult(OperationStatus.OK, taken, requested - taken, updated);
    }

    /** Exact read without consuming. Returns NOT_READY rather than confusing loading with zero. */
    public synchronized AmountResult getAmount(RecordId id, CanonicalKey key) {
        ensureOpen();
        Slot slot = slots.get(id);
        if (slot == null) {
            loadRecord(id);
            return new AmountResult(OperationStatus.NOT_READY, 0L, 0L, 0L);
        }
        OperationStatus refusal = usable(slot);
        if (refusal != null) {
            return new AmountResult(refusal, 0L, 0L, 0L);
        }
        slot.lastAccessNanos = System.nanoTime();
        Directory.Find find = slot.directory.find(key.fingerprint(), key.bytesUnsafe(), keyCache);
        if (find.cold()) {
            prefetchKey(find.coldKeyId());
            return new AmountResult(OperationStatus.NOT_READY, 0L, 0L, 0L);
        }
        long amount = find.entry() == null ? 0L : find.entry().amount;
        return new AmountResult(OperationStatus.OK, amount, 0L, amount);
    }

    public synchronized AmountResult getAmountByKeyId(RecordId id, long keyId) {
        ensureOpen();
        Slot slot = slots.get(id);
        if (slot == null) {
            loadRecord(id);
            return new AmountResult(OperationStatus.NOT_READY, 0L, 0L, 0L);
        }
        OperationStatus refusal = usable(slot);
        if (refusal != null) {
            return new AmountResult(refusal, 0L, 0L, 0L);
        }
        Directory.Entry entry = slot.directory.get(keyId);
        long amount = entry == null ? 0L : entry.amount;
        return new AmountResult(OperationStatus.OK, amount, 0L, amount);
    }

    /**
     * Copies lightweight type metadata for query planning. Key bytes are deliberately excluded;
     * callers fetch only the rows they materialise through {@link #readKeys(List)}.
     */
    public synchronized List<TypeView> snapshotTypes(RecordId id) {
        ensureOpen();
        Slot slot = slots.get(id);
        if (slot == null || slot.state != State.READY) {
            return List.of();
        }
        slot.lastAccessNanos = System.nanoTime();
        List<TypeView> result = new ArrayList<>(slot.directory.size());
        for (Directory.Entry entry : slot.directory.entriesInOrder()) {
            result.add(new TypeView(entry.keyId, entry.amount, itemIds.name(entry.itemGroup)));
        }
        return result;
    }

    /** Returns one type's metadata without scanning the directory. */
    public synchronized TypeView typeView(RecordId id, long keyId) {
        Slot slot = slots.get(id);
        if (slot == null || slot.state != State.READY) {
            return null;
        }
        Directory.Entry entry = slot.directory.get(keyId);
        if (entry == null) {
            return null;
        }
        return new TypeView(entry.keyId, entry.amount, itemIds.name(entry.itemGroup));
    }

    /** Evaluates an output selector against one stored entry without exposing key payloads. */
    public synchronized boolean matchesSelector(RecordId id, long keyId, SelectorNode selector, SelectorContext context) {
        Slot slot = slots.get(id);
        if (slot == null || slot.state != State.READY) {
            return false;
        }
        Directory.Entry entry = slot.directory.get(keyId);
        return entry != null && entry.amount > 0L
                && selector.matches(entry, itemIds.name(entry.itemGroup), context);
    }

    /** Number of stored types in a ready loaded record; zero for unready or empty records. */
    public synchronized int typeCount(RecordId id) {
        Slot slot = slots.get(id);
        return slot == null || slot.state != State.READY ? 0 : slot.directory.size();
    }

    /** O(1) volatile content revision for change-driven views; zero for missing/unloaded slots. */
    public synchronized long contentRevision(RecordId id) {
        Slot slot = slots.get(id);
        return slot == null ? 0L : slot.revision;
    }

    /**
     * O(1) volatile membership revision. Equal values mean the set of stored key ids has not
     * changed, so amount-only updates cannot reorder name/id-sorted views or change their totals.
     */
    public synchronized long topologyRevision(RecordId id) {
        Slot slot = slots.get(id);
        return slot == null ? 0L : slot.topologyRevision;
    }

    private static void markChanged(Slot slot, boolean topologyChanged) {
        slot.revision++;
        if (topologyChanged) {
            slot.topologyRevision++;
        }
    }

    /**
     * Bounded enumeration of stored variants whose item ids are named by the caller. Uses the
     * directory's existing item-id grouping, so unrelated groups are never visited. Returned
     * entries are metadata only; callers must still confirm/decode canonical bytes for matching
     * data components. At most {@code limit} entries are collected across all requested ids.
     */
    public synchronized List<TypeView> storedVariantsForItemIds(RecordId id, Collection<String> candidateItemIds,
                                                               int limit) {
        ensureOpen();
        if (limit <= 0 || candidateItemIds == null || candidateItemIds.isEmpty()) {
            return List.of();
        }
        Slot slot = slots.get(id);
        if (slot == null || slot.state != State.READY) {
            return List.of();
        }
        slot.lastAccessNanos = System.nanoTime();
        List<TypeView> variants = new ArrayList<>();
        for (String candidate : candidateItemIds) {
            int group = itemIds.handleOf(candidate);
            if (group < 0) {
                continue;
            }
            for (Directory.Entry entry : slot.directory.entriesForItemGroup(group)) {
                if (entry.amount <= 0L) {
                    continue;
                }
                variants.add(new TypeView(entry.keyId, entry.amount, itemIds.name(entry.itemGroup)));
                if (variants.size() >= limit) {
                    return variants;
                }
            }
        }
        return variants;
    }

    /** Directory entry at a position for a fair scan cursor; null when unready or out of range. */
    public synchronized TypeView typeAt(RecordId id, int index) {
        Slot slot = slots.get(id);
        if (slot == null || slot.state != State.READY) {
            return null;
        }
        List<Directory.Entry> ordered = slot.directory.entriesInOrder();
        if (index < 0 || index >= ordered.size()) {
            return null;
        }
        Directory.Entry entry = ordered.get(index);
        return new TypeView(entry.keyId, entry.amount, itemIds.name(entry.itemGroup));
    }

    /** Canonical bytes of a key if they are resident in the bounded hot cache. */
    public synchronized byte[] cachedKey(long keyId) {
        return keyCache.get(keyId);
    }

    // ------------------------------------------------------------------
    // Atomic multi-key operations
    // ------------------------------------------------------------------

    private record PlannedChange(CanonicalKey key, Directory.Entry existing, long keyId, int group, long oldAmount,
                                 long newAmount) {
        boolean isNew() {
            return existing == null;
        }
    }

    /**
     * Applies all signed deltas or none. Deltas for the same exact key are combined first, so a
     * craft that both consumes and produces the same type does one count change. Simulation and
     * real execution share the same planning step and therefore agree exactly.
     */
    public synchronized CompoundResult executeCompound(RecordId id, List<KeyDelta> deltas, boolean simulate) {
        ensureOpen();
        Slot slot = slots.get(id);
        if (slot == null) {
            loadRecord(id);
            return CompoundResult.refused(OperationStatus.NOT_READY);
        }
        OperationStatus refusal = usable(slot);
        if (refusal != null) {
            return CompoundResult.refused(refusal);
        }
        slot.lastAccessNanos = System.nanoTime();
        Map<CanonicalKey, Long> combined = new LinkedHashMap<>();
        for (KeyDelta delta : deltas) {
            long previous = combined.getOrDefault(delta.key(), 0L);
            try {
                combined.put(delta.key(), Math.addExact(previous, delta.delta()));
            } catch (ArithmeticException e) {
                return new CompoundResult(OperationStatus.OK, false, "delta_overflow");
            }
        }
        Directory directory = slot.directory;
        List<PlannedChange> plan = new ArrayList<>();
        long candidateKeyId = nextKeyId;
        for (Map.Entry<CanonicalKey, Long> request : combined.entrySet()) {
            long delta = request.getValue();
            if (delta == 0L) {
                continue;
            }
            CanonicalKey key = request.getKey();
            Directory.Find find = directory.find(key.fingerprint(), key.bytesUnsafe(), keyCache);
            if (find.cold()) {
                prefetchKey(find.coldKeyId());
                return CompoundResult.refused(OperationStatus.NOT_READY);
            }
            Directory.Entry entry = find.entry();
            long oldAmount = entry == null ? 0L : entry.amount;
            long newAmount;
            try {
                newAmount = Math.addExact(oldAmount, delta);
            } catch (ArithmeticException e) {
                return new CompoundResult(OperationStatus.OK, false, delta > 0 ? "amount_overflow" : "insufficient");
            }
            if (newAmount < 0L) {
                return new CompoundResult(OperationStatus.OK, false, "insufficient");
            }
            if (entry == null) {
                int group = itemIds.intern(key.itemId());
                plan.add(new PlannedChange(key, null, candidateKeyId++, group, 0L, newAmount));
            } else {
                plan.add(new PlannedChange(key, entry, entry.keyId, entry.itemGroup, oldAmount, newAmount));
            }
        }
        if (simulate) {
            return new CompoundResult(OperationStatus.OK, true, "would_apply");
        }
        if (plan.isEmpty()) {
            return new CompoundResult(OperationStatus.OK, true, "no_change");
        }
        List<WriteOp> ops = new ArrayList<>();
        List<Directory.Entry> created = new ArrayList<>();
        for (PlannedChange change : plan) {
            if (change.isNew()) {
                if (change.newAmount() > 0L) {
                    Directory.Entry entry = directory.add(change.keyId(), change.key().fingerprint(), change.group());
                    entry.amount = change.newAmount();
                    created.add(entry);
                    ops.add(new WriteOp.PutKey(change.keyId(), change.key().fingerprint(), change.key().itemId(),
                            change.key().bytes()));
                    ops.add(new WriteOp.SetEntry(id, change.keyId(), change.newAmount()));
                }
            } else if (change.newAmount() == 0L) {
                directory.remove(change.existing());
                ops.add(new WriteOp.RemoveEntry(id, change.keyId()));
            } else {
                change.existing().amount = change.newAmount();
                ops.add(new WriteOp.SetEntry(id, change.keyId(), change.newAmount()));
            }
        }
        if (ops.isEmpty()) {
            return new CompoundResult(OperationStatus.OK, true, "no_change");
        }
        PersistBatch batch = newBatch(ops, id);
        SubmissionResult submitted = submit(slot, batch);
        if (submitted == SubmissionResult.REJECTED) {
            rollback(directory, plan);
            return CompoundResult.refused(OperationStatus.BACKPRESSURE);
        }
        if (submitted == SubmissionResult.FAILED) {
            return CompoundResult.refused(OperationStatus.UNAVAILABLE);
        }
        nextKeyId = candidateKeyId;
        boolean topologyChanged = false;
        for (PlannedChange change : plan) {
            if (change.isNew() && change.newAmount() > 0L) {
                keyCache.put(change.keyId(), change.key().bytesUnsafe());
            }
            if (change.isNew() ? change.newAmount() > 0L : change.newAmount() == 0L) {
                topologyChanged = true;
            }
        }
        markChanged(slot, topologyChanged);
        return new CompoundResult(OperationStatus.OK, true, "applied");
    }

    private void rollback(Directory directory, List<PlannedChange> plan) {
        for (PlannedChange change : plan) {
            if (change.isNew()) {
                if (change.newAmount() > 0L) {
                    Directory.Entry entry = directory.get(change.keyId());
                    if (entry != null) {
                        directory.remove(entry);
                    }
                }
            } else if (change.newAmount() == 0L) {
                Directory.Entry restored = directory.add(change.keyId(), change.key().fingerprint(), change.group());
                restored.amount = change.oldAmount();
            } else {
                change.existing().amount = change.oldAmount();
            }
        }
    }

    // ------------------------------------------------------------------
    // Bindings, ports and administration
    // ------------------------------------------------------------------

    public synchronized boolean putBinding(BlockRef block, RecordId id) {
        ensureOpen();
        PersistBatch batch = new PersistBatch(List.of(new WriteOp.PutBinding(block, id)), Set.of(),
                config.strict(), false, new CompletableFuture<>());
        return worker.submit(batch);
    }

    public synchronized boolean removeBinding(BlockRef block, RecordId id) {
        ensureOpen();
        PersistBatch batch = new PersistBatch(List.of(new WriteOp.RemoveBinding(block)), Set.of(),
                config.strict(), false, new CompletableFuture<>());
        return worker.submit(batch);
    }

    public synchronized boolean savePort(PortId portId, String settingsJson) {
        ensureOpen();
        PersistBatch batch = new PersistBatch(List.of(new WriteOp.PutPort(portId, settingsJson)), Set.of(),
                config.strict(), false, new CompletableFuture<>());
        boolean submitted = worker.submit(batch);
        if (submitted && config.strict()) {
            try {
                batch.completion().get(30_000L, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            } catch (ExecutionException | TimeoutException e) {
                return false;
            }
        }
        return submitted;
    }

    public synchronized boolean deletePort(PortId portId) {
        ensureOpen();
        PersistBatch batch = new PersistBatch(List.of(new WriteOp.DeletePort(portId)), Set.of(),
                config.strict(), false, new CompletableFuture<>());
        return worker.submit(batch);
    }

    public CompletableFuture<Optional<String>> loadPort(PortId portId) {
        CompletableFuture<Optional<String>> future = new CompletableFuture<>();
        ioExecutor.execute(() -> {
            try {
                future.complete(reader.loadPort(portId));
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return future;
    }

    public CompletableFuture<List<RecordSummary>> listRecords(int offset, int limit) {
        CompletableFuture<List<RecordSummary>> future = new CompletableFuture<>();
        ioExecutor.execute(() -> {
            try {
                future.complete(reader.listRecords(Math.max(0, offset), Math.max(1, Math.min(limit, 100))));
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return future;
    }

    public CompletableFuture<Integer> totalRecords() {
        CompletableFuture<Integer> future = new CompletableFuture<>();
        ioExecutor.execute(() -> {
            try {
                future.complete(reader.totalRecords());
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return future;
    }

    public CompletableFuture<Optional<RecordSummary>> describeRecord(RecordId id) {
        CompletableFuture<Optional<RecordSummary>> future = new CompletableFuture<>();
        ioExecutor.execute(() -> {
            try {
                future.complete(reader.describeRecord(id));
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return future;
    }

    public CompletableFuture<List<BlockRef>> bindingsOf(RecordId id) {
        CompletableFuture<List<BlockRef>> future = new CompletableFuture<>();
        ioExecutor.execute(() -> {
            try {
                future.complete(reader.bindingsOf(id));
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return future;
    }

    public CompletableFuture<Map<BlockRef, RecordId>> listAllBindings() {
        CompletableFuture<Map<BlockRef, RecordId>> future = new CompletableFuture<>();
        ioExecutor.execute(() -> {
            try {
                future.complete(reader.loadAllBindings());
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return future;
    }

    public CompletableFuture<OptionalLong> lookupAmount(RecordId recordId, CanonicalKey key) {
        CompletableFuture<OptionalLong> future = new CompletableFuture<>();
        ioExecutor.execute(() -> {
            try {
                future.complete(reader.lookupAmount(recordId, key.bytesUnsafe()));
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return future;
    }

    /** Loads canonical bytes for one key and places them in the bounded hot cache. */
    public synchronized void prefetchKey(long keyId) {
        if (keyCache.contains(keyId) || !prefetchingKeys.add(keyId)) {
            return;
        }
        ioExecutor.execute(() -> {
            try {
                byte[] bytes = reader.loadKey(keyId);
                completions.add(() -> {
                    prefetchingKeys.remove(keyId);
                    if (bytes != null) {
                        keyCache.put(keyId, bytes);
                    }
                });
            } catch (Throwable t) {
                completions.add(() -> prefetchingKeys.remove(keyId));
                LOGGER.warn("could not read canonical key {}: {}", keyId, t.toString());
            }
        });
    }

    /**
     * Reads canonical bytes for a bounded set of keys off the server thread. Used by paged
     * terminal responses and selector materialisation; never returns the whole inventory.
     */
    public CompletableFuture<Map<Long, byte[]>> readKeys(List<Long> keyIds) {
        CompletableFuture<Map<Long, byte[]>> future = new CompletableFuture<>();
        ioExecutor.execute(() -> {
            try {
                Map<Long, byte[]> result = new HashMap<>();
                for (Long keyId : keyIds) {
                    byte[] cached = keyCache.get(keyId);
                    if (cached == null) {
                        cached = reader.loadKey(keyId);
                    }
                    if (cached != null) {
                        keyCache.put(keyId, cached);
                        result.put(keyId, cached);
                    }
                }
                future.complete(result);
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return future;
    }

    // ------------------------------------------------------------------
    // Flush, callbacks and shutdown
    // ------------------------------------------------------------------

    /** Runs completed persistence and load callbacks. Called once per server tick and by tests. */
    public void drainCallbacks() {
        Runnable task;
        while ((task = completions.poll()) != null) {
            try {
                task.run();
            } catch (RuntimeException e) {
                LOGGER.error("engine completion callback failed", e);
            }
        }
    }

    private void batchesCommitted(List<PersistBatch> batches) {
        for (PersistBatch batch : batches) {
            for (RecordId id : batch.affectedRecords()) {
                Slot slot = slots.get(id);
                if (slot != null && slot.pendingWrites > 0) {
                    slot.pendingWrites--;
                }
            }
        }
    }

    private void batchesFailed(List<PersistBatch> batches, Throwable cause) {
        Set<RecordId> failedRecords = new HashSet<>();
        for (PersistBatch batch : batches) {
            failedRecords.addAll(batch.affectedRecords());
            for (RecordId id : batch.affectedRecords()) {
                Slot slot = slots.get(id);
                if (slot != null && slot.pendingWrites > 0) {
                    slot.pendingWrites--;
                }
            }
        }
        for (RecordId id : failedRecords) {
            Slot slot = slots.get(id);
            if (slot != null) {
                slot.failure = cause;
                slot.state = State.UNAVAILABLE;
                LOGGER.error("record {} is unavailable after a persistence failure", id);
            }
        }
    }

    /**
     * Clean-save barrier. Waits until everything accepted before this call is committed, so the
     * world can safely persist block references afterwards. Called outside server tick hot paths.
     */
    public void flush(long timeoutMillis) throws InterruptedException, TimeoutException, ExecutionException {
        ensureOpen();
        worker.flush(timeoutMillis);
        drainCallbacks();
    }

    public long commitCount() {
        return worker.commits();
    }

    public boolean hasPendingWrites() {
        return worker.hasPendingData();
    }

    public synchronized int cachedKeyCount() {
        return keyCache.size();
    }

    public synchronized int keyCacheCapacity() {
        return keyCache.capacity();
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        worker.close();
        ioExecutor.shutdown();
        try {
            ioExecutor.awaitTermination(30L, TimeUnit.SECONDS);
            reader.close();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (SQLException e) {
            LOGGER.warn("closing read connection failed: {}", e.getMessage());
        }
        drainCallbacks();
    }

    // ------------------------------------------------------------------
    // Internal helpers
    // ------------------------------------------------------------------

    private enum SubmissionResult {
        OK,
        REJECTED,
        FAILED
    }

    private PersistBatch newBatch(List<WriteOp> ops, RecordId affected) {
        return new PersistBatch(ops, Set.of(affected), config.strict(), false, new CompletableFuture<>());
    }

    private SubmissionResult submit(Slot slot, PersistBatch batch) {
        if (!worker.submit(batch)) {
            return SubmissionResult.REJECTED;
        }
        slot.pendingWrites++;
        if (config.strict() && !awaitStrict(slot, batch.completion())) {
            return SubmissionResult.FAILED;
        }
        return SubmissionResult.OK;
    }

    private boolean awaitStrict(Slot slot, CompletableFuture<Void> completion) {
        try {
            completion.get(30_000L, TimeUnit.MILLISECONDS);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            slot.state = State.UNAVAILABLE;
            slot.failure = e;
            return false;
        } catch (ExecutionException | TimeoutException e) {
            slot.state = State.UNAVAILABLE;
            slot.failure = e;
            return false;
        }
    }

    private static OperationStatus usable(Slot slot) {
        return switch (slot.state) {
            case READY -> null;
            case LOADING -> OperationStatus.NOT_READY;
            case UNAVAILABLE -> OperationStatus.UNAVAILABLE;
            case MISSING -> OperationStatus.NOT_FOUND;
        };
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("storage engine is closed");
        }
    }
}
