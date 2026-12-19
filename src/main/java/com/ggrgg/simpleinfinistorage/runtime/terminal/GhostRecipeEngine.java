package com.ggrgg.simpleinfinistorage.runtime.terminal;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.ggrgg.simpleinfinistorage.item.ItemKeyCodec;
import com.ggrgg.simpleinfinistorage.storage.AmountResult;
import com.ggrgg.simpleinfinistorage.storage.CanonicalKey;
import com.ggrgg.simpleinfinistorage.storage.OperationStatus;
import com.ggrgg.simpleinfinistorage.storage.RecordId;
import com.ggrgg.simpleinfinistorage.storage.StorageEngine;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;

/**
 * Resolves ghost crafting grids against the server's live recipe manager. It reads only; every
 * mutation is planned as exact per-craft deltas and executed atomically by the storage engine.
 */
final class GhostRecipeEngine {
    record Plan(Map<CanonicalKey, Long> netPerCraft, CanonicalKey resultKey, ItemStack result, long craftable) {
        Plan {
            netPerCraft = Map.copyOf(netPerCraft);
            result = result.copy();
        }
    }

    record Evaluation(String status, Plan plan) {
        static Evaluation status(String status) {
            return new Evaluation(status, null);
        }

        boolean ok() {
            return "ok".equals(status) && plan != null;
        }
    }

    /** An index built once per recipe-manager instance; datapack reload replaces the manager. */
    static final class RecipeIndex {
        private final RecipeManager manager;
        private final Map<Item, List<RecipeHolder<CraftingRecipe>>> byAcceptedItem = new HashMap<>();

        @SuppressWarnings("unchecked")
        RecipeIndex(RecipeManager manager) {
            this.manager = manager;
            for (RecipeHolder<?> holder : manager.getRecipes()) {
                if (!(holder.value() instanceof CraftingRecipe crafting) || holder.value().getType() != RecipeType.CRAFTING) {
                    continue;
                }
                RecipeHolder<CraftingRecipe> typed = (RecipeHolder<CraftingRecipe>) holder;
                Set<Item> already = new HashSet<>();
                for (Ingredient ingredient : crafting.getIngredients()) {
                    for (ItemStack option : ingredient.getItems()) {
                        if (!option.isEmpty() && already.add(option.getItem())) {
                            byAcceptedItem.computeIfAbsent(option.getItem(), ignored -> new ArrayList<>()).add(typed);
                        }
                    }
                }
            }
        }

        boolean sameManager(RecipeManager other) {
            return manager == other;
        }

        List<RecipeHolder<CraftingRecipe>> candidates(Item item) {
            return byAcceptedItem.getOrDefault(item, List.of());
        }
    }

    private GhostRecipeEngine() {
    }

    static Evaluation evaluate(MinecraftServer server, RecipeIndex index, StorageEngine engine, RecordId recordId,
                               CanonicalKey[] ghostKeys) {
        HolderLookup.Provider registries = server.registryAccess();
        List<ItemStack> grid = new ArrayList<>(9);
        Item firstItem = null;
        boolean any = false;
        for (int i = 0; i < 9; i++) {
            if (ghostKeys[i] == null) {
                grid.add(ItemStack.EMPTY);
                continue;
            }
            any = true;
            Optional<ItemStack> decoded = ItemKeyCodec.decode(ghostKeys[i].bytesUnsafe(), registries);
            if (decoded.isEmpty()) {
                return Evaluation.status("unresolvable");
            }
            ItemStack stack = decoded.get();
            stack.setCount(1);
            grid.add(stack);
            if (firstItem == null) {
                firstItem = stack.getItem();
            }
        }
        if (!any) {
            return Evaluation.status("empty");
        }
        CraftingInput input = CraftingInput.of(3, 3, grid);
        boolean sawRecipe = false;
        boolean sawCatalyst = false;
        for (RecipeHolder<CraftingRecipe> holder : index.candidates(firstItem)) {
            CraftingRecipe recipe = holder.value();
            if (!recipe.matches(input, server.overworld())) {
                continue;
            }
            ItemStack result = recipe.assemble(input, registries);
            if (result.isEmpty()) {
                continue;
            }
            sawRecipe = true;
            NonNullList<ItemStack> remainders = recipe.getRemainingItems(input);
            boolean catalyst = false;
            for (int i = 0; i < Math.min(9, remainders.size()); i++) {
                ItemStack rem = remainders.get(i);
                if (!rem.isEmpty() && !grid.get(i).isEmpty() && ItemStack.isSameItemSameComponents(rem, grid.get(i))) {
                    // The recipe wants the same physical item back in its slot. Our ghost grid does
                    // not hold real catalysts, so report this honestly instead of inventing one.
                    catalyst = true;
                    break;
                }
            }
            if (catalyst) {
                sawCatalyst = true;
                continue;
            }
            Map<CanonicalKey, Long> net = new LinkedHashMap<>();
            for (int i = 0; i < 9; i++) {
                CanonicalKey key = ghostKeys[i];
                if (key != null) {
                    merge(net, key, -1L);
                }
            }
            for (int i = 0; i < remainders.size(); i++) {
                ItemStack rem = remainders.get(i);
                if (!rem.isEmpty()) {
                    CanonicalKey remKey = ItemKeyCodec.encode(rem, registries);
                    merge(net, remKey, rem.getCount());
                }
            }
            CanonicalKey resultKey = ItemKeyCodec.encode(result, registries);
            merge(net, resultKey, result.getCount());
            long craftable = Long.MAX_VALUE;
            String failure = null;
            for (Map.Entry<CanonicalKey, Long> entry : net.entrySet()) {
                long perCraft = entry.getValue();
                if (perCraft == 0L) {
                    continue;
                }
                AmountResult stored = engine.getAmount(recordId, entry.getKey());
                if (!stored.ok()) {
                    failure = stored.status() == OperationStatus.NOT_READY ? "loading" : "unavailable";
                    break;
                }
                long old = stored.amount();
                long limit;
                if (perCraft < 0L) {
                    limit = old / -perCraft;
                } else {
                    long addable = Long.MAX_VALUE - old;
                    limit = addable / perCraft;
                }
                if (limit < craftable) {
                    craftable = limit;
                }
            }
            if (failure != null) {
                return Evaluation.status(failure);
            }
            if (craftable == Long.MAX_VALUE) {
                craftable = Long.MAX_VALUE;
            }
            return new Evaluation("ok", new Plan(net, resultKey, result, craftable));
        }
        if (!sawRecipe) {
            return Evaluation.status("no_recipe");
        }
        if (sawCatalyst) {
            return Evaluation.status("catalyst_not_supported");
        }
        return Evaluation.status("no_recipe");
    }

    private static void merge(Map<CanonicalKey, Long> map, CanonicalKey key, long delta) {
        map.merge(key, delta, (a, b) -> {
            try {
                return Math.addExact(a, b);
            } catch (ArithmeticException e) {
                throw new ArithmeticException("per-craft count overflow");
            }
        });
    }
}
