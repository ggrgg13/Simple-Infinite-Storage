package com.ggrgg.simpleinfinistorage.io;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.ggrgg.simpleinfinistorage.storage.SelectorContext;

import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;

/**
 * Resolves live item tags for one output tick. A fresh context is cheap and is rebuilt each tick
 * so datapack or mod tag reloads take effect without stale candidate caches.
 */
final class GameSelectorContext implements SelectorContext {
    private final Map<String, Set<String>> tags = new HashMap<>();

    @Override
    public boolean matchesTag(String itemId, String tagId) {
        return tags.computeIfAbsent(tagId, this::resolve).contains(itemId);
    }

    private Set<String> resolve(String tagId) {
        ResourceLocation location = ResourceLocation.tryParse(tagId);
        if (location == null) {
            return Set.of();
        }
        TagKey<Item> key = TagKey.create(Registries.ITEM, location);
        Optional<HolderSet.Named<Item>> set = BuiltInRegistries.ITEM.getTag(key);
        if (set.isEmpty()) {
            return Set.of();
        }
        Set<String> ids = new HashSet<>();
        for (Holder<Item> holder : set.get()) {
            holder.unwrapKey().ifPresent(itemKey -> ids.add(itemKey.location().toString()));
        }
        return ids;
    }
}
