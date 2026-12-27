package com.ggrgg.simpleinfinistorage.io;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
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
import com.ggrgg.simpleinfinistorage.storage.OutputClassification;
import com.ggrgg.simpleinfinistorage.storage.PortId;
import com.ggrgg.simpleinfinistorage.storage.RecordId;
import com.ggrgg.simpleinfinistorage.storage.StorageEngine;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.network.PacketDistributor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Owns loaded I/O blocks. Each of the six faces is an independent endpoint: enabled faces accept
 * external inserts passively with no item-rate allowance, and enabled output faces each run our
 * own fair, bounded push loop using their own classification. The port itself remains insert-only
 * and independent of the distinct-type limit that gates the main block's direct inventory.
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
    private final ArrayDeque<PendingRefund> pendingRefunds = new ArrayDeque<>();
    private long currentTick;

    private record IoUiSession(long sessionId, String dimension, BlockPos pos) {
    }

    private record DirectCandidate(CanonicalKey key, ItemStack unit) {
    }

    private record PendingRefund(RecordId recordId, CanonicalKey key, long amount) {
    }

    record InsertionOutcome(int accepted, int remainder) {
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
        pendingRefunds.clear();
    }

    /**
     * Retries undelivered output remainders in FIFO order. A remainder is queued only when the
     * engine temporarily refuses the refund (for example backpressure right after extraction);
     * while any refund is pending, output pauses so the queue cannot grow without bound. Input,
     * terminal and other records are unaffected. Volatile by design: clean shutdown drains the
     * engine queue, and hard process interruption is outside the conservation guarantee.
     */
    private boolean drainPendingRefunds() {
        if (pendingRefunds.isEmpty()) {
            return true;
        }
        StorageEngine engine = service.engine();
        if (engine == null) {
            return false;
        }
        while (!pendingRefunds.isEmpty()) {
            PendingRefund pending = pendingRefunds.peekFirst();
            AmountResult result = engine.insert(pending.recordId(), pending.key(), pending.amount());
            if (!result.ok() || result.accepted() <= 0L) {
                return false;
            }
            long remaining = pending.amount() - Math.min(pending.amount(), result.accepted());
            if (remaining <= 0L) {
                pendingRefunds.removeFirst();
            } else {
                pendingRefunds.removeFirst();
                pendingRefunds.addFirst(new PendingRefund(pending.recordId(), pending.key(), remaining));
                return false;
            }
        }
        return true;
    }

    private void queuePendingRefund(RecordId recordId, CanonicalKey key, long amount) {
        pendingRefunds.addLast(new PendingRefund(recordId, key, amount));
        LOGGER.error("record {} queued {} undelivered units of {} for retry after the engine refused a refund",
                recordId, amount, key.itemId());
    }

    public IoPortSettings settingsForUi(IoBlockEntity entity) {
        return runtimeFor(entity).settings.copy();
    }

    public void updateSettings(IoBlockEntity entity, IoPortSettings settings) {
        if (server.isSameThread() && !entity.isRemoved()) {
            runtimeFor(entity).applySettings(settings);
        }
    }

    public void openSettings(ServerPlayer player, ServerLevel level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof IoBlockEntity entity) {
            openSettingsSession(player, level, entity);
        }
    }

    private void openSettingsSession(ServerPlayer player, ServerLevel level, IoBlockEntity entity) {
        IoRuntime runtime = runtimeFor(entity);
        Runnable open = () -> {
            ServerPlayer online = server.getPlayerList().getPlayer(player.getUUID());
            if (online == null || entity.isRemoved()) {
                return;
            }
            long sessionId = java.util.concurrent.ThreadLocalRandom.current().nextLong();
            settingsSessions.put(player.getUUID(), new IoUiSession(sessionId, level.dimension().location().toString(),
                    entity.getBlockPos().immutable()));
            String settingsJson = runtime.settings.toJson();
            online.openMenu(new MenuProvider() {
                @Override
                public Component getDisplayName() {
                    return Component.translatable("screen.simple_infinite_storage.io_settings");
                }

                @Override
                public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player ignored) {
                    return new IoMenu(containerId, inventory, sessionId, settingsJson);
                }
            }, buffer -> IoMenu.writeExtraData(buffer, sessionId, settingsJson));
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
            if (parsed.outputSpeed < -1L) {
                throw new IllegalArgumentException("output speed must be -1 or non-negative");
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
        // Pending refunds live on the service, not a block runtime, so breaking the port does
        // not discard already-extracted items waiting for engine queue capacity.
        boolean refundsClear = drainPendingRefunds();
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
                runtime.tick(refundsClear);
            } catch (RuntimeException e) {
                LOGGER.error("I/O port {} tick failed: {}", runtime.portId, e.toString());
                runtime.backoffTicks = 20;
            }
        }
    }

    /**
     * Test hook for deterministic manual runtime ticks: calling {@link IoRuntime#tick()} directly
     * bypasses the server ticker, so tests modelling elapsed server ticks advance this clock too.
     */
    void advanceManualTickClock(long ticks) {
        currentTick += ticks;
    }

    private static long effectiveOutputLimit(long portSpeed, long configMax) {
        if (configMax >= 0L) {
            return portSpeed < 0L ? configMax : Math.min(portSpeed, configMax);
        }
        return portSpeed < 0L ? -1L : portSpeed;
    }

    /** Per-block volatile state. Allowances and cursors are intentionally not persisted. */
    public final class IoRuntime {
        final IoBlockEntity entity;
        final PortId portId;
        IoPortSettings settings = new IoPortSettings();
        boolean settingsLoaded;
        boolean loadInFlight;
        int loadCooldown;
        boolean loadFailureLogged;
        boolean invalidSettingsLogged;
        int backoffTicks;
        int failures;
        long outputCooldownTicks;
        final EnumMap<Direction, FaceRuntime> faceStates = new EnumMap<>(Direction.class);
        final List<Runnable> loadWaiters = new ArrayList<>();

        IoRuntime(IoBlockEntity entity) {
            this.entity = entity;
            this.portId = entity.portId();
            resetFaceStates();
        }

        private void resetFaceStates() {
            faceStates.clear();
            for (Direction direction : Direction.values()) {
                faceStates.put(direction, new FaceRuntime());
            }
        }

        void unregister() {
            runtimes.remove(entity);
        }

        void applySettings(IoPortSettings updated) {
            this.settings = updated.copy();
            this.settingsLoaded = true;
            this.backoffTicks = 0;
            this.failures = 0;
            this.outputCooldownTicks = 0L;
            resetFaceStates();
            StorageEngine engine = service.engine();
            if (engine != null && !engine.savePort(portId, settings.toJson())) {
                LOGGER.warn("could not queue port settings for {}", portId);
            }
        }

        /** Test/manual entry point: drains the shared refund queue before advancing. */
        void tick() {
            tick(drainPendingRefunds());
        }

        private void tick(boolean refundsClear) {
            if (!settingsLoaded) {
                scheduleLoad();
                return;
            }
            if (!refundsClear || !pendingRefunds.isEmpty()) {
                // Extracted remainder is waiting to return to the engine; do not create more.
                return;
            }
            if (backoffTicks > 0) {
                backoffTicks--;
                return;
            }
            boolean powered = redstonePowered();
            if (outputCooldownTicks > 0L) {
                // Frequency spaces completed output passes. Backoff still elapses every server
                // tick; only the next output opportunity waits for the cooldown to reach zero.
                outputCooldownTicks--;
                for (FaceRuntime state : faceStates.values()) {
                    if (state.backoffTicks > 0) {
                        state.backoffTicks--;
                    }
                }
                return;
            }
            boolean attemptedOutput = false;
            for (Direction direction : Direction.values()) {
                IoPortSettings.FaceSettings face = settings.face(direction.getName());
                if (!settings.redstoneMode.effectiveFaceEnabled(face.enabled, powered)
                        || !face.outputEnabled) {
                    continue;
                }
                FaceRuntime state = faceStates.get(direction);
                if (state.backoffTicks > 0) {
                    state.backoffTicks--;
                    continue;
                }
                attemptedOutput = true;
                tickOutput(direction, face, state);
            }
            if (attemptedOutput) {
                outputCooldownTicks = Math.max(0L, settings.outputFrequencyTicks - 1L);
            }
        }

        /** True when any neighbouring block currently supplies redstone power to the port. */
        private boolean redstonePowered() {
            return entity.getLevel() instanceof ServerLevel level
                    && level.hasNeighborSignal(entity.getBlockPos());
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
                boolean needsSave = loaded.isEmpty();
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
                }
                resetFaceStates();
                settingsLoaded = true;
                if (needsSave && !engine.savePort(portId, settings.toJson())) {
                    settingsLoaded = false;
                    loadCooldown = 20;
                    return;
                }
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

        /**
         * Called by a face's insert-only capability. No allowance is consumed: passive input has
         * no speed limit, and engine overflow/readiness checks decide the accepted remainder.
         */
        public ItemStack acceptInput(Direction faceDirection, ItemStack offered, boolean simulate) {
            if (offered == null || offered.isEmpty() || faceDirection == null || !server.isSameThread()) {
                return offered;
            }
            if (!settingsLoaded) {
                scheduleLoad();
                return offered;
            }
            IoPortSettings.FaceSettings face = settings.face(faceDirection.getName());
            if (!settings.redstoneMode.effectiveFaceEnabled(face.enabled, redstonePowered())
                    || !face.inputEnabled) {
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
            int requested = offered.getCount();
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
            int accepted = (int) Math.min(requested, result.accepted());
            int remainder = requested - accepted;
            return remainder <= 0 ? ItemStack.EMPTY : offered.copyWithCount(remainder);
        }

        private void ensureOutputAllowance(FaceRuntime state) {
            if (state.allowanceTick == currentTick) {
                return;
            }
            state.allowanceTick = currentTick;
            long cap = effectiveOutputLimit(settings.outputSpeed, ModConfig.MAX_OUTPUT_SPEED.get());
            state.outputRemaining = cap < 0L ? Long.MAX_VALUE : cap;
        }

        private void tickOutput(Direction direction, IoPortSettings.FaceSettings face, FaceRuntime state) {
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
            ensureOutputAllowance(state);
            if (state.outputRemaining <= 0L) {
                return;
            }
            OutputClassification classification = face.filter;
            classification.query();
            int typeCount = engine.typeCount(recordId);
            if (typeCount <= 0) {
                return;
            }
            boolean legacyExact = classification.legacyKeyId != null;
            Optional<List<ItemStack>> exactWhitelist = legacyExact
                    ? Optional.empty() : classification.directWhitelistStacks();
            boolean direct = legacyExact || exactWhitelist.isPresent();
            List<DirectCandidate> directPlan = direct
                    ? resolveDirectCandidates(engine, recordId, classification, exactWhitelist) : List.of();
            BlockPos targetPos = entity.getBlockPos().relative(direction);
            IItemHandler target = level.getCapability(Capabilities.ItemHandler.BLOCK, targetPos, direction.getOpposite());
            long deliveredThisTick = 0L;
            int offers = 0;
            int scanned = 0;
            boolean refused = false;
            while (offers < MAX_TARGET_OFFERS_PER_TICK && state.outputRemaining > 0L) {
                CanonicalKey candidateKey = null;
                ItemStack unit = null;
                long candidateAmount = 0L;
                if (direct) {
                    int candidateCount = directPlan.size();
                    for (int examined = 0; examined < candidateCount; examined++) {
                        if (state.directIndex >= candidateCount) {
                            state.directIndex = 0;
                        }
                        DirectCandidate candidate = directPlan.get(state.directIndex++);
                        // getAmount is an exact-key lookup. It never enumerates stored types and
                        // returns NOT_READY after scheduling a prefetch for a cold resident key.
                        AmountResult available = engine.getAmount(recordId, candidate.key());
                        if (!available.ok() || available.amount() <= 0L) {
                            continue;
                        }
                        candidateKey = candidate.key();
                        unit = candidate.unit();
                        candidateAmount = available.amount();
                        break;
                    }
                    if (candidateKey == null) {
                        break;
                    }
                } else {
                    while (scanned < MAX_SCAN_PER_TICK) {
                        if (state.scanIndex >= typeCount) {
                            state.scanIndex = 0;
                        }
                        int index = state.scanIndex++;
                        scanned++;
                        StorageEngine.TypeView view = engine.typeAt(recordId, index);
                        if (view == null) {
                            continue;
                        }
                        byte[] bytes = engine.cachedKey(view.keyId());
                        if (bytes == null) {
                            engine.prefetchKey(view.keyId());
                            continue;
                        }
                        Optional<ItemStack> decoded = ItemKeyCodec.decode(bytes, server.registryAccess());
                        if (decoded.isEmpty()) {
                            // Opaque unresolvable keys are preserved, never materialised or deleted.
                            continue;
                        }
                        ItemStack decodedUnit = decoded.get();
                        decodedUnit.setCount(1);
                        if (!classification.matches(decodedUnit, view.keyId())) {
                            continue;
                        }
                        candidateKey = new CanonicalKey(bytes, view.itemId());
                        candidateAmount = view.amount();
                        unit = decodedUnit;
                        break;
                    }
                    if (candidateKey == null) {
                        break;
                    }
                }
                long availableUnits = Math.min(candidateAmount, state.outputRemaining);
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
                    continue;
                }
                // Record the target's before-state before any storage mutation so an exception
                // thrown after a partial foreign insert can be reconciled without guessing.
                long targetBaseline;
                try {
                    targetBaseline = countTargetIdentity(target, unit);
                } catch (RuntimeException e) {
                    LOGGER.warn("output target inventory could not be inspected; no items were extracted: {}",
                            e.toString());
                    refused = true;
                    break;
                }
                AmountResult extracted = engine.extract(recordId, candidateKey, simulated, false);
                if (!extracted.ok() || extracted.amount() <= 0L) {
                    break;
                }
                int toInsert = (int) Math.min(offerCount, extracted.amount());
                InsertionOutcome outcome = insertReally(target, unit, toInsert, targetBaseline);
                int remainderCount = outcome.remainder();
                long delivered = outcome.accepted();
                boolean refundPending = false;
                if (remainderCount > 0) {
                    AmountResult refund = engine.insert(recordId, candidateKey, remainderCount);
                    long refunded = refund.ok() ? Math.max(0L, Math.min(remainderCount, refund.accepted())) : 0L;
                    long stillHeld = remainderCount - refunded;
                    if (stillHeld > 0L) {
                        queuePendingRefund(recordId, candidateKey, stillHeld);
                        refundPending = true;
                    }
                }
                if (delivered > 0) {
                    deliveredThisTick += delivered;
                    if (state.outputRemaining != Long.MAX_VALUE) {
                        state.outputRemaining -= delivered;
                    }
                    state.failures = 0;
                } else {
                    refused = true;
                }
                if (refundPending) {
                    // Do not extract more while a remainder from this pass is still owed back.
                    break;
                }
            }
            if (deliveredThisTick == 0L) {
                state.failures++;
                if (state.failures >= 3) {
                    state.backoffTicks = Math.min(200, 1 << Math.min(state.failures - 3, 7));
                }
            } else {
                state.failures = 0;
            }
            if (refused && deliveredThisTick == 0L) {
                LOGGER.debug("I/O port {} face {} found no acceptable target slot this pass", portId, direction);
            }
        }

        private List<DirectCandidate> resolveDirectCandidates(StorageEngine engine, RecordId recordId,
                                                               OutputClassification classification,
                                                               Optional<List<ItemStack>> exactWhitelist) {
            if (classification.legacyKeyId != null) {
                long keyId = classification.legacyKeyId;
                StorageEngine.TypeView view = engine.typeView(recordId, keyId);
                if (view == null || view.amount() <= 0L) {
                    return List.of();
                }
                byte[] bytes = engine.cachedKey(keyId);
                if (bytes == null) {
                    engine.prefetchKey(keyId);
                    return List.of();
                }
                Optional<ItemStack> decoded = ItemKeyCodec.decode(bytes, server.registryAccess());
                if (decoded.isEmpty()) {
                    return List.of();
                }
                ItemStack unit = decoded.get();
                unit.setCount(1);
                return List.of(new DirectCandidate(new CanonicalKey(bytes, view.itemId()), unit));
            }
            if (exactWhitelist.isEmpty()) {
                return List.of();
            }
            // Ghost stacks are canonical item identities with count excluded. Encoding them
            // once per tick yields exact keys only; no directory cursor or key enumeration.
            Map<CanonicalKey, ItemStack> unique = new LinkedHashMap<>();
            for (ItemStack ghost : exactWhitelist.get()) {
                ItemStack unit = ghost.copyWithCount(1);
                CanonicalKey key = ItemKeyCodec.encode(unit, server.registryAccess());
                if (classification.matches(unit, 0L)) {
                    unique.putIfAbsent(key, unit);
                }
            }
            if (unique.isEmpty()) {
                return List.of();
            }
            List<DirectCandidate> result = new ArrayList<>(unique.size());
            for (Map.Entry<CanonicalKey, ItemStack> entry : unique.entrySet()) {
                result.add(new DirectCandidate(entry.getKey(), entry.getValue()));
            }
            return result;
        }

        static int simulatedInsertion(IItemHandler target, ItemStack offer) {
            try {
                ItemStack remaining = offer.copy();
                int slots = Math.min(target.getSlots(), MAX_TARGET_SLOTS);
                for (int i = 0; i < slots && !remaining.isEmpty(); i++) {
                    remaining = target.insertItem(i, remaining, true);
                    if (remaining == null) {
                        remaining = ItemStack.EMPTY;
                    }
                }
                int remainder = remaining.isEmpty() ? 0 : remaining.getCount();
                return offer.getCount() - Math.max(0, Math.min(offer.getCount(), remainder));
            } catch (RuntimeException e) {
                LOGGER.warn("output target threw during insertion simulation; no items were extracted: {}",
                        e.toString());
                return 0;
            }
        }

        static long countTargetIdentity(IItemHandler target, ItemStack unit) {
            long total = 0L;
            int slots = Math.min(target.getSlots(), MAX_TARGET_SLOTS);
            for (int i = 0; i < slots; i++) {
                ItemStack stack = target.getStackInSlot(i);
                if (stack != null && !stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, unit)) {
                    total += stack.getCount();
                }
            }
            return total;
        }

        static int reconcileAccepted(IItemHandler target, ItemStack unit, int offered, long baseline) {
            try {
                long after = countTargetIdentity(target, unit);
                long delta = Math.max(0L, after - baseline);
                return (int) Math.min(offered, delta);
            } catch (RuntimeException e) {
                // A handler that both mutates and throws before exposing its slots is outside the
                // IItemHandler contract; no local state can prove how many items it kept. Treat
                // the whole offer as delivered (never duplicate it back into storage) and make
                // the anomaly observable.
                LOGGER.error("output target threw and could not be reconciled; treating all {} offered units as delivered: {}",
                        offered, e.toString());
                return offered;
            }
        }

        static boolean validRemainder(ItemStack remainder, ItemStack unit, int offered) {
            if (remainder.isEmpty()) {
                return true;
            }
            int count = remainder.getCount();
            return count > 0 && count <= offered && ItemStack.isSameItemSameComponents(remainder, unit);
        }

        static InsertionOutcome insertReally(IItemHandler target, ItemStack unit, int offered, long baseline) {
            ItemStack offer = unit.copyWithCount(offered);
            ItemStack remaining = offer.copy();
            try {
                int slots = Math.min(target.getSlots(), MAX_TARGET_SLOTS);
                for (int i = 0; i < slots && !remaining.isEmpty(); i++) {
                    remaining = target.insertItem(i, remaining, false);
                    if (remaining == null) {
                        remaining = ItemStack.EMPTY;
                    }
                    if (!validRemainder(remaining, unit, offered)) {
                        int accepted = reconcileAccepted(target, unit, offered, baseline);
                        return new InsertionOutcome(accepted, offered - accepted);
                    }
                }
                int remainder = remaining.isEmpty() ? 0 : remaining.getCount();
                return new InsertionOutcome(offered - remainder, remainder);
            } catch (RuntimeException e) {
                LOGGER.warn("output target threw during insertion; reconciling accepted units from target state: {}",
                        e.toString());
                int accepted = reconcileAccepted(target, unit, offered, baseline);
                return new InsertionOutcome(accepted, offered - accepted);
            }
        }
    }

    private static final class FaceRuntime {
        int scanIndex;
        int directIndex;
        int backoffTicks;
        int failures;
        long allowanceTick = Long.MIN_VALUE;
        long outputRemaining;
    }
}
