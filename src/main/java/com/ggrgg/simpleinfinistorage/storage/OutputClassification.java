package com.ggrgg.simpleinfinistorage.storage;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.ggrgg.simpleinfinistorage.search.ItemSearchFacts;
import com.ggrgg.simpleinfinistorage.search.SearchQuery;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;

/**
 * User-facing output classification of one face. Two ghost rows and one text expression are
 * always active. Whitelist rows and the text expression form the positive union; blacklist rows
 * veto any matching candidate afterwards. An empty positive side selects nothing; bare {@code *}
 * is the explicit all-items expression.
 */
public final class OutputClassification {
    public static final int GHOST_SLOTS = 9;

    public static final class GhostRow {
        public boolean whitelist = true;
        public boolean matchComponents = true;
        public boolean matchDurability = true;
        private final List<ItemStack> items = emptySlots();

        public GhostRow() {
        }

        private static List<ItemStack> emptySlots() {
            List<ItemStack> slots = new ArrayList<>(GHOST_SLOTS);
            for (int i = 0; i < GHOST_SLOTS; i++) {
                slots.add(ItemStack.EMPTY);
            }
            return slots;
        }

        public ItemStack getSlot(int index) {
            return items.get(index);
        }

        public boolean hasAny() {
            return items.stream().anyMatch(stack -> !stack.isEmpty());
        }

        public void setSlot(int index, ItemStack stack) {
            if (index < 0 || index >= GHOST_SLOTS) {
                throw new IndexOutOfBoundsException("ghost slot " + index);
            }
            items.set(index, stack == null || stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1));
        }

        public GhostRow copy() {
            GhostRow copy = new GhostRow();
            copy.whitelist = whitelist;
            copy.matchComponents = matchComponents;
            copy.matchDurability = matchDurability;
            for (int i = 0; i < GHOST_SLOTS; i++) {
                copy.setSlot(i, items.get(i));
            }
            return copy;
        }

        /** Whether a concrete stored stack satisfies any ghost entry of this row. */
        public boolean matches(ItemStack candidate) {
            for (ItemStack ghost : items) {
                if (!ghost.isEmpty() && matchesOne(candidate, ghost, matchComponents, matchDurability)) {
                    return true;
                }
            }
            return false;
        }

        public JsonObject toJson() {
            JsonObject object = new JsonObject();
            object.addProperty("whitelist", whitelist);
            object.addProperty("matchComponents", matchComponents);
            object.addProperty("matchDurability", matchDurability);
            JsonArray array = new JsonArray();
            for (ItemStack stack : items) {
                if (stack.isEmpty()) {
                    array.add(JsonNull.INSTANCE);
                } else {
                    array.add(ItemStack.CODEC.encodeStart(JsonOps.INSTANCE, stack)
                            .getOrThrow(message -> new IllegalArgumentException("cannot encode ghost stack: " + message)));
                }
            }
            object.add("items", array);
            return object;
        }

