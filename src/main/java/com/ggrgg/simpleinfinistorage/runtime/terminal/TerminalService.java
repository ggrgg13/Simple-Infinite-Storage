package com.ggrgg.simpleinfinistorage.runtime.terminal;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

import com.ggrgg.simpleinfinistorage.block.MainStorageBlockEntity;
import com.ggrgg.simpleinfinistorage.block.ExtenderBlock;
import com.ggrgg.simpleinfinistorage.block.MainStorageBlock;
import com.ggrgg.simpleinfinistorage.item.ItemKeyCodec;
import com.ggrgg.simpleinfinistorage.network.TerminalPayloads;
import com.ggrgg.simpleinfinistorage.runtime.StorageService;
import com.ggrgg.simpleinfinistorage.storage.AmountResult;
import com.ggrgg.simpleinfinistorage.storage.CanonicalKey;
import com.ggrgg.simpleinfinistorage.storage.CompoundResult;
import com.ggrgg.simpleinfinistorage.storage.KeyDelta;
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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server-side terminal sessions. Queries are paged and materialise keys in bounded asynchronous
 * chunks; every mutation is an intent validated and executed here on the server thread. There is
 * deliberately no reach or dimension check: validity comes from the live binding and the session.
 */
public final class TerminalService implements StorageService.ServerTicker {
    private static final Logger LOGGER = LoggerFactory.getLogger("SimpleInfiniteStorage/Terminal");
    public static final int PAGE_SIZE = 45;
    private static final int KEY_CHUNK = 128;
    private static final long MAX_CRAFTS_PER_TICK = 64L;

    private record NameRow(long keyId, long amount, String itemId, String displayName) {
    }

    private static final class QueryJob {
        final Session session;
        final int requestId;
        final String search;
        final int sort;
        final boolean ascending;
        final int requestedPage;
        final boolean scanAll;
        final List<StorageEngine.TypeView> views;
        final List<NameRow> matched = new ArrayList<>();
        int cursor;

        QueryJob(Session session, int requestId, String search, int sort, boolean ascending, int requestedPage,
                 boolean scanAll, List<StorageEngine.TypeView> views) {
            this.session = session;
            this.requestId = requestId;
            this.search = search;
            this.sort = sort;
            this.ascending = ascending;
            this.requestedPage = requestedPage;
            this.scanAll = scanAll;
            this.views = views;
        }
    }

    private static final class CraftBatch {
        final GhostRecipeEngine.Plan plan;
        long remaining;
        long crafted;

        CraftBatch(GhostRecipeEngine.Plan plan, long remaining) {
            this.plan = plan;
            this.remaining = remaining;
        }
    }

