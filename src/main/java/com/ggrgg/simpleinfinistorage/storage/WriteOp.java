package com.ggrgg.simpleinfinistorage.storage;

/**
 * One small durable state change. The engine computes every final value; persistence only writes
 * those values, so unchecked SQL arithmetic can never alter an amount.
 */
public sealed interface WriteOp permits WriteOp.CreateRecord, WriteOp.PutKey, WriteOp.SetEntry,
        WriteOp.RemoveEntry, WriteOp.PutBinding, WriteOp.RemoveBinding, WriteOp.PutPort,
        WriteOp.DeletePort, WriteOp.DeleteRecord {

    record CreateRecord(RecordId recordId, long createdAt) implements WriteOp {
    }

    record PutKey(long keyId, Fingerprint fingerprint, String itemId, byte[] canonicalKey) implements WriteOp {
    }

    record SetEntry(RecordId recordId, long keyId, long amount) implements WriteOp {
        public SetEntry {
            if (amount <= 0L) {
                throw new IllegalArgumentException("stored amount must be positive");
            }
        }
    }

    record RemoveEntry(RecordId recordId, long keyId) implements WriteOp {
    }

    record PutBinding(BlockRef block, RecordId recordId) implements WriteOp {
    }

    record RemoveBinding(BlockRef block) implements WriteOp {
    }

    /** Port settings are an opaque versioned JSON document owned by the I/O layer. */
    record PutPort(PortId portId, String settingsJson) implements WriteOp {
    }

    record DeletePort(PortId portId) implements WriteOp {
    }

    record DeleteRecord(RecordId recordId) implements WriteOp {
    }
}
