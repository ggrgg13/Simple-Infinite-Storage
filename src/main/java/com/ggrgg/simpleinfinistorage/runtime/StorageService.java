package com.ggrgg.simpleinfinistorage.runtime;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;

import com.ggrgg.simpleinfinistorage.config.ModConfig;
import com.ggrgg.simpleinfinistorage.storage.BlockRef;
import com.ggrgg.simpleinfinistorage.storage.RecordId;
import com.ggrgg.simpleinfinistorage.storage.StorageEngine;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server-runtime owner of the one save-scoped storage engine and its volatile session state.
 * Every world gets its own instance and database; nothing is shared across saves or processes.
 */
public final class StorageService {
    private static final Logger LOGGER = LoggerFactory.getLogger("SimpleInfiniteStorage/Service");
    private static volatile StorageService current;

    private final MinecraftServer server;
    private final StorageEngine engine;
    private final Map<BlockRef, RecordId> activeBlocks = new HashMap<>();
    private final Map<RecordId, Set<BlockRef>> activeRecords = new HashMap<>();
    private final ConcurrentLinkedQueue<Runnable> serverTasks = new ConcurrentLinkedQueue<>();
    private final List<ServerTicker> tickers = new ArrayList<>();
    private final com.ggrgg.simpleinfinistorage.runtime.terminal.TerminalService terminal;
    private final com.ggrgg.simpleinfinistorage.runtime.structure.StructureService structures;
    private final com.ggrgg.simpleinfinistorage.io.IoService io;
    private final com.ggrgg.simpleinfinistorage.automation.DirectInventoryProjection directItems;
    private int tickCounter;
    private boolean stopping;

    /** A subsystem that needs a bounded amount of work once per server tick. */
    public interface ServerTicker {
        void tick(StorageService service);
    }

    private StorageService(MinecraftServer server, StorageEngine engine) {
        this.server = server;
        this.engine = engine;
        this.structures = new com.ggrgg.simpleinfinistorage.runtime.structure.StructureService(server);
        this.terminal = new com.ggrgg.simpleinfinistorage.runtime.terminal.TerminalService(this);
        this.io = new com.ggrgg.simpleinfinistorage.io.IoService(this);
        this.directItems = new com.ggrgg.simpleinfinistorage.automation.DirectInventoryProjection(this);
        this.tickers.add(new com.ggrgg.simpleinfinistorage.storage.StructureTicker());
        this.tickers.add(this.io);
        // Terminal push sync runs after I/O in the same server tick so end-of-tick changes are
        // observed without an extra tick of latency.
        this.tickers.add(this.terminal);
        this.tickers.add(this.directItems);
    }

    public static StorageService start(MinecraftServer server) {
        stopCurrent();
        Path database = server.getWorldPath(LevelResource.ROOT).resolve("simple_infinite_storage").resolve("storage.db");
        try {
            boolean strict = ModConfig.STRICT_DURABILITY.get();
            StorageEngine engine = StorageEngine.open(database, StorageEngine.EngineConfig.defaults(strict));
            StorageService service = new StorageService(server, engine);
            service.loadBindingsFromDatabase();
            current = service;
            LOGGER.info("storage engine ready at {} ({} durability)", database, strict ? "strict" : "group-commit");
            return service;
        } catch (Exception e) {
            LOGGER.error("storage database {} could not be opened; storage will be unavailable: {}", database,
                    e.toString());
            StorageService service = new StorageService(server, null);
            current = service;
            return service;
        }
    }

    private void loadBindingsFromDatabase() {
        // Bindings are best-effort metadata. Loading is asynchronous so startup never waits for a
        // potentially large metadata table; operations that need certainty use live placements.
        engine.listAllBindings().thenAccept(bindings -> serverTasks.add(() -> {
            for (Map.Entry<BlockRef, RecordId> entry : bindings.entrySet()) {
                if (!activeBlocks.containsKey(entry.getKey())) {
                    activeBlocks.put(entry.getKey(), entry.getValue());
                    activeRecords.computeIfAbsent(entry.getValue(), ignored -> new HashSet<>()).add(entry.getKey());
                }
            }
        })).exceptionally(error -> {
            LOGGER.warn("could not read binding metadata: {}", error.toString());
            return null;
        });
    }

    public static StorageService current() {
        return current;
    }

    public static void stopCurrent() {
        StorageService service = current;
        if (service != null) {
            service.stop();
            current = null;
        }
    }

    public MinecraftServer server() {
        return server;
    }

    public StorageEngine engine() {
        return engine;
    }

    public boolean available() {
        return engine != null && !stopping;
    }

    public boolean configCopyingEnabled() {
        try {
            return ModConfig.COPYING_ENABLED.get();
        } catch (IllegalStateException e) {
            return true;
        }
    }

    /** Allocates a durable-intent fresh record id for a placement. Returns null when unavailable. */
    public RecordId allocateRecord() {
        if (engine == null || stopping) {
            return null;
        }
        try {
            return engine.createNewRecord();
        } catch (RuntimeException e) {
            LOGGER.error("could not allocate a new storage record: {}", e.toString());
            return null;
        }
    }

