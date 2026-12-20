package com.ggrgg.simpleinfinistorage.io;

import net.minecraft.world.item.ItemStack;
import net.minecraft.core.Direction;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * Insert-only automation surface of an I/O block. The single reported slot is always empty and
 * extraction always returns empty; the handler holds no items and never publishes a stored type
 * or amount. Each block face has its own handler: a disabled or input-off face refuses the whole
 * offer, otherwise the engine decides atomically with no per-tick input allowance.
 */
public final class IoInputHandler implements IItemHandler {
    private final IoBlockEntity blockEntity;
    private final Direction face;

    public IoInputHandler(IoBlockEntity blockEntity, Direction face) {
        this.blockEntity = blockEntity;
        this.face = face;
    }

    @Override
    public int getSlots() {
        return 1;
    }

    @Override
    public ItemStack getStackInSlot(int slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        if (slot != 0 || stack == null || stack.isEmpty()) {
            return stack == null ? ItemStack.EMPTY : stack;
        }
        return blockEntity.acceptAutomationInput(face, stack, simulate);
    }

    @Override
    public ItemStack extractItem(int slot, int amount, boolean simulate) {
        return ItemStack.EMPTY;
    }

    @Override
    public int getSlotLimit(int slot) {
        return 64;
    }

    @Override
    public boolean isItemValid(int slot, ItemStack stack) {
        return slot == 0 && stack != null && !stack.isEmpty();
    }
}
