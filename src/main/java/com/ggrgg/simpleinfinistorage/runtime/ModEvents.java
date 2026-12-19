package com.ggrgg.simpleinfinistorage.runtime;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;

import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.ChunkDataEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Server lifecycle wiring. All storage state is per running save and disappears with it. */
public final class ModEvents {
    private ModEvents() {
    }

    @SubscribeEvent
    public static void onServerStarting(ServerStartingEvent event) {
        StorageService.start(event.getServer());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        StorageService.stopCurrent();
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        StorageService service = StorageService.current();
        if (service != null && service.available()) {
            service.tick();
        }
    }

    @SubscribeEvent
    public static void onRegisterCommands(net.neoforged.neoforge.event.RegisterCommandsEvent event) {
        ModCommands.register(event.getDispatcher());
    }

    /**
     * Chunk NBT is written just after this event. Flushing pending record creations here guarantees
     * a chunk never reaches disk naming a record id that was never committed, even when a crash
     * follows immediately.
     */
    @SubscribeEvent
    public static void onChunkDataSave(ChunkDataEvent.Save event) {
        if (event.getLevel() instanceof ServerLevel) {
            StorageService service = StorageService.current();
            if (service != null && service.available()) {
                service.flushIfPending();
            }
        }
    }

    @SubscribeEvent
    public static void onLevelSave(LevelEvent.Save event) {
        if (event.getLevel() instanceof ServerLevel) {
            StorageService service = StorageService.current();
            if (service != null && service.available()) {
                service.flushIfPending();
            }
        }
    }

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level) {
            StorageService service = StorageService.current();
            if (service != null) {
                service.structures().invalidate(level.dimension());
            }
        }
    }

    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            StorageService service = StorageService.current();
            if (service != null) {
                service.structures().invalidate(level.dimension());
            }
        }
    }

    @SubscribeEvent
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            StorageService service = StorageService.current();
            if (service != null) {
                service.structures().invalidate(level.dimension());
            }
        }
    }

    @SubscribeEvent
    public static void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            StorageService service = StorageService.current();
            if (service != null) {
                service.structures().invalidate(level.dimension());
            }
        }
    }
}
