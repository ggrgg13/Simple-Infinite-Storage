package com.ggrgg.simpleinfinistorage.runtime.terminal;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import com.ggrgg.simpleinfinistorage.network.TerminalPayloads;
import com.ggrgg.simpleinfinistorage.registry.ModMenus;
import com.ggrgg.simpleinfinistorage.runtime.StorageService;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;

/**
 * Vanilla container menu for the storage terminal. It combines three real slot groups:
 * 45 or more virtual storage rows (fixed at the visible window size), a genuine 3x3
 * {@link TransientCraftingContainer} with a vanilla {@link ResultSlot}, and the player's
 * ordinary inventory slots. Storage-row clicks are intercepted server-side for AE-style
 * network actions; crafting, player inventory, carried stacks, drags and hotkeys use the
 * stock container logic, so normal stacking rules and recipe remainders apply unchanged.
 *
 * <p>The crafting grid holds real items once they are taken from storage or the player
 * inventory. It is transient session state, not persisted inventory. Clearing the grid or
 * closing the terminal returns those items to storage first and falls back to the player
 * inventory/drop path if storage is unavailable.</p>
 */
public final class TerminalMenu extends AbstractContainerMenu {
    public static final int STORAGE_SLOTS = TerminalLayout.DEFAULT_ROWS * TerminalLayout.STORAGE_COLS;
    public static final int CRAFT_START = STORAGE_SLOTS;
    public static final int CRAFT_SLOTS = 9;
    public static final int RESULT_SLOT = CRAFT_START + CRAFT_SLOTS;
    public static final int MAIN_START = RESULT_SLOT + 1;
    public static final int MAIN_SLOTS = 27;
    public static final int HOTBAR_START = MAIN_START + MAIN_SLOTS;
    public static final int HOTBAR_SLOTS = 9;
    public static final int TOTAL_SLOTS = HOTBAR_START + HOTBAR_SLOTS;
    public static final int DEFAULT_ROWS = TerminalLayout.DEFAULT_ROWS;
    /** Menu button id: return every real crafting-grid stack to storage. */
    public static final int BUTTON_CLEAR_CRAFTING = 0;

    private final long sessionId;
    private final int initialPrefs;
    private volatile int prefs;
    private final int rows;
    private final int craftStart;
    private final int resultSlotIndex;
    private final int mainStart;
    private final int hotbarStart;
    private final int totalSlots;
    private final long[] rowKeys = new long[TerminalLayout.MAX_ROWS * TerminalLayout.STORAGE_COLS];
    private final DisplayContainer display = new DisplayContainer(TerminalLayout.MAX_ROWS * TerminalLayout.STORAGE_COLS);
    private final Player owner;
    private final TransientCraftingContainer craftingGrid;
    private final ResultContainer resultContainer;
    private boolean returningCraftingGrid;
    private boolean handoff;

    /** Client factory entry point; the session id is the only extra data sent with the screen. */
    public TerminalMenu(int containerId, Inventory playerInventory, RegistryFriendlyByteBuf buffer) {
        this(containerId, playerInventory, buffer.readLong(), buffer.readInt(), buffer.readInt());
    }

    /** Creates the common layout; also used server-side with the already allocated session id. */
    public TerminalMenu(int containerId, Inventory playerInventory, long sessionId) {
        this(containerId, playerInventory, sessionId, TerminalLayout.DEFAULT_ROWS, 4);
    }

    public TerminalMenu(int containerId, Inventory playerInventory, long sessionId, int requestedRows) {
        this(containerId, playerInventory, sessionId, requestedRows, 4);
    }

