package com.ggrgg.simpleinfinistorage.datagen;

import java.util.concurrent.CompletableFuture;

import com.ggrgg.simpleinfinistorage.registry.ModBlocks;
import com.ggrgg.simpleinfinistorage.registry.ModTags;

import net.minecraft.core.HolderLookup;
import net.minecraft.data.PackOutput;
import net.minecraft.data.recipes.RecipeCategory;
import net.minecraft.data.recipes.RecipeProvider;
import net.minecraft.data.recipes.ShapedRecipeBuilder;
import net.minecraft.tags.ItemTags;
import net.neoforged.neoforge.common.Tags;

public final class ModRecipeProvider extends RecipeProvider {
    public ModRecipeProvider(PackOutput output, CompletableFuture<HolderLookup.Provider> registries) {
        super(output, registries);
    }

    @Override
    protected void buildRecipes(net.minecraft.data.recipes.RecipeOutput output, HolderLookup.Provider registries) {
        // Every ingredient is a tag. Vanilla members keep the default recipes unchanged, while
        // modded chests, planks, crafting tables, iron ingots and compatible hoppers can
        // participate through the same conventional tags. Neither the Extender nor the I/O port
        // consumes a storage block: both cores are ordinary crafting stations so stored items
        // can never be destroyed by accidentally crafting with a bound storage block.
        ShapedRecipeBuilder.shaped(RecipeCategory.MISC, ModBlocks.STORAGE_ITEM.get())
                .pattern("CCC")
                .pattern("CTC")
                .pattern("CCC")
                .define('C', Tags.Items.CHESTS)
                .define('T', Tags.Items.PLAYER_WORKSTATIONS_CRAFTING_TABLES)
                .unlockedBy("has_chest", has(Tags.Items.CHESTS))
                .save(output);
        output.accept(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                        com.ggrgg.simpleinfinistorage.SimpleInfiniteStorage.MODID, "storage_copy"),
                new com.ggrgg.simpleinfinistorage.item.crafting.StorageCopyRecipe(
                        net.minecraft.world.item.crafting.CraftingBookCategory.MISC), null);
        ShapedRecipeBuilder.shaped(RecipeCategory.REDSTONE, ModBlocks.IO_ITEM.get())
                .pattern("PIP")
                .pattern("IHI")
                .pattern("PIP")
                .define('P', ItemTags.PLANKS)
                .define('I', Tags.Items.INGOTS_IRON)
                .define('H', ModTags.Items.HOPPERS)
                .unlockedBy("has_hopper", has(ModTags.Items.HOPPERS))
                .save(output);
        ShapedRecipeBuilder.shaped(RecipeCategory.MISC, ModBlocks.EXTENDER_ITEM.get(), 8)
                .pattern("PIP")
                .pattern("ICI")
                .pattern("PIP")
                .define('P', ItemTags.PLANKS)
                .define('I', Tags.Items.INGOTS_IRON)
                .define('C', Tags.Items.PLAYER_WORKSTATIONS_CRAFTING_TABLES)
                .unlockedBy("has_crafting_table", has(Tags.Items.PLAYER_WORKSTATIONS_CRAFTING_TABLES))
                .save(output);
    }
}
