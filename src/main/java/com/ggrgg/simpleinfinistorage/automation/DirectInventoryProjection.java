package com.ggrgg.simpleinfinistorage.automation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.ggrgg.simpleinfinistorage.config.ModConfig;
import com.ggrgg.simpleinfinistorage.item.ItemKeyCodec;
import com.ggrgg.simpleinfinistorage.runtime.StorageService;
import com.ggrgg.simpleinfinistorage.storage.CanonicalKey;
import com.ggrgg.simpleinfinistorage.storage.RecordId;
import com.ggrgg.simpleinfinistorage.storage.StorageEngine;

import net.minecraft.world.item.ItemStack;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bounded synchronous read model for the direct inventory. SQLite and the storage engine remain
 * authoritative; this projection only keeps decoded representative stacks for records that are
 * eligible for direct exposure. It exists because display and stock-scanning mods call
 * {@code getStackInSlot} synchronously and treat a cold-key empty placeholder as an empty slot.
 *
 * <p>Warmup is proactive when a main block binds or loads, batched off-thread through the
 * engine's read-only key path, decoded on the server thread, and stored in an access-ordered
 * cache capped at {@link #MAX_CACHED_TYPES} canonical identities across the whole service.
 * Nothing here is saved to disk and no amount is duplicated: cache entries are count-one
 * representative stacks, while every displayed count and transfer still reads the engine.
 */
public final class DirectInventoryProjection implements StorageService.ServerTicker {
    private static final Logger LOGGER = LoggerFactory.getLogger("SimpleInfiniteStorage/DirectProjection");

    /** Hard upper bound on decoded identities kept in memory for direct-inventory reads. */
    public static final int MAX_CACHED_TYPES = 16_384;
    /** Keys read off-thread per request/tick; keeps each database batch bounded. */
    static final int READ_BATCH = 512;

    public record DecodedStack(CanonicalKey key, ItemStack unit) {
    }

    private final StorageService service;
    private final LinkedHashMap<Long, DecodedStack> decoded = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, DecodedStack> eldest) {
            return size() > MAX_CACHED_TYPES;
        }
    };
    private final Set<RecordId> requested = new HashSet<>();
    private final Set<Long> inFlight = new HashSet<>();
    private final Set<Long> failed = new HashSet<>();
    private final Map<RecordId, Integer> activeBatches = new HashMap<>();
    private boolean stopped;

    public DirectInventoryProjection(StorageService service) {
        this.service = service;
    }

    /** Idempotently queues a record for warming; called when a main block binds or loads. */
    public synchronized void request(RecordId recordId) {
        if (!stopped) {
            requested.add(recordId);
        }
    }

    public synchronized DecodedStack get(long keyId) {
        return stopped ? null : decoded.get(keyId);
    }

    public synchronized void put(long keyId, DecodedStack stack) {
        if (!stopped) {
            failed.remove(keyId);
            decoded.put(keyId, stack);
        }
    }

    public synchronized int cachedKeyCount() {
        return decoded.size();
    }

    public synchronized boolean isRequested(RecordId recordId) {
        return requested.contains(recordId);
    }

    /** Discards the volatile projection without affecting engine or database state. */
    public synchronized void clear() {
        decoded.clear();
        requested.clear();
        inFlight.clear();
        failed.clear();
        activeBatches.clear();
    }

    public synchronized void stop() {
        stopped = true;
        clear();
    }

    @Override
    public void tick(StorageService ignored) {
        StorageEngine engine = service.engine();
        if (engine == null) {
            return;
        }
        List<RecordId> pending;
        synchronized (this) {
            if (stopped || requested.isEmpty()) {
                return;
            }
            pending = new ArrayList<>(requested);
        }
        for (RecordId recordId : pending) {
            warmNextBatch(recordId, engine);
        }
    }

    private void warmNextBatch(RecordId recordId, StorageEngine engine) {
        StorageEngine.State state = engine.stateOf(recordId);
        if (state != StorageEngine.State.READY) {
            if (state == StorageEngine.State.LOADING) {
                engine.loadRecord(recordId);
            } else {
                // MISSING or UNAVAILABLE: nothing to project. A later successful load or rebind
                // calls request again; do not hot-loop on a broken record.
                synchronized (this) {
                    requested.remove(recordId);
                }
            }
            return;
        }
        long limit = ModConfig.MAX_SEARCHABLE_TYPES.get();
        int types = engine.typeCount(recordId);
        if (types > MAX_CACHED_TYPES || (limit >= 0L && types > limit)) {
            synchronized (this) {
                requested.remove(recordId);
            }
            return;
        }
        List<Long> missing = new ArrayList<>();
        Map<Long, String> itemIds = new HashMap<>();
        synchronized (this) {
            if (stopped || !requested.contains(recordId)) {
                return;
            }
            for (int index = 0; index < types && missing.size() < READ_BATCH; index++) {
                StorageEngine.TypeView type = engine.typeAt(recordId, index);
                if (type == null) {
                    continue;
                }
                long keyId = type.keyId();
                if (decoded.containsKey(keyId) || inFlight.contains(keyId) || failed.contains(keyId)) {
                    continue;
                }
                missing.add(keyId);
                itemIds.put(keyId, type.itemId());
            }
            if (missing.isEmpty()) {
                if (!activeBatches.containsKey(recordId)) {
                    // Either an empty record or every identity is already projected/terminal.
                    requested.remove(recordId);
                }
                return;
            }
            inFlight.addAll(missing);
            activeBatches.merge(recordId, 1, Integer::sum);
        }
        try {
            engine.readKeys(missing).whenComplete((loaded, error) ->
                    service.postToServer(() -> complete(recordId, missing, itemIds, loaded, error)));
        } catch (RuntimeException e) {
            synchronized (this) {
                inFlight.removeAll(missing);
                finishBatch(recordId);
                requested.remove(recordId);
            }
            LOGGER.warn("could not schedule direct-inventory warmup for record {}: {}", recordId, e.toString());
        }
    }

    private void finishBatch(RecordId recordId) {
        Integer remaining = activeBatches.get(recordId);
        if (remaining == null || remaining <= 1) {
            activeBatches.remove(recordId);
        } else {
            activeBatches.put(recordId, remaining - 1);
        }
    }

    private void complete(RecordId recordId, List<Long> keys, Map<Long, String> itemIds,
                          Map<Long, byte[]> loaded, Throwable error) {
        synchronized (this) {
            inFlight.removeAll(keys);
            finishBatch(recordId);
            if (stopped) {
                return;
            }
            if (error != null) {
                requested.remove(recordId);
            }
        }
        if (error != null) {
            LOGGER.warn("direct-inventory warmup failed for record {}: {}", recordId, error.toString());
            return;
        }
        for (Long keyId : keys) {
            byte[] bytes = loaded == null ? null : loaded.get(keyId);
            Optional<ItemStack> parsed = bytes == null
                    ? Optional.empty() : ItemKeyCodec.decode(bytes, service.server().registryAccess());
            if (parsed.isEmpty()) {
                synchronized (this) {
                    if (failed.size() < MAX_CACHED_TYPES) {
                        failed.add(keyId);
                    }
                }
                continue;
            }
            ItemStack unit = parsed.get();
            unit.setCount(1);
            put(keyId, new DecodedStack(new CanonicalKey(bytes, itemIds.get(keyId)), unit));
        }
    }
}
