package com.ggrgg.simpleinfinistorage.block;

import com.ggrgg.simpleinfinistorage.registry.ModBlockEntities;
import com.ggrgg.simpleinfinistorage.runtime.StorageService;
import com.ggrgg.simpleinfinistorage.storage.RecordId;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A placed view onto one record. Its saved data is a fixed 16-byte binding (or absent) and a
 * transient break flag; no stack, count, page or type list can ever enter chunk NBT.
 */
public final class MainStorageBlockEntity extends BlockEntity {
    private static final String TAG_RECORD_ID = "RecordId";
    private static final String TAG_TERMINAL_PREFS = "TerminalPrefs";
    public static final int DEFAULT_TERMINAL_PREFS = 1 << 2;
    private RecordId recordId;
    private int terminalPrefs = DEFAULT_TERMINAL_PREFS;
    private boolean dropHandled;

    public MainStorageBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.STORAGE.get(), pos, state);
    }

    public RecordId recordId() {
        return recordId;
    }

    public void bind(RecordId id) {
        this.recordId = id;
        setChanged();
    }

    public boolean isDropHandled() {
        return dropHandled;
    }

    public int terminalPrefs() {
        return terminalPrefs;
    }

    public void setTerminalPrefs(int prefs) {
        if (terminalPrefs != prefs) {
            terminalPrefs = prefs;
            setChanged();
        }
    }

    public void markDropHandled() {
        this.dropHandled = true;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (recordId != null) {
            tag.putByteArray(TAG_RECORD_ID, recordId.toBytes());
        }
        tag.putInt(TAG_TERMINAL_PREFS, terminalPrefs);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains(TAG_RECORD_ID)) {
            byte[] raw = tag.getByteArray(TAG_RECORD_ID);
            if (raw.length == 16) {
                recordId = RecordId.fromBytes(raw);
            }
        }
        if (tag.contains(TAG_TERMINAL_PREFS)) {
            terminalPrefs = tag.getInt(TAG_TERMINAL_PREFS);
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide() && recordId != null) {
            StorageService service = StorageService.current();
            if (service != null) {
                service.onBlockEntityLoaded(StorageService.refOf(level, worldPosition), recordId);
            }
        }
    }
}
