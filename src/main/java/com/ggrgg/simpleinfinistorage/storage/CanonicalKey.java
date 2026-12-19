package com.ggrgg.simpleinfinistorage.storage;

import java.util.Arrays;
import java.util.Objects;

/**
 * A complete item identity (item plus every data component, count excluded). The bytes are the
 * truth; {@code itemId} is only an index used to find candidate types for selectors.
 */
public final class CanonicalKey {
    private final byte[] bytes;
    private final String itemId;
    private final Fingerprint fingerprint;
    private final int hash;

    public CanonicalKey(byte[] bytes, String itemId) {
        this.bytes = Objects.requireNonNull(bytes, "bytes").clone();
        this.itemId = Objects.requireNonNull(itemId, "itemId");
        this.fingerprint = Fingerprint.of(this.bytes);
        this.hash = this.fingerprint.hashCode() * 31 + this.itemId.hashCode();
    }

    public byte[] bytes() {
        return bytes.clone();
    }

    /** Internal read-only access for encoding and persistence; callers must not modify it. */
    public byte[] bytesUnsafe() {
        return bytes;
    }

    public String itemId() {
        return itemId;
    }

    public Fingerprint fingerprint() {
        return fingerprint;
    }

    public boolean sameBytes(byte[] other) {
        return Arrays.equals(bytes, other);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof CanonicalKey key && hash == key.hash && itemId.equals(key.itemId)
                && Arrays.equals(bytes, key.bytes);
    }

    @Override
    public int hashCode() {
        return hash;
    }

    @Override
    public String toString() {
        return "CanonicalKey[" + itemId + ", " + bytes.length + " bytes]";
    }
}
