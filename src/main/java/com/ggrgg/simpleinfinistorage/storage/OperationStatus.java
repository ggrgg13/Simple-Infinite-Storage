package com.ggrgg.simpleinfinistorage.storage;

/** Outcome of an engine operation. Only {@link #OK} permits a non-zero accepted count. */
public enum OperationStatus {
    OK,
    /** The record exists but its directory or a required key is still being read. */
    NOT_READY,
    /** The database failed for this record, or the schema is unsupported. */
    UNAVAILABLE,
    /** The record id does not exist (including an explicitly deleted record). */
    NOT_FOUND,
    /** The bounded persistence queue is full; nothing was applied. */
    BACKPRESSURE
}
