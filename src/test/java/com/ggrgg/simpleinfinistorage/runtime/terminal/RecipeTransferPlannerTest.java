package com.ggrgg.simpleinfinistorage.runtime.terminal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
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

    private static void awaitReady(StorageEngine engine, RecordId record) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            engine.drainCallbacks();
            StorageEngine.State state = engine.loadRecord(record);
            if (state == StorageEngine.State.READY) {
                return;
            }
            Thread.sleep(2L);
        }
        throw new AssertionError("record did not become ready");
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

    @Test
    void renamedStoredVariantIsFoundAfterColdKeysAreReadAsynchronously(MinecraftServer server) throws Exception {
        ItemStack renamed = new ItemStack(Items.OAK_PLANKS, 3);
        renamed.set(DataComponents.CUSTOM_NAME, Component.literal("Hand-planed Oak"));
        CanonicalKey renamedKey = ItemKeyCodec.encode(renamed, server.registryAccess());
        RecordId record;
        Path database = tempDir.resolve("variants.db");
        StorageEngine firstOpen = StorageEngine.open(database, StorageEngine.EngineConfig.defaults(false));
        try {
            record = firstOpen.createNewRecord();
            assertTrue(firstOpen.insert(record, renamedKey, 3L).ok());
        } finally {
            firstOpen.close();
        }

        StorageEngine reopened = StorageEngine.open(database, StorageEngine.EngineConfig.defaults(false));
        try {
            awaitReady(reopened, record);
            CraftingRecipe pickaxe = crafting(server, "minecraft:wooden_pickaxe");
            List<ItemStack> emptyInventory = new ArrayList<>(Collections.nCopies(36, ItemStack.EMPTY));
            RecipeTransferPlanner.Plan cold = RecipeTransferPlanner.plan(pickaxe, server.registryAccess(),
                    emptyInventory, reopened, record);
            assertTrue(cold.waitingForKeys, "a fresh process has not cached the stored canonical key yet");
            assertEquals(1, cold.coldKeyIds.size());
            assertTrue(cold.storageTakes.isEmpty());

            assertEquals(1, reopened.readKeys(cold.coldKeyIds).get(10, TimeUnit.SECONDS).size());
            RecipeTransferPlanner.Plan warm = RecipeTransferPlanner.plan(pickaxe, server.registryAccess(),
                    emptyInventory, reopened, record);
            assertTrue(!warm.waitingForKeys);
            assertTrue(warm.coldKeyIds.isEmpty());
            for (int plankCell : List.of(0, 1, 2)) {
                ItemStack placed = warm.grid[plankCell];
                assertTrue(placed.is(Items.OAK_PLANKS), "renamed planks must satisfy the plank ingredient");
                assertEquals("Hand-planed Oak", placed.get(DataComponents.CUSTOM_NAME).getString());
                assertEquals(1, placed.getCount());
            }
            assertEquals(1, warm.storageTakes.size());
            assertEquals(3, warm.storageTakes.get(0).count());
            assertEquals(renamedKey, warm.storageTakes.get(0).key());
        } finally {
            reopened.close();
        }
    }

    @Test
    void plainStoredVariantsAreUsedBeforeSpecialOnesButSpecialRemainExplicitFallback(MinecraftServer server)
            throws Exception {
        StorageEngine engine = StorageEngine.open(tempDir.resolve("priority.db"),
                StorageEngine.EngineConfig.defaults(false));
        try {
            RecordId record = engine.createNewRecord();
            ItemStack renamed = new ItemStack(Items.OAK_PLANKS, 3);
            renamed.set(DataComponents.CUSTOM_NAME, Component.literal("Old Master's Planks"));
            CanonicalKey specialKey = ItemKeyCodec.encode(renamed, server.registryAccess());
            CanonicalKey plainKey = ItemKeyCodec.encode(new ItemStack(Items.BIRCH_PLANKS), server.registryAccess());
            assertTrue(engine.insert(record, specialKey, 3L).ok());
            assertTrue(engine.insert(record, plainKey, 2L).ok());
            assertFalse(TerminalService.isPlainStack(renamed, server.registryAccess()));
            assertTrue(TerminalService.isPlainStack(new ItemStack(Items.BIRCH_PLANKS), server.registryAccess()));

            CraftingRecipe pickaxe = crafting(server, "minecraft:wooden_pickaxe");
            List<ItemStack> emptyInventory = new ArrayList<>(Collections.nCopies(36, ItemStack.EMPTY));
            RecipeTransferPlanner.Plan plan = RecipeTransferPlanner.plan(pickaxe, server.registryAccess(),
                    emptyInventory, engine, record);
            int plainUsed = 0;
            int specialUsed = 0;
            for (int cell = 0; cell < 9; cell++) {
                ItemStack stack = plan.grid[cell];
                if (stack.is(Items.BIRCH_PLANKS)) {
                    plainUsed++;
                    assertFalse(stack.has(DataComponents.CUSTOM_NAME));
                } else if (stack.is(Items.OAK_PLANKS)) {
                    specialUsed++;
                    assertEquals("Old Master's Planks", stack.get(DataComponents.CUSTOM_NAME).getString());
                }
            }
            assertEquals(2, plainUsed, "both plain stored planks must be used before any renamed one");
            assertEquals(1, specialUsed, "only the remaining gap after plain stock runs out uses the special one");
            assertEquals(2, plan.storageTakes.size());
            assertEquals(plainKey, plan.storageTakes.get(0).key());
            assertEquals(2, plan.storageTakes.get(0).count());
            assertEquals(specialKey, plan.storageTakes.get(1).key());
            assertEquals(1, plan.storageTakes.get(1).count());
        } finally {
            engine.close();
        }
    }
}
