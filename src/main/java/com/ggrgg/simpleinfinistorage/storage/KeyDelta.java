package com.ggrgg.simpleinfinistorage.storage;

/** A signed change to one exact type; negative consumes, positive produces. */
public record KeyDelta(CanonicalKey key, long delta) {
    public KeyDelta {
        if (delta == 0L || delta == Long.MIN_VALUE) {
            throw new IllegalArgumentException("delta must be non-zero and not Long.MIN_VALUE");
        }
    }
}
