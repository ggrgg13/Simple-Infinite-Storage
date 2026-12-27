package com.ggrgg.simpleinfinistorage.block;

import com.ggrgg.simpleinfinistorage.runtime.StorageService;
import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import org.jetbrains.annotations.Nullable;

/**
 * Topology-only block. Its marker block entity carries no record id, items or saved data; it
 * exists so third-party inventory discovery that requires a target block entity (for example
 * Create's Packager filter) can reach the Extender's proxied capability. Right-clicking asks
 * the structure service for the unique loaded main in its face-connected component, and its
 * item-handler capability proxies that main's gated direct inventory. Breaking it is ordinary
 * block removal and never touches storage data.
 */
public final class ExtenderBlock extends BaseEntityBlock {
    public static final MapCodec<ExtenderBlock> CODEC = simpleCodec(ExtenderBlock::new);

    public ExtenderBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ExtenderBlockEntity(pos, state);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        invalidateStructure(level);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        invalidateStructure(level);
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    private static void invalidateStructure(Level level) {
        if (level instanceof ServerLevel serverLevel) {
            StorageService service = StorageService.current();
            if (service != null) {
                service.structures().invalidate(serverLevel.dimension());
            }
        }
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (player.isSecondaryUseActive()) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        return open(level, pos, player);
    }

    @Override
    protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                                                  Player player, BlockHitResult hit) {
        ItemInteractionResult result = open(level, pos, player);
        return result == ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
                ? super.useWithoutItem(state, level, pos, player, hit) : result.result();
    }

    private static ItemInteractionResult open(Level level, BlockPos pos, Player player) {
        if (level.isClientSide()) {
            return ItemInteractionResult.SUCCESS;
        }
        if (player instanceof ServerPlayer serverPlayer) {
            StorageService service = StorageService.current();
            if (service != null && service.available()) {
                service.openStorage(serverPlayer, level, pos, level.getBlockState(pos));
            }
            return ItemInteractionResult.CONSUME;
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState();
    }
}
