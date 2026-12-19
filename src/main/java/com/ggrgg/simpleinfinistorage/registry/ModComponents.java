package com.ggrgg.simpleinfinistorage.registry;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;
import com.ggrgg.simpleinfinistorage.storage.RecordId;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Fixed-size binding data carried by a stored block item. Items without this component are fresh
 * and receive a record id only when placed.
 */
public final class ModComponents {
    public static final DeferredRegister<DataComponentType<?>> COMPONENTS =
            DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, SimpleInfiniteStorage.MODID);

    public static final Codec<RecordId> RECORD_ID_CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.LONG.fieldOf("high").forGetter(RecordId::high),
            Codec.LONG.fieldOf("low").forGetter(RecordId::low)).apply(instance, RecordId::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, RecordId> RECORD_ID_STREAM =
            StreamCodec.of((buffer, id) -> {
                buffer.writeLong(id.high());
                buffer.writeLong(id.low());
            }, buffer -> new RecordId(buffer.readLong(), buffer.readLong()));

    public static final DeferredHolder<DataComponentType<?>, DataComponentType<RecordId>> RECORD_ID =
            COMPONENTS.register("record_id", () -> DataComponentType.<RecordId>builder()
                    .persistent(RECORD_ID_CODEC)
                    .networkSynchronized(RECORD_ID_STREAM)
                    .cacheEncoding()
                    .build());

    private ModComponents() {
    }
}
