package com.ggrgg.simpleinfinistorage.storage;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** An all-or-nothing unit handed to the single database writer. */
record PersistBatch(List<WriteOp> ops, Set<RecordId> affectedRecords, boolean strict, boolean barrier,
                    CompletableFuture<Void> completion) {
}
