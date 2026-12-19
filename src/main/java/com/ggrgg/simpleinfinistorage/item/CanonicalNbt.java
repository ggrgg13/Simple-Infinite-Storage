package com.ggrgg.simpleinfinistorage.item;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import net.minecraft.nbt.ByteArrayTag;
import net.minecraft.nbt.ByteTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.ShortTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

/**
 * Deterministic binary encoding of an NBT value. Compound keys are written in sorted order, so
 * two logically equal component maps encode to the same bytes regardless of iteration order or
 * insertion history. List order is preserved because many lists (lore, pages) are ordered data.
 *
 * <p>This is our own canonical container format, not Minecraft's region-file NBT serialization.
 * Canonical key bytes begin with the SISK magic and a format version.</p>
 */
public final class CanonicalNbt {
    private static final byte[] MAGIC = {'S', 'I', 'S', 'K'};
    private static final int VERSION = 1;
    private static final int MAX_DEPTH = 512;
    private static final int MAX_COLLECTION = 16_777_216;

    private CanonicalNbt() {
    }

    public static byte[] write(CompoundTag root) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(128);
            DataOutputStream out = new DataOutputStream(bytes);
            out.write(MAGIC);
            out.writeByte(VERSION);
            out.writeByte(Tag.TAG_COMPOUND);
            writePayload(out, root);
            out.flush();
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("in-memory canonical NBT write failed", e);
        }
    }

    public static CompoundTag read(byte[] data) {
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
            byte[] magic = in.readNBytes(MAGIC.length);
            if (!Arrays.equals(magic, MAGIC)) {
                throw new IOException("not a canonical key payload");
            }
            int version = in.readUnsignedByte();
            if (version != VERSION) {
                throw new IOException("unsupported canonical key payload version " + version);
            }
            byte type = in.readByte();
            if (type != Tag.TAG_COMPOUND) {
                throw new IOException("canonical key root must be a compound");
            }
            Tag root = readPayload(in, type, 0);
            if (in.available() != 0) {
                throw new IOException("trailing bytes after canonical key payload");
            }
            return (CompoundTag) root;
        } catch (IOException e) {
            throw new IllegalArgumentException("malformed canonical key bytes: " + e.getMessage(), e);
        }
    }

    private static void writePayload(DataOutputStream out, Tag tag) throws IOException {
        switch (tag.getId()) {
            case Tag.TAG_BYTE -> out.writeByte(((ByteTag) tag).getAsByte());
            case Tag.TAG_SHORT -> out.writeShort(((ShortTag) tag).getAsShort());
            case Tag.TAG_INT -> out.writeInt(((IntTag) tag).getAsInt());
            case Tag.TAG_LONG -> out.writeLong(((LongTag) tag).getAsLong());
            case Tag.TAG_FLOAT -> out.writeInt(Float.floatToIntBits(((FloatTag) tag).getAsFloat()));
            case Tag.TAG_DOUBLE -> out.writeLong(Double.doubleToLongBits(((DoubleTag) tag).getAsDouble()));
            case Tag.TAG_BYTE_ARRAY -> {
                byte[] value = ((ByteArrayTag) tag).getAsByteArray();
                out.writeInt(value.length);
                out.write(value);
            }
            case Tag.TAG_STRING -> writeString(out, ((StringTag) tag).getAsString());
            case Tag.TAG_LIST -> {
                ListTag list = (ListTag) tag;
                byte elementType = list.getElementType();
                out.writeByte(elementType);
                out.writeInt(list.size());
                for (int i = 0; i < list.size(); i++) {
                    Tag element = list.get(i);
                    if (element.getId() != elementType) {
                        throw new IOException("heterogeneous NBT list");
                    }
                    writePayload(out, element);
                }
            }
            case Tag.TAG_COMPOUND -> {
                CompoundTag compound = (CompoundTag) tag;
                List<String> keys = compound.getAllKeys().stream().sorted().toList();
                out.writeInt(keys.size());
                for (String key : keys) {
                    Tag value = compound.get(key);
                    if (value == null) {
                        throw new IOException("missing compound value for key " + key);
                    }
                    writeString(out, key);
                    out.writeByte(value.getId());
                    writePayload(out, value);
                }
            }
            case Tag.TAG_INT_ARRAY -> {
                int[] value = ((IntArrayTag) tag).getAsIntArray();
                out.writeInt(value.length);
                for (int element : value) {
                    out.writeInt(element);
                }
            }
            case Tag.TAG_LONG_ARRAY -> {
                long[] value = ((LongArrayTag) tag).getAsLongArray();
                out.writeInt(value.length);
                for (long element : value) {
                    out.writeLong(element);
                }
            }
            default -> throw new IOException("unsupported NBT tag type " + tag.getId());
        }
    }

    private static Tag readPayload(DataInputStream in, byte type, int depth) throws IOException {
        if (depth > MAX_DEPTH) {
            throw new IOException("NBT nesting exceeds " + MAX_DEPTH);
        }
        return switch (type) {
            case Tag.TAG_BYTE -> ByteTag.valueOf(in.readByte());
            case Tag.TAG_SHORT -> ShortTag.valueOf(in.readShort());
            case Tag.TAG_INT -> IntTag.valueOf(in.readInt());
            case Tag.TAG_LONG -> LongTag.valueOf(in.readLong());
            case Tag.TAG_FLOAT -> FloatTag.valueOf(Float.intBitsToFloat(in.readInt()));
            case Tag.TAG_DOUBLE -> DoubleTag.valueOf(Double.longBitsToDouble(in.readLong()));
            case Tag.TAG_BYTE_ARRAY -> {
                int length = readLength(in);
                yield new ByteArrayTag(readExact(in, length));
            }
            case Tag.TAG_STRING -> StringTag.valueOf(readString(in));
            case Tag.TAG_LIST -> {
                byte elementType = in.readByte();
                int size = readLength(in);
                if (size > 0 && (elementType < Tag.TAG_END || elementType > Tag.TAG_LONG_ARRAY)) {
                    throw new IOException("invalid NBT list element type " + elementType);
                }
                ListTag list = new ListTag();
                for (int i = 0; i < size; i++) {
                    list.add(readPayload(in, elementType, depth + 1));
                }
                yield list;
            }
            case Tag.TAG_COMPOUND -> {
                int size = readLength(in);
                CompoundTag compound = new CompoundTag();
                String previous = null;
                for (int i = 0; i < size; i++) {
                    String key = readString(in);
                    if (previous != null && previous.compareTo(key) >= 0) {
                        throw new IOException("compound keys are not strictly sorted");
                    }
                    previous = key;
                    byte valueType = in.readByte();
                    compound.put(key, readPayload(in, valueType, depth + 1));
                }
                yield compound;
            }
            case Tag.TAG_INT_ARRAY -> {
                int length = readLength(in);
                int[] value = new int[length];
                for (int i = 0; i < length; i++) {
                    value[i] = in.readInt();
                }
                yield new IntArrayTag(value);
            }
            case Tag.TAG_LONG_ARRAY -> {
                int length = readLength(in);
                long[] value = new long[length];
                for (int i = 0; i < length; i++) {
                    value[i] = in.readLong();
                }
                yield new LongArrayTag(value);
            }
            default -> throw new IOException("unsupported NBT tag type " + type);
        };
    }

    private static int readLength(DataInputStream in) throws IOException {
        int length = in.readInt();
        if (length < 0 || length > MAX_COLLECTION) {
            throw new IOException("invalid collection length " + length);
        }
        return length;
    }

    private static void writeString(DataOutputStream out, String value) throws IOException {
        byte[] utf8 = value.getBytes(StandardCharsets.UTF_8);
        out.writeInt(utf8.length);
        out.write(utf8);
    }

    private static String readString(DataInputStream in) throws IOException {
        int length = readLength(in);
        byte[] utf8 = readExact(in, length);
        return new String(utf8, StandardCharsets.UTF_8);
    }

    private static byte[] readExact(DataInputStream in, int length) throws IOException {
        byte[] bytes = new byte[length];
        try {
            in.readFully(bytes);
        } catch (EOFException e) {
            throw new IOException("truncated canonical key payload", e);
        }
        return bytes;
    }
}
