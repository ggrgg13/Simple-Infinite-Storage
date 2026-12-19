package com.ggrgg.simpleinfinistorage.io;

import java.util.IdentityHashMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.ggrgg.simpleinfinistorage.config.ModConfig;
import com.ggrgg.simpleinfinistorage.item.ItemKeyCodec;
import com.ggrgg.simpleinfinistorage.runtime.StorageService;
import com.ggrgg.simpleinfinistorage.runtime.structure.StructureService;
import com.ggrgg.simpleinfinistorage.storage.AmountResult;
import com.ggrgg.simpleinfinistorage.storage.CanonicalKey;
import com.ggrgg.simpleinfinistorage.storage.IoPortSettings;
import com.ggrgg.simpleinfinistorage.storage.OperationStatus;
import com.ggrgg.simpleinfinistorage.storage.PortId;
import com.ggrgg.simpleinfinistorage.storage.RecordId;
import com.ggrgg.simpleinfinistorage.storage.SelectorNode;
import com.ggrgg.simpleinfinistorage.storage.StorageEngine;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.network.PacketDistributor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Owns loaded I/O blocks. Input is an unconditional insert-only acceptance under a per-tick
 * allowance; output is our own bounded active loop. Neither path exposes stored types to other
 * mods. Only loaded, validly attached ports do work; idle ports do no inventory work.
 */
public final class IoService implements StorageService.ServerTicker {
    private static final Logger LOGGER = LoggerFactory.getLogger("SimpleInfiniteStorage/IO");
    public static final int MAX_SCAN_PER_TICK = 256;
    public static final int MAX_TARGET_OFFERS_PER_TICK = 16;
    private static final int MAX_TARGET_SLOTS = 256;

    private final StorageService service;
    private final MinecraftServer server;
    private final Map<IoBlockEntity, IoRuntime> runtimes = new IdentityHashMap<>();
    private final Map<UUID, IoUiSession> settingsSessions = new HashMap<>();
    private long currentTick;

    private record IoUiSession(long sessionId, String dimension, BlockPos pos) {
    }

    public IoService(StorageService service) {
        this.service = service;
        this.server = service.server();
    }

    public IoRuntime runtimeFor(IoBlockEntity entity) {
        return runtimes.computeIfAbsent(entity, IoRuntime::new);
    }

    public void register(IoBlockEntity entity) {
        runtimeFor(entity);
    }

    public void clear() {
        runtimes.clear();
        settingsSessions.clear();
    }

    /** Resolves the settings of a port row for the settings UI. */
    public IoPortSettings settingsForUi(IoBlockEntity entity) {
        IoRuntime runtime = runtimeFor(entity);
        return runtime.settings.copy();
    }

    public void updateSettings(IoBlockEntity entity, IoPortSettings settings) {
        if (server.isSameThread() && !entity.isRemoved()) {
            runtimeFor(entity).applySettings(settings);
        }
    }

