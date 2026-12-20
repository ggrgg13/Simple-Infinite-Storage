package com.ggrgg.simpleinfinistorage.datagen;

import java.util.concurrent.CompletableFuture;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;
import com.ggrgg.simpleinfinistorage.registry.ModBlocks;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.PackOutput;
import net.minecraft.data.tags.IntrinsicHolderTagsProvider;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.common.data.ExistingFileHelper;

public final class ModBlockTagsProvider extends IntrinsicHolderTagsProvider<Block> {
    public ModBlockTagsProvider(PackOutput output, CompletableFuture<HolderLookup.Provider> lookup,
                                ExistingFileHelper helper) {
        super(output, Registries.BLOCK, lookup,
                block -> BuiltInRegistries.BLOCK.getResourceKey(block).orElseThrow(),
                SimpleInfiniteStorage.MODID, helper);
    }

    @Override
    protected void addTags(HolderLookup.Provider registries) {
        // Oak-plank hardness plus the axe mineable tag: wooden tools do not gate drops, but an
        // axe is faster than bare hands and other tools, matching ordinary wooden blocks.
        tag(BlockTags.MINEABLE_WITH_AXE).add(ModBlocks.STORAGE_BLOCK.get(), ModBlocks.EXTENDER_BLOCK.get(),
                ModBlocks.IO_BLOCK.get());
    }
}
