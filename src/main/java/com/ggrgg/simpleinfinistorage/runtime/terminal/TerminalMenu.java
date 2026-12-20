package com.ggrgg.simpleinfinistorage.runtime.terminal;

import java.util.Arrays;
import java.util.List;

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
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Vanilla container menu for the storage terminal. Keeping storage rows and the player inventory
 * in a real {@link AbstractContainerMenu} means ordinary container clicks, drags, number-key
 * swaps, drops and third-party slot interaction mods keep their normal packet path. The 45
 * storage entries are virtual: the server intercepts clicks on them and executes the AE-style
 * take/deposit action against the authoritative storage engine. Player inventory slots are
 * ordinary vanilla slots backed by the player's inventory.
 *
 * <p>The client-side display stacks are driven by the paged view payload, never by the full
 * stored inventory. Slot indices are stable for one session; row identities are only committed
 * for click routing after the client acknowledges that it is displaying that page.</p>
 */
public final class TerminalMenu extends AbstractContainerMenu {
    public static final int STORAGE_SLOTS = TerminalLayout.STORAGE_SLOTS;
    public static final int MAIN_START = STORAGE_SLOTS;
    public static final int MAIN_SLOTS = 27;
    public static final int HOTBAR_START = MAIN_START + MAIN_SLOTS;
    public static final int HOTBAR_SLOTS = 9;
    public static final int TOTAL_SLOTS = HOTBAR_START + HOTBAR_SLOTS;

    private final long sessionId;
    private final long[] rowKeys = new long[STORAGE_SLOTS];
    private final DisplayContainer display = new DisplayContainer(STORAGE_SLOTS);

    /** Client factory entry point; the session id is the only extra data sent with the screen. */
    public TerminalMenu(int containerId, Inventory playerInventory, RegistryFriendlyByteBuf buffer) {
        this(containerId, playerInventory, buffer.readLong());
    }

    /** Creates the common layout; also used server-side with the already allocated session id. */
    public TerminalMenu(int containerId, Inventory playerInventory, long sessionId) {
        super(ModMenus.TERMINAL.get(), containerId);
        this.sessionId = sessionId;
        Arrays.fill(rowKeys, -1L);
        TerminalLayout layout = new TerminalLayout(TerminalLayout.WIDTH, TerminalLayout.HEIGHT);
        for (int i = 0; i < STORAGE_SLOTS; i++) {
            addSlot(new StorageSlot(display, i, layout.storageX(i), layout.storageY(i)));
        }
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

    /** Key currently routed to a virtual slot, or -1 when the slot displays no actionable row. */
    public long rowKey(int slotIndex) {
        if (slotIndex < 0 || slotIndex >= STORAGE_SLOTS) {
            return -1L;
        }
        return rowKeys[slotIndex];
    }

    /**
     * Replaces both the displayed stacks and the click-routing identities. Called on the client
     * immediately when a page arrives; on the server only after the matching acknowledgement.
     */
    public void applyRows(List<TerminalPayloads.Row> rows) {
        Arrays.fill(rowKeys, -1L);
        display.clearContent();
        int count = Math.min(STORAGE_SLOTS, rows.size());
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
        if (slotId >= 0 && slotId < STORAGE_SLOTS) {
            StorageService service = StorageService.current();
            if (service != null && service.available()) {
                service.terminal().handleStorageClick(serverPlayer, this, slotId, button, clickType);
            }
            return;
        }
        // Player inventory, carried stack on the cursor and clicks outside use vanilla behaviour.
        super.clicked(slotId, button, clickType, player);
    }

    /**
     * Shift-click from a player inventory slot deposits the whole stack into storage. Returning
     * an empty stack makes vanilla's quick-move loop stop after this one attempt.
     */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (!(player instanceof ServerPlayer serverPlayer) || index < STORAGE_SLOTS || index >= TOTAL_SLOTS) {
            return ItemStack.EMPTY;
        }
        Slot slot = slots.get(index);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }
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
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        // Binding validity is checked by TerminalService; vanilla proximity would break remote use.
        return player != null && player.isAlive() && !player.isRemoved();
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (player instanceof ServerPlayer serverPlayer) {
            StorageService service = StorageService.current();
            if (service != null) {
                service.terminal().handleClose(serverPlayer, sessionId);
            }
        }
    }

    @Override
    public boolean canDragTo(Slot slot) {
        // Vanilla dragging across player slots is unchanged. Virtual storage rows are handled by
        // explicit click intents, never by vanilla quick-craft distribution.
        return slot.index >= STORAGE_SLOTS && super.canDragTo(slot);
    }

    /** A read-only-from-the-game display slot; its contents are a page snapshot, not an inventory. */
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
