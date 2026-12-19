package com.ggrgg.simpleinfinistorage.item;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import com.ggrgg.simpleinfinistorage.registry.ModComponents;
import com.ggrgg.simpleinfinistorage.storage.CanonicalKey;
import com.ggrgg.simpleinfinistorage.storage.RecordId;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * SPD-02 identity corpus on a real NeoForge server: canonical bytes, count exclusion, component
 * sensitivity and opaque unresolvable keys.
 */
@ExtendWith(EphemeralTestServerProvider.class)
class ItemIdentityTest {
    private static CanonicalKey key(ItemStack stack, MinecraftServer server) {
        return ItemKeyCodec.encode(stack, server.registryAccess());
    }

    private static ItemStack roundTrip(ItemStack stack, MinecraftServer server) {
        CanonicalKey key = key(stack, server);
        Optional<ItemStack> decoded = ItemKeyCodec.decode(key.bytesUnsafe(), server.registryAccess());
        assertTrue(decoded.isPresent(), "could not decode " + key);
        return decoded.get();
    }

    private static void assertSameIdentity(ItemStack a, ItemStack b, MinecraftServer server) {
        assertArrayEquals(key(a, server).bytesUnsafe(), key(b, server).bytesUnsafe());
    }

    private static void assertDifferentIdentity(ItemStack a, ItemStack b, MinecraftServer server) {
        assertFalse(Arrays.equals(key(a, server).bytesUnsafe(), key(b, server).bytesUnsafe()));
    }

