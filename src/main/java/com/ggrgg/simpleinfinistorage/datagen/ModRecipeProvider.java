package com.ggrgg.simpleinfinistorage.datagen;

import java.util.concurrent.CompletableFuture;

import com.ggrgg.simpleinfinistorage.registry.ModBlocks;

import net.minecraft.core.HolderLookup;
import net.minecraft.data.PackOutput;
import net.minecraft.data.recipes.RecipeCategory;
import net.minecraft.data.recipes.RecipeProvider;
import net.minecraft.data.recipes.ShapedRecipeBuilder;
import net.minecraft.world.item.Items;

public final class ModRecipeProvider extends RecipeProvider {
    public ModRecipeProvider(PackOutput output, CompletableFuture<HolderLookup.Provider> registries) {
        super(output, registries);
    }

    @Override
    protected void buildRecipes(net.minecraft.data.recipes.RecipeOutput output, HolderLookup.Provider registries) {
        ShapedRecipeBuilder.shaped(RecipeCategory.MISC, ModBlocks.STORAGE_ITEM.get())
                .pattern("CCC")
                .pattern("CTC")
                .pattern("CCC")
                .define('C', Items.CHEST)
                .define('T', Items.CRAFTING_TABLE)
                .unlockedBy("has_crafting_table", has(Items.CRAFTING_TABLE))
                .save(output);
        output.accept(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                        com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage.MODID, "storage_copy"),
                new com.ggrgg.simpleinfinistorage.item.crafting.StorageCopyRecipe(
                        net.minecraft.world.item.crafting.CraftingBookCategory.MISC), null);
        ShapedRecipeBuilder.shaped(RecipeCategory.REDSTONE, ModBlocks.IO_ITEM.get())
                .pattern(" I ")
                .pattern("IHI")
                .pattern(" R ")
                .define('I', Items.IRON_INGOT)
                .define('H', Items.HOPPER)
                .define('R', Items.REDSTONE)
                .unlockedBy("has_hopper", has(Items.HOPPER))
                .save(output);
        ShapedRecipeBuilder.shaped(RecipeCategory.MISC, ModBlocks.EXTENDER_ITEM.get(), 2)
                .pattern(" I ")
                .pattern("ISI")
                .pattern(" I ")
                .define('I', Items.IRON_INGOT)
                .define('S', ModBlocks.STORAGE_BLOCK.get())
                .unlockedBy("has_storage_block", has(ModBlocks.STORAGE_BLOCK.get()))
                .save(output);
    }
}
