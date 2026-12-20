package com.ggrgg.simpleinfinistorage.registry;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;

/**
 * Item tags owned by this mod. Conventional ingredients use NeoForge's {@code c:} tags directly;
 * these two cover categories that have no cross-mod convention yet. Datapacks and other mods can
 * add members to them without changing our recipes.
 */
public final class ModTags {
    private ModTags() {
    }

    public static final class Items {
        /** Anything a player would reasonably call a hopper. Vanilla's hopper is a member by default. */
        public static final TagKey<Item> HOPPERS = tag("hoppers");
        /** Storage blocks that can form the core of an Extender structure. */
        public static final TagKey<Item> STORAGE_BLOCKS = tag("storage_blocks");

        private Items() {
        }

        private static TagKey<Item> tag(String path) {
            return ItemTags.create(ResourceLocation.fromNamespaceAndPath(SimpleInfiniteStorage.MODID, path));
        }
    }
}
