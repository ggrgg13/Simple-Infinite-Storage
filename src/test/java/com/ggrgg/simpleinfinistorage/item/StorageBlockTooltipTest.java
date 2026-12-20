package com.ggrgg.simpleinfinistorage.item;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import com.ggrgg.simpleinfinistorage.registry.ModBlocks;
import com.ggrgg.simpleinfinistorage.registry.ModComponents;
import com.ggrgg.simpleinfinistorage.storage.RecordId;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(EphemeralTestServerProvider.class)
class StorageBlockTooltipTest {
    @Test
    void tooltipAlwaysShowsTheItemRegistryIdNotTheRecordBinding(MinecraftServer server) {
        ItemStack stack = new ItemStack(ModBlocks.STORAGE_ITEM.get());
        List<Component> fresh = stack.getTooltipLines(Item.TooltipContext.EMPTY, null, TooltipFlag.NORMAL);
        assertEquals("simple_infinite_storage:storage_block", fresh.get(fresh.size() - 1).getString());

        stack.set(ModComponents.RECORD_ID.get(), RecordId.of(0x123456789ABCDEF0L, 0x0FEDCBA987654321L));
        List<Component> bound = stack.getTooltipLines(Item.TooltipContext.EMPTY, null, TooltipFlag.NORMAL);
        assertTrue(bound.stream().anyMatch(line ->
                line.getString().equals("simple_infinite_storage:storage_block")));
    }
}
