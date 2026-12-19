package com.ggrgg.simpleinfinistorage.storage;

/**
 * Summary-level administration view. {@code logicalBytes} is an estimate from stored key and row
 * sizes, never a claim about exact SQLite page attribution.
 */
public record RecordSummary(RecordId id, long createdAt, int typeCount, long logicalBytes, int bindingCount) {
}