    public static BlockRef refOf(Level level, BlockPos pos) {
        return new BlockRef(level.dimension().location().toString(), pos.getX(), pos.getY(), pos.getZ());
    }

    /** Records a placed binding in memory and queues its best-effort metadata row. */
    public void bindBlock(BlockRef ref, RecordId id) {
        RecordId old = activeBlocks.put(ref, id);
        if (old != null && !old.equals(id)) {
            Set<BlockRef> oldSet = activeRecords.get(old);
            if (oldSet != null) {
                oldSet.remove(ref);
                if (oldSet.isEmpty()) {
                    activeRecords.remove(old);
                }
            }
        }
        activeRecords.computeIfAbsent(id, ignored -> new HashSet<>()).add(ref);
        if (engine != null) {
            engine.putBinding(ref, id);
            engine.loadRecord(id);
            directItems.request(id);
        }
    }

    /** Called when a block entity's chunk loads; idempotently rebuilds volatile binding state. */
    public void onBlockEntityLoaded(BlockRef ref, RecordId id) {
        if (activeBlocks.containsKey(ref)) {
            return;
        }
        bindBlock(ref, id);
    }

    /** Removes a placed binding; never deletes or otherwise touches the record's contents. */
    public RecordId unbindBlock(BlockRef ref) {
        RecordId old = activeBlocks.remove(ref);
        if (old != null) {
            Set<BlockRef> set = activeRecords.get(old);
            if (set != null) {
                set.remove(ref);
                if (set.isEmpty()) {
                    activeRecords.remove(old);
                }
            }
            if (engine != null) {
                engine.removeBinding(ref, old);
            }
        }
        return old;
    }

    /**
     * Exclusive placement test used only when copying is disabled. A binding at the same target
     * position (a replace) is not a second active block.
     */
    public boolean mayBindExclusively(RecordId id, BlockPos targetPos, Level level) {
        BlockRef target = refOf(level, targetPos);
        Set<BlockRef> set = activeRecords.get(id);
        if (set == null || set.isEmpty()) {
            return true;
        }
        return set.size() == 1 && set.contains(target);
    }

    public int activeBindingCount(RecordId id) {
        Set<BlockRef> set = activeRecords.get(id);
        return set == null ? 0 : set.size();
    }

    public Optional<RecordId> boundRecord(BlockRef ref) {
        return Optional.ofNullable(activeBlocks.get(ref));
    }

    public void postToServer(Runnable task) {
        if (server.isSameThread()) {
            task.run();
        } else {
            server.execute(task);
        }
    }

    /** Opens the terminal for a placed main block. Implemented by the terminal subsystem. */
    public void openStorage(ServerPlayer player, Level level, BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        terminal.open(player, level, pos, state);
    }

    public com.ggrgg.simpleinfinistorage.runtime.terminal.TerminalService terminal() {
        return terminal;
    }

    public com.ggrgg.simpleinfinistorage.runtime.structure.StructureService structures() {
        return structures;
    }

    public com.ggrgg.simpleinfinistorage.io.IoService io() {
        return io;
    }

    /** Bounded volatile read model for the synchronous direct item inventory. */
    public com.ggrgg.simpleinfinistorage.automation.DirectInventoryProjection directInventory() {
        return directItems;
    }

    public void drainServerTasks() {
        Runnable task;
        while ((task = serverTasks.poll()) != null) {
            try {
                task.run();
            } catch (RuntimeException e) {
                LOGGER.error("deferred server task failed", e);
            }
        }
    }

    /** Called once per server tick on the server thread. */
    public void tick() {
        if (engine == null) {
            return;
        }
        drainServerTasks();
        engine.drainCallbacks();
        for (ServerTicker ticker : tickers) {
            try {
                ticker.tick(this);
            } catch (RuntimeException e) {
                LOGGER.error("server tick subsystem failed", e);
            }
        }
        tickCounter++;
        if (tickCounter % 1200 == 0) {
            engine.evictIdle(120_000_000_000L);
        }
        // Group commit is flushed at most once per tick when dirty. This bounds the loss window
        // to the current tick and makes every record creation durable before the next save.
        flushIfPending();
    }

    /** Commits accepted group-mode work before a chunk or save boundary. */
    public void flushIfPending() {
        if (engine != null && engine.hasPendingWrites()) {
            flush(30_000L);
        }
    }

    public void clearBindings() {
        activeBlocks.clear();
        activeRecords.clear();
    }

    public boolean flush(long timeoutMillis) {
        if (engine == null) {
            return false;
        }
        try {
            engine.flush(timeoutMillis);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOGGER.error("interrupted while flushing storage database");
            return false;
        } catch (Exception e) {
            LOGGER.error("storage database flush failed: {}", e.toString());
            return false;
        }
    }

    private void stop() {
        stopping = true;
        directItems.stop();
        io.clear();
        if (engine == null) {
            return;
        }
        try {
            engine.flush(30_000L);
        } catch (Exception e) {
            LOGGER.warn("final storage flush did not complete: {}", e.toString());
        }
        engine.close();
    }
}
