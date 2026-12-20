package com.ggrgg.simpleinfinistorage.block;

import com.ggrgg.simpleinfinistorage.item.BoundStacks;
import com.ggrgg.simpleinfinistorage.registry.ModBlockEntities;
import com.ggrgg.simpleinfinistorage.runtime.StorageService;
import com.ggrgg.simpleinfinistorage.storage.RecordId;
import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.level.storage.loot.LootParams;
import java.util.List;

import org.jetbrains.annotations.Nullable;

public final class MainStorageBlock extends BaseEntityBlock {
    public static final MapCodec<MainStorageBlock> CODEC = simpleCodec(MainStorageBlock::new);
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;

    public MainStorageBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, net.minecraft.core.Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<net.minecraft.world.level.block.Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MainStorageBlockEntity(pos, state);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.isClientSide()) {
            return;
        }
        StorageService service = StorageService.current();
        RecordId id = BoundStacks.recordOf(stack);
        if (service == null) {
            return;
        }
        if (level.getBlockEntity(pos) instanceof MainStorageBlockEntity entity && id != null) {
            entity.bind(id);
            service.bindBlock(StorageService.refOf(level, pos), id);
        }
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (player.isSecondaryUseActive()) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        ItemInteractionResult result = openTerminal(state, level, pos, player);
        if (result != ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION) {
            return result;
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        ItemInteractionResult result = openTerminal(state, level, pos, player);
        if (result == ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION) {
            return super.useWithoutItem(state, level, pos, player, hit);
        }
        return result.result();
    }

    private static ItemInteractionResult openTerminal(BlockState state, Level level, BlockPos pos, Player player) {
        if (level.isClientSide()) {
            return ItemInteractionResult.SUCCESS;
        }
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        StorageService service = StorageService.current();
        if (service == null || !service.available()) {
            serverPlayer.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable("message.simple_infinite_storage.unavailable"), true);
            return ItemInteractionResult.CONSUME;
        }
        service.openStorage(serverPlayer, level, pos, state);
        return ItemInteractionResult.CONSUME;
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide()) {
            StorageService service = StorageService.current();
            if (level.getBlockEntity(pos) instanceof MainStorageBlockEntity entity) {
                RecordId id = entity.recordId();
                entity.markDropHandled();
                if (id != null && service != null) {
                    service.unbindBlock(StorageService.refOf(level, pos));
                }
                // Drop for every game mode and tool quality. Vanilla only calls playerDestroy
                // when the tool can harvest, so relying on that path could remove the block
                // without returning its binding item (and lose the only recovery token).
                if (id != null) {
                    popResource(level, pos, BoundStacks.storage(id));
                }
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    public void playerDestroy(Level level, Player player, BlockPos pos, BlockState state,
                              @Nullable BlockEntity blockEntity, ItemStack tool) {
        if (blockEntity instanceof MainStorageBlockEntity entity && entity.recordId() != null) {
            if (!entity.isDropHandled()) {
                popResource(level, pos, BoundStacks.storage(entity.recordId()));
            }
            return;
        }
        super.playerDestroy(level, player, pos, state, blockEntity, tool);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!level.isClientSide() && !state.is(newState.getBlock())
                && level.getBlockEntity(pos) instanceof MainStorageBlockEntity entity) {
            RecordId id = entity.recordId();
            if (id != null && !entity.isDropHandled()) {
                StorageService service = StorageService.current();
                if (service != null) {
                    service.unbindBlock(StorageService.refOf(level, pos));
                }
                popResource(level, pos, BoundStacks.storage(id));
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        // Drops are produced by our lifecycle methods so every dropped item carries the binding.
        // An empty vanilla table prevents a second unbound drop during explosions or removals.
        return List.of();
    }

    @Override
    public ItemStack getCloneItemStack(BlockState state, HitResult target, LevelReader level, BlockPos pos, Player player) {
        StorageService service = StorageService.current();
        boolean copying = service == null || service.configCopyingEnabled();
        if (!copying) {
            return ItemStack.EMPTY;
        }
        if (level.getBlockEntity(pos) instanceof MainStorageBlockEntity entity && entity.recordId() != null) {
            return BoundStacks.storage(entity.recordId());
        }
        return new ItemStack(this);
    }
}
