package com.ggrgg.simpleinfinistorage.runtime.terminal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import com.ggrgg.simpleinfinistorage.item.ItemKeyCodec;
import com.ggrgg.simpleinfinistorage.storage.CanonicalKey;
import com.ggrgg.simpleinfinistorage.storage.RecordId;
import com.ggrgg.simpleinfinistorage.storage.StorageEngine;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

@ExtendWith(EphemeralTestServerProvider.class)
class RecipeTransferPlannerTest {
    @TempDir
    Path tempDir;

    private static <T> T onServer(MinecraftServer server, Callable<T> action) throws Exception {
        CompletableFuture<T> future = new CompletableFuture<>();
        server.execute(() -> {
            try {
                future.complete(action.call());
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return future.get(15, TimeUnit.SECONDS);
    }

    private static CraftingRecipe crafting(MinecraftServer server, String id) throws Exception {
        return onServer(server, () -> {
            RecipeHolder<?> holder = server.getRecipeManager().byKey(ResourceLocation.parse(id)).orElseThrow();
            return (CraftingRecipe) holder.value();
        });
    }

    @Test
    void shapedRecipePrefersRealPlayerStacksThenExactStoredCandidates(MinecraftServer server) throws Exception {
        StorageEngine engine = StorageEngine.open(tempDir.resolve("planner.db"),
                StorageEngine.EngineConfig.defaults(false));
        try {
            RecordId record = engine.createNewRecord();
            CanonicalKey birch = ItemKeyCodec.encode(new ItemStack(Items.BIRCH_PLANKS), server.registryAccess());
            assertTrue(engine.insert(record, birch, 3L).ok());
            CraftingRecipe pickaxe = crafting(server, "minecraft:wooden_pickaxe");
            List<ItemStack> inventory = new ArrayList<>(Collections.nCopies(36, ItemStack.EMPTY));
            inventory.set(0, new ItemStack(Items.OAK_PLANKS, 2));
            inventory.set(5, new ItemStack(Items.STICK, 2));

            RecipeTransferPlanner.Plan plan = RecipeTransferPlanner.plan(pickaxe, server.registryAccess(),
                    inventory, engine, record);
            // Wooden pickaxe: PPP / _S_ / _S_. Two planks and both sticks come from the player;
            // only the third plank is drawn from the stored birch variant.
            assertTrue(plan.grid[0].is(Items.OAK_PLANKS));
            assertTrue(plan.grid[1].is(Items.OAK_PLANKS));
            assertTrue(plan.grid[2].is(Items.BIRCH_PLANKS));
            assertTrue(plan.grid[4].is(Items.STICK));
            assertTrue(plan.grid[7].is(Items.STICK));
            for (int empty : List.of(3, 5, 6, 8)) {
                assertTrue(plan.grid[empty].isEmpty(), "cell " + empty + " must stay empty");
            }
            assertEquals(2, plan.playerTaken[0]);
            assertEquals(2, plan.playerTaken[5]);
            assertEquals(1, plan.storageTakes.size());
            RecipeTransferPlanner.StorageTake take = plan.storageTakes.get(0);
            assertEquals(birch, take.key());
            assertEquals(1, take.count());
            assertEquals(36, plan.playerTaken.length);
        } finally {
            engine.close();
        }
    }

    @Test
    void insufficientIngredientSourcesLeaveOnlyTheMissingCellsEmpty(MinecraftServer server) throws Exception {
        StorageEngine engine = StorageEngine.open(tempDir.resolve("partial.db"),
                StorageEngine.EngineConfig.defaults(false));
        try {
            RecordId record = engine.createNewRecord();
            CraftingRecipe pickaxe = crafting(server, "minecraft:wooden_pickaxe");
            List<ItemStack> inventory = new ArrayList<>(Collections.nCopies(36, ItemStack.EMPTY));
            inventory.set(11, new ItemStack(Items.OAK_PLANKS, 1));

            RecipeTransferPlanner.Plan plan = RecipeTransferPlanner.plan(pickaxe, server.registryAccess(),
                    inventory, engine, record);
            assertTrue(plan.grid[0].is(Items.OAK_PLANKS), "the one available plank moves to the first cell");
            for (int empty : List.of(1, 2, 3, 4, 5, 6, 7, 8)) {
                assertTrue(plan.grid[empty].isEmpty(), "cell " + empty + " has no source and stays empty");
            }
            assertEquals(1, plan.playerTaken[11]);
            assertTrue(plan.storageTakes.isEmpty());
            assertTrue(!plan.waitingForKeys, "empty storage is a definitive miss, not a pending key load");
        } finally {
            engine.close();
        }
    }
}
