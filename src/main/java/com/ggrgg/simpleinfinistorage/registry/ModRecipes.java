package com.ggrgg.simpleinfinistorage.registry;

import com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage;
import com.ggrgg.simpleinfinistorage.item.crafting.StorageCopyRecipe;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModRecipes {
    public static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, SimpleInfiniteStorage.MODID);

    public static final DeferredHolder<RecipeSerializer<?>, SimpleCraftingRecipeSerializer<StorageCopyRecipe>> STORAGE_COPY =
            SERIALIZERS.register("storage_copy", () -> new SimpleCraftingRecipeSerializer<>(StorageCopyRecipe::new));

    private ModRecipes() {
    }
}
