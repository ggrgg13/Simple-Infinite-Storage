package com.ggrgg.simpleinfinistorage.item;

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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(EphemeralTestServerProvider.class)
class StorageBlockTooltipTest {
    @Test
    void tooltipShowsTheBoundStorageRecordIdAndNeverTheItemRegistryId(MinecraftServer server) {
        String itemId = "simple_infinite_storage:storage_block";
        ItemStack stack = new ItemStack(ModBlocks.STORAGE_ITEM.get());
        List<Component> fresh = stack.getTooltipLines(Item.TooltipContext.EMPTY, null, TooltipFlag.NORMAL);
        assertTrue(fresh.stream().noneMatch(line -> line.getString().equals(itemId)));

        RecordId id = RecordId.of(0x123456789ABCDEF0L, 0x0FEDCBA987654321L);
        stack.set(ModComponents.RECORD_ID.get(), id);
        List<Component> bound = stack.getTooltipLines(Item.TooltipContext.EMPTY, null, TooltipFlag.NORMAL);
        assertTrue(bound.stream().anyMatch(line -> line.getString().equals(id.toString())));
        assertTrue(bound.stream().noneMatch(line -> line.getString().equals(itemId)));
    }

    @Test
    void allThreeBlocksAreStatelessAndHaveNoFacing(MinecraftServer server) {
        for (Block block : List.of(ModBlocks.STORAGE_BLOCK.get(), ModBlocks.EXTENDER_BLOCK.get(),
                ModBlocks.IO_BLOCK.get())) {
            BlockState state = block.defaultBlockState();
            assertTrue(state.getProperties().isEmpty(), block + " must have no facing or other state");
        }
    }
}
