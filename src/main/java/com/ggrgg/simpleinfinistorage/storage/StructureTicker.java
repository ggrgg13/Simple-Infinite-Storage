package com.ggrgg.simpleinfinistorage.storage;

import com.ggrgg.simpleinfinistorage.runtime.StorageService;

/** Placeholder for structure/I/O ticking; replaced by the real subsystems in later phases. */
public final class StructureTicker implements StorageService.ServerTicker {
    @Override
    public void tick(StorageService service) {
        // Intentionally empty until Extenders and I/O exist.
    }
}
