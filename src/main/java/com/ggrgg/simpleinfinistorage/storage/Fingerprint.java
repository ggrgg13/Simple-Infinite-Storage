package com.ggrgg.simpleinfinistorage.storage;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * A 128-bit lookup accelerator derived from canonical key bytes. It is never proof of identity:
 * every match is confirmed by comparing the complete bytes.
 */
public record Fingerprint(long high, long low) {
    public static Fingerprint of(byte[] canonicalKey) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonicalKey);
            ByteBuffer buffer = ByteBuffer.wrap(digest);
            return new Fingerprint(buffer.getLong(), buffer.getLong());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime", e);
        }
    }
}
