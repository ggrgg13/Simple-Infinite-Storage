package com.ggrgg.simpleinfinistorage.datagen;

import java.util.stream.StreamSupport;

import com.ggrgg.simpleinfinistorage.registry.ModBlocks;

import net.minecraft.core.HolderLookup;
import net.minecraft.data.loot.BlockLootSubProvider;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.block.Block;

/**
 * Our blocks drop through explicit lifecycle code because the dropped item must carry the record
 * binding. The table is deliberately empty; it exists so data pack validation is complete and
 * vanilla loot must never produce an unbound duplicate.
 */
public final class ModBlockLoot extends BlockLootSubProvider {
    public ModBlockLoot(HolderLookup.Provider registries) {
        super(java.util.Set.of(), FeatureFlags.REGISTRY.allFlags(), registries);
    }

    @Override
    protected void generate() {
        add(ModBlocks.STORAGE_BLOCK.get(), noDrop());
        dropSelf(ModBlocks.IO_BLOCK.get());
        dropSelf(ModBlocks.EXTENDER_BLOCK.get());
    }

    @Override
    protected Iterable<Block> getKnownBlocks() {
        return () -> StreamSupport.stream(ModBlocks.BLOCKS.getEntries().stream().spliterator(), false)
                .map(holder -> (Block) holder.value()).iterator();
    }
}