    @Test
    void plainItemsIgnoreCountAndRoundTripAllVanillaComponents(MinecraftServer server) {
        ItemStack one = new ItemStack(Items.STONE, 1);
        ItemStack sixtyFour = new ItemStack(Items.STONE, 64);
        assertSameIdentity(one, sixtyFour, server);
        assertEquals(1, roundTrip(sixtyFour, server).getCount());

        ItemStack damaged = new ItemStack(Items.DIAMOND_SWORD);
        ItemStack damagedMore = damaged.copy();
        damagedMore.set(DataComponents.DAMAGE, 5);
        assertDifferentIdentity(damaged, damagedMore, server);
        assertEquals(5, roundTrip(damagedMore, server).get(DataComponents.DAMAGE));

        ItemStack named = new ItemStack(Items.DIAMOND_SWORD);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Dawnbreaker"));
        assertDifferentIdentity(damaged, named, server);
        assertEquals(Component.literal("Dawnbreaker"), roundTrip(named, server).get(DataComponents.CUSTOM_NAME));

        ItemStack poison = new ItemStack(Items.POTION);
        poison.set(DataComponents.POTION_CONTENTS, new PotionContents(Potions.POISON));
        ItemStack strongPoison = new ItemStack(Items.POTION);
        strongPoison.set(DataComponents.POTION_CONTENTS, new PotionContents(Potions.STRONG_POISON));
        assertDifferentIdentity(poison, strongPoison, server);
        ItemStack drink = roundTrip(poison, server);
        assertEquals(poison.get(DataComponents.POTION_CONTENTS), drink.get(DataComponents.POTION_CONTENTS));

        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        book.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(Filterable.passThrough("Notes"),
                "Tester", 0, List.of(Filterable.passThrough(Component.literal("first page")),
                Filterable.passThrough(Component.literal("second page"))), true));
        ItemStack bookAgain = book.copy();
        assertSameIdentity(book, bookAgain, server);
        ItemStack bookReordered = new ItemStack(Items.WRITTEN_BOOK);
        bookReordered.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(Filterable.passThrough("Notes"),
                "Tester", 0, List.of(Filterable.passThrough(Component.literal("second page")),
                Filterable.passThrough(Component.literal("first page"))), true));
        assertDifferentIdentity(book, bookReordered, server);
        assertEquals(book.get(DataComponents.WRITTEN_BOOK_CONTENT),
                roundTrip(book, server).get(DataComponents.WRITTEN_BOOK_CONTENT));

        ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
        shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.IRON_INGOT, 5))));
        ItemStack shulkerAgain = new ItemStack(Items.SHULKER_BOX);
        shulkerAgain.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.IRON_INGOT, 5))));
        ItemStack shulkerDifferent = new ItemStack(Items.SHULKER_BOX);
        shulkerDifferent.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.IRON_INGOT, 6))));
        assertSameIdentity(shulker, shulkerAgain, server);
        assertDifferentIdentity(shulker, shulkerDifferent, server);
        assertTrue(roundTrip(shulker, server).has(DataComponents.CONTAINER));
    }

    @Test
    void enchantmentInsertionOrderIsCanonical(MinecraftServer server) {
        var lookup = server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        ItemStack first = new ItemStack(Items.DIAMOND_SWORD);
        first.enchant(lookup.getOrThrow(Enchantments.SHARPNESS), 3);
        first.enchant(lookup.getOrThrow(Enchantments.UNBREAKING), 2);
        ItemStack second = new ItemStack(Items.DIAMOND_SWORD);
        second.enchant(lookup.getOrThrow(Enchantments.UNBREAKING), 2);
        second.enchant(lookup.getOrThrow(Enchantments.SHARPNESS), 3);
        assertSameIdentity(first, second, server);
        ItemStack restored = roundTrip(second, server);
        assertSameIdentity(first, restored, server);
        ItemStack weaker = new ItemStack(Items.DIAMOND_SWORD);
        weaker.enchant(lookup.getOrThrow(Enchantments.SHARPNESS), 2);
        weaker.enchant(lookup.getOrThrow(Enchantments.UNBREAKING), 2);
        assertNotEquals(key(first, server), key(weaker, server));
        assertDifferentIdentity(first, weaker, server);
    }

    @Test
    void syntheticModdedComponentParticipatesAndIsPreserved(MinecraftServer server) {
        ItemStack plain = new ItemStack(Items.GOLD_INGOT);
        ItemStack marked = plain.copy();
        RecordId id = RecordId.of(0x123456789ABCDEF0L, 0x0FEDCBA987654321L);
        marked.set(ModComponents.RECORD_ID.get(), id);
        assertDifferentIdentity(plain, marked, server);
        ItemStack restored = roundTrip(marked, server);
        assertEquals(id, restored.get(ModComponents.RECORD_ID.get()));
        marked.setCount(37);
        assertSameIdentity(marked, roundTrip(marked, server), server);
    }

    @Test
    void missingModItemRemainsOpaqueAndUndecodable(MinecraftServer server) {
        CanonicalKey stone = key(new ItemStack(Items.STONE), server);
        byte[] bytes = stone.bytesUnsafe();
        byte[] original = "minecraft:stone".getBytes(StandardCharsets.UTF_8);
        byte[] replacement = "missingmod:ston".getBytes(StandardCharsets.UTF_8);
        assertEquals(original.length, replacement.length);
        byte[] opaque = bytes.clone();
        int occurrences = 0;
        for (int i = 0; i <= opaque.length - original.length; i++) {
            boolean match = true;
            for (int j = 0; j < original.length; j++) {
                if (opaque[i + j] != original[j]) {
                    match = false;
                    break;
                }
            }
            if (match) {
                System.arraycopy(replacement, 0, opaque, i, replacement.length);
                occurrences++;
            }
        }
        assertTrue(occurrences >= 1);
        assertFalse(Arrays.equals(bytes, opaque));
        assertTrue(ItemKeyCodec.decode(opaque, server.registryAccess()).isEmpty());
        // The opaque payload is still a valid canonical key and survives storage byte-for-byte.
        CanonicalKey preserved = new CanonicalKey(opaque, "missingmod:ston");
        assertArrayEquals(opaque, preserved.bytesUnsafe());
        assertEquals("missingmod:ston", preserved.itemId());
        assertEquals(preserved, new CanonicalKey(preserved.bytesUnsafe(), "missingmod:ston"));
    }
}
