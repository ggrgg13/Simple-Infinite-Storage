package com.ggrgg.simpleinfinistorage.io;

import com.ggrgg.simpleinfinistorage.registry.ModBlockEntities;
import com.ggrgg.simpleinfinistorage.runtime.StorageService;
import com.ggrgg.simpleinfinistorage.storage.PortId;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import org.jetbrains.annotations.Nullable;

/**
 * I/O block entity. Saved chunk data contains only a fixed port id; direction, speed, target and
 * selector definitions live in the database row referenced by it. It holds no items.
 */
public final class IoBlockEntity extends BlockEntity {
    private static final String TAG_PORT_ID = "PortId";
    private PortId portId;
    private transient IoService.IoRuntime runtime;

    public IoBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.IO_BLOCK.get(), pos, state);
    }

    public PortId portId() {
        if (portId == null) {
            portId = PortId.random();
            setChanged();
        }
        return portId;
    }

    public IoService.IoRuntime runtime() {
        if (runtime == null) {
            StorageService service = StorageService.current();
            if (service != null && service.io() != null) {
                runtime = service.io().runtimeFor(this);
            }
        }
        return runtime;
    }

    IoService.IoRuntime existingRuntime() {
        return runtime;
    }

    void setRuntime(IoService.IoRuntime runtime) {
        this.runtime = runtime;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putByteArray(TAG_PORT_ID, portId().toBytes());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains(TAG_PORT_ID)) {
            byte[] raw = tag.getByteArray(TAG_PORT_ID);
            if (raw.length == 16) {
                portId = PortId.fromBytes(raw);
            }
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide()) {
            StorageService service = StorageService.current();
            if (service != null) {
                service.structures().invalidate(level.dimension());
                if (service.io() != null) {
                    service.io().register(this);
                }
            }
        }
    }

    @Override
    public void setRemoved() {
        if (runtime != null) {
            runtime.unregister();
            runtime = null;
        }
        super.setRemoved();
    }

    @Nullable
    public ItemStack acceptAutomationInput(Direction face, ItemStack offered, boolean simulate) {
        IoService.IoRuntime currentRuntime = runtime();
        if (currentRuntime == null) {
            return offered;
        }
        return currentRuntime.acceptInput(face, offered, simulate);
    }
}
