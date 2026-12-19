package com.ggrgg.simpleinfinistorage.item.crafting;

import com.ggrgg.simpleinfinistorage.config.ModConfig;
import com.ggrgg.simpleinfinistorage.item.BoundStacks;
import com.ggrgg.simpleinfinistorage.registry.ModBlocks;
import com.ggrgg.simpleinfinistorage.registry.ModComponents;
import com.ggrgg.simpleinfinistorage.registry.ModRecipes;
import com.ggrgg.simpleinfinistorage.storage.RecordId;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;

/**
 * Survival copy recipe: one fresh unbound block plus one bound block become two bound blocks of
 * the same record. Crafting only reads the component; it performs no database work. Two fresh
 * blocks and two bound blocks deliberately do not match, and disabling copying disables matching
 * so the inputs stay untouched.
 */
public final class StorageCopyRecipe extends CustomRecipe {
    public StorageCopyRecipe(CraftingBookCategory category) {
        super(category);
    }

    private static RecordId boundId(CraftingInput input) {
        RecordId bound = null;
        boolean fresh = false;
        int nonEmpty = 0;
        for (int i = 0; i < input.size(); i++) {
            ItemStack stack = input.getItem(i);
            if (stack.isEmpty()) {
                continue;
            }
            nonEmpty++;
            if (nonEmpty > 2 || !stack.is(ModBlocks.STORAGE_ITEM.get())) {
                return null;
            }
            RecordId id = stack.get(ModComponents.RECORD_ID.get());
            if (id == null) {
                if (fresh) {
                    return null;
                }
                fresh = true;
            } else {
                if (bound != null) {
                    return null;
                }
                bound = id;
            }
        }
        return fresh && bound != null ? bound : null;
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        if (!ModConfig.COPYING_ENABLED.get()) {
            return false;
        }
        return boundId(input) != null;
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        RecordId id = boundId(input);
        if (id == null) {
            return ItemStack.EMPTY;
        }
        ItemStack result = BoundStacks.storage(id);
        result.setCount(2);
        return result;
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width * height >= 2;
    }

    @Override
    public ItemStack getResultItem(HolderLookup.Provider registries) {
        ItemStack result = new ItemStack(ModBlocks.STORAGE_ITEM.get());
        result.setCount(2);
        return result;
    }

    @Override
    public NonNullList<Ingredient> getIngredients() {
        NonNullList<Ingredient> ingredients = NonNullList.create();
        ingredients.add(Ingredient.of(ModBlocks.STORAGE_ITEM.get()));
        ingredients.add(Ingredient.of(ModBlocks.STORAGE_ITEM.get()));
        return ingredients;
    }

    @Override
    public boolean isSpecial() {
        return true;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return ModRecipes.STORAGE_COPY.get();
    }
}
