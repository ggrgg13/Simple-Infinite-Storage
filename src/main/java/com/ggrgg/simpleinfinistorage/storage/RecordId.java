package com.ggrgg.simpleinfinistorage.storage;

import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * A 128-bit storage record identifier. The value is independent of any block, dimension or
 * position; it stays valid for the lifetime of the record.
 */
public record RecordId(long high, long low) implements Comparable<RecordId> {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final HexFormat HEX = HexFormat.of();

    public static RecordId random() {
        return new RecordId(RANDOM.nextLong(), RANDOM.nextLong());
    }

    public static RecordId of(long high, long low) {
        return new RecordId(high, low);
    }

    public static RecordId fromBytes(byte[] bytes) {
        if (bytes == null || bytes.length != 16) {
            throw new IllegalArgumentException("record id must be exactly 16 bytes");
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        return new RecordId(buffer.getLong(), buffer.getLong());
    }

    public static RecordId parse(String text) {
        String trimmed = text == null ? "" : text.trim();
        if (trimmed.length() == 36 && trimmed.charAt(8) == '-' && trimmed.charAt(13) == '-'
                && trimmed.charAt(18) == '-' && trimmed.charAt(23) == '-') {
            trimmed = trimmed.replace("-", "");
        }
        if (trimmed.length() != 32) {
            throw new IllegalArgumentException("record id must be 32 hexadecimal digits");
        }
        byte[] raw = HEX.parseHex(trimmed);
        return fromBytes(raw);
    }

    public byte[] toBytes() {
        return ByteBuffer.allocate(16).putLong(high).putLong(low).array();
    }

    @Override
    public int compareTo(RecordId other) {
        int first = Long.compareUnsigned(high, other.high);
        return first != 0 ? first : Long.compareUnsigned(low, other.low);
    }

    @Override
    public String toString() {
        return HEX.toHexDigits(high) + HEX.toHexDigits(low);
    }
}
