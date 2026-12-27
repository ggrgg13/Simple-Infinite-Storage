package com.ggrgg.simpleinfinistorage.network;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;
import com.ggrgg.simpleinfinistorage.runtime.terminal.TerminalLayout;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Bounded terminal side-channel for data vanilla container packets do not carry: a window of
 * display rows with 64-bit amounts, search/sort/scroll intents and short notices. Slots,
 * crafting, carried stacks and all vanilla gestures travel through the ordinary menu protocol.
 * A window never contains more rows than the fixed number of storage slots the screen renders.
 */
public final class TerminalPayloads {
    /** Must cover the largest dynamic viewport (MAX_ROWS visual rows of nine items each). */
    public static final int MAX_WINDOW_ROWS = TerminalLayout.MAX_ROWS * TerminalLayout.STORAGE_COLS;

    private TerminalPayloads() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(SimpleInfiniteStorage.MODID, path);
    }

    /**
     * Client asks for one window. Search is truncated server-side, sort is an enum ordinal and
     * firstRow is clamped to the current result; the server answers with the actual first row.
     */
    public record Query(long sessionId, int requestId, String search, int sort, boolean ascending, int firstRow)
            implements CustomPacketPayload {
        public static final Type<Query> TYPE = new Type<>(id("terminal_query"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Query> CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeLong(value.sessionId());
                    buffer.writeVarInt(value.requestId());
                    buffer.writeUtf(value.search(), 512);
                    buffer.writeVarInt(value.sort());
                    buffer.writeBoolean(value.ascending());
                    buffer.writeVarInt(value.firstRow());
                },
                buffer -> new Query(buffer.readLong(), buffer.readVarInt(), buffer.readUtf(512), buffer.readVarInt(),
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

    /**
     * Applies keyed amount updates to an already displayed row list in place. Unknown key ids,
     * negative amounts and missing rows are ignored; stacks, known flags and positions are kept.
     */
    public static void applyAmountUpdates(List<Row> rows, List<AmountUpdate> updates) {
        if (rows.isEmpty() || updates.isEmpty()) {
            return;
        }
        Map<Long, Long> amounts = new HashMap<>(updates.size() * 2);
        for (AmountUpdate update : updates) {
            if (update.amount() >= 0L) {
                amounts.put(update.keyId(), update.amount());
            }
        }
        if (amounts.isEmpty()) {
            return;
        }
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            Long amount = amounts.get(row.keyId());
            if (amount != null && amount != row.amount()) {
                rows.set(i, new Row(row.keyId(), amount, row.known(), row.stack()));
            }
        }
    }

    /** One bounded visible window. firstRow is the actual top row after server-side clamping. */
    public record Page(long sessionId, int requestId, long viewVersion, int firstRow, int totalMatched,
                      int state, List<Row> rows) implements CustomPacketPayload {
        public static final Type<Page> TYPE = new Type<>(id("terminal_page"));

        public static final StreamCodec<RegistryFriendlyByteBuf, Page> CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeLong(value.sessionId());
                    buffer.writeVarInt(value.requestId());
                    buffer.writeLong(value.viewVersion());
                    buffer.writeVarInt(value.firstRow());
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
                    int firstRow = buffer.readVarInt();
                    int totalMatched = buffer.readVarInt();
                    int state = buffer.readVarInt();
                    int count = buffer.readVarInt();
                    if (count < 0 || count > MAX_WINDOW_ROWS) {
                        throw new IllegalArgumentException("invalid terminal window row count " + count);
                    }
                    List<Row> rows = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) {
                        rows.add(Row.CODEC.decode(buffer));
                    }
                    return new Page(sessionId, requestId, version, firstRow, totalMatched, state, rows);
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Client confirms it is displaying this window. Only then does the server commit the
     * row-key routing used by vanilla slot clicks, so an in-flight click can never hit a newer
     * search, sort or scroll position.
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

    /** One visible row's updated authoritative amount. */
    public record AmountUpdate(long keyId, long amount) {
        public static final StreamCodec<RegistryFriendlyByteBuf, AmountUpdate> CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeLong(value.keyId());
                    buffer.writeLong(value.amount());
                },
                buffer -> new AmountUpdate(buffer.readLong(), buffer.readLong()));
    }

    /**
     * Server-driven amount-only patch for the window the client already displays. It is sent at
     * most once per server tick after I/O or another external writer changes a record whose
     * membership and name/id order are unchanged. No stack payload, request id, slot re-routing
     * or acknowledgement is involved; the existing menu routing stays valid because every keyId
     * and position is unchanged.
     */
    public record Amounts(long sessionId, long revision, List<AmountUpdate> updates)
            implements CustomPacketPayload {
        public static final Type<Amounts> TYPE = new Type<>(id("terminal_amounts"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Amounts> CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeLong(value.sessionId());
                    buffer.writeLong(value.revision());
                    buffer.writeVarInt(value.updates().size());
                    for (AmountUpdate update : value.updates()) {
                        AmountUpdate.CODEC.encode(buffer, update);
                    }
                },
                buffer -> {
                    long sessionId = buffer.readLong();
                    long revision = buffer.readLong();
                    int count = buffer.readVarInt();
                    if (count < 0 || count > MAX_WINDOW_ROWS) {
                        throw new IllegalArgumentException("invalid terminal amount update count " + count);
                    }
                    List<AmountUpdate> updates = new ArrayList<>(count);
                    for (int i = 0; i < count; i++) {
                        updates.add(AmountUpdate.CODEC.decode(buffer));
                    }
                    return new Amounts(sessionId, revision, updates);
                });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client-selected visible row count that fits its actual logical screen height/GUI scale. */
    public record Viewport(long sessionId, int rows) implements CustomPacketPayload {
        public static final Type<Viewport> TYPE = new Type<>(id("terminal_viewport"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Viewport> CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeLong(value.sessionId());
                    buffer.writeVarInt(value.rows());
                },
                buffer -> new Viewport(buffer.readLong(), buffer.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Per-block remembered terminal preferences: sort, direction, auto-focus, auto-refill. */
    public record Preferences(long sessionId, int mask) implements CustomPacketPayload {
        public static final Type<Preferences> TYPE = new Type<>(id("terminal_preferences"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Preferences> CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeLong(value.sessionId());
                    buffer.writeVarInt(value.mask());
                },
                buffer -> new Preferences(buffer.readLong(), buffer.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * JEI's recipe transfer button asks the server to stock the real 3x3 crafting grid for one
     * crafting recipe. Only the bounded recipe id crosses the wire; the server chooses concrete
     * ingredients from the player inventory first, then exact stored keys. No storage listing is
     * sent to or scanned by the client.
     */
    public record RecipeTransfer(long sessionId, ResourceLocation recipeId) implements CustomPacketPayload {
        public static final Type<RecipeTransfer> TYPE = new Type<>(id("terminal_recipe_transfer"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RecipeTransfer> CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeLong(value.sessionId());
                    buffer.writeUtf(value.recipeId().toString(), 256);
                },
                buffer -> new RecipeTransfer(buffer.readLong(), ResourceLocation.parse(buffer.readUtf(256))));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Short transient server notice; the key is translated and shown client-side. */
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
