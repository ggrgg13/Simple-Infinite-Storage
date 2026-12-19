package com.ggrgg.simpleinfinistorage.network;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;
import com.ggrgg.simpleinfinistorage.storage.IoPortSettings;
import com.ggrgg.simpleinfinistorage.storage.SelectorNode;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Small bounded settings protocol for the I/O block. Selector text is capped at 256 KiB. */
public final class IoPayloads {
    private IoPayloads() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(SimpleInfiniteStorage.MODID, path);
    }

    public record Open(long sessionId, String settingsJson) implements CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(id("io_open"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Open> CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeLong(value.sessionId());
                    buffer.writeUtf(value.settingsJson(), SelectorNode.MAX_JSON_CHARS * 2 + 2048);
                },
                buffer -> new Open(buffer.readLong(), buffer.readUtf(SelectorNode.MAX_JSON_CHARS * 2 + 2048)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record Save(long sessionId, String settingsJson) implements CustomPacketPayload {
        public static final Type<Save> TYPE = new Type<>(id("io_save"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Save> CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeLong(value.sessionId());
                    buffer.writeUtf(value.settingsJson(), SelectorNode.MAX_JSON_CHARS * 2 + 2048);
                },
                buffer -> new Save(buffer.readLong(), buffer.readUtf(SelectorNode.MAX_JSON_CHARS * 2 + 2048)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record Notice(long sessionId, boolean ok, String translationKey) implements CustomPacketPayload {
        public static final Type<Notice> TYPE = new Type<>(id("io_notice"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Notice> CODEC = StreamCodec.of(
                (buffer, value) -> {
                    buffer.writeLong(value.sessionId());
                    buffer.writeBoolean(value.ok());
                    buffer.writeUtf(value.translationKey(), 128);
                },
                buffer -> new Notice(buffer.readLong(), buffer.readBoolean(), buffer.readUtf(128)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record Close(long sessionId) implements CustomPacketPayload {
        public static final Type<Close> TYPE = new Type<>(id("io_close"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Close> CODEC = StreamCodec.of(
                (buffer, value) -> buffer.writeLong(value.sessionId()), buffer -> new Close(buffer.readLong()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
