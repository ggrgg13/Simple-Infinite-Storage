package com.ggrgg.simpleinfinistorage.search;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.neoforged.fml.ModList;

/**
 * Adapts a concrete stack to search facts. Output rules only request stable facts (item id, mod
 * id and live item tags); display names and tooltip text are materialised only for the terminal.
 */
public final class ItemSearchFacts implements SearchQuery.Facts {
    private final ItemStack stack;
    private final String itemId;
    private final HolderLookup.Provider registries;
    private final boolean displayFacts;
    private List<String> tagIds;
    private String displayName;
    private String modName;
    private String tooltip;

    private ItemSearchFacts(ItemStack stack, String itemId, HolderLookup.Provider registries, boolean displayFacts) {
        this.stack = stack;
        this.itemId = itemId;
        this.registries = registries;
        this.displayFacts = displayFacts;
    }

    public static ItemSearchFacts forTerminal(ItemStack stack, HolderLookup.Provider registries) {
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return new ItemSearchFacts(stack, id, registries, true);
    }

    public static ItemSearchFacts forOutput(ItemStack stack) {
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return new ItemSearchFacts(stack, id, null, false);
    }

    @Override
    public String itemId() {
        return itemId;
    }

    @Override
    public String displayName() {
        if (displayName == null) {
            displayName = displayFacts ? normalize(stack.getHoverName().getString()) : "";
        }
        return displayName;
    }

    @Override
    public String modId() {
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return key.getNamespace();
    }

    @Override
    public String modName() {
        if (modName == null) {
            if (!displayFacts) {
                modName = "";
            } else {
                String id = modId();
                modName = normalize(ModList.get().getModContainerById(id)
                        .map(container -> container.getModInfo().getDisplayName()).orElse(id));
            }
        }
        return modName;
    }

    @Override
    public String tooltipText() {
        if (tooltip == null) {
            if (!displayFacts) {
                tooltip = "";
            } else {
                StringBuilder text = new StringBuilder();
                Item.TooltipContext context = registries == null ? Item.TooltipContext.EMPTY
                        : Item.TooltipContext.of(registries);
                List<Component> lines = stack.getTooltipLines(context, null, TooltipFlag.NORMAL);
                for (Component line : lines) {
                    text.append(line.getString());
                }
                tooltip = text.toString().toLowerCase(Locale.ROOT).replace(" ", "");
            }
        }
        return tooltip;
    }

    @Override
    public boolean hasTagMatching(String lowerTerm) {
        if (tagIds == null) {
            tagIds = new ArrayList<>();
            stack.getTags().forEach(this::addTag);
        }
        for (String tagId : tagIds) {
            if (lowerTerm.contains(":")) {
                if (tagId.contains(lowerTerm)) {
                    return true;
                }
            } else {
                int colon = tagId.indexOf(':');
                String namespace = colon < 0 ? "" : tagId.substring(0, colon);
                String path = colon < 0 ? tagId : tagId.substring(colon + 1);
                if (namespace.contains(lowerTerm) || path.contains(lowerTerm)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void addTag(TagKey<Item> tag) {
        tagIds.add(tag.location().toString());
    }

    private static String normalize(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }
}
