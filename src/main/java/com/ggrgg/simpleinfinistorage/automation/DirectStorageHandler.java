package com.ggrgg.simpleinfinistorage.automation;

import java.util.Optional;

import com.ggrgg.simpleinfinistorage.block.ExtenderBlock;
import com.ggrgg.simpleinfinistorage.block.MainStorageBlock;
import com.ggrgg.simpleinfinistorage.block.MainStorageBlockEntity;
import com.ggrgg.simpleinfinistorage.config.ModConfig;
import com.ggrgg.simpleinfinistorage.item.ItemKeyCodec;
import com.ggrgg.simpleinfinistorage.runtime.StorageService;
import com.ggrgg.simpleinfinistorage.storage.AmountResult;
import com.ggrgg.simpleinfinistorage.storage.CanonicalKey;
import com.ggrgg.simpleinfinistorage.storage.RecordId;
import com.ggrgg.simpleinfinistorage.storage.StorageEngine;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.IItemHandler;

import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Standard item-handler view of a main storage block or a valid Extender. Slots are virtual:
 * each stored-type slot shows its exact representative stack with count saturated to the
 * {@code IItemHandler} int ceiling (the interface explicitly permits counts above the item's
 * normal maximum stack size). Insertion goes to the engine under the offered stack's exact
 * identity. A synchronous read model ({@link DirectInventoryProjection}) keeps decoded
 * representative stacks for records eligible for direct exposure, so post-restart display mods
 * do not see transient cold-key empties. Amounts remain 64-bit in the engine; extraction still
 * returns at most one normal stack per call.
 *
 * <p>The view is exposed only while the bound record is ready and has at most the configured
 * number of distinct types ({@code -1} removes that limit). At the inclusive limit existing
 * types remain readable and insertable, but a new type is refused. If another path takes the
 * record above the limit, every operation on this view is refused until the count falls back.
 * The dedicated I/O block is independent of this gate.
 *
 * <p>Client-side capability discovery receives a zero-slot probe instead of the server view.
 * Jade, for example, decides on the client whether to ask the server for inventory data by
 * checking that the block has an item-handler capability. Returning null on a client level makes
 * that check fail before the server ever gets a chance to collect the real stacks. The probe is
 * only a presence signal; it exposes no contents and accepts no transfers.
 */
public final class DirectStorageHandler implements IItemHandler {
    private static final Logger LOGGER = LoggerFactory.getLogger("SimpleInfiniteStorage/DirectInventory");
    private static final IItemHandler CLIENT_DISCOVERY_PROBE = new ClientDiscoveryProbe();

    private final ServerLevel level;
    private final BlockPos pos;

    private DirectStorageHandler(ServerLevel level, BlockPos pos) {
        this.level = level;
        this.pos = pos;
    }

    /**
     * Called for every item-handler capability query on a main block or Extender. Returning a
     * live, self-gating view even above the limit avoids stale cached nulls: callers always see
     * zero slots when the storage is unavailable and the real inventory once it becomes eligible.
     */
    @Nullable
    public static IItemHandler getCapability(Level level, BlockPos pos, BlockState state,
                                             @Nullable BlockEntity blockEntity, @Nullable Direction side) {
        if (level.isClientSide()) {
            // Jade's shouldRequestData runs on the client and only tests capability presence.
            // Its server data provider then obtains the real direct view on the ServerLevel.
            return state.getBlock() instanceof MainStorageBlock || state.getBlock() instanceof ExtenderBlock
                    ? CLIENT_DISCOVERY_PROBE : null;
        }
        if (!(level instanceof ServerLevel serverLevel)) {
            return null;
        }
        StorageService service = StorageService.current();
        if (service == null || !service.available()) {
            return null;
        }
        return new DirectStorageHandler(serverLevel, pos.immutable());
    }

    /** Package-visible for the game test that pins the client discovery-only contract. */
    static IItemHandler clientDiscoveryProbe() {
        return CLIENT_DISCOVERY_PROBE;
    }

    private record View(StorageEngine engine, RecordId recordId, DirectInventoryProjection projection,
                        int types, long limit) {
        int slots() {
            // One slot per stored type plus a trailing empty slot so pipes that only insert into
            // empty slots can still introduce a type. Insertion is routed by offered identity.
            return types < Integer.MAX_VALUE ? types + 1 : types;
        }
    }

    @Nullable
    private View view() {
        StorageService service = StorageService.current();
        if (service == null || !service.available() || !level.isLoaded(pos)) {
            return null;
        }
        BlockState state = level.getBlockState(pos);
        RecordId recordId;
        if (state.getBlock() instanceof MainStorageBlock) {
            if (!(level.getBlockEntity(pos) instanceof MainStorageBlockEntity entity) || entity.isRemoved()) {
                return null;
            }
            recordId = entity.recordId();
        } else if (state.getBlock() instanceof ExtenderBlock) {
            var resolution = service.structures().resolveExtender(level, pos);
            recordId = resolution.valid() ? resolution.recordId() : null;
        } else {
            return null;
        }
        if (recordId == null) {
            return null;
        }
        StorageEngine engine = service.engine();
        if (engine == null) {
            return null;
        }
        if (engine.stateOf(recordId) != StorageEngine.State.READY) {
            engine.loadRecord(recordId);
            return null;
        }
        long limit = ModConfig.MAX_SEARCHABLE_TYPES.get();
        int types = engine.typeCount(recordId);
        if (limit >= 0L && types > limit) {
            return null;
        }
        return new View(engine, recordId, service.directInventory(), types, limit);
    }

    @Override
    public int getSlots() {
        View view = view();
        return view == null ? 0 : view.slots();
    }

