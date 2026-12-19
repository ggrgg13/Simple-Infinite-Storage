package com.ggrgg.simpleinfinistorage.storage;

import java.nio.ByteBuffer;
import java.util.HexFormat;

/** Fixed-size identifier of an I/O port row; settings themselves live in the database. */
public record PortId(long high, long low) {
    private static final HexFormat HEX = HexFormat.of();
    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

    public static PortId random() {
        return new PortId(RANDOM.nextLong(), RANDOM.nextLong());
    }

    public byte[] toBytes() {
        return ByteBuffer.allocate(16).putLong(high).putLong(low).array();
    }

    public static PortId fromBytes(byte[] bytes) {
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        return new PortId(buffer.getLong(), buffer.getLong());
    }

    @Override
    public String toString() {
        return HEX.toHexDigits(high) + HEX.toHexDigits(low);
    }
}
