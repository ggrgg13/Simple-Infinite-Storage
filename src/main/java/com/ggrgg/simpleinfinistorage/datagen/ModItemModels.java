package com.ggrgg.simpleinfinistorage.datagen;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;
import com.ggrgg.simpleinfinistorage.registry.ModBlocks;

import net.minecraft.data.PackOutput;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.model.generators.ItemModelProvider;
import net.neoforged.neoforge.common.data.ExistingFileHelper;

public final class ModItemModels extends ItemModelProvider {
    public ModItemModels(PackOutput output, ExistingFileHelper helper) {
        super(output, SimpleInfiniteStorage.MODID, helper);
    }

    @Override
    protected void registerModels() {
        withExistingParent("storage_block",
                ResourceLocation.fromNamespaceAndPath(SimpleInfiniteStorage.MODID, "block/storage_block"));
        ModBlocks.STORAGE_ITEM.getId();
        withExistingParent("io_block", ResourceLocation.fromNamespaceAndPath(SimpleInfiniteStorage.MODID, "block/io_block"));
        withExistingParent("extender_block", ResourceLocation.fromNamespaceAndPath(SimpleInfiniteStorage.MODID, "block/extender_block"));
    }
}
