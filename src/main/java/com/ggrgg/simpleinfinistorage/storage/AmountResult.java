package com.ggrgg.simpleinfinistorage.storage;

/** Result of a single-type read, insert or extraction. All amounts are exact signed longs. */
public record AmountResult(OperationStatus status, long amount, long remainder, long resultingAmount) {
    public boolean ok() {
        return status == OperationStatus.OK;
    }

    /** Alias used by insert callers: the number of units actually accepted. */
    public long accepted() {
        return amount;
    }

    static AmountResult refused(OperationStatus status, long requested) {
        return new AmountResult(status, 0L, requested, 0L);
    }
}