    @Override
    public ItemStack getStackInSlot(int slot) {
        View view = view();
        if (view == null || view.types <= 0 || slot < 0 || slot >= view.types) {
            return ItemStack.EMPTY;
        }
        StorageEngine.TypeView type = view.engine.typeAt(view.recordId, slot);
        if (type == null || type.amount() <= 0L) {
            return ItemStack.EMPTY;
        }
        DirectInventoryProjection.DecodedStack decoded = decode(view, type);
        if (decoded == null) {
            return ItemStack.EMPTY;
        }
        // IItemHandler exposes int counts only. Keep the exact representative stack and saturate
        // the visible count at Integer.MAX_VALUE so display mods see as much as the interface
        // can carry; extraction below continues to obey the normal per-stack limit.
        int visible = (int) Math.min(type.amount(), Integer.MAX_VALUE);
        return visible <= 0 ? ItemStack.EMPTY : decoded.unit().copyWithCount(visible);
    }

    @Override
    public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        if (stack == null || stack.isEmpty()) {
            return stack == null ? ItemStack.EMPTY : stack;
        }
        View view = view();
        if (view == null || slot < 0 || slot >= view.slots()) {
            return stack;
        }
        CanonicalKey key;
        try {
            key = ItemKeyCodec.encode(stack, level.registryAccess());
        } catch (RuntimeException e) {
            LOGGER.warn("could not encode offered stack for direct storage insertion: {}", e.toString());
            return stack;
        }
        if (view.limit >= 0L && view.types >= view.limit) {
            // At the inclusive ceiling only an already stored identity may be topped up. A cold
            // existing key first asks the engine to fetch its bytes and is retried by the caller.
            AmountResult existing = view.engine.getAmount(view.recordId, key);
            if (!existing.ok() || existing.amount() <= 0L) {
                return stack;
            }
        }
        int requested = stack.getCount();
        AmountResult result = simulate
                ? view.engine.simulateInsert(view.recordId, key, requested)
                : view.engine.insert(view.recordId, key, requested);
        if (!result.ok() || result.accepted() <= 0L) {
            return stack;
        }
        int accepted = (int) Math.min(requested, result.accepted());
        int remainder = requested - accepted;
        return remainder <= 0 ? ItemStack.EMPTY : stack.copyWithCount(remainder);
    }

    @Override
    public ItemStack extractItem(int slot, int amount, boolean simulate) {
        if (amount <= 0) {
            return ItemStack.EMPTY;
        }
        View view = view();
        if (view == null || view.types <= 0 || slot < 0 || slot >= view.types) {
            return ItemStack.EMPTY;
        }
        StorageEngine.TypeView type = view.engine.typeAt(view.recordId, slot);
        if (type == null || type.amount() <= 0L) {
            return ItemStack.EMPTY;
        }
        DirectInventoryProjection.DecodedStack decoded = decode(view, type);
        if (decoded == null) {
            return ItemStack.EMPTY;
        }
        int requested = (int) Math.min((long) amount, Math.min(type.amount(), decoded.unit().getMaxStackSize()));
        if (requested <= 0) {
            return ItemStack.EMPTY;
        }
        AmountResult result = view.engine.extract(view.recordId, decoded.key(), requested, simulate);
        if (!result.ok() || result.accepted() <= 0L) {
            return ItemStack.EMPTY;
        }
        return decoded.unit().copyWithCount((int) result.accepted());
    }

    @Override
    public int getSlotLimit(int slot) {
        View view = view();
        if (view == null || slot < 0 || slot >= view.slots()) {
            return 0;
        }
        // One virtual slot represents an engine amount up to the signed 64-bit ceiling; the
        // closest IItemHandler representation is a saturated int slot limit.
        return Integer.MAX_VALUE;
    }

    @Override
    public boolean isItemValid(int slot, ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        View view = view();
        if (view == null || slot < 0 || slot >= view.slots()) {
            return false;
        }
        try {
            CanonicalKey key = ItemKeyCodec.encode(stack, level.registryAccess());
            if (view.limit >= 0L && view.types >= view.limit) {
                AmountResult existing = view.engine.getAmount(view.recordId, key);
                return existing.ok() && existing.amount() > 0L;
            }
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Nullable
    private DirectInventoryProjection.DecodedStack decode(View view, StorageEngine.TypeView type) {
        DirectInventoryProjection projection = view.projection;
        DirectInventoryProjection.DecodedStack warmed = projection.get(type.keyId());
        if (warmed != null) {
            return warmed;
        }
        StorageEngine engine = view.engine;
        byte[] bytes = engine.cachedKey(type.keyId());
        if (bytes == null) {
            engine.prefetchKey(type.keyId());
            // A late or evicted read asks the projection to warm this record again. The request
            // is idempotent and never blocks this synchronous handler call.
            projection.request(view.recordId);
            return null;
        }
        Optional<ItemStack> parsed = ItemKeyCodec.decode(bytes, level.registryAccess());
        if (parsed.isEmpty()) {
            return null;
        }
        ItemStack unit = parsed.get();
        unit.setCount(1);
        DirectInventoryProjection.DecodedStack decoded =
                new DirectInventoryProjection.DecodedStack(new CanonicalKey(bytes, type.itemId()), unit);
        projection.put(type.keyId(), decoded);
        return decoded;
    }

    /**
     * Presence-only marker for client-side capability probes such as Jade's request filter.
     * Client code has no authoritative record or projection, so the probe never publishes slots
     * or moves items. Real reads always come from the ServerLevel view above.
     */
    private static final class ClientDiscoveryProbe implements IItemHandler {
        @Override
        public int getSlots() {
            return 0;
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            return ItemStack.EMPTY;
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            return stack;
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            return ItemStack.EMPTY;
        }

        @Override
        public int getSlotLimit(int slot) {
            return 0;
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            return false;
        }
    }
}
