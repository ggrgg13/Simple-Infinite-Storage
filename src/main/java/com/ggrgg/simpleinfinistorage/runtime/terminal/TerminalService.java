package com.ggrgg.simpleinfinistorage.runtime.terminal;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;

import com.ggrgg.simpleinfinistorage.block.ExtenderBlock;
import com.ggrgg.simpleinfinistorage.block.MainStorageBlock;
import com.ggrgg.simpleinfinistorage.block.MainStorageBlockEntity;
import com.ggrgg.simpleinfinistorage.item.ItemKeyCodec;
import com.ggrgg.simpleinfinistorage.network.TerminalPayloads;
import com.ggrgg.simpleinfinistorage.runtime.StorageService;
import com.ggrgg.simpleinfinistorage.storage.AmountResult;
import com.ggrgg.simpleinfinistorage.storage.CanonicalKey;
import com.ggrgg.simpleinfinistorage.storage.OperationStatus;
import com.ggrgg.simpleinfinistorage.storage.RecordId;
import com.ggrgg.simpleinfinistorage.storage.StorageEngine;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server-side terminal sessions. Storage windows are bounded slices of at most
 * {@link TerminalLayout#STORAGE_SLOTS} rows starting at a requested first row; scrolling never
 * asks for or sends the whole stored type list. Every mutation is validated and executed here
 * on the server thread. There is deliberately no reach or dimension check: validity comes from
 * the live binding and the session.
 */
public final class TerminalService implements StorageService.ServerTicker {
    private static final Logger LOGGER = LoggerFactory.getLogger("SimpleInfiniteStorage/Terminal");
    private static final int KEY_CHUNK = 128;
    /**
     * Minimum gap between external full queries for one session. Amount-only patches still run
     * every server tick; this only rate-limits expensive membership/order rebuilds under
     * continuous I/O churn or amount-sorted views.
     */
    private static final long EXTERNAL_REFRESH_INTERVAL_TICKS = 2L;

    private record NameRow(long keyId, long amount, String itemId, String displayName) {
    }

    private static final class QueryJob {
        final Session session;
        final int requestId;
        final String search;
        final com.ggrgg.simpleinfinistorage.search.SearchQuery searchQuery;
        final int sort;
        final boolean ascending;
        final int requestedFirstRow;
        final boolean scanAll;
        final List<StorageEngine.TypeView> views;
        final long snapshotRevision;
        final long snapshotTopology;
        final List<NameRow> matched = new ArrayList<>();
        int cursor;
        boolean completed;

        QueryJob(Session session, int requestId, String search, int sort, boolean ascending, int requestedFirstRow,
                 boolean scanAll, List<StorageEngine.TypeView> views, long snapshotRevision,
                 long snapshotTopology) {
            this.session = session;
            this.requestId = requestId;
            this.search = search;
            this.searchQuery = com.ggrgg.simpleinfinistorage.search.SearchQuery.parse(search);
            this.sort = sort;
            this.ascending = ascending;
            this.requestedFirstRow = requestedFirstRow;
            this.scanAll = scanAll;
            this.views = views;
            this.snapshotRevision = snapshotRevision;
            this.snapshotTopology = snapshotTopology;
        }
    }

    private static final class Session {
        final UUID playerId;
        final long sessionId;
        final BlockPos targetPos;
        final String targetDimension;
        final RecordId recordId;
        long viewVersion;
        long observedRevision;
        long observedTopology;
        long lastExternalRefreshTick = -1000L;
        String lastSearch = "";
        int lastSort = 0;
        boolean lastAscending = true;
        int lastFirstRow;
        int lastRequestId;
        int rows = TerminalLayout.DEFAULT_ROWS;
        int prefs = com.ggrgg.simpleinfinistorage.block.MainStorageBlockEntity.DEFAULT_TERMINAL_PREFS;
        QueryJob query;
        List<TerminalPayloads.Row> pendingRows = List.of();
        int pendingRequestId = -1;
        int transferToken;

        Session(UUID playerId, long sessionId, BlockPos targetPos, String targetDimension, RecordId recordId) {
            this.playerId = playerId;
            this.sessionId = sessionId;
            this.targetPos = targetPos;
            this.targetDimension = targetDimension;
            this.recordId = recordId;
        }
    }

    private final StorageService service;
    private final MinecraftServer server;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private long serverTicks;

    public TerminalService(StorageService service) {
        this.service = service;
        this.server = service.server();
    }

    // ------------------------------------------------------------------
    // Session lifecycle
    // ------------------------------------------------------------------

    public void open(ServerPlayer player, Level level, BlockPos pos, BlockState state) {
        StorageEngine engine = service.engine();
        if (engine == null) {
            return;
        }
        RecordId recordId = null;
        int sessionPrefs = MainStorageBlockEntity.DEFAULT_TERMINAL_PREFS;
        if (state.getBlock() instanceof ExtenderBlock) {
            if (level instanceof ServerLevel serverLevel) {
                var resolution = service.structures().resolveExtender(serverLevel, pos);
                if (!resolution.valid()) {
                    player.displayClientMessage(Component.translatable("message.simple_infinite_storage.structure_invalid"), true);
                    return;
                }
                recordId = resolution.recordId();
            }
        } else if (level.getBlockEntity(pos) instanceof MainStorageBlockEntity be) {
            recordId = be.recordId();
            sessionPrefs = be.terminalPrefs();
        }
        if (recordId == null) {
            player.displayClientMessage(Component.translatable("message.simple_infinite_storage.invalid_binding"), true);
            return;
        }
        closeExisting(player);
        long sessionId = java.util.concurrent.ThreadLocalRandom.current().nextLong();
        Session session = new Session(player.getUUID(), sessionId, pos, level.dimension().location().toString(), recordId);
        session.prefs = sessionPrefs;
        engine.retain(recordId);
        engine.loadRecord(recordId);
        session.observedRevision = engine.contentRevision(recordId);
        session.observedTopology = engine.topologyRevision(recordId);
        sessions.put(player.getUUID(), session);
        openMenuForSession(player, session, null);
        if (player.containerMenu == null || !(player.containerMenu instanceof TerminalMenu m)
                || m.sessionId() != sessionId) {
            sessions.remove(player.getUUID(), session);
            engineRelease(recordId);
        }
    }

    private void openMenuForSession(ServerPlayer player, Session session, TerminalMenu previous) {
        if (previous != null) {
            previous.prepareForHandoff(player);
        }
        OptionalInt opened = player.openMenu(new MenuProvider() {
            @Override
            public Component getDisplayName() {
                return Component.translatable("screen.simple_infinite_storage.terminal");
            }

            @Override
            public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player ignored) {
                return new TerminalMenu(containerId, inventory, session.sessionId, session.rows, session.prefs);
            }
        }, buffer -> {
            buffer.writeLong(session.sessionId);
            buffer.writeInt(session.rows);
            buffer.writeInt(session.prefs);
        });
        if (opened.isEmpty()) {
            sessions.remove(player.getUUID(), session);
            engineRelease(session.recordId);
        }
    }

    public void handleViewport(ServerPlayer player, TerminalPayloads.Viewport payload) {
        Session session = valid(player, payload.sessionId());
        if (session == null) {
            return;
        }
        int wanted = Math.max(TerminalLayout.MIN_ROWS, Math.min(TerminalLayout.MAX_ROWS, payload.rows()));
        if (wanted == session.rows || !(player.containerMenu instanceof TerminalMenu menu)
                || menu.sessionId() != session.sessionId) {
            return;
        }
        session.rows = wanted;
        session.query = null;
        session.pendingRequestId = -1;
        session.lastRequestId++;
        openMenuForSession(player, session, menu);
    }

    public void handlePreferences(ServerPlayer player, TerminalPayloads.Preferences payload) {
        Session session = valid(player, payload.sessionId());
        if (session == null) {
            return;
        }
        session.prefs = payload.mask();
        if (player.containerMenu instanceof TerminalMenu menu && menu.sessionId() == session.sessionId) {
            menu.setPrefs(session.prefs);
        }
        ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.parse(session.targetDimension)));
        if (level != null && level.getBlockEntity(session.targetPos) instanceof MainStorageBlockEntity be) {
            be.setTerminalPrefs(session.prefs);
        }
    }

    /**
     * Stocks the real crafting grid for a JEI-requested crafting recipe, always allowing the
     * transfer even when some ingredients are absent. Player inventory is matched first; then
     * only stored variants in directory groups for item ids named by the recipe are decoded and
     * tested against the real ingredients, so non-default components are found without scanning
     * unrelated groups or the whole store. Cold canonical keys are read asynchronously and this
     * same request retries automatically on the server thread once they are warm.
     */
    public void handleRecipeTransfer(ServerPlayer player, TerminalPayloads.RecipeTransfer payload) {
        Session session = valid(player, payload.sessionId());
        if (session == null) {
            return;
        }
        int token = ++session.transferToken;
        handleRecipeTransfer(player, payload, session, token, Set.of());
    }

    private void handleRecipeTransfer(ServerPlayer player, TerminalPayloads.RecipeTransfer payload, Session session,
                                      int token, Set<Long> alreadyRequested) {
        if (sessions.get(player.getUUID()) != session || session.transferToken != token
                || !(player.containerMenu instanceof TerminalMenu menu)
                || menu.sessionId() != session.sessionId) {
            return;
        }
        StorageEngine engine = service.engine();
        if (engine == null || engine.stateOf(session.recordId) != StorageEngine.State.READY) {
            sendNotice(player, session, "terminal.not_ready");
            return;
        }
        Optional<RecipeHolder<?>> holder = server.getRecipeManager().byKey(payload.recipeId());
        if (holder.isEmpty() || !(holder.get().value() instanceof CraftingRecipe recipe)) {
            LOGGER.warn("ignored recipe transfer for unavailable non-crafting recipe {}", payload.recipeId());
            return;
        }

        // Existing real grid contents are returned safely through the normal storage/player/drop
        // path before the new layout is planned from the updated inventory.
        menu.returnCraftingGrid(player);
        int playerSlots = menu.totalSlots() - menu.inventoryStart();
        List<ItemStack> playerStacks = new ArrayList<>(playerSlots);
        for (int i = 0; i < playerSlots; i++) {
            playerStacks.add(menu.slots.get(menu.inventoryStart() + i).getItem().copy());
        }
        RecipeTransferPlanner.Plan plan = RecipeTransferPlanner.plan(recipe, server.registryAccess(),
                playerStacks, engine, session.recordId);
        if (plan.waitingForKeys && !plan.coldKeyIds.isEmpty()) {
            Set<Long> newlyNeeded = new HashSet<>();
            for (Long keyId : plan.coldKeyIds) {
                if (!alreadyRequested.contains(keyId)) {
                    newlyNeeded.add(keyId);
                }
            }
            if (!newlyNeeded.isEmpty()) {
                Set<Long> requested = new HashSet<>(alreadyRequested);
                requested.addAll(newlyNeeded);
                List<Long> batch = List.copyOf(newlyNeeded);
                sendNotice(player, session, "terminal.loading");
                engine.readKeys(batch).whenComplete((loaded, error) -> {
                    if (error != null) {
                        LOGGER.warn("recipe transfer key prefetch failed: {}", error.toString());
                        return;
                    }
                    service.postToServer(() -> handleRecipeTransfer(player, payload, session, token, requested));
                });
                return;
            }
        }

        // The same server thread produced the plan; verify every planned stack is still present
        // before removing any player items. Any inconsistency aborts without touching storage.
        for (int i = 0; i < playerSlots; i++) {
            if (plan.playerTaken[i] > menu.slots.get(menu.inventoryStart() + i).getItem().getCount()) {
                LOGGER.warn("aborted recipe transfer {}: player inventory changed during planning",
                        payload.recipeId());
                return;
            }
        }
        for (int i = 0; i < playerSlots; i++) {
            int taken = plan.playerTaken[i];
            if (taken <= 0) {
                continue;
            }
            Slot slot = menu.slots.get(menu.inventoryStart() + i);
            slot.getItem().shrink(taken);
            slot.setChanged();
        }
        player.getInventory().setChanged();

        boolean storageChanged = false;
        boolean waitingForKeys = plan.waitingForKeys;
        for (int cell = 0; cell < TerminalMenu.CRAFT_SLOTS; cell++) {
            CanonicalKey key = plan.storageKeyBySlot[cell];
            if (key == null) {
                continue;
            }
            AmountResult extracted = engine.extract(session.recordId, key, 1L, false);
            if (extracted.ok() && extracted.amount() == 1L) {
                storageChanged = true;
            } else {
                plan.grid[cell] = ItemStack.EMPTY;
                if (extracted.status() == OperationStatus.NOT_READY) {
                    waitingForKeys = true;
                }
            }
        }
        if (storageChanged) {
            session.viewVersion++;
        }
        menu.applyRecipeTransferGrid(plan.grid);
        if (storageChanged && sessions.get(player.getUUID()) == session) {
            refresh(player, session);
        }
        if (waitingForKeys) {
            sendNotice(player, session, "terminal.loading");
        }
    }

    private void closeExisting(ServerPlayer player) {
        Session old = sessions.remove(player.getUUID());
        if (old != null) {
            old.query = null;
            engineRelease(old.recordId);
        }
    }

    private void engineRelease(RecordId id) {
        if (service.engine() != null) {
            service.engine().release(id);
        }
    }

    private Session valid(ServerPlayer player, long sessionId) {
        Session session = sessions.get(player.getUUID());
        if (session == null || session.sessionId != sessionId) {
            return null;
        }
        if (!targetStillValid(session)) {
            sessions.remove(player.getUUID());
            session.query = null;
            engineRelease(session.recordId);
            sendNotice(player, session, "message.simple_infinite_storage.structure_invalid");
            return null;
        }
        return session;
    }

    /**
     * Binding, not distance, keeps a menu valid. An unloaded target chunk is not a distance
     * refusal; once loaded we require the block to still be the same main/valid Extender view.
     */
    private boolean targetStillValid(Session session) {
        ServerLevel targetLevel = server.getLevel(ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.parse(session.targetDimension)));
        if (targetLevel == null || !targetLevel.isLoaded(session.targetPos)) {
            return true;
        }
        BlockState state = targetLevel.getBlockState(session.targetPos);
        if (state.getBlock() instanceof MainStorageBlock) {
            return targetLevel.getBlockEntity(session.targetPos) instanceof MainStorageBlockEntity be
                    && session.recordId.equals(be.recordId());
        }
        if (state.getBlock() instanceof ExtenderBlock) {
            var resolution = service.structures().resolveExtender(targetLevel, session.targetPos);
            return resolution.valid() && session.recordId.equals(resolution.recordId());
        }
        return false;
    }

    private void sendNotice(ServerPlayer player, Session session, String key) {
        PacketDistributor.sendToPlayer(player, new TerminalPayloads.Notice(session.sessionId, key));
    }

    public void handleClose(ServerPlayer player, long sessionId) {
        Session session = valid(player, sessionId);
        if (session != null) {
            closeExisting(player);
        }
    }

    @Override
    public void tick(StorageService ignored) {
        serverTicks++;
        if (sessions.isEmpty()) {
            return;
        }
        List<UUID> stale = new ArrayList<>();
        for (Session session : sessions.values()) {
            ServerPlayer player = server.getPlayerList().getPlayer(session.playerId);
            if (player == null || player.hasDisconnected()) {
                stale.add(session.playerId);
            }
        }
        for (UUID id : stale) {
            Session session = sessions.remove(id);
            if (session != null) {
                session.query = null;
                engineRelease(session.recordId);
            }
        }
        StorageEngine engine = service.engine();
        if (engine == null || sessions.isEmpty()) {
            return;
        }
        for (Session session : new ArrayList<>(sessions.values())) {
            ServerPlayer player = server.getPlayerList().getPlayer(session.playerId);
            if (player == null || player.hasDisconnected()
                    || !(player.containerMenu instanceof TerminalMenu menu)
                    || menu.sessionId() != session.sessionId) {
                continue;
            }
            // One authoritative query at a time. Local user actions may still replace the job;
            // external ticks never cancel an in-flight scan, so large records make progress.
            if (session.query != null) {
                continue;
            }
            long revision = engine.contentRevision(session.recordId);
            long topology = engine.topologyRevision(session.recordId);
            if (revision == session.observedRevision && topology == session.observedTopology) {
                continue;
            }
            if (engine.stateOf(session.recordId) != StorageEngine.State.READY) {
                // Explicit deletion or a persistence failure changes the revision; push the
                // state page instead of leaving the client on an old READY window forever.
                if (serverTicks - session.lastExternalRefreshTick >= EXTERNAL_REFRESH_INTERVAL_TICKS) {
                    session.lastExternalRefreshTick = serverTicks;
                    refresh(player, session);
                }
                continue;
            }
            if (canPatchAmounts(session.observedTopology, topology, session.lastSort,
                    session.pendingRows.size())) {
                sendAmountPatch(player, session, engine, revision);
                session.viewVersion++;
                continue;
            }
            if (serverTicks - session.lastExternalRefreshTick < EXTERNAL_REFRESH_INTERVAL_TICKS) {
                continue;
            }
            session.lastExternalRefreshTick = serverTicks;
            session.viewVersion++;
            refresh(player, session);
        }
    }

    /**
     * Amount-only changes cannot alter search membership or name/item-id order. Sort by amount
     * (ordinal 1) and any key add/remove need a full bounded query instead.
     */
    static boolean canPatchAmounts(long observedTopology, long currentTopology, int sort, int rowCount) {
        return observedTopology == currentTopology && sort != 1 && rowCount > 0;
    }

    /**
     * Pushes only changed amounts for the already displayed window. Key ids and positions are
     * unchanged, so menu click routing and the pending page acknowledgement stay untouched.
     */
    private void sendAmountPatch(ServerPlayer player, Session session, StorageEngine engine, long revision) {
        List<TerminalPayloads.AmountUpdate> updates = new ArrayList<>();
        for (TerminalPayloads.Row row : session.pendingRows) {
            StorageEngine.TypeView view = engine.typeView(session.recordId, row.keyId());
            if (view == null || view.amount() <= 0L) {
                // Defensive: a missing displayed key means membership changed despite equal
                // revisions, so fall back to the normal full refresh next tick.
                return;
            }
            if (view.amount() != row.amount()) {
                updates.add(new TerminalPayloads.AmountUpdate(row.keyId(), view.amount()));
            }
        }
        session.observedRevision = revision;
        session.observedTopology = engine.topologyRevision(session.recordId);
        if (!updates.isEmpty()) {
            PacketDistributor.sendToPlayer(player,
                    new TerminalPayloads.Amounts(session.sessionId, revision, List.copyOf(updates)));
        }
    }

    // ------------------------------------------------------------------
    // Windowed queries: search, sort, scroll offset
    // ------------------------------------------------------------------

    public void handleQuery(ServerPlayer player, TerminalPayloads.Query payload) {
        Session session = valid(player, payload.sessionId());
        if (session == null) {
            return;
        }
        String search = payload.search() == null ? "" : payload.search();
        if (search.length() > com.ggrgg.simpleinfinistorage.search.SearchQuery.MAX_LENGTH) {
            search = search.substring(0, com.ggrgg.simpleinfinistorage.search.SearchQuery.MAX_LENGTH);
        }
        int sort = Math.max(0, Math.min(2, payload.sort()));
        int firstRow = Math.max(0, Math.min(10_000_000, payload.firstRow()));
        session.lastSearch = search;
        session.lastSort = sort;
        session.lastAscending = payload.ascending();
        session.lastFirstRow = firstRow;
        // Window ids are allocated only by the server so responses from internal refreshes and
        // client queries share one monotonic sequence. The client's counter is advisory.
        int requestId = ++session.lastRequestId;
        startQuery(player, session, requestId, search, sort, payload.ascending(), firstRow);
    }

    private void refresh(ServerPlayer player, Session session) {
        if (sessions.get(player.getUUID()) != session) {
            return;
        }
        int requestId = session.lastRequestId + 1;
        session.lastRequestId = requestId;
        startQuery(player, session, requestId, session.lastSearch, session.lastSort, session.lastAscending,
                session.lastFirstRow);
    }

    private void startQuery(ServerPlayer player, Session session, int requestId, String search, int sort,
                            boolean ascending, int firstRow) {
        StorageEngine engine = service.engine();
        if (engine == null) {
            return;
        }
        StorageEngine.State state = engine.stateOf(session.recordId);
        if (state == StorageEngine.State.READY && engine.loadRecord(session.recordId) != StorageEngine.State.READY) {
            state = engine.stateOf(session.recordId);
        }
        if (state != StorageEngine.State.READY) {
            session.query = null;
            session.observedRevision = engine.contentRevision(session.recordId);
            session.observedTopology = engine.topologyRevision(session.recordId);
            sendPage(player, session, requestId, state.ordinal(), 0, 0, List.of());
            return;
        }
        List<StorageEngine.TypeView> snapshot = engine.snapshotTypes(session.recordId);
        long snapshotRevision = engine.contentRevision(session.recordId);
        long snapshotTopology = engine.topologyRevision(session.recordId);
        com.ggrgg.simpleinfinistorage.search.SearchQuery searchQuery;
        try {
            searchQuery = com.ggrgg.simpleinfinistorage.search.SearchQuery.parse(search);
        } catch (IllegalArgumentException e) {
            session.query = null;
            session.observedRevision = snapshotRevision;
            session.observedTopology = snapshotTopology;
            sendPage(player, session, requestId, StorageEngine.State.READY.ordinal(), 0, 0, List.of());
            return;
        }
        boolean scanAll = !searchQuery.isEmpty() || sort == 0;
        QueryJob job = new QueryJob(session, requestId, search, sort, ascending, firstRow, scanAll, snapshot,
                snapshotRevision, snapshotTopology);
        session.query = job;
        if (scanAll) {
            continueScan(player, job);
        } else {
            Comparator<StorageEngine.TypeView> comparator = sort == 1
                    ? Comparator.comparingLong(StorageEngine.TypeView::amount)
                    : Comparator.comparing(StorageEngine.TypeView::itemId);
            comparator = comparator.thenComparingLong(StorageEngine.TypeView::keyId);
            if (!ascending) {
                comparator = comparator.reversed();
            }
            snapshot.sort(comparator);
            sendSortedSlice(player, job, snapshot, snapshot.size());
        }
    }

    private void sendSortedSlice(ServerPlayer player, QueryJob job, List<StorageEngine.TypeView> sorted, int total) {
        int visibleRows = job.session.rows;
        int actualFirst = Math.min(job.requestedFirstRow, TerminalLayout.maxFirstRow(total, visibleRows));
        int from = Math.min(total, actualFirst * TerminalLayout.STORAGE_COLS);
        int to = Math.min(total, from + visibleRows * TerminalLayout.STORAGE_COLS);
        fetchPageRows(player, job, sorted.subList(from, to), total, actualFirst);
    }

    private void continueScan(ServerPlayer player, QueryJob job) {
        if (job.session.query != job || service.engine() == null) {
            return;
        }
        if (job.cursor >= job.views.size()) {
            finishScan(player, job);
            return;
        }
        int from = job.cursor;
        int to = Math.min(job.views.size(), from + KEY_CHUNK);
        List<StorageEngine.TypeView> chunk = job.views.subList(from, to);
        List<Long> keyIds = new ArrayList<>(chunk.size());
        for (StorageEngine.TypeView view : chunk) {
            keyIds.add(view.keyId());
        }
        if (chunk.isEmpty()) {
            job.cursor = to;
            server.execute(() -> continueScan(player, job));
            return;
        }
        service.engine().readKeys(keyIds).whenComplete((keys, error) ->
                server.execute(() -> processScanChunk(player, job, from, to, keys, error)));
    }

    private void processScanChunk(ServerPlayer player, QueryJob job, int from, int to,
                                  Map<Long, byte[]> keys, Throwable error) {
        if (job.session.query != job) {
            return;
        }
        if (error != null) {
            LOGGER.warn("terminal query key read failed: {}", error.toString());
            sendJobPage(player, job, StorageEngine.State.UNAVAILABLE.ordinal(), 0, 0, List.of());
            return;
        }
        for (int i = from; i < to; i++) {
            StorageEngine.TypeView view = job.views.get(i);
            byte[] bytes = keys.get(view.keyId());
            Optional<ItemStack> decoded = bytes == null ? Optional.empty()
                    : ItemKeyCodec.decode(bytes, server.registryAccess());
            String name = decoded.map(stack -> stack.getHoverName().getString().toLowerCase(Locale.ROOT))
                    .orElse(view.itemId());
            boolean matched = job.searchQuery.isEmpty() || (decoded.isPresent() && job.searchQuery.matches(
                    com.ggrgg.simpleinfinistorage.search.ItemSearchFacts.forTerminal(decoded.get(),
                            server.registryAccess())));
            if (matched) {
                job.matched.add(new NameRow(view.keyId(), view.amount(), view.itemId(), name));
            }
        }
        job.cursor = to;
        // The next chunk is requested from a fresh server task, so one tick never decodes an
        // unbounded number of keys even if the I/O executor answered instantly.
        server.execute(() -> continueScan(player, job));
    }

    private void finishScan(ServerPlayer player, QueryJob job) {
        if (job.session.query != job) {
            return;
        }
        Comparator<NameRow> comparator = switch (job.sort) {
            case 0 -> Comparator.comparing(NameRow::displayName).thenComparing(NameRow::itemId);
            case 1 -> Comparator.comparingLong(NameRow::amount);
            default -> Comparator.comparing(NameRow::itemId);
        };
        comparator = comparator.thenComparingLong(NameRow::keyId);
        if (!job.ascending) {
            comparator = comparator.reversed();
        }
        job.matched.sort(comparator);
        int total = job.matched.size();
        int visibleRows = job.session.rows;
        int actualFirst = Math.min(job.requestedFirstRow, TerminalLayout.maxFirstRow(total, visibleRows));
        int from = Math.min(total, actualFirst * TerminalLayout.STORAGE_COLS);
        int to = Math.min(total, from + visibleRows * TerminalLayout.STORAGE_COLS);
        List<StorageEngine.TypeView> pageViews = new ArrayList<>(Math.max(0, to - from));
        for (NameRow row : job.matched.subList(from, to)) {
            pageViews.add(new StorageEngine.TypeView(row.keyId(), row.amount(), row.itemId()));
        }
        fetchPageRows(player, job, pageViews, total, actualFirst);
    }

    private void fetchPageRows(ServerPlayer player, QueryJob job, List<StorageEngine.TypeView> pageViews,
                               int total, int actualFirst) {
        if (pageViews.isEmpty()) {
            sendJobPage(player, job, StorageEngine.State.READY.ordinal(), total, actualFirst, List.of());
            return;
        }
        List<Long> ids = new ArrayList<>(pageViews.size());
        for (StorageEngine.TypeView view : pageViews) {
            ids.add(view.keyId());
        }
        service.engine().readKeys(ids).whenComplete((keys, error) ->
                server.execute(() -> {
                    if (job.session.query != job) {
                        return;
                    }
                    if (error != null) {
                        sendJobPage(player, job, StorageEngine.State.UNAVAILABLE.ordinal(), 0, 0, List.of());
                        return;
                    }
                    List<TerminalPayloads.Row> rows = new ArrayList<>(pageViews.size());
                    for (StorageEngine.TypeView view : pageViews) {
                        byte[] bytes = keys.get(view.keyId());
                        Optional<ItemStack> decoded = bytes == null ? Optional.empty()
                                : ItemKeyCodec.decode(bytes, server.registryAccess());
                        ItemStack stack = decoded.orElse(ItemStack.EMPTY);
                        if (!stack.isEmpty()) {
                            stack.setCount(1);
                        }
                        rows.add(new TerminalPayloads.Row(view.keyId(), view.amount(), !stack.isEmpty(), stack));
                    }
                    sendJobPage(player, job, StorageEngine.State.READY.ordinal(), total, actualFirst, rows);
                }));
    }

    /**
     * Publishes one query result and records the snapshot revisions it actually contains. Any
     * external I/O performed while keys were being read therefore becomes a visible difference
     * on the next tick instead of being silently swallowed by the completion.
     */
    private void sendJobPage(ServerPlayer player, QueryJob job, int state, int total, int firstRow,
                             List<TerminalPayloads.Row> rows) {
        if (job.session.query != job) {
            return;
        }
        job.completed = true;
        job.session.query = null;
        job.session.observedRevision = job.snapshotRevision;
        job.session.observedTopology = job.snapshotTopology;
        sendPage(player, job.session, job.requestId, state, total, firstRow, rows);
    }

    private void sendPage(ServerPlayer player, Session session, int requestId, int state, int total, int firstRow,
                          List<TerminalPayloads.Row> rows) {
        session.pendingRows = List.copyOf(rows);
        session.pendingRequestId = requestId;
        session.lastFirstRow = firstRow;
        PacketDistributor.sendToPlayer(player, new TerminalPayloads.Page(session.sessionId, requestId,
                session.viewVersion, firstRow, total, state, rows));
    }

    /**
     * Commits the window's slot-to-key routing once the client confirms it is displaying that
     * window. Client-to-server packets are ordered, so every click made against the previous
     * window is handled before this acknowledgement and every later click sees the new routing.
     */
    public void handlePageAck(ServerPlayer player, TerminalPayloads.PageAck payload) {
        Session session = valid(player, payload.sessionId());
        if (session == null || payload.requestId() != session.pendingRequestId) {
            return;
        }
        if (player.containerMenu instanceof TerminalMenu menu && menu.sessionId() == session.sessionId) {
            menu.applyRows(session.pendingRows);
        }
    }

    // ------------------------------------------------------------------
    // Vanilla-slot storage interactions (AE2-aligned mapping)
    // ------------------------------------------------------------------

    /**
     * Handles one vanilla slot click on a virtual storage row. Left picks up a full stack or
     * deposits the held stack; right picks up half a stack or deposits one item; shift-left
     * moves one stack to the inventory; shift-right picks up one item onto the cursor;
     * creative pick-item duplicates a stack. Number-key swaps, Q drops, double-click pickup-all
     * and drag distribution are not storage actions, matching AE2's terminal grid. Empty cells
     * still accept deposits from the cursor.
     */
    public void handleStorageClick(ServerPlayer player, TerminalMenu menu, int slotIndex, int button,
                                   ClickType clickType) {
        Session session = valid(player, menu.sessionId());
        StorageEngine engine = service.engine();
        if (session == null || engine == null) {
            return;
        }
        StorageClickAction action = StorageClickAction.resolve(clickType, button, menu.getCarried().isEmpty());
        if (engine.stateOf(session.recordId) != StorageEngine.State.READY) {
            sendNotice(player, session, "terminal.not_ready");
            return;
        }
        if (action == StorageClickAction.DEPOSIT_ALL || action == StorageClickAction.DEPOSIT_ONE) {
            depositCarried(player, session, menu, engine,
                    action == StorageClickAction.DEPOSIT_ONE ? 1L : menu.getCarried().getCount());
            menu.broadcastChanges();
            return;
        }
        if (clickType == ClickType.QUICK_CRAFT && !menu.getCarried().isEmpty()) {
            int dragType = AbstractContainerMenu.getQuickcraftType(button);
            if (dragType == 0) {
                depositCarried(player, session, menu, engine, menu.getCarried().getCount());
            } else if (dragType == 1) {
                depositCarried(player, session, menu, engine, 1L);
            }
            menu.broadcastChanges();
            return;
        }
        long keyId = menu.rowKey(slotIndex);
        if (keyId < 0L) {
            return;
        }
        StorageEngine.TypeView view = engine.typeView(session.recordId, keyId);
        if (view == null) {
            sendNotice(player, session, "terminal.no_such_type");
            refresh(player, session);
            return;
        }
        byte[] bytes = engine.cachedKey(view.keyId());
        if (bytes == null) {
            engine.prefetchKey(view.keyId());
            sendNotice(player, session, "terminal.loading");
            return;
        }
        Optional<ItemStack> decoded = ItemKeyCodec.decode(bytes, server.registryAccess());
        if (decoded.isEmpty()) {
            sendNotice(player, session, "terminal.opaque_type");
            return;
        }
        ItemStack template = decoded.get();
        template.setCount(1);
        CanonicalKey key = new CanonicalKey(bytes, view.itemId());
        switch (action) {
            case CREATIVE_DUPLICATE -> {
                if (player.getAbilities().instabuild && menu.getCarried().isEmpty()) {
                    menu.setCarried(template.copyWithCount(template.getMaxStackSize()));
                }
            }
            case DEPOSIT_ALL, DEPOSIT_ONE -> {
                // Handled above, before row lookup, so deposits also work in empty cells.
            }
            case PICKUP_STACK -> extractToCarried(player, session, menu, engine, view, key, template,
                    template.getMaxStackSize());
            case PICKUP_HALF -> {
                long available = Math.min((long) template.getMaxStackSize(), view.amount());
                extractToCarried(player, session, menu, engine, view, key, template, (available + 1L) / 2L);
            }
            case MOVE_STACK_TO_PLAYER -> moveOneStackToPlayer(player, session, engine, view, key, template);
            case PICKUP_ONE -> pickupOneToCarried(player, session, menu, engine, view, key, template);
            case NONE -> {
            }
        }
        menu.broadcastChanges();
    }

    private void extractToCarried(ServerPlayer player, Session session, TerminalMenu menu, StorageEngine engine,
                                  StorageEngine.TypeView view, CanonicalKey key, ItemStack template, long desired) {
        long want = Math.min(desired, view.amount());
        if (want <= 0L) {
            sendNotice(player, session, "terminal.none_available");
            return;
        }
        AmountResult extracted = engine.extract(session.recordId, key, want, false);
        if (!extracted.ok()) {
            sendNotice(player, session, "terminal.not_ready");
            return;
        }
        long got = extracted.amount();
        if (got <= 0L) {
            sendNotice(player, session, "terminal.none_available");
            return;
        }
        ItemStack carried = menu.getCarried();
        if (carried.isEmpty()) {
            menu.setCarried(template.copyWithCount((int) got));
        } else {
            carried.grow((int) got);
        }
        session.viewVersion++;
        refresh(player, session);
    }

    private void pickupOneToCarried(ServerPlayer player, Session session, TerminalMenu menu, StorageEngine engine,
                                    StorageEngine.TypeView view, CanonicalKey key, ItemStack template) {
        ItemStack carried = menu.getCarried();
        if (!carried.isEmpty()) {
            if (!ItemStack.isSameItemSameComponents(carried, template)
                    || carried.getCount() >= carried.getMaxStackSize()) {
                return;
            }
        }
        if (view.amount() <= 0L) {
            return;
        }
        AmountResult extracted = engine.extract(session.recordId, key, 1L, false);
        if (!extracted.ok() || extracted.amount() <= 0L) {
            return;
        }
        if (carried.isEmpty()) {
            menu.setCarried(template.copyWithCount(1));
        } else {
            carried.grow(1);
        }
        session.viewVersion++;
        refresh(player, session);
    }

    private static long giveToPlayerInventory(ServerPlayer player, ItemStack template, long units) {
        int max = template.getMaxStackSize();
        long remaining = units;
        while (remaining > 0L) {
            int count = (int) Math.min(max, remaining);
            ItemStack stack = template.copyWithCount(count);
            if (!player.getInventory().add(stack)) {
                break;
            }
            remaining -= count;
        }
        player.getInventory().setChanged();
        return units - remaining;
    }

    private void moveOneStackToPlayer(ServerPlayer player, Session session, StorageEngine engine,
                                      StorageEngine.TypeView view, CanonicalKey key, ItemStack template) {
        long want = Math.min((long) template.getMaxStackSize(), view.amount());
        if (want <= 0L) {
            sendNotice(player, session, "terminal.none_available");
            return;
        }
        AmountResult extracted = engine.extract(session.recordId, key, want, false);
        if (!extracted.ok()) {
            sendNotice(player, session, "terminal.not_ready");
            return;
        }
        long got = extracted.amount();
        if (got <= 0L) {
            sendNotice(player, session, "terminal.none_available");
            return;
        }
        long given = giveToPlayerInventory(player, template, got);
        if (given < got) {
            // The cursor is not touched by shift-click; anything that did not fit goes back.
            engine.insert(session.recordId, key, got - given);
        }
        if (given > 0L) {
            session.viewVersion++;
            refresh(player, session);
        } else {
            sendNotice(player, session, "terminal.inventory_full");
        }
    }

    private void depositCarried(ServerPlayer player, Session session, TerminalMenu menu, StorageEngine engine,
                                long requested) {
        ItemStack carried = menu.getCarried();
        if (carried.isEmpty()) {
            return;
        }
        long want = Math.min(requested, carried.getCount());
        if (want <= 0L) {
            return;
        }
        CanonicalKey held = ItemKeyCodec.encode(carried, server.registryAccess());
        AmountResult inserted = engine.insert(session.recordId, held, want);
        if (inserted.ok() && inserted.accepted() > 0L) {
            carried.shrink((int) inserted.accepted());
            if (carried.isEmpty()) {
                menu.setCarried(ItemStack.EMPTY);
            }
            session.viewVersion++;
            refresh(player, session);
        } else {
            reportInsertFailure(player, session, inserted);
        }
    }

    /**
     * Shift-click from a player inventory slot, or returning crafting-grid items. Returns how
     * many units the engine accepted; the caller shrinks the real stack and decides fallback.
     */
    public long depositFromPlayerSlot(ServerPlayer player, long sessionId, ItemStack stack) {
        Session session = valid(player, sessionId);
        StorageEngine engine = service.engine();
        if (session == null || engine == null || stack.isEmpty()) {
            return 0L;
        }
        if (engine.stateOf(session.recordId) != StorageEngine.State.READY) {
            sendNotice(player, session, "terminal.not_ready");
            return 0L;
        }
        CanonicalKey key = ItemKeyCodec.encode(stack, server.registryAccess());
        AmountResult inserted = engine.insert(session.recordId, key, stack.getCount());
        long accepted = inserted.ok() ? inserted.accepted() : 0L;
        if (accepted > 0L) {
            session.viewVersion++;
            refresh(player, session);
        } else {
            reportInsertFailure(player, session, inserted);
        }
        return accepted;
    }

    /** Auto-refill supply: like-for-like units drawn from stored network items for a craft. */
    public long refillCraftingStack(ServerPlayer player, long sessionId, ItemStack template, long units) {
        Session session = valid(player, sessionId);
        StorageEngine engine = service.engine();
        if (session == null || engine == null || template.isEmpty() || units <= 0L
                || engine.stateOf(session.recordId) != StorageEngine.State.READY) {
            return 0L;
        }
        if (!isPlainStack(template, server.registryAccess())) {
            // Automatic crafting consumption never pulls special-component variants out of
            // storage. Manual terminal withdrawals and JEI's explicit fallback still can.
            return 0L;
        }
        CanonicalKey key = ItemKeyCodec.encode(template, server.registryAccess());
        long available = engine.getAmount(session.recordId, key).amount();
        long want = Math.min(units, available);
        if (want <= 0L) {
            return 0L;
        }
        AmountResult extracted = engine.extract(session.recordId, key, want, false);
        if (!extracted.ok() || extracted.amount() <= 0L) {
            return 0L;
        }
        session.viewVersion++;
        refresh(player, session);
        return extracted.amount();
    }

    /** True only when the stack has purely default components for its item. */
    static boolean isPlainStack(ItemStack stack, net.minecraft.core.HolderLookup.Provider registries) {
        if (stack.isEmpty()) {
            return false;
        }
        return ItemKeyCodec.encode(stack, registries)
                .equals(ItemKeyCodec.defaultStackKey(stack.getItem(), registries));
    }

    private void reportInsertFailure(ServerPlayer player, Session session, AmountResult inserted) {
        if (inserted.status() == OperationStatus.NOT_READY) {
            sendNotice(player, session, "terminal.loading");
        } else if (inserted.status() == OperationStatus.BACKPRESSURE) {
            sendNotice(player, session, "terminal.busy");
        }
    }
}
