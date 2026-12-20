package com.ggrgg.simpleinfinistorage.item;

import java.util.Optional;

import com.ggrgg.simpleinfinistorage.storage.CanonicalKey;
import com.mojang.serialization.DataResult;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;

/**
 * Minecraft boundary of item identity. Encoding uses the game's single-item codec so every data
 * component (including modded ones known to the running registry) participates, while count is
 * excluded. The resulting NBT is stored in our deterministic canonical byte format.
 */
public final class ItemKeyCodec {
    private ItemKeyCodec() {
    }

    public static CanonicalKey encode(ItemStack stack, HolderLookup.Provider registries) {
        if (stack.isEmpty()) {
            throw new IllegalArgumentException("cannot encode an empty stack as a stored type");
        }
        RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, registries);
        Tag encoded = ItemStack.SINGLE_ITEM_CODEC.encodeStart(ops, stack)
                .getOrThrow(message -> new IllegalArgumentException("cannot encode item identity: " + message));
        if (!(encoded instanceof CompoundTag compound)) {
            throw new IllegalArgumentException("single-item codec did not produce a compound");
        }
        CompoundTag copy = compound.copy();
        // SINGLE_ITEM_CODEC already forces count to one; remove any count defensively so an
        // encoding change can never silently make stack size part of identity.
        copy.remove("count");
        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return new CanonicalKey(CanonicalNbt.write(copy), itemId);
    }

    /**
     * Canonical identity of a brand-new default stack of the same item. Comparing a stored
     * variant with this key classifies renamed, enchanted, damaged, container-filled or otherwise
     * component-carrying stacks as special; item id alone is deliberately not enough.
     */
    public static CanonicalKey defaultStackKey(Item item, HolderLookup.Provider registries) {
        return encode(new ItemStack(item), registries);
    }

    /**
     * Materialises a stored key. Empty means the key cannot currently be resolved (for example a
     * missing mod or a component whose registry entry is absent); the opaque bytes remain stored.
     */
    public static Optional<ItemStack> decode(byte[] canonicalBytes, HolderLookup.Provider registries) {
        CompoundTag compound;
        try {
            compound = CanonicalNbt.read(canonicalBytes);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, registries);
        DataResult<ItemStack> parsed = ItemStack.SINGLE_ITEM_CODEC.parse(ops, compound);
        Optional<ItemStack> result = parsed.result();
        if (result.isEmpty() || result.get().isEmpty()) {
            return Optional.empty();
        }
        ItemStack stack = result.get();
        stack.setCount(1);
        return Optional.of(stack);
    }
}
