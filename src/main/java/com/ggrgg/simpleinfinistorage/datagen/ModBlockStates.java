package com.ggrgg.simpleinfinistorage.datagen;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;
import com.ggrgg.simpleinfinistorage.registry.ModBlocks;

import net.minecraft.data.PackOutput;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.model.generators.BlockStateProvider;
import net.neoforged.neoforge.client.model.generators.ModelFile;
import net.neoforged.neoforge.common.data.ExistingFileHelper;

public final class ModBlockStates extends BlockStateProvider {
    public ModBlockStates(PackOutput output, ExistingFileHelper helper) {
        super(output, SimpleInfiniteStorage.MODID, helper);
    }

    @Override
    protected void registerStatesAndModels() {
        ModelFile storage = models().orientableWithBottom("storage_block", texture("storage_block_side"),
                texture("storage_block_front"), texture("storage_block_bottom"), texture("storage_block_top"));
        horizontalBlock(ModBlocks.STORAGE_BLOCK.get(), storage);
        ModelFile io = models().orientableWithBottom("io_block", texture("io_block_side"),
                texture("io_block_front"), texture("io_block_bottom"), texture("io_block_top"));
        horizontalBlock(ModBlocks.IO_BLOCK.get(), io);
        simpleBlock(ModBlocks.EXTENDER_BLOCK.get(), models().cubeAll("extender_block", texture("extender_block")));
    }

    private ResourceLocation texture(String name) {
        return modLoc("block/" + name);
    }
}
