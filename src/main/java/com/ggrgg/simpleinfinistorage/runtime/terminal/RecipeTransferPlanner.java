package com.ggrgg.simpleinfinistorage.runtime.terminal;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.ggrgg.simpleinfinistorage.item.ItemKeyCodec;
import com.ggrgg.simpleinfinistorage.storage.AmountResult;
import com.ggrgg.simpleinfinistorage.storage.CanonicalKey;
import com.ggrgg.simpleinfinistorage.storage.OperationStatus;
import com.ggrgg.simpleinfinistorage.storage.RecordId;
import com.ggrgg.simpleinfinistorage.storage.StorageEngine;

import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.ShapedRecipe;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server-side, bounded planning for JEI-style recipe transfer into the real 3x3 crafting grid.
 * It never lists the storage directory. Recipe needs are mapped to real player stacks first
 * (maximum player-supplied coverage), then only the concrete candidate stacks advertised by
 * those ingredients are looked up by exact canonical key in the storage engine. Anything still
 * unavailable stays empty. Planning is pure apart from exact engine reads/prefetch hints and
 * does not mutate either source; the caller applies the returned plan.
 */
final class RecipeTransferPlanner {
    private static final Logger LOGGER = LoggerFactory.getLogger("SimpleInfiniteStorage/Terminal");
    private static final int GRID = TerminalMenu.CRAFT_SLOTS;

    record StorageTake(CanonicalKey key, int count) {
    }

    static final class Plan {
        final ItemStack[] grid = new ItemStack[GRID];
        final int[] playerTaken;
        final CanonicalKey[] storageKeyBySlot = new CanonicalKey[GRID];
        final List<StorageTake> storageTakes = new ArrayList<>();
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
        int taken;

        StorageSupply(CanonicalKey key, ItemStack unit, int available) {
            this.key = key;
            this.unit = unit;
            this.available = available;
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

        // Storage second: only concrete candidate stacks named by recipe ingredients are queried.
        // Each exact canonical key is read at most once, regardless of how many slots can use it.
        int remainingSlots = 0;
        for (int slot = 0; slot < GRID; slot++) {
            if (isNeeded(needs, slot) && plan.grid[slot].isEmpty()) {
                remainingSlots++;
            }
        }
        boolean coldTouched = false;
        Map<CanonicalKey, StorageSupply> suppliesByKey = new LinkedHashMap<>();
        if (remainingSlots > 0) {
            for (int slot = 0; slot < GRID; slot++) {
                if (!isNeeded(needs, slot) || !plan.grid[slot].isEmpty()) {
                    continue;
                }
                for (ItemStack candidate : needs[slot].getItems()) {
                    if (candidate == null || candidate.isEmpty()) {
                        continue;
                    }
                    CanonicalKey key;
                    try {
                        key = ItemKeyCodec.encode(candidate.copyWithCount(1), registries);
                    } catch (RuntimeException e) {
                        LOGGER.debug("recipe ingredient candidate could not be encoded: {}", e.toString());
                        continue;
                    }
                    if (suppliesByKey.containsKey(key)) {
                        continue;
                    }
                    AmountResult amount = engine.getAmount(recordId, key);
                    if (amount.status() == OperationStatus.NOT_READY) {
                        // getAmount already requested a bounded key prefetch; a later click can use it.
                        coldTouched = true;
                        continue;
                    }
                    if (!amount.ok() || amount.amount() <= 0L) {
                        continue;
                    }
                    int available = (int) Math.min(remainingSlots, amount.amount());
                    suppliesByKey.put(key, new StorageSupply(key, candidate.copyWithCount(1), available));
                }
            }
        }

        List<StorageSupply> supplies = new ArrayList<>(suppliesByKey.values());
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
