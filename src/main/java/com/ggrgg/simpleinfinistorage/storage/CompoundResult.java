package com.ggrgg.simpleinfinistorage.storage;

/**
 * Result of an atomic multi-key operation (crafting, container remainder handling or a compound
 * transfer). A refused or unready operation changes nothing.
 */
public record CompoundResult(OperationStatus status, boolean wouldApply, String reason) {
    public boolean ok() {
        return status == OperationStatus.OK;
    }

    public boolean applied() {
        return status == OperationStatus.OK && wouldApply;
    }

    static CompoundResult refused(OperationStatus status) {
        return new CompoundResult(status, false, status.name());
    }
}
