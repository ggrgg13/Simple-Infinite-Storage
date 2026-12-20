package com.ggrgg.simpleinfinistorage.runtime.terminal;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.ggrgg.simpleinfinistorage.item.ItemKeyCodec;
import com.ggrgg.simpleinfinistorage.storage.CanonicalKey;
import com.ggrgg.simpleinfinistorage.storage.RecordId;
import com.ggrgg.simpleinfinistorage.storage.StorageEngine;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.ShapedRecipe;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server-side, bounded planning for JEI-style recipe transfer into the real 3x3 crafting grid.
 * It never lists the storage directory. Recipe needs are mapped to real player stacks first
 * (maximum player-supplied coverage), then only the concrete candidate stacks advertised by
 * those ingredients are enumerated in the directory's item-id groups (never the whole store),
 * decoded and tested against the real ingredient predicate so renamed/enchanted/component-rich
 * variants are found too. Anything still unavailable stays empty. Planning does not mutate either
 * source; the caller applies the returned plan.
 */
final class RecipeTransferPlanner {
    private static final Logger LOGGER = LoggerFactory.getLogger("SimpleInfiniteStorage/Terminal");
    private static final int GRID = TerminalMenu.CRAFT_SLOTS;
    /** Upper bound of stored same-item variants inspected by one recipe-transfer click. */
    static final int MAX_STORED_VARIANT_CANDIDATES = 1024;

    record StorageTake(CanonicalKey key, int count) {
    }

    static final class Plan {
        final ItemStack[] grid = new ItemStack[GRID];
        final int[] playerTaken;
        final CanonicalKey[] storageKeyBySlot = new CanonicalKey[GRID];
        final List<StorageTake> storageTakes = new ArrayList<>();
        final List<Long> coldKeyIds = new ArrayList<>();
        boolean waitingForKeys;

        Plan(int playerSlots) {
            Arrays.fill(grid, ItemStack.EMPTY);
            playerTaken = new int[playerSlots];
        }
    }

    private record PlayerUnit(int stackIndex, ItemStack stack) {
    }

    private static final class StorageSupply {
        final CanonicalKey key;
        final ItemStack unit;
        final int available;
        final boolean plain;
        int taken;

        StorageSupply(CanonicalKey key, ItemStack unit, int available, boolean plain) {
            this.key = key;
            this.unit = unit;
            this.available = available;
            this.plain = plain;
        }
    }

    private RecipeTransferPlanner() {
    }

