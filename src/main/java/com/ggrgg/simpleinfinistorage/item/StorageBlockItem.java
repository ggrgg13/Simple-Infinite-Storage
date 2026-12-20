package com.ggrgg.simpleinfinistorage.item;

import java.util.List;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;
import com.ggrgg.simpleinfinistorage.registry.ModComponents;
import com.ggrgg.simpleinfinistorage.storage.RecordId;
import com.ggrgg.simpleinfinistorage.runtime.StorageService;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;

/**
 * Block item whose optional record component makes it a movable view of an existing record. A
 * fresh item has no component; placing it allocates an id. Component mutation during placement is
 * rolled back if the world refused the placement, so a failed placement never consumes or binds.
 */
public final class StorageBlockItem extends BlockItem {
    public StorageBlockItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip,
            TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        // Show the unique storage record this item refers to, never the generic block/item
        // registry id. A fresh unbound item has no record yet by policy, so it gets no id
        // line until placement allocates one or a bound/copied item supplies the component.
        RecordId recordId = stack.get(ModComponents.RECORD_ID.get());
        if (recordId != null) {
            tooltip.add(Component.literal(recordId.toString()).withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    @Override
    public InteractionResult place(BlockPlaceContext context) {
        if (context.getLevel().isClientSide()) {
            return super.place(context);
        }
        StorageService service = StorageService.current();
        if (service == null || !service.available()) {
            return InteractionResult.FAIL;
        }
        ItemStack stack = context.getItemInHand();
        RecordId existing = stack.get(ModComponents.RECORD_ID.get());
        boolean fresh = existing == null;
        RecordId binding = existing;
        boolean componentAdded = false;
        if (binding == null) {
            binding = service.allocateRecord();
            if (binding == null) {
                return InteractionResult.FAIL;
            }
            stack.set(ModComponents.RECORD_ID.get(), binding);
            componentAdded = true;
        } else if (!service.configCopyingEnabled()
                && !service.mayBindExclusively(binding, context.getClickedPos(), context.getLevel())) {
            if (context.getPlayer() != null) {
                context.getPlayer().displayClientMessage(
                        net.minecraft.network.chat.Component.translatable("message.simple_infinite_storage.copy_disabled"),
                        true);
            }
            return InteractionResult.FAIL;
        }
        InteractionResult result;
        try {
            result = super.place(context);
        } catch (RuntimeException e) {
            if (componentAdded) {
                stack.remove(ModComponents.RECORD_ID.get());
            }
            // The record allocated above may remain as an extra empty record after a crash-like
            // failure; records are never deleted automatically by policy.
            throw e;
        }
        if (componentAdded) {
            if (result.consumesAction()) {
                // A fresh placement creates a new record. Leaving the id on a creative stack would
                // turn the still-held source item into a copy; strip it after the block entity
                // has captured the binding in setPlacedBy.
                stack.remove(ModComponents.RECORD_ID.get());
                if (fresh && stack.isEmpty()) {
                    // Survival consumed the stack entirely; nothing to restore.
                }
            } else {
                stack.remove(ModComponents.RECORD_ID.get());
            }
        }
        return result;
    }
}