    private static final class Session {
        final UUID playerId;
        final long sessionId;
        final BlockPos targetPos;
        final String targetDimension;
        final RecordId recordId;
        long viewVersion;
        long lastQueryNanos;
        String lastSearch = "";
        int lastSort = 0;
        boolean lastAscending = true;
        int lastPage;
        int lastRequestId;
        long lastPreviewStamp;
        QueryJob query;
        final CanonicalKey[] ghost = new CanonicalKey[9];
        GhostRecipeEngine.Plan plan;
        CraftBatch craftBatch;
        boolean previewPending;
        int previewCooldown;
        List<TerminalPayloads.Row> pendingRows = List.of();
        int pendingRequestId = -1;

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
    private GhostRecipeEngine.RecipeIndex recipeIndex;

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
        }
        if (recordId == null) {
            player.displayClientMessage(Component.translatable("message.simple_infinite_storage.invalid_binding"), true);
            return;
        }
        closeExisting(player);
        long sessionId = java.util.concurrent.ThreadLocalRandom.current().nextLong();
        Session session = new Session(player.getUUID(), sessionId, pos, level.dimension().location().toString(), recordId);
        engine.retain(recordId);
        engine.loadRecord(recordId);
        sessions.put(player.getUUID(), session);
        OptionalInt opened = player.openMenu(new MenuProvider() {
            @Override
            public Component getDisplayName() {
                return Component.translatable("screen.simple_infinite_storage.terminal");
            }

            @Override
            public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player ignored) {
                return new TerminalMenu(containerId, inventory, sessionId);
            }
        }, buffer -> buffer.writeLong(sessionId));
        if (opened.isEmpty()) {
            sessions.remove(player.getUUID(), session);
            engineRelease(recordId);
        }
    }

    private void closeExisting(ServerPlayer player) {
        Session old = sessions.remove(player.getUUID());
        if (old != null) {
            old.craftBatch = null;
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
            session.craftBatch = null;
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
        if (sessions.isEmpty()) {
            return;
        }
        List<UUID> stale = new ArrayList<>();
        for (Session session : sessions.values()) {
            ServerPlayer player = server.getPlayerList().getPlayer(session.playerId);
            if (player == null || player.hasDisconnected()) {
                stale.add(session.playerId);
                continue;
            }
            if (session.craftBatch != null) {
                runCraftChunk(player, session, MAX_CRAFTS_PER_TICK);
                continue;
            }
            if (session.previewPending) {
                if (session.previewCooldown > 0) {
                    session.previewCooldown--;
                } else {
                    recomputePreview(player, session, false);
                }
            }
        }
        for (UUID id : stale) {
            Session session = sessions.remove(id);
            if (session != null) {
                session.craftBatch = null;
                session.query = null;
                engineRelease(session.recordId);
            }
        }
    }

    // ------------------------------------------------------------------
    // Paged queries
    // ------------------------------------------------------------------

    public void handleQuery(ServerPlayer player, TerminalPayloads.Query payload) {
        Session session = valid(player, payload.sessionId());
        if (session == null) {
            return;
        }
        String search = payload.search() == null ? "" : payload.search().trim().toLowerCase(Locale.ROOT);
        if (search.length() > 64) {
            search = search.substring(0, 64);
        }
        int sort = Math.max(0, Math.min(2, payload.sort()));
        int page = Math.max(0, Math.min(1_000_000, payload.page()));
        session.lastSearch = search;
        session.lastSort = sort;
        session.lastAscending = payload.ascending();
        session.lastPage = page;
        // Page ids are allocated only by the server so responses from internal refreshes and
        // client queries share one monotonic sequence. The client's counter is advisory.
        int requestId = ++session.lastRequestId;
        startQuery(player, session, requestId, search, sort, payload.ascending(), page);
    }

    private void refresh(ServerPlayer player, Session session) {
        if (sessions.get(player.getUUID()) != session) {
            return;
        }
        int requestId = session.lastRequestId + 1;
        session.lastRequestId = requestId;
        startQuery(player, session, requestId, session.lastSearch, session.lastSort, session.lastAscending,
                session.lastPage);
    }

    private void startQuery(ServerPlayer player, Session session, int requestId, String search, int sort,
                            boolean ascending, int page) {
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
            sendPage(player, session, requestId, state.ordinal(), 0, 0, 0, List.of());
            return;
        }
        List<StorageEngine.TypeView> snapshot = engine.snapshotTypes(session.recordId);
        boolean scanAll = !search.isEmpty() || sort == 0;
        QueryJob job = new QueryJob(session, requestId, search, sort, ascending, page, scanAll, snapshot);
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
            int total = snapshot.size();
            int totalPages = Math.max(1, (total + PAGE_SIZE - 1) / PAGE_SIZE);
            int actualPage = Math.min(page, totalPages - 1);
            int from = Math.min(total, actualPage * PAGE_SIZE);
            int to = Math.min(total, from + PAGE_SIZE);
            List<StorageEngine.TypeView> pageViews = snapshot.subList(from, to);
            fetchPageRows(player, job, pageViews, total, totalPages, actualPage);
        }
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
            sendPage(player, job.session, job.requestId, StorageEngine.State.UNAVAILABLE.ordinal(), 0, 0, 0, List.of());
            return;
        }
        for (int i = from; i < to; i++) {
            StorageEngine.TypeView view = job.views.get(i);
            byte[] bytes = keys.get(view.keyId());
            Optional<ItemStack> decoded = bytes == null ? Optional.empty()
                    : ItemKeyCodec.decode(bytes, server.registryAccess());
            String name = decoded.map(stack -> stack.getHoverName().getString().toLowerCase(Locale.ROOT))
                    .orElse(view.itemId());
            if (job.search.isEmpty() || name.contains(job.search) || view.itemId().toLowerCase(Locale.ROOT).contains(job.search)) {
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
        int totalPages = Math.max(1, (total + PAGE_SIZE - 1) / PAGE_SIZE);
        int actualPage = Math.min(job.requestedPage, totalPages - 1);
        int from = Math.min(total, actualPage * PAGE_SIZE);
        int to = Math.min(total, from + PAGE_SIZE);
        List<StorageEngine.TypeView> pageViews = new ArrayList<>(to - from);
        for (NameRow row : job.matched.subList(from, to)) {
            pageViews.add(new StorageEngine.TypeView(row.keyId(), row.amount(), row.itemId()));
        }
        fetchPageRows(player, job, pageViews, total, totalPages, actualPage);
    }

    private void fetchPageRows(ServerPlayer player, QueryJob job, List<StorageEngine.TypeView> pageViews,
                               int total, int totalPages, int actualPage) {
        if (pageViews.isEmpty()) {
            sendPage(player, job.session, job.requestId, StorageEngine.State.READY.ordinal(), total, totalPages,
                    actualPage, List.of());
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
                        sendPage(player, job.session, job.requestId, StorageEngine.State.UNAVAILABLE.ordinal(), 0, 0,
                                0, List.of());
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
                    sendPage(player, job.session, job.requestId, StorageEngine.State.READY.ordinal(), total, totalPages,
                            actualPage, rows);
                }));
    }

    private void sendPage(ServerPlayer player, Session session, int requestId, int state, int total, int totalPages,
                          int page, List<TerminalPayloads.Row> rows) {
        session.pendingRows = List.copyOf(rows);
        session.pendingRequestId = requestId;
        PacketDistributor.sendToPlayer(player, new TerminalPayloads.Page(session.sessionId, requestId,
                session.viewVersion, page, totalPages, total, state, rows));
    }

    /**
     * Commits the page's slot-to-key routing once the client confirms it is displaying that page.
     * Client-to-server packets are ordered, so every click made against the previous page is
     * handled before this acknowledgement and every later click sees the new routing.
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
    // Vanilla-slot transfers with AE-style storage interactions
    // ------------------------------------------------------------------

    private static long capacityFor(ServerPlayer player, ItemStack unit) {
        int max = unit.getMaxStackSize();
        long capacity = 0L;
        for (ItemStack existing : player.getInventory().items) {
            if (existing.isEmpty()) {
                capacity += max;
            } else if (ItemStack.isSameItemSameComponents(existing, unit)) {
                capacity += Math.max(0, existing.getMaxStackSize() - existing.getCount());
            }
        }
        return capacity;
    }

    private static long giveUnits(ServerPlayer player, ItemStack template, long units) {
        int max = template.getMaxStackSize();
        long remaining = units;
        while (remaining > 0L) {
            int count = (int) Math.min(max, remaining);
            ItemStack stack = template.copy();
            stack.setCount(count);
            if (!player.getInventory().add(stack)) {
                break;
            }
            remaining -= count;
        }
        player.getInventory().setChanged();
        return units - remaining;
    }

    /**
     * Handles one vanilla slot click on a virtual storage row. The routing follows AE2's storage
     * terminal actions, verified in the pinned reference source (MEStorageMenu.handleNetworkInteraction):
     * left picks up a full stack or deposits the held stack; right picks up half a stack or
     * deposits one item; shift-left moves one stack to the inventory; shift-right picks up one
     * item onto the cursor; middle-click adds the type to our ghost crafting grid. Number-key
     * swaps and Q drops are intentionally not storage actions, exactly as in AE2's terminal grid.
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
        // Depositing never needs an existing stored row. In particular, after the last unit of
        // a type is picked up its row becomes empty, and clicking that empty cell with a held
        // stack must put the stack back into storage (AE2 allows placing carried items into any
        // network slot, occupied or empty).
        if (action == StorageClickAction.DEPOSIT_ALL || action == StorageClickAction.DEPOSIT_ONE) {
            depositCarried(player, session, menu, engine,
                    action == StorageClickAction.DEPOSIT_ONE ? 1L : menu.getCarried().getCount());
            menu.broadcastChanges();
            return;
        }
        if (clickType == ClickType.QUICK_CRAFT && !menu.getCarried().isEmpty()) {
            // A click that the client classifies as a one-slot quick-craft drag (left or right)
            // deposits through the same path; repeated storage cells on a drag never duplicate.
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
            case ADD_GHOST -> addGhostFromStored(player, session, key);
            case DEPOSIT_ALL -> depositCarried(player, session, menu, engine, menu.getCarried().getCount());
            case DEPOSIT_ONE -> depositCarried(player, session, menu, engine, 1L);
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
        long given = giveUnits(player, template.copy(), got);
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
     * Shift-click from a player inventory slot. Returns how many units the engine accepted; the
     * caller shrinks the real slot stack by that amount.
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

    private void reportInsertFailure(ServerPlayer player, Session session, AmountResult inserted) {
        if (inserted.status() == OperationStatus.NOT_READY) {
            sendNotice(player, session, "terminal.loading");
        } else if (inserted.status() == OperationStatus.BACKPRESSURE) {
            sendNotice(player, session, "terminal.busy");
        }
    }

    // ------------------------------------------------------------------
    // Ghost crafting
    // ------------------------------------------------------------------

    /** Middle-click on a stored type places one ghost unit in the first free crafting cell. */
    private void addGhostFromStored(ServerPlayer player, Session session, CanonicalKey key) {
        int free = -1;
        for (int i = 0; i < 9; i++) {
            if (session.ghost[i] == null) {
                free = i;
                break;
            }
        }
        if (free < 0) {
            sendNotice(player, session, "terminal.grid_full");
            return;
        }
        session.ghost[free] = key;
        cancelBatch(player, session, "ghost_changed", true);
        recomputePreview(player, session, true);
    }

    public void handleGhost(ServerPlayer player, TerminalPayloads.Ghost payload) {
        Session session = valid(player, payload.sessionId());
        if (session == null) {
            return;
        }
        if (payload.ghostSlot() == -2) {
            java.util.Arrays.fill(session.ghost, null);
        } else {
            if (payload.ghostSlot() < 0 || payload.ghostSlot() >= 9) {
                return;
            }
            if (payload.keyId() == -1L) {
                session.ghost[payload.ghostSlot()] = null;
            } else {
                StorageEngine engine = service.engine();
                if (engine == null || engine.stateOf(session.recordId) != StorageEngine.State.READY) {
                    sendNotice(player, session, "terminal.not_ready");
                    return;
                }
                StorageEngine.TypeView view = engine.typeView(session.recordId, payload.keyId());
                if (view == null) {
                    return;
                }
                byte[] bytes = engine.cachedKey(view.keyId());
                if (bytes == null) {
                    engine.prefetchKey(view.keyId());
                    sendNotice(player, session, "terminal.loading");
                    return;
                }
                session.ghost[payload.ghostSlot()] = new CanonicalKey(bytes, view.itemId());
            }
        }
        cancelBatch(player, session, "ghost_changed", true);
        recomputePreview(player, session, true);
    }

    private GhostRecipeEngine.RecipeIndex index() {
        RecipeManager manager = server.getRecipeManager();
        if (recipeIndex == null || !recipeIndex.sameManager(manager)) {
            recipeIndex = new GhostRecipeEngine.RecipeIndex(manager);
        }
        return recipeIndex;
    }

    private GhostRecipeEngine.Evaluation evaluate(Session session) {
        StorageEngine engine = service.engine();
        if (engine == null) {
            return GhostRecipeEngine.Evaluation.status("unavailable");
        }
        try {
            return GhostRecipeEngine.evaluate(server, index(), engine, session.recordId, session.ghost);
        } catch (RuntimeException e) {
            LOGGER.warn("ghost recipe evaluation failed: {}", e.toString());
            return GhostRecipeEngine.Evaluation.status("error");
        }
    }

    private void recomputePreview(ServerPlayer player, Session session, boolean immediateSend) {
        GhostRecipeEngine.Evaluation evaluation = evaluate(session);
        session.previewPending = "loading".equals(evaluation.status());
        session.previewCooldown = session.previewPending ? 5 : 0;
        session.plan = evaluation.ok() ? evaluation.plan() : null;
        if (immediateSend || !session.previewPending) {
            session.lastPreviewStamp++;
            ItemStack result = evaluation.ok() ? evaluation.plan().result() : ItemStack.EMPTY;
            long craftable = evaluation.ok() ? evaluation.plan().craftable() : 0L;
            List<ItemStack> ghostView = new ArrayList<>(9);
            for (CanonicalKey key : session.ghost) {
                if (key == null) {
                    ghostView.add(ItemStack.EMPTY);
                } else {
                    ghostView.add(ItemKeyCodec.decode(key.bytesUnsafe(), server.registryAccess())
                            .map(stack -> stack.copyWithCount(1)).orElse(ItemStack.EMPTY));
                }
            }
            PacketDistributor.sendToPlayer(player, new TerminalPayloads.Preview(session.sessionId,
                    session.lastPreviewStamp, evaluation.status(), result, craftable, ghostView));
        }
    }

    public void handleCraft(ServerPlayer player, TerminalPayloads.Craft payload) {
        Session session = valid(player, payload.sessionId());
        StorageEngine engine = service.engine();
        if (session == null || engine == null) {
            return;
        }
        int action = payload.action();
        if (action == 2) {
            cancelBatch(player, session, "cancelled", true);
            return;
        }
        if (engine.stateOf(session.recordId) != StorageEngine.State.READY) {
            sendNotice(player, session, "terminal.not_ready");
            return;
        }
        GhostRecipeEngine.Evaluation evaluation = evaluate(session);
        if (!evaluation.ok()) {
            recomputePreview(player, session, true);
            sendNotice(player, session, "craft.status." + evaluation.status());
            return;
        }
        GhostRecipeEngine.Plan plan = evaluation.plan();
        if (action == 0) {
            if (session.craftBatch != null) {
                sendNotice(player, session, "terminal.batch_running");
                return;
            }
            if (plan.craftable() <= 0L) {
                sendNotice(player, session, "craft.insufficient");
                return;
            }
            session.craftBatch = new CraftBatch(plan, 1L);
            runCraftChunk(player, session, 1L);
        } else if (action == 1) {
            long requested = payload.count() <= 0L ? 1L : payload.count();
            long remaining = Math.min(requested, plan.craftable());
            if (remaining <= 0L) {
                sendNotice(player, session, "craft.insufficient");
                return;
            }
            session.craftBatch = new CraftBatch(plan, remaining);
            PacketDistributor.sendToPlayer(player, new TerminalPayloads.Progress(session.sessionId, 0L, remaining, false,
                    "started"));
        }
    }

    private void cancelBatch(ServerPlayer player, Session session, String reason, boolean notify) {
        if (session.craftBatch != null) {
            CraftBatch batch = session.craftBatch;
            session.craftBatch = null;
            if (notify) {
                PacketDistributor.sendToPlayer(player, new TerminalPayloads.Progress(session.sessionId, batch.crafted,
                        batch.remaining, true, reason));
            }
        }
    }

    private void runCraftChunk(ServerPlayer player, Session session, long maxCrafts) {
        CraftBatch batch = session.craftBatch;
        StorageEngine engine = service.engine();
        if (batch == null || engine == null) {
            return;
        }
        ItemStack result = batch.plan.result();
        ItemStack unit = result.copy();
        unit.setCount(1);
        long perCraftUnits = result.getCount();
        long capacity = capacityFor(player, unit);
        long fit = capacity / perCraftUnits;
        long crafts = Math.min(Math.min(maxCrafts, batch.remaining), fit);
        if (crafts <= 0L) {
            finishBatch(player, session, batch, "inventory_full");
            return;
        }
        List<KeyDelta> deltas = new ArrayList<>();
        try {
            for (Map.Entry<CanonicalKey, Long> entry : batch.plan.netPerCraft().entrySet()) {
                long delta = Math.multiplyExact(entry.getValue(), crafts);
                if (delta != 0L) {
                    deltas.add(new KeyDelta(entry.getKey(), delta));
                }
            }
        } catch (ArithmeticException e) {
            finishBatch(player, session, batch, "overflow");
            return;
        }
        CompoundResult applied = engine.executeCompound(session.recordId, deltas, false);
        if (!applied.applied()) {
            finishBatch(player, session, batch, applied.ok() ? applied.reason() : applied.status().name().toLowerCase(Locale.ROOT));
            return;
        }
        long produced = Math.multiplyExact(perCraftUnits, crafts);
        AmountResult withdrawn = engine.extract(session.recordId, batch.plan.resultKey(), produced, false);
        long withdrawnUnits = withdrawn.ok() ? withdrawn.amount() : 0L;
        long given = withdrawnUnits > 0L ? giveUnits(player, result.copy(), withdrawnUnits) : 0L;
        if (given < withdrawnUnits) {
            engine.insert(session.recordId, batch.plan.resultKey(), withdrawnUnits - given);
        }
        batch.crafted += crafts;
        batch.remaining -= crafts;
        session.viewVersion++;
        if (given < produced) {
            finishBatch(player, session, batch, "inventory_full");
            return;
        }
        if (batch.remaining <= 0L) {
            finishBatch(player, session, batch, "done");
        } else {
            PacketDistributor.sendToPlayer(player, new TerminalPayloads.Progress(session.sessionId, batch.crafted,
                    batch.remaining, false, "running"));
        }
    }

    private void finishBatch(ServerPlayer player, Session session, CraftBatch batch, String reason) {
        if (session.craftBatch == batch) {
            session.craftBatch = null;
        }
        PacketDistributor.sendToPlayer(player, new TerminalPayloads.Progress(session.sessionId, batch.crafted,
                batch.remaining, true, reason));
        if (reason.equals("done") || reason.equals("inventory_full") || reason.equals("insufficient")
                || reason.equals("amount_overflow") || reason.equals("overflow")) {
            refresh(player, session);
        }
        if (sessions.get(player.getUUID()) == session) {
            recomputePreview(player, session, true);
        }
    }
}
