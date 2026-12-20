package com.ggrgg.simpleinfinistorage.datagen;

import java.util.concurrent.CompletableFuture;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;
import com.ggrgg.simpleinfinistorage.registry.ModBlocks;
import com.ggrgg.simpleinfinistorage.registry.ModTags;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.PackOutput;
import net.minecraft.data.tags.IntrinsicHolderTagsProvider;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.data.ExistingFileHelper;

public final class ModItemTagsProvider extends IntrinsicHolderTagsProvider<Item> {
    public ModItemTagsProvider(PackOutput output, CompletableFuture<HolderLookup.Provider> lookup,
                               ExistingFileHelper helper) {
        super(output, Registries.ITEM, lookup,
                item -> BuiltInRegistries.ITEM.getResourceKey(item).orElseThrow(),
                SimpleInfiniteStorage.MODID, helper);
    }

    @Override
    protected void addTags(HolderLookup.Provider registries) {
        tag(ModTags.Items.HOPPERS).add(Items.HOPPER);
        tag(ModTags.Items.STORAGE_BLOCKS).add(ModBlocks.STORAGE_ITEM.get());
    }
}
