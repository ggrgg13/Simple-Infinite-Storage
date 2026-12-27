package com.ggrgg.simpleinfinistorage.registry;

import com.ggrgg.simpleinfinistorage.automation.DirectStorageHandler;
import com.ggrgg.simpleinfinistorage.io.IoInputHandler;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;

/**
 * Item-handler capabilities have two deliberately separate surfaces. The I/O block stays an
 * insert-only endpoint independent of record size. Main blocks and valid Extenders expose the
 * direct virtual inventory, which gates itself on the configured distinct-type limit.
 */
public final class ModCapabilities {
    private ModCapabilities() {
    }

    public static void register(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, ModBlockEntities.IO_BLOCK.get(),
                (entity, side) -> new IoInputHandler(entity, side));
        event.registerBlock(Capabilities.ItemHandler.BLOCK, DirectStorageHandler::getCapability,
                ModBlocks.STORAGE_BLOCK.get(), ModBlocks.EXTENDER_BLOCK.get());
    }
}