    /** Opens the settings editor for the I/O block at {@code pos}. */
    public void openSettings(net.minecraft.server.level.ServerPlayer player,
                             net.minecraft.server.level.ServerLevel level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof IoBlockEntity entity) {
            // Filled by the I/O settings protocol below; kept as one validated entry point.
            openSettingsSession(player, level, entity);
        }
    }

    private void openSettingsSession(net.minecraft.server.level.ServerPlayer player,
                                     net.minecraft.server.level.ServerLevel level, IoBlockEntity entity) {
        IoRuntime runtime = runtimeFor(entity);
        Runnable open = () -> {
            ServerPlayer online = server.getPlayerList().getPlayer(player.getUUID());
            if (online == null || entity.isRemoved()) {
                return;
            }
            long sessionId = java.util.concurrent.ThreadLocalRandom.current().nextLong();
            settingsSessions.put(player.getUUID(), new IoUiSession(sessionId, level.dimension().location().toString(),
                    entity.getBlockPos().immutable()));
            PacketDistributor.sendToPlayer(online, new com.ggrgg.simpleinfinistorage.network.IoPayloads.Open(sessionId,
                    runtime.settings.toJson()));
        };
        if (runtime.settingsLoaded) {
            open.run();
        } else {
            runtime.loadWaiters.add(open);
            runtime.scheduleLoad();
        }
    }

    public void handleSettingsSave(ServerPlayer player, com.ggrgg.simpleinfinistorage.network.IoPayloads.Save payload) {
        IoUiSession session = settingsSessions.get(player.getUUID());
        if (session == null || session.sessionId() != payload.sessionId()) {
            return;
        }
        ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.parse(session.dimension())));
        if (level == null || !level.isLoaded(session.pos())
                || !(level.getBlockEntity(session.pos()) instanceof IoBlockEntity entity)) {
            settingsSessions.remove(player.getUUID());
            PacketDistributor.sendToPlayer(player, new com.ggrgg.simpleinfinistorage.network.IoPayloads.Notice(
                    payload.sessionId(), false, "io.notice.invalid"));
            return;
        }
        try {
            IoPortSettings parsed = IoPortSettings.fromJson(payload.settingsJson());
            if (parsed.inputSpeed < -1L || parsed.outputSpeed < -1L) {
                throw new IllegalArgumentException("speed must be -1 or non-negative");
            }
            updateSettings(entity, parsed);
            PacketDistributor.sendToPlayer(player, new com.ggrgg.simpleinfinistorage.network.IoPayloads.Notice(
                    payload.sessionId(), true, "io.notice.saved"));
        } catch (RuntimeException e) {
            LOGGER.warn("rejected I/O settings from {}: {}", player.getGameProfile().getName(), e.getMessage());
            PacketDistributor.sendToPlayer(player, new com.ggrgg.simpleinfinistorage.network.IoPayloads.Notice(
                    payload.sessionId(), false, "io.notice.invalid"));
        }
    }

    public void handleSettingsClose(ServerPlayer player, long sessionId) {
        IoUiSession session = settingsSessions.get(player.getUUID());
        if (session != null && session.sessionId() == sessionId) {
            settingsSessions.remove(player.getUUID());
        }
    }

    @Override
    public void tick(StorageService ignored) {
        currentTick++;
        if (!settingsSessions.isEmpty()) {
            settingsSessions.entrySet().removeIf(entry -> {
                ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
                return player == null || player.hasDisconnected();
            });
        }
        if (runtimes.isEmpty()) {
            return;
        }
        var iterator = runtimes.entrySet().iterator();
        while (iterator.hasNext()) {
            IoRuntime runtime = iterator.next().getValue();
            if (runtime.entity.isRemoved()) {
                iterator.remove();
                continue;
            }
            try {
                runtime.tick();
            } catch (RuntimeException e) {
                LOGGER.error("I/O port {} tick failed: {}", runtime.portId, e.toString());
                runtime.backoffTicks = 20;
            }
        }
    }

    private static long effectiveLimit(long portSpeed, long configMax) {
        if (configMax >= 0L) {
            return portSpeed < 0L ? configMax : Math.min(portSpeed, configMax);
        }
        return portSpeed < 0L ? -1L : portSpeed;
    }

    /** Per-block volatile state. Rate allowances and cursors are intentionally not persisted. */
    public final class IoRuntime {
        final IoBlockEntity entity;
        final PortId portId;
        IoPortSettings settings = new IoPortSettings();
        boolean settingsLoaded;
        boolean loadInFlight;
        int loadCooldown;
        boolean loadFailureLogged;
        boolean invalidSettingsLogged;
        long allowanceTick = Long.MIN_VALUE;
        long inputRemaining;
        long outputRemaining;
        int scanIndex;
        int backoffTicks;
        int failures;
        final List<Runnable> loadWaiters = new ArrayList<>();

        IoRuntime(IoBlockEntity entity) {
            this.entity = entity;
            this.portId = entity.portId();
        }

        void unregister() {
            runtimes.remove(entity);
        }

        void applySettings(IoPortSettings updated) {
            this.settings = updated.copy();
            this.settingsLoaded = true;
            this.backoffTicks = 0;
            this.failures = 0;
            this.allowanceTick = Long.MIN_VALUE;
            StorageEngine engine = service.engine();
            if (engine != null && !engine.savePort(portId, settings.toJson())) {
                LOGGER.warn("could not queue port settings for {}", portId);
            }
        }

        void tick() {
            if (!settingsLoaded) {
                scheduleLoad();
                return;
            }
            if (!settings.outputEnabled || settings.selector == null) {
                return;
            }
            if (backoffTicks > 0) {
                backoffTicks--;
                return;
            }
            tickOutput();
        }

        private void scheduleLoad() {
            if (loadInFlight || loadCooldown > 0) {
                if (loadCooldown > 0) {
                    loadCooldown--;
                }
                return;
            }
            StorageEngine engine = service.engine();
            if (engine == null) {
                return;
            }
            loadInFlight = true;
            engine.loadPort(portId).whenComplete((loaded, error) -> service.postToServer(() -> {
                loadInFlight = false;
                if (entity.isRemoved()) {
                    return;
                }
                if (error != null) {
                    loadCooldown = 20;
                    if (!loadFailureLogged) {
                        loadFailureLogged = true;
                        LOGGER.warn("could not load I/O port {} settings; retrying quietly: {}", portId, error.toString());
                    } else {
                        LOGGER.debug("I/O port {} settings load retry failed: {}", portId, error.toString());
                    }
                    return;
                }
                if (loaded.isPresent()) {
                    try {
                        settings = IoPortSettings.fromJson(loaded.get());
                    } catch (RuntimeException e) {
                        if (!invalidSettingsLogged) {
                            invalidSettingsLogged = true;
                            LOGGER.error("I/O port {} settings are invalid; port is inert until corrected: {}", portId,
                                    e.getMessage());
                        }
                        loadCooldown = 100;
                        return;
                    }
                } else {
                    settings = new IoPortSettings();
                    if (!engine.savePort(portId, settings.toJson())) {
                        loadCooldown = 20;
                        return;
                    }
                }
                settingsLoaded = true;
                loadFailureLogged = false;
                invalidSettingsLogged = false;
                List<Runnable> waiters = new ArrayList<>(loadWaiters);
                loadWaiters.clear();
                for (Runnable waiter : waiters) {
                    try {
                        waiter.run();
                    } catch (RuntimeException e) {
                        LOGGER.warn("I/O settings open callback failed: {}", e.toString());
                    }
                }
            }));
        }

        private void ensureAllowance() {
            if (allowanceTick == currentTick) {
                return;
            }
            allowanceTick = currentTick;
            long inputCap = effectiveLimit(settings.inputSpeed, ModConfig.MAX_INPUT_SPEED.get());
            long outputCap = effectiveLimit(settings.outputSpeed, ModConfig.MAX_OUTPUT_SPEED.get());
            inputRemaining = inputCap < 0L ? Long.MAX_VALUE : inputCap;
            outputRemaining = outputCap < 0L ? Long.MAX_VALUE : outputCap;
        }

        /** Called by the insert-only capability. Returns only the unaccepted remainder stack. */
        public ItemStack acceptInput(ItemStack offered, boolean simulate) {
            if (offered == null || offered.isEmpty() || !server.isSameThread()) {
                return offered;
            }
            if (!settingsLoaded) {
                scheduleLoad();
                return offered;
            }
            if (!settings.inputEnabled) {
                return offered;
            }
            StorageEngine engine = service.engine();
            if (engine == null || !(entity.getLevel() instanceof ServerLevel level)) {
                return offered;
            }
            StructureService.Attachment attachment = service.structures().resolveAttachment(level, entity.getBlockPos());
            if (attachment.status() != StructureService.Attachment.Status.VALID) {
                return offered;
            }
            RecordId recordId = attachment.recordId();
            if (engine.stateOf(recordId) != StorageEngine.State.READY
                    && engine.loadRecord(recordId) != StorageEngine.State.READY) {
                return offered;
            }
            ensureAllowance();
            long allowance = inputRemaining;
            if (allowance <= 0L) {
                return offered;
            }
            int requested = (int) Math.min(offered.getCount(), allowance);
            CanonicalKey key;
            try {
                key = ItemKeyCodec.encode(offered, server.registryAccess());
            } catch (RuntimeException e) {
                LOGGER.warn("could not encode offered stack for input: {}", e.toString());
                return offered;
            }
            AmountResult result = simulate ? engine.simulateInsert(recordId, key, requested)
                    : engine.insert(recordId, key, requested);
            if (!result.ok() || result.accepted() <= 0L) {
                return offered;
            }
            long accepted = Math.min(requested, result.accepted());
            if (!simulate) {
                if (inputRemaining != Long.MAX_VALUE) {
                    inputRemaining -= accepted;
                }
            }
            int remainder = offered.getCount() - (int) accepted;
            return remainder <= 0 ? ItemStack.EMPTY : offered.copyWithCount(remainder);
        }

        private StructureService.Attachment attachment() {
            if (entity.getLevel() instanceof ServerLevel level) {
                return service.structures().resolveAttachment(level, entity.getBlockPos());
            }
            return StructureService.Attachment.UNATTACHED;
        }

        private void tickOutput() {
            StorageEngine engine = service.engine();
            if (engine == null || !(entity.getLevel() instanceof ServerLevel level)) {
                return;
            }
            StructureService.Attachment attachment = service.structures().resolveAttachment(level, entity.getBlockPos());
            if (attachment.status() != StructureService.Attachment.Status.VALID) {
                return;
            }
            RecordId recordId = attachment.recordId();
            if (engine.stateOf(recordId) != StorageEngine.State.READY) {
                engine.loadRecord(recordId);
                return;
            }
            ensureAllowance();
            if (outputRemaining <= 0L) {
                return;
            }
            Direction direction = Direction.byName(settings.targetFace);
            if (direction == null) {
                return;
            }
            BlockPos targetPos = entity.getBlockPos().relative(direction);
            IItemHandler target = level.getCapability(Capabilities.ItemHandler.BLOCK, targetPos, direction.getOpposite());
            SelectorNode selector = settings.selector;
            GameSelectorContext context = new GameSelectorContext();
            int typeCount = engine.typeCount(recordId);
            if (typeCount <= 0) {
                return;
            }
            boolean exact = selector.kind() == SelectorNode.Kind.TYPE;
            long deliveredThisTick = 0L;
            int offers = 0;
            int scanned = 0;
            boolean refused = false;
            while (offers < MAX_TARGET_OFFERS_PER_TICK && outputRemaining > 0L) {
                StorageEngine.TypeView candidate = null;
                if (exact) {
                    candidate = engine.typeView(recordId, selector.exactKeyId());
                    if (candidate == null || candidate.amount() <= 0L) {
                        break;
                    }
                } else {
                    while (scanned < MAX_SCAN_PER_TICK) {
                        if (scanIndex >= typeCount) {
                            scanIndex = 0;
                        }
                        int index = scanIndex++;
                        scanned++;
                        StorageEngine.TypeView view = engine.typeAt(recordId, index);
                        if (view != null && engine.matchesSelector(recordId, view.keyId(), selector, context)) {
                            candidate = view;
                            break;
                        }
                    }
                    if (candidate == null) {
                        break;
                    }
                }
                byte[] bytes = engine.cachedKey(candidate.keyId());
                if (bytes == null) {
                    engine.prefetchKey(candidate.keyId());
                    if (exact) {
                        break;
                    }
                    continue;
                }
                Optional<ItemStack> decoded = ItemKeyCodec.decode(bytes, server.registryAccess());
                if (decoded.isEmpty()) {
                    // Opaque unresolvable keys are preserved, never materialised or deleted.
                    if (exact) {
                        break;
                    }
                    continue;
                }
                ItemStack unit = decoded.get();
                unit.setCount(1);
                long availableUnits = Math.min(candidate.amount(), outputRemaining);
                int offerCount = (int) Math.min(unit.getMaxStackSize(), availableUnits);
                if (offerCount <= 0) {
                    break;
                }
                if (target == null) {
                    refused = true;
                    break;
                }
                ItemStack offer = unit.copyWithCount(offerCount);
                offers++;
                int simulated = simulatedInsertion(target, offer);
                if (simulated <= 0) {
                    refused = true;
                    if (exact) {
                        break;
                    }
                    continue;
                }
                CanonicalKey key = new CanonicalKey(bytes, candidate.itemId());
                AmountResult extracted = engine.extract(recordId, key, simulated, false);
                if (!extracted.ok() || extracted.amount() <= 0L) {
                    break;
                }
                int toInsert = (int) Math.min(offerCount, extracted.amount());
                ItemStack remainder = insertReally(target, unit.copyWithCount(toInsert));
                int remainderCount = remainder.isEmpty() ? 0 : remainder.getCount();
                long delivered = toInsert - remainderCount;
                if (remainderCount > 0) {
                    AmountResult refund = engine.insert(recordId, key, remainderCount);
                    if (!refund.ok() || refund.accepted() != remainderCount) {
                        LOGGER.error("record {} could not refund {} undelivered units after target partial insert",
                                recordId, remainderCount);
                    }
                }
                if (delivered > 0) {
                    deliveredThisTick += delivered;
                    if (outputRemaining != Long.MAX_VALUE) {
                        outputRemaining -= delivered;
                    }
                    failures = 0;
                } else {
                    refused = true;
                    if (exact) {
                        break;
                    }
                }
            }
            if (deliveredThisTick == 0L) {
                failures++;
                if (failures >= 3) {
                    backoffTicks = Math.min(200, 1 << Math.min(failures - 3, 7));
                }
            } else {
                failures = 0;
            }
        }

        private int simulatedInsertion(IItemHandler target, ItemStack offer) {
            ItemStack remaining = offer.copy();
            int slots = Math.min(target.getSlots(), MAX_TARGET_SLOTS);
            for (int i = 0; i < slots && !remaining.isEmpty(); i++) {
                remaining = target.insertItem(i, remaining, true);
            }
            return offer.getCount() - (remaining == null || remaining.isEmpty() ? 0 : remaining.getCount());
        }

        private ItemStack insertReally(IItemHandler target, ItemStack offer) {
            ItemStack remaining = offer.copy();
            try {
                int slots = Math.min(target.getSlots(), MAX_TARGET_SLOTS);
                for (int i = 0; i < slots && !remaining.isEmpty(); i++) {
                    remaining = target.insertItem(i, remaining, false);
                    if (remaining == null) {
                        remaining = ItemStack.EMPTY;
                    }
                }
            } catch (RuntimeException e) {
                // A misbehaving target must not eat items: treat the uninserted offer as remainder.
                LOGGER.warn("output target threw during insertion; remainder will be returned to storage: {}",
                        e.toString());
            }
            return remaining;
        }
    }
}
