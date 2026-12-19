package com.ggrgg.simpleinfinistorage.item;

import com.ggrgg.simpleinfinistorage.registry.ModBlocks;
import com.ggrgg.simpleinfinistorage.registry.ModComponents;
import com.ggrgg.simpleinfinistorage.storage.RecordId;

import net.minecraft.world.item.ItemStack;

/** Creates block items carrying a record binding. Never touches the database. */
public final class BoundStacks {
    private BoundStacks() {
    }

    public static ItemStack storage(RecordId id) {
        ItemStack stack = new ItemStack(ModBlocks.STORAGE_ITEM.get());
        if (id != null) {
            stack.set(ModComponents.RECORD_ID.get(), id);
        }
        return stack;
    }

    public static RecordId recordOf(ItemStack stack) {
        return stack == null || stack.isEmpty() ? null : stack.get(ModComponents.RECORD_ID.get());
    }
}
