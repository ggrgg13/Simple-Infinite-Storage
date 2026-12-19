package com.ggrgg.simpleinfinistorage.runtime.structure;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import com.ggrgg.simpleinfinistorage.block.ExtenderBlock;
import com.ggrgg.simpleinfinistorage.block.MainStorageBlock;
import com.ggrgg.simpleinfinistorage.block.MainStorageBlockEntity;
import com.ggrgg.simpleinfinistorage.registry.ModBlocks;
import com.ggrgg.simpleinfinistorage.storage.RecordId;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Event-invalidated, lazily recomputed structure resolution. Connectivity is face adjacency only
 * and counts only loaded main blocks: zero or two-plus loaded mains invalidate Extenders, one is
 * proxied. No per-tick traversal and no chunk is loaded to make the decision.
 */
public final class StructureService {
    public record ExtenderResolution(boolean valid, BlockPos mainPos, RecordId recordId) {
        public static final ExtenderResolution INVALID = new ExtenderResolution(false, null, null);
    }

    public record Attachment(Status status, BlockPos mainPos, RecordId recordId) {
        public enum Status {
            VALID, UNATTACHED, INVALID
        }

        public static final Attachment UNATTACHED = new Attachment(Status.UNATTACHED, null, null);
        public static final Attachment INVALID = new Attachment(Status.INVALID, null, null);
    }

    private final MinecraftServer server;
    private final Map<ResourceKey<Level>, Map<BlockPos, ExtenderResolution>> cache = new HashMap<>();

    public StructureService(MinecraftServer server) {
        this.server = server;
    }

    public void invalidate(ResourceKey<Level> dimension) {
        cache.remove(dimension);
    }

    public void invalidateAll() {
        cache.clear();
    }

    public ExtenderResolution resolveExtender(ServerLevel level, BlockPos pos) {
        ResourceKey<Level> dimension = level.dimension();
        Map<BlockPos, ExtenderResolution> byPos = cache.computeIfAbsent(dimension, ignored -> new HashMap<>());
        ExtenderResolution cached = byPos.get(pos);
        if (cached != null) {
            return cached;
        }
        return recompute(level, pos, byPos);
    }

    private ExtenderResolution recompute(ServerLevel level, BlockPos start, Map<BlockPos, ExtenderResolution> byPos) {
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        Set<BlockPos> visited = new HashSet<>();
        Set<BlockPos> extenders = new HashSet<>();
        Set<BlockPos> mains = new HashSet<>();
        queue.add(start);
        visited.add(start);
        while (!queue.isEmpty()) {
            BlockPos current = queue.removeFirst();
            if (!level.isLoaded(current)) {
                continue;
            }
            BlockState state = level.getBlockState(current);
            if (state.getBlock() instanceof ExtenderBlock) {
                extenders.add(current);
                for (Direction direction : Direction.values()) {
                    BlockPos next = current.relative(direction);
                    if (!visited.add(next) || !level.isLoaded(next)) {
                        continue;
                    }
                    BlockState nextState = level.getBlockState(next);
                    if (nextState.getBlock() instanceof ExtenderBlock) {
                        queue.add(next);
                    } else if (nextState.getBlock() instanceof MainStorageBlock) {
                        mains.add(next);
                    }
                }
            } else if (state.getBlock() instanceof MainStorageBlock) {
                mains.add(current);
            }
        }
        ExtenderResolution resolution = ExtenderResolution.INVALID;
        if (mains.size() == 1) {
            BlockPos mainPos = mains.iterator().next();
            if (level.getBlockEntity(mainPos) instanceof MainStorageBlockEntity be && be.recordId() != null) {
                resolution = new ExtenderResolution(true, mainPos.immutable(), be.recordId());
            }
        }
        for (BlockPos extender : extenders) {
            byPos.put(extender.immutable(), resolution);
        }
        if (!byPos.containsKey(start)) {
            byPos.put(start.immutable(), resolution);
        }
        return resolution;
    }

    /**
     * Resolves the unique structure an I/O block touches. Extender validity is per component;
     * touching two distinct mains (or any invalid Extender) is ambiguous/inert, never a guess.
     */
    public Attachment resolveAttachment(ServerLevel level, BlockPos ioPos) {
        Map<BlockPos, RecordId> mains = new HashMap<>();
        for (Direction direction : Direction.values()) {
            BlockPos neighbor = ioPos.relative(direction);
            if (!level.isLoaded(neighbor)) {
                continue;
            }
            BlockState state = level.getBlockState(neighbor);
            if (state.getBlock() instanceof MainStorageBlock) {
                if (level.getBlockEntity(neighbor) instanceof MainStorageBlockEntity be && be.recordId() != null) {
                    mains.put(neighbor.immutable(), be.recordId());
                } else {
                    return Attachment.INVALID;
                }
            } else if (state.getBlock() instanceof ExtenderBlock) {
                ExtenderResolution resolution = resolveExtender(level, neighbor);
                if (!resolution.valid()) {
                    return Attachment.INVALID;
                }
                mains.put(resolution.mainPos(), resolution.recordId());
            }
        }
        if (mains.isEmpty()) {
            return Attachment.UNATTACHED;
        }
        if (mains.size() == 1) {
            Map.Entry<BlockPos, RecordId> only = mains.entrySet().iterator().next();
            return new Attachment(Attachment.Status.VALID, only.getKey(), only.getValue());
        }
        return Attachment.INVALID;
    }
}