    public TerminalMenu(int containerId, Inventory playerInventory, long sessionId, int requestedRows, int initialPrefs) {
        super(ModMenus.TERMINAL.get(), containerId);
        this.sessionId = sessionId;
        this.initialPrefs = initialPrefs;
        this.prefs = initialPrefs;
        TerminalLayout layout = new TerminalLayout(TerminalLayout.WIDTH, TerminalLayout.heightForRows(requestedRows),
                requestedRows);
        this.rows = layout.rows();
        this.craftStart = layout.storageSlots();
        this.resultSlotIndex = craftStart + CRAFT_SLOTS;
        this.mainStart = resultSlotIndex + 1;
        this.hotbarStart = mainStart + MAIN_SLOTS;
        this.totalSlots = hotbarStart + HOTBAR_SLOTS;
        Arrays.fill(rowKeys, -1L);
        this.owner = playerInventory.player;
        this.craftingGrid = new TransientCraftingContainer(this, 3, 3);
        this.resultContainer = new ResultContainer();
        for (int i = 0; i < layout.storageSlots(); i++) {
            addSlot(new StorageSlot(display, i, layout.storageX(i), layout.storageY(i)));
        }
        for (int i = 0; i < CRAFT_SLOTS; i++) {
            addSlot(new Slot(craftingGrid, i, layout.craftX(i), layout.craftY(i)));
        }
        addSlot(new TerminalResultSlot(owner, layout.resultX(), layout.resultY()));
        for (int i = 0; i < MAIN_SLOTS; i++) {
            int inventoryIndex = 9 + i;
            addSlot(new Slot(playerInventory, inventoryIndex, layout.playerX(inventoryIndex),
                    layout.playerY(inventoryIndex)));
        }
        for (int i = 0; i < HOTBAR_SLOTS; i++) {
            addSlot(new Slot(playerInventory, i, layout.playerX(i), layout.playerY(i)));
        }
    }

    public long sessionId() {
        return sessionId;
    }

    public int initialPrefs() {
        return initialPrefs;
    }

    public void setPrefs(int mask) {
        this.prefs = mask;
    }

    public boolean autoRefillEnabled() {
        return (prefs & (1 << 4)) != 0;
    }

    public int rows() {
        return rows;
    }

    public int storageSlots() {
        return craftStart;
    }

    public int craftStart() {
        return craftStart;
    }

    public int resultSlotIndex() {
        return resultSlotIndex;
    }

    public int hotbarStart() {
        return hotbarStart;
    }

    int inventoryStart() {
        return mainStart;
    }

    int totalSlots() {
        return totalSlots;
    }

    /** Key currently routed to a virtual slot, or -1 when the slot displays no actionable row. */
    public long rowKey(int slotIndex) {
        if (slotIndex < 0 || slotIndex >= storageSlots()) {
            return -1L;
        }
        return rowKeys[slotIndex];
    }

    /** Package-visible for server-side integration tests of the real crafting matrix. */
    TransientCraftingContainer craftingGrid() {
        return craftingGrid;
    }