        public static GhostRow fromJson(JsonObject object) {
            GhostRow row = new GhostRow();
            row.whitelist = bool(object, "whitelist", true);
            row.matchComponents = bool(object, "matchComponents", true);
            row.matchDurability = bool(object, "matchDurability", true);
            if (object.has("items")) {
                JsonArray array = object.getAsJsonArray("items");
                if (array.size() > GHOST_SLOTS) {
                    throw new IllegalArgumentException("ghost row has more than " + GHOST_SLOTS + " slots");
                }
                for (int i = 0; i < array.size(); i++) {
                    JsonElement element = array.get(i);
                    if (element == null || element.isJsonNull()) {
                        continue;
                    }
                    ItemStack stack = ItemStack.CODEC.parse(JsonOps.INSTANCE, element)
                            .getOrThrow(message -> new IllegalArgumentException("invalid ghost stack: " + message));
                    if (!stack.isEmpty()) {
                        row.setSlot(i, stack);
                    }
                }
            }
            return row;
        }
    }

    public GhostRow row1 = new GhostRow();
    public GhostRow row2 = new GhostRow();
    private String search = "";
    /** Only used by v1 settings migrated from an exact stored-type selector; cleared by UI apply. */
    public Long legacyKeyId;
    private transient SearchQuery compiled;
    private transient String compiledFrom;

    public String search() {
        return search;
    }

    public void setSearch(String value) {
        search = value == null ? "" : value;
        compiled = null;
        compiledFrom = null;
    }

    public SearchQuery query() {
        if (compiled == null || !search.equals(compiledFrom)) {
            compiled = SearchQuery.parseForOutput(search);
            compiledFrom = search;
        }
        return compiled;
    }

    public GhostRow row(int index) {
        return index == 0 ? row1 : row2;
    }

    public OutputClassification copy() {
        OutputClassification copy = new OutputClassification();
        copy.row1 = row1.copy();
        copy.row2 = row2.copy();
        copy.search = search;
        copy.legacyKeyId = legacyKeyId;
        return copy;
    }

    public boolean matches(ItemStack candidate, long keyId) {
        if (legacyKeyId != null) {
            return keyId == legacyKeyId;
        }
        SearchQuery query = query();
        boolean included = (row1.whitelist && row1.matches(candidate))
                || (row2.whitelist && row2.matches(candidate))
                || (!query.isEmpty() && query.matches(ItemSearchFacts.forOutput(candidate)));
        if (!included) {
            return false;
        }
        boolean vetoed = (!row1.whitelist && row1.matches(candidate))
                || (!row2.whitelist && row2.matches(candidate));
        return !vetoed;
    }

    /**
     * Exact whitelist stacks that can be extracted by canonical key without scanning stored
     * contents. The result is present only when the positive side consists solely of exact
     * full-identity ghost stacks and the search expression is empty; an empty list means this
     * rule selects nothing. An empty Optional means evaluating the rule requires a search.
     * Blacklists are still evaluated by {@link #matches(ItemStack, long)} for each candidate.
     */
    public Optional<List<ItemStack>> directWhitelistStacks() {
        if (legacyKeyId != null || !query().isEmpty()) {
            return Optional.empty();
        }
        List<ItemStack> exact = new ArrayList<>();
        for (GhostRow row : List.of(row1, row2)) {
            if (!row.whitelist || !row.hasAny()) {
                continue;
            }
            if (!row.matchComponents || !row.matchDurability) {
                return Optional.empty();
            }
            for (int i = 0; i < GHOST_SLOTS; i++) {
                ItemStack stack = row.getSlot(i);
                if (!stack.isEmpty()) {
                    exact.add(stack.copyWithCount(1));
                }
            }
        }
        return Optional.of(List.copyOf(exact));
    }

    static boolean matchesOne(ItemStack candidate, ItemStack ghost, boolean matchComponents,
                              boolean matchDurability) {
        if (!candidate.is(ghost.getItem())) {
            return false;
        }
        if (matchComponents) {
            if (matchDurability) {
                return ItemStack.isSameItemSameComponents(candidate, ghost);
            }
            ItemStack left = candidate.copyWithCount(1);
            ItemStack right = ghost.copyWithCount(1);
            left.remove(DataComponents.DAMAGE);
            right.remove(DataComponents.DAMAGE);
            return ItemStack.isSameItemSameComponents(left, right);
        }
        return !matchDurability || candidate.getDamageValue() == ghost.getDamageValue();
    }

    public JsonObject toJson() {
        JsonObject object = new JsonObject();
        object.add("row1", row1.toJson());
        object.add("row2", row2.toJson());
        object.addProperty("search", search);
        if (legacyKeyId != null) {
            object.addProperty("legacyKeyId", legacyKeyId);
        }
        return object;
    }

    public static OutputClassification fromJson(JsonElement element) {
        if (element == null || !element.isJsonObject()) {
            throw new IllegalArgumentException("output classification must be an object");
        }
        JsonObject object = element.getAsJsonObject();
        OutputClassification result = new OutputClassification();
        if (object.has("row1")) {
            result.row1 = GhostRow.fromJson(object.getAsJsonObject("row1"));
        }
        if (object.has("row2")) {
            result.row2 = GhostRow.fromJson(object.getAsJsonObject("row2"));
        }
        if (object.has("search")) {
            result.search = object.get("search").getAsString();
        }
        if (object.has("legacyKeyId") && !object.get("legacyKeyId").isJsonNull()) {
            long keyId = object.get("legacyKeyId").getAsLong();
            if (keyId > 0L) {
                result.legacyKeyId = keyId;
            }
        }
        if (result.search.length() > SearchQuery.MAX_LENGTH) {
            throw new IllegalArgumentException("output search is too long");
        }
        result.query();
        return result;
    }

    private static boolean bool(JsonObject object, String field, boolean fallback) {
        return object.has(field) ? object.get(field).getAsBoolean() : fallback;
    }
}
