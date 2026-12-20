package com.ggrgg.simpleinfinistorage.io;

import com.ggrgg.simpleinfinistorage.registry.ModMenus;
import com.ggrgg.simpleinfinistorage.storage.SelectorNode;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Real player-inventory container for the I/O editor. The 36 menu slots are the player's actual
 * inventory, so vanilla pickup/split/swap/drag and shift transfers all operate on real stacks.
 * Ghost classification slots are drawn and handled by the screen and are deliberately not in
 * this menu. The network extra data only carries the editor settings document and session id.
 */
public final class IoMenu extends AbstractContainerMenu {
    public static final int SLOT_X = 79;
    public static final int MAIN_Y = 146;
    public static final int HOTBAR_Y = 208;
    public static final int MAIN_SLOTS = 27;
    public static final int HOTBAR_SLOTS = 9;
    private static final int MAX_SETTINGS_CHARS = SelectorNode.MAX_JSON_CHARS * 2 + 2048;

    private final long sessionId;
    private final String settingsJson;

    public IoMenu(int containerId, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        this(containerId, inventory, buffer.readLong(), buffer.readUtf(MAX_SETTINGS_CHARS));
    }

    public IoMenu(int containerId, Inventory inventory, long sessionId, String settingsJson) {
        super(ModMenus.IO_PORT.get(), containerId);
        this.sessionId = sessionId;
        this.settingsJson = settingsJson;
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inventory, 9 + row * 9 + col, SLOT_X + col * 18, MAIN_Y + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inventory, col, SLOT_X + col * 18, HOTBAR_Y));
        }
    }

    public long sessionId() {
        return sessionId;
    }

    public String settingsJson() {
        return settingsJson;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size()) {
            return ItemStack.EMPTY;
        }
        Slot slot = slots.get(index);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        int start;
        int end;
        if (index < MAIN_SLOTS) {
            start = MAIN_SLOTS;
            end = MAIN_SLOTS + HOTBAR_SLOTS;
        } else {
            start = 0;
            end = MAIN_SLOTS;
        }
        if (!moveItemStackTo(stack, start, end, false)) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        return original;
    }

    @Override
    public boolean stillValid(Player player) {
        return true;
    }

    public static void writeExtraData(RegistryFriendlyByteBuf buffer, long sessionId, String settingsJson) {
        buffer.writeLong(sessionId);
        buffer.writeUtf(settingsJson, MAX_SETTINGS_CHARS);
    }
}