    /**
     * Replaces both the displayed stacks and the click-routing identities. Called on the client
     * immediately when a window arrives; on the server only after the matching acknowledgement.
     */
    public void applyRows(List<TerminalPayloads.Row> rows) {
        Arrays.fill(rowKeys, -1L);
        display.clearContent();
        int count = Math.min(storageSlots(), rows.size());
        for (int i = 0; i < count; i++) {
            TerminalPayloads.Row row = rows.get(i);
            rowKeys[i] = row.keyId();
            if (row.known() && !row.stack().isEmpty()) {
                display.setStoredStack(i, row.stack().copyWithCount(1));
            }
        }
    }

    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        if (slotId >= 0 && slotId < storageSlots()) {
            StorageService service = StorageService.current();
            if (service != null && service.available()) {
                service.terminal().handleStorageClick(serverPlayer, this, slotId, button, clickType);
            }
            return;
        }
        if (slotId == resultSlotIndex && clickType == ClickType.QUICK_MOVE && button == 0
                && autoRefillEnabled()) {
            autoRefillShiftCraft(serverPlayer);
            return;
        }
        // Crafting grid, result, player inventory, carried stack and outside clicks are vanilla.
        super.clicked(slotId, button, clickType, player);
    }

    /** Shift-craft with auto-refill stops at one normal output stack, refilling from storage. */
    private void autoRefillShiftCraft(ServerPlayer player) {
        Slot resultSlot = slots.get(resultSlotIndex);
        ItemStack first = resultSlot.getItem();
        if (first.isEmpty()) {
            return;
        }
        ItemStack expected = first.copy();
        int limit = first.getMaxStackSize();
        int produced = 0;
        int guard = 0;
        while (produced < limit && guard++ < 4096) {
            ItemStack current = resultSlot.getItem();
            if (current.isEmpty() || !ItemStack.isSameItemSameComponents(current, expected)
                    || produced + current.getCount() > limit) {
                break;
            }
            ItemStack moved = quickMoveStack(player, resultSlotIndex);
            if (moved.isEmpty()) {
                break;
            }
            produced += moved.getCount();
        }
        broadcastChanges();
    }

    /**
     * Restores the captured crafting pattern from storage after a vanilla craft consumed the
     * grid. Storage supplies first; only missing amounts fall back to vanilla's grid-based
     * consumption. Different remainders (e.g. empty buckets) go to storage/player/drop before
     * the pattern item is restored, so repeated milk crafts work while milk is stored.
     */
    private void refillFromStorage(ServerPlayer player, ItemStack[] pattern) {
        StorageService service = StorageService.current();
        if (service == null || !service.available()) {
            return;
        }
        for (int i = 0; i < CRAFT_SLOTS; i++) {
            ItemStack before = pattern[i];
            if (before == null || before.isEmpty()) {
                continue;
            }
            ItemStack after = craftingGrid.getItem(i);
            int missing;
            if (ItemStack.isSameItemSameComponents(after, before)) {
                missing = before.getCount() - after.getCount();
            } else {
                missing = before.getCount();
            }
            if (missing <= 0) {
                continue;
            }
            long supplied = service.terminal().refillCraftingStack(player, sessionId, before, missing);
            if (supplied <= 0) {
                continue;
            }
            if (!after.isEmpty() && !ItemStack.isSameItemSameComponents(after, before)) {
                // A vanilla remainder occupied this cell. Keep it before restoring the pattern.
                ItemStack remainder = craftingGrid.removeItemNoUpdate(i);
                long stored = service.terminal().depositFromPlayerSlot(player, sessionId, remainder);
                if (stored > 0) {
                    remainder.shrink((int) Math.min(stored, remainder.getCount()));
                }
                if (!remainder.isEmpty() && !player.getInventory().add(remainder)) {
                    player.drop(remainder, false);
                }
                player.getInventory().setChanged();
                craftingGrid.setItem(i, before.copyWithCount((int) supplied));
            } else if (after.isEmpty()) {
                craftingGrid.setItem(i, before.copyWithCount((int) supplied));
            } else {
                after.grow((int) supplied);
            }
        }
    }

    /** Result slot that executes normal vanilla crafting, then optionally restores from storage. */
    private final class TerminalResultSlot extends ResultSlot {
        TerminalResultSlot(Player player, int x, int y) {
            super(player, craftingGrid, resultContainer, 0, x, y);
        }

        @Override
        public void onTake(Player player, ItemStack stack) {
            ItemStack[] pattern = new ItemStack[CRAFT_SLOTS];
            if (autoRefillEnabled()) {
                for (int i = 0; i < CRAFT_SLOTS; i++) {
                    pattern[i] = craftingGrid.getItem(i).copy();
                }
            }
            super.onTake(player, stack);
            if (autoRefillEnabled() && pattern[0] != null && player instanceof ServerPlayer serverPlayer) {
                refillFromStorage(serverPlayer, pattern);
            }
        }
    }

    /** Vanilla recipe lookup and result refresh for the real crafting matrix. */
    @Override
    public void slotsChanged(Container container) {
        if (container == craftingGrid && !returningCraftingGrid) {
            refreshCraftingResult();
        }
    }

    private void refreshCraftingResult() {
        if (!(owner instanceof ServerPlayer player) || player.level().isClientSide) {
            return;
        }
        CraftingInput input = craftingGrid.asCraftInput();
        ItemStack result = ItemStack.EMPTY;
        Optional<RecipeHolder<CraftingRecipe>> found = player.level().getRecipeManager()
                .getRecipeFor(RecipeType.CRAFTING, input, player.level());
        if (found.isPresent()) {
            RecipeHolder<CraftingRecipe> holder = found.get();
            if (resultContainer.setRecipeUsed(player.level(), player, holder)) {
                ItemStack assembled = holder.value().assemble(input, player.level().registryAccess());
                if (!assembled.isEmpty() && assembled.isItemEnabled(player.level().enabledFeatures())) {
                    result = assembled;
                }
            }
        }
        resultContainer.setItem(0, result);
        broadcastChanges();
    }

    /**
     * Returns the real crafting grid to storage, with player inventory then drop fallback for
     * any remainder. Used by the compact "C" button and automatically when the menu closes.
     */
    void returnCraftingGrid(ServerPlayer player) {
        if (returningCraftingGrid) {
            return;
        }
        returningCraftingGrid = true;
        try {
            StorageService service = StorageService.current();
            for (int i = 0; i < CRAFT_SLOTS; i++) {
                ItemStack stack = craftingGrid.removeItemNoUpdate(i);
                if (stack.isEmpty()) {
                    continue;
                }
                long accepted = 0L;
                if (service != null && service.available()) {
                    accepted = service.terminal().depositFromPlayerSlot(player, sessionId, stack);
                }
                if (accepted > 0L) {
                    stack.shrink((int) Math.min(accepted, stack.getCount()));
                }
                if (!stack.isEmpty()) {
                    if (!player.getInventory().add(stack)) {
                        player.drop(stack, false);
                    }
                }
            }
            resultContainer.setItem(0, ItemStack.EMPTY);
            player.getInventory().setChanged();
            broadcastChanges();
        } finally {
            returningCraftingGrid = false;
        }
    }

    /**
     * Replaces the real grid with a server-planned recipe layout and refreshes the vanilla result
     * preview once. The planner has already removed player stacks and withdrawn stored units.
     */
    void applyRecipeTransferGrid(ItemStack[] placement) {
        returningCraftingGrid = true;
        try {
            for (int i = 0; i < CRAFT_SLOTS; i++) {
                ItemStack stack = placement[i] == null ? ItemStack.EMPTY : placement[i];
                craftingGrid.setItem(i, stack);
            }
        } finally {
            returningCraftingGrid = false;
        }
        refreshCraftingResult();
        broadcastChanges();
    }

    /**
     * Initial viewport negotiation may reopen the menu with a row count that fits the client's
     * GUI scale. Return any real/carried items first, then let the old menu close without
     * terminating the shared terminal session.
     */
    public void prepareForHandoff(ServerPlayer player) {
        returnCraftingGrid(player);
        ItemStack carried = getCarried();
        if (!carried.isEmpty()) {
            if (!player.getInventory().add(carried)) {
                player.drop(carried, false);
            }
            setCarried(ItemStack.EMPTY);
        }
        handoff = true;
    }

    @Override
    public boolean clickMenuButton(Player player, int buttonId) {
        if (buttonId == BUTTON_CLEAR_CRAFTING && player instanceof ServerPlayer serverPlayer
                && serverPlayer.containerMenu == this) {
            returnCraftingGrid(serverPlayer);
            return true;
        }
        return false;
    }

    /**
     * Vanilla shift-click destinations:
     * result -> craft into the player inventory repeatedly (stock quick-move loop);
     * crafting-grid stacks -> player inventory; player inventory stacks -> storage network.
     * Storage rows use their own AE-style quick-move handler before vanilla reaches this method.
     */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (!(player instanceof ServerPlayer serverPlayer) || index < 0 || index >= totalSlots) {
            return ItemStack.EMPTY;
        }
        Slot slot = slots.get(index);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        if (index == resultSlotIndex) {
            // Same shape as vanilla CraftingMenu: move one result stack, then onTake consumes
            // ingredients and inserts remainders. AbstractContainerMenu's quick-move loop calls
            // us again while the next preview is the same item, so shift-click crafts repeatedly.
            ItemStack result = slot.getItem();
            ItemStack original = result.copy();
            if (!moveItemStackTo(result, mainStart, totalSlots, true)) {
                return ItemStack.EMPTY;
            }
            if (result.isEmpty()) {
                slot.setByPlayer(ItemStack.EMPTY);
            } else {
                slot.setChanged();
            }
            slot.onTake(player, result);
            return original;
        }
        if (index >= craftStart && index < craftStart + CRAFT_SLOTS) {
            ItemStack stack = slot.getItem();
            ItemStack original = stack.copy();
            if (!moveItemStackTo(stack, mainStart, totalSlots, false)) {
                return ItemStack.EMPTY;
            }
            if (stack.isEmpty()) {
                slot.setByPlayer(ItemStack.EMPTY);
            } else {
                slot.setChanged();
            }
            if (stack.getCount() == original.getCount()) {
                return ItemStack.EMPTY;
            }
            slot.onTake(player, stack);
            return original;
        }
        if (index >= mainStart && index < totalSlots) {
            StorageService service = StorageService.current();
            if (service == null || !service.available()) {
                return ItemStack.EMPTY;
            }
            ItemStack stack = slot.getItem();
            long accepted = service.terminal().depositFromPlayerSlot(serverPlayer, sessionId, stack);
            if (accepted > 0L) {
                stack.shrink((int) Math.min(accepted, stack.getCount()));
                slot.setChanged();
            }
            // Stop vanilla's loop after this one deposit attempt.
            return ItemStack.EMPTY;
        }
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        // Binding validity is checked by TerminalService; vanilla proximity would break remote use.
        return player != null && player.isAlive() && !player.isRemoved();
    }

    @Override
    public void removed(Player player) {
        if (player instanceof ServerPlayer serverPlayer && !handoff) {
            returnCraftingGrid(serverPlayer);
            StorageService service = StorageService.current();
            if (service != null) {
                service.terminal().handleClose(serverPlayer, sessionId);
            }
        }
        super.removed(player);
    }

    @Override
    public boolean canDragTo(Slot slot) {
        // Dragging works on the real crafting grid and player slots, never on virtual rows.
        return slot.index >= storageSlots() && super.canDragTo(slot);
    }

    /** A virtual display slot; its contents are a window snapshot, not a readable inventory. */
    private static final class StorageSlot extends Slot {
        StorageSlot(Container container, int index, int x, int y) {
            super(container, index, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return true;
        }

        @Override
        public boolean mayPickup(Player player) {
            return true;
        }

        @Override
        public int getMaxStackSize() {
            // The displayed stack is always one unit; the real amount is a 64-bit value in storage.
            return 1;
        }
    }

    /** Tiny in-memory container holding at most one display unit per row. */
    private static final class DisplayContainer implements Container {
        private final ItemStack[] stacks;

        DisplayContainer(int size) {
            stacks = new ItemStack[size];
            Arrays.fill(stacks, ItemStack.EMPTY);
        }

        void setStoredStack(int index, ItemStack stack) {
            stacks[index] = stack;
        }

        @Override
        public int getContainerSize() {
            return stacks.length;
        }

        @Override
        public boolean isEmpty() {
            for (ItemStack stack : stacks) {
                if (!stack.isEmpty()) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public ItemStack getItem(int index) {
            return stacks[index];
        }

        @Override
        public ItemStack removeItem(int index, int amount) {
            ItemStack stack = stacks[index];
            if (stack.isEmpty() || amount <= 0) {
                return ItemStack.EMPTY;
            }
            ItemStack taken = stack.split(amount);
            if (stack.isEmpty()) {
                stacks[index] = ItemStack.EMPTY;
            }
            return taken;
        }

        @Override
        public ItemStack removeItemNoUpdate(int index) {
            ItemStack stack = stacks[index];
            stacks[index] = ItemStack.EMPTY;
            return stack;
        }

        @Override
        public void setItem(int index, ItemStack stack) {
            stacks[index] = stack;
        }

        @Override
        public void setChanged() {
        }

        @Override
        public boolean stillValid(Player player) {
            return true;
        }

        @Override
        public boolean canPlaceItem(int index, ItemStack stack) {
            return true;
        }

        @Override
        public void clearContent() {
            Arrays.fill(stacks, ItemStack.EMPTY);
        }
    }
}
