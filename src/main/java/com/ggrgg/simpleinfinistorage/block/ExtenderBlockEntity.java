package com.ggrgg.simpleinfinistorage.block;

import com.ggrgg.simpleinfinistorage.registry.ModBlockEntities;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Empty marker block entity for an Extender. It owns no record, inventory, items or persisted
 * state. The Extender's direct item-handler capability still resolves the unique loaded main
 * through the structure service on every operation. The marker exists only because generic
 * inventory consumers such as Create's Packager reject targets whose block entity is null.
 */
public final class ExtenderBlockEntity extends BlockEntity {
    public ExtenderBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.EXTENDER.get(), pos, state);
    }
}