    static Plan plan(CraftingRecipe recipe, HolderLookup.Provider registries, List<ItemStack> playerStacks,
                     StorageEngine engine, RecordId recordId) {
        Plan plan = new Plan(playerStacks.size());
        Ingredient[] needs = requiredSlots(recipe);

        // Inventory first: expand each real stack into at most nine unit nodes (the grid size)
        // and run maximum bipartite matching against the recipe cells it satisfies.
        List<PlayerUnit> playerUnits = new ArrayList<>();
        for (int i = 0; i < playerStacks.size(); i++) {
            ItemStack stack = playerStacks.get(i);
            if (stack.isEmpty()) {
                continue;
            }
            int copies = Math.min(stack.getCount(), GRID);
            for (int copy = 0; copy < copies; copy++) {
                playerUnits.add(new PlayerUnit(i, stack));
            }
        }
        int[] playerUnitToSlot = new int[playerUnits.size()];
        Arrays.fill(playerUnitToSlot, -1);
        for (int slot = 0; slot < GRID; slot++) {
            if (!isNeeded(needs, slot)) {
                continue;
            }
            boolean[] seen = new boolean[playerUnits.size()];
            augmentPlayer(slot, needs, playerUnits, playerUnitToSlot, seen);
        }
        for (int unit = 0; unit < playerUnitToSlot.length; unit++) {
            int slot = playerUnitToSlot[unit];
            if (slot >= 0) {
                PlayerUnit source = playerUnits.get(unit);
                plan.playerTaken[source.stackIndex()]++;
                plan.grid[slot] = source.stack().copyWithCount(1);
            }
        }

        // Storage second, still bounded: enumerate only directory groups for item ids named by
        // the remaining recipe ingredients, decode their concrete stacks and run Ingredient.test
        // so non-default components are honoured rather than treating them as missing.
        int remainingSlots = 0;
        for (int slot = 0; slot < GRID; slot++) {
            if (isNeeded(needs, slot) && plan.grid[slot].isEmpty()) {
                remainingSlots++;
            }
        }
        boolean coldTouched = false;
        Map<Long, StorageSupply> suppliesByKey = new LinkedHashMap<>();
        Map<Item, CanonicalKey> defaultKeys = new HashMap<>();
        if (remainingSlots > 0) {
            Set<String> candidateItemIds = new LinkedHashSet<>();
            for (int slot = 0; slot < GRID; slot++) {
                if (!isNeeded(needs, slot) || !plan.grid[slot].isEmpty()) {
                    continue;
                }
                for (ItemStack candidate : needs[slot].getItems()) {
                    if (candidate == null || candidate.isEmpty()) {
                        continue;
                    }
                    candidateItemIds.add(BuiltInRegistries.ITEM.getKey(candidate.getItem()).toString());
                }
            }
            for (StorageEngine.TypeView variant : engine.storedVariantsForItemIds(recordId, candidateItemIds,
                    MAX_STORED_VARIANT_CANDIDATES)) {
                byte[] bytes = engine.cachedKey(variant.keyId());
                if (bytes == null) {
                    plan.coldKeyIds.add(variant.keyId());
                    coldTouched = true;
                    continue;
                }
                ItemStack unit;
                try {
                    unit = ItemKeyCodec.decode(bytes, registries).orElse(null);
                } catch (RuntimeException e) {
                    LOGGER.debug("stored variant {} could not be decoded: {}", variant.keyId(), e.toString());
                    continue;
                }
                if (unit == null || unit.isEmpty()) {
                    continue;
                }
                unit.setCount(1);
                int available = (int) Math.min(remainingSlots, variant.amount());
                CanonicalKey exactKey = new CanonicalKey(bytes, variant.itemId());
                CanonicalKey defaultKey = defaultKeys.computeIfAbsent(unit.getItem(),
                        item -> ItemKeyCodec.defaultStackKey(item, registries));
                suppliesByKey.put(variant.keyId(),
                        new StorageSupply(exactKey, unit, available, exactKey.equals(defaultKey)));
            }
        }

        List<StorageSupply> supplies = new ArrayList<>(suppliesByKey.values());
        // Standard/default-component stacks are consumed first. Renamed, enchanted, damaged or
        // otherwise special variants are only reached once no plain matching variant can cover
        // the remaining cells. Java's stable sort preserves directory order within each class.
        supplies.sort((left, right) -> Boolean.compare(right.plain, left.plain));
        List<Integer> storageUnits = new ArrayList<>();
        for (int supply = 0; supply < supplies.size(); supply++) {
            for (int copy = 0; copy < supplies.get(supply).available; copy++) {
                storageUnits.add(supply);
            }
        }
        int[] storageUnitToSlot = new int[storageUnits.size()];
        Arrays.fill(storageUnitToSlot, -1);
        for (int slot = 0; slot < GRID; slot++) {
            if (!isNeeded(needs, slot) || !plan.grid[slot].isEmpty()) {
                continue;
            }
            boolean[] seen = new boolean[storageUnits.size()];
            augmentStorage(slot, needs, supplies, storageUnits, storageUnitToSlot, seen);
        }
        boolean stillMissing = false;
        for (int unit = 0; unit < storageUnitToSlot.length; unit++) {
            int slot = storageUnitToSlot[unit];
            if (slot >= 0) {
                StorageSupply supply = supplies.get(storageUnits.get(unit));
                supply.taken++;
                plan.grid[slot] = supply.unit.copy();
                plan.storageKeyBySlot[slot] = supply.key;
            }
        }
        for (int slot = 0; slot < GRID; slot++) {
            if (isNeeded(needs, slot) && plan.grid[slot].isEmpty()) {
                stillMissing = true;
            }
        }
        for (StorageSupply supply : supplies) {
            if (supply.taken > 0) {
                plan.storageTakes.add(new StorageTake(supply.key, supply.taken));
            }
        }
        plan.waitingForKeys = coldTouched && stillMissing;
        return plan;
    }

    private static Ingredient[] requiredSlots(CraftingRecipe recipe) {
        Ingredient[] needs = new Ingredient[GRID];
        Arrays.fill(needs, Ingredient.EMPTY);
        List<Ingredient> ingredients = recipe.getIngredients();
        if (recipe instanceof ShapedRecipe shaped) {
            int width = shaped.getWidth();
            int height = shaped.getHeight();
            if (width < 1 || width > 3 || height < 1 || height > 3 || width * height > ingredients.size()) {
                return needs;
            }
            for (int row = 0; row < height; row++) {
                for (int col = 0; col < width; col++) {
                    needs[row * 3 + col] = ingredients.get(row * width + col);
                }
            }
        } else {
            int count = Math.min(GRID, ingredients.size());
            for (int i = 0; i < count; i++) {
                needs[i] = ingredients.get(i);
            }
        }
        return needs;
    }

    private static boolean isNeeded(Ingredient[] needs, int slot) {
        return needs[slot] != null && !needs[slot].isEmpty() && !needs[slot].hasNoItems();
    }

    private static boolean augmentPlayer(int slot, Ingredient[] needs, List<PlayerUnit> units,
                                         int[] unitToSlot, boolean[] seen) {
        for (int unit = 0; unit < units.size(); unit++) {
            if (seen[unit] || !needs[slot].test(units.get(unit).stack())) {
                continue;
            }
            seen[unit] = true;
            int previous = unitToSlot[unit];
            if (previous < 0 || augmentPlayer(previous, needs, units, unitToSlot, seen)) {
                unitToSlot[unit] = slot;
                return true;
            }
        }
        return false;
    }

    private static boolean augmentStorage(int slot, Ingredient[] needs, List<StorageSupply> supplies,
                                          List<Integer> units, int[] unitToSlot, boolean[] seen) {
        for (int unit = 0; unit < units.size(); unit++) {
            StorageSupply supply = supplies.get(units.get(unit));
            if (seen[unit] || !needs[slot].test(supply.unit)) {
                continue;
            }
            seen[unit] = true;
            int previous = unitToSlot[unit];
            if (previous < 0 || augmentStorage(previous, needs, supplies, units, unitToSlot, seen)) {
                unitToSlot[unit] = slot;
                return true;
            }
        }
        return false;
    }
}
