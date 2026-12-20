package com.ggrgg.simpleinfinistorage.network;

import java.util.ArrayList;
import java.util.List;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Bounded terminal side-channel for things vanilla container packets do not carry: paged display
 * rows and their 64-bit amounts, search/sort intents, the ghost crafting grid and short notices.
 * The screen and player inventory slots themselves travel through the normal menu protocol.
 * No payload ever carries the complete stored inventory: pages are at most 45 rows and only the
 * player's own inventory is synchronized by the menu.
 */
public final class TerminalPayloads {
    private TerminalPayloads() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(SimpleInfiniteStorage.MODID, path);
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
                      int state, List<Row> rows) implements CustomPacketPayload {
        public static final Type<Page> TYPE = new Type<>(id("terminal_page"));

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
                    return new Page(sessionId, requestId, version, page, totalPages, totalMatched, state, rows);
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Client confirms it is displaying this page. Only then does the server commit the row-key
     * routing used by vanilla slot clicks, so an in-flight click can never hit a newer page.
     */
    public record PageAck(long sessionId, int requestId) implements CustomPacketPayload {
        public static final Type<PageAck> TYPE = new Type<>(id("terminal_page_ack"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PageAck> CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeLong(value.sessionId());
                    buffer.writeVarInt(value.requestId());
                },
                buffer -> new PageAck(buffer.readLong(), buffer.readVarInt()));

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

    /**
     * Authoritative ghost grid and recipe preview. The nine-entry grid is echoed so the client
     * never has to guess whether the server accepted a change while loading keys asynchronously.
     */
    public record Preview(long sessionId, long stamp, String status, ItemStack result, long craftable,
                          List<ItemStack> ghost) implements CustomPacketPayload {
        public static final Type<Preview> TYPE = new Type<>(id("terminal_preview"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Preview> CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeLong(value.sessionId());
                    buffer.writeLong(value.stamp());
                    ByteBufCodecs.STRING_UTF8.encode(buffer, value.status());
                    ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, value.result());
                    buffer.writeLong(value.craftable());
                    buffer.writeVarInt(value.ghost().size());
                    for (ItemStack stack : value.ghost()) {
                        ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, stack);
                    }
                },
                buffer -> {
                    long sessionId = buffer.readLong();
                    long stamp = buffer.readLong();
                    String status = ByteBufCodecs.STRING_UTF8.decode(buffer);
                    ItemStack result = ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer);
                    long craftable = buffer.readLong();
                    int count = buffer.readVarInt();
                    if (count < 0 || count > 9) {
                        throw new IllegalArgumentException("invalid ghost grid size " + count);
                    }
                    List<ItemStack> ghost = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) {
                        ghost.add(ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer));
                    }
                    return new Preview(sessionId, stamp, status, result, craftable, ghost);
                });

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
}
