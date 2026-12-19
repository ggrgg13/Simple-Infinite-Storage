package com.ggrgg.simpleinfinistorage.network;

import java.util.ArrayList;
import java.util.List;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;
import com.ggrgg.simpleinfinistorage.storage.RecordId;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Bounded terminal protocol. No payload ever carries the complete stored inventory: pages are at
 * most 45 rows, crafting grids nine references, and only the player's own 36 inventory slots are
 * echoed back for rendering.
 */
public final class TerminalPayloads {
    private TerminalPayloads() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(SimpleInfiniteStorage.MODID, path);
    }

    public record Open(long sessionId, RecordId recordId, int state, int pageSize) implements CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(id("terminal_open"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Open> CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeLong(value.sessionId());
                    buffer.writeLong(value.recordId().high());
                    buffer.writeLong(value.recordId().low());
                    buffer.writeVarInt(value.state());
                    buffer.writeVarInt(value.pageSize());
                },
                buffer -> new Open(buffer.readLong(), new RecordId(buffer.readLong(), buffer.readLong()),
                        buffer.readVarInt(), buffer.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client asks for one page. Search is truncated server-side; sort is an enum ordinal. */
    public record Query(long sessionId, int requestId, String search, int sort, boolean ascending, int page)
            implements CustomPacketPayload {
        public static final Type<Query> TYPE = new Type<>(id("terminal_query"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Query> CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeLong(value.sessionId());
                    buffer.writeVarInt(value.requestId());
                    buffer.writeUtf(value.search(), 128);
                    buffer.writeVarInt(value.sort());
                    buffer.writeBoolean(value.ascending());
                    buffer.writeVarInt(value.page());
                },
                buffer -> new Query(buffer.readLong(), buffer.readVarInt(), buffer.readUtf(128), buffer.readVarInt(),
                        buffer.readBoolean(), buffer.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record Row(long keyId, long amount, boolean known, ItemStack stack) {
        public static final StreamCodec<RegistryFriendlyByteBuf, Row> CODEC = StreamCodec.of(
                (buffer, row) -> {
                    buffer.writeLong(row.keyId());
                    buffer.writeLong(row.amount());
                    buffer.writeBoolean(row.known());
                    ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, row.stack());
                },
                buffer -> new Row(buffer.readLong(), buffer.readLong(), buffer.readBoolean(),
                        ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer)));
    }

    public record Page(long sessionId, int requestId, long viewVersion, int page, int totalPages, int totalMatched,
                      int state, List<Row> rows, List<ItemStack> playerInventory) implements CustomPacketPayload {
        public static final Type<Page> TYPE = new Type<>(id("terminal_page"));

        private static List<ItemStack> readInventory(RegistryFriendlyByteBuf buffer) {
            int size = buffer.readVarInt();
            if (size < 0 || size > 64) {
                throw new IllegalArgumentException("invalid player inventory snapshot size " + size);
            }
            List<ItemStack> result = new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                result.add(ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer));
            }
            return result;
        }

        public static final StreamCodec<RegistryFriendlyByteBuf, Page> CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeLong(value.sessionId());
                    buffer.writeVarInt(value.requestId());
                    buffer.writeLong(value.viewVersion());
                    buffer.writeVarInt(value.page());
                    buffer.writeVarInt(value.totalPages());
                    buffer.writeVarInt(value.totalMatched());
                    buffer.writeVarInt(value.state());
                    buffer.writeVarInt(value.rows().size());
                    for (Row row : value.rows()) {
                        Row.CODEC.encode(buffer, row);
                    }
                    buffer.writeVarInt(value.playerInventory().size());
                    for (ItemStack stack : value.playerInventory()) {
                        ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, stack);
                    }
                },
                buffer -> {
                    long sessionId = buffer.readLong();
                    int requestId = buffer.readVarInt();
                    long version = buffer.readLong();
                    int page = buffer.readVarInt();
                    int totalPages = buffer.readVarInt();
                    int totalMatched = buffer.readVarInt();
                    int state = buffer.readVarInt();
                    int count = buffer.readVarInt();
                    if (count < 0 || count > 64) {
                        throw new IllegalArgumentException("invalid terminal page row count " + count);
                    }
                    List<Row> rows = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) {
                        rows.add(Row.CODEC.decode(buffer));
                    }
                    return new Page(sessionId, requestId, version, page, totalPages, totalMatched, state, rows,
                            readInventory(buffer));
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** amount: 0 or negative = one stack, 1..Long.MAX_VALUE = exact cap, Long.MAX_VALUE = fill inventory. */
    public record Take(long sessionId, long keyId, long amount) implements CustomPacketPayload {
        public static final Type<Take> TYPE = new Type<>(id("terminal_take"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Take> CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeLong(value.sessionId());
                    buffer.writeLong(value.keyId());
                    buffer.writeLong(value.amount());
                },
                buffer -> new Take(buffer.readLong(), buffer.readLong(), buffer.readLong()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** mode 0 = whole stack, 1 = one item, 2 = all matching stacks in the player inventory. */
    public record Deposit(long sessionId, int inventorySlot, int mode) implements CustomPacketPayload {
        public static final Type<Deposit> TYPE = new Type<>(id("terminal_deposit"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Deposit> CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeLong(value.sessionId());
                    buffer.writeVarInt(value.inventorySlot());
                    buffer.writeVarInt(value.mode());
                },
                buffer -> new Deposit(buffer.readLong(), buffer.readVarInt(), buffer.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** ghostSlot 0..8 selects a grid cell, keyId -1 clears that cell, keyId -2 clears the grid. */
    public record Ghost(long sessionId, int ghostSlot, long keyId) implements CustomPacketPayload {
        public static final Type<Ghost> TYPE = new Type<>(id("terminal_ghost"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Ghost> CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeLong(value.sessionId());
                    buffer.writeVarInt(value.ghostSlot());
                    buffer.writeLong(value.keyId());
                },
                buffer -> new Ghost(buffer.readLong(), buffer.readVarInt(), buffer.readLong()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** action 0 = craft once, 1 = start bounded shift batch (count), 2 = cancel active batch. */
    public record Craft(long sessionId, int action, long count) implements CustomPacketPayload {
        public static final Type<Craft> TYPE = new Type<>(id("terminal_craft"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Craft> CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeLong(value.sessionId());
                    buffer.writeVarInt(value.action());
                    buffer.writeLong(value.count());
                },
                buffer -> new Craft(buffer.readLong(), buffer.readVarInt(), buffer.readLong()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record Preview(long sessionId, long stamp, String status, ItemStack result, long craftable)
            implements CustomPacketPayload {
        public static final Type<Preview> TYPE = new Type<>(id("terminal_preview"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Preview> CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeLong(value.sessionId());
                    buffer.writeLong(value.stamp());
                    ByteBufCodecs.STRING_UTF8.encode(buffer, value.status());
                    ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, value.result());
                    buffer.writeLong(value.craftable());
                },
                buffer -> new Preview(buffer.readLong(), buffer.readLong(), ByteBufCodecs.STRING_UTF8.decode(buffer),
                        ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer), buffer.readLong()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record Progress(long sessionId, long crafted, long remaining, boolean done, String reason)
            implements CustomPacketPayload {
        public static final Type<Progress> TYPE = new Type<>(id("terminal_progress"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Progress> CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeLong(value.sessionId());
                    buffer.writeLong(value.crafted());
                    buffer.writeLong(value.remaining());
                    buffer.writeBoolean(value.done());
                    ByteBufCodecs.STRING_UTF8.encode(buffer, value.reason());
                },
                buffer -> new Progress(buffer.readLong(), buffer.readLong(), buffer.readLong(), buffer.readBoolean(),
                        ByteBufCodecs.STRING_UTF8.decode(buffer)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Short server notice shown in the terminal status line; the key is translated client-side. */
    public record Notice(long sessionId, String translationKey) implements CustomPacketPayload {
        public static final Type<Notice> TYPE = new Type<>(id("terminal_notice"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Notice> CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeLong(value.sessionId());
                    buffer.writeUtf(value.translationKey(), 128);
                },
                buffer -> new Notice(buffer.readLong(), buffer.readUtf(128)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record Close(long sessionId) implements CustomPacketPayload {
        public static final Type<Close> TYPE = new Type<>(id("terminal_close"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Close> CODEC = StreamCodec.of(
                (buffer, value) -> buffer.writeLong(value.sessionId()), buffer -> new Close(buffer.readLong()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
