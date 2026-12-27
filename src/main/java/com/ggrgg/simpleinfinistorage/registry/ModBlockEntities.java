package com.ggrgg.simpleinfinistorage.registry;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;
import com.ggrgg.simpleinfinistorage.block.ExtenderBlockEntity;
import com.ggrgg.simpleinfinistorage.block.MainStorageBlockEntity;
import com.ggrgg.simpleinfinistorage.io.IoBlockEntity;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, SimpleInfiniteStorage.MODID);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MainStorageBlockEntity>> STORAGE =
            BLOCK_ENTITIES.register("storage_block", () -> BlockEntityType.Builder
                    .of(MainStorageBlockEntity::new, ModBlocks.STORAGE_BLOCK.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<IoBlockEntity>> IO_BLOCK =
            BLOCK_ENTITIES.register("io_block", () -> BlockEntityType.Builder
                    .of(IoBlockEntity::new, ModBlocks.IO_BLOCK.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ExtenderBlockEntity>> EXTENDER =
            BLOCK_ENTITIES.register("extender_block", () -> BlockEntityType.Builder
                    .of(ExtenderBlockEntity::new, ModBlocks.EXTENDER_BLOCK.get()).build(null));

    private ModBlockEntities() {
    }
}
