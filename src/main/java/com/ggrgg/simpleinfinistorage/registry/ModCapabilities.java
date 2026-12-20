package com.ggrgg.simpleinfinistorage.registry;

import com.ggrgg.simpleinfinistorage.io.IoInputHandler;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;

/**
 * Only the I/O block exposes an item-handler capability, and it is insert-only. Main blocks and
 * Extenders deliberately register nothing here, so hoppers/pipes see no inventory on them.
 */
public final class ModCapabilities {
    private ModCapabilities() {
    }

    public static void register(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, ModBlockEntities.IO_BLOCK.get(),
                (entity, side) -> new IoInputHandler(entity, side));
    }
}
