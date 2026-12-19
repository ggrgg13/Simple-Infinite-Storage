package com.ggrgg.simpleinfinistorage.runtime.terminal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import com.ggrgg.simpleinfinistorage.item.ItemKeyCodec;
import com.ggrgg.simpleinfinistorage.storage.CanonicalKey;
import com.ggrgg.simpleinfinistorage.storage.CompoundResult;
import com.ggrgg.simpleinfinistorage.storage.KeyDelta;
import com.ggrgg.simpleinfinistorage.storage.RecordId;
import com.ggrgg.simpleinfinistorage.storage.StorageEngine;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

@ExtendWith(EphemeralTestServerProvider.class)
@SuppressWarnings("deprecation")
class GhostCraftingIntegrationTest {
    @TempDir
    Path tempDir;

    private static <T> T onServer(MinecraftServer server, java.util.concurrent.Callable<T> action) throws Exception {
        CompletableFuture<T> future = new CompletableFuture<>();
        server.execute(() -> {
            try {
                if (server.overworld() == null) {
                    var method = MinecraftServer.class.getDeclaredMethod("loadLevel");
                    method.setAccessible(true);
                    method.invoke(server);
                }
                future.complete(action.call());
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return future.get(20, TimeUnit.SECONDS);
    }

    @Test
    void vanillaShapedAndRemainderRecipesPreviewWithoutMutationThenApplyAtomically(MinecraftServer server) throws Exception {
        RecordId id = RecordId.random();
        CanonicalKey log;
        CanonicalKey planks;
        CanonicalKey milk;
        CanonicalKey bucket;
        CanonicalKey cake;
        CanonicalKey sugar;
        CanonicalKey egg;
        CanonicalKey wheat;
        try (StorageEngine engine = StorageEngine.open(tempDir.resolve("craft.db"), StorageEngine.EngineConfig.defaults(false))) {
            assertTrue(engine.createRecord(id));
            log = onServer(server, () -> ItemKeyCodec.encode(new ItemStack(Items.OAK_LOG), server.registryAccess()));
            planks = onServer(server, () -> ItemKeyCodec.encode(new ItemStack(Items.OAK_PLANKS), server.registryAccess()));
            milk = onServer(server, () -> ItemKeyCodec.encode(new ItemStack(Items.MILK_BUCKET), server.registryAccess()));
            bucket = onServer(server, () -> ItemKeyCodec.encode(new ItemStack(Items.BUCKET), server.registryAccess()));
            cake = onServer(server, () -> ItemKeyCodec.encode(new ItemStack(Items.CAKE), server.registryAccess()));
            sugar = onServer(server, () -> ItemKeyCodec.encode(new ItemStack(Items.SUGAR), server.registryAccess()));
            egg = onServer(server, () -> ItemKeyCodec.encode(new ItemStack(Items.EGG), server.registryAccess()));
            wheat = onServer(server, () -> ItemKeyCodec.encode(new ItemStack(Items.WHEAT), server.registryAccess()));
            assertTrue(engine.insert(id, log, 3L).ok());

            GhostRecipeEngine.Evaluation logEval = onServer(server, () -> evaluate(server, engine, id, 0, log));
            assertTrue(logEval.ok(), "log recipe status was " + logEval.status());
            assertEquals(3L, logEval.plan().craftable());
            assertEquals(4, logEval.plan().result().getCount());
            assertTrue(logEval.plan().result().is(Items.OAK_PLANKS));
            // Preview never mutates storage.
            assertEquals(3L, engine.getAmount(id, log).amount());
            assertEquals(0L, engine.getAmount(id, planks).amount());
            CompoundResult crafted = engine.executeCompound(id,
                    logEval.plan().netPerCraft().entrySet().stream()
                            .map(entry -> new KeyDelta(entry.getKey(), entry.getValue())).toList(), false);
            assertTrue(crafted.applied());
            assertEquals(2L, engine.getAmount(id, log).amount());
            assertEquals(4L, engine.getAmount(id, planks).amount());

            // Cake uses three milk buckets; buckets are returned as container remainders.
            assertTrue(engine.insert(id, milk, 3L).ok());
            assertTrue(engine.insert(id, sugar, 2L).ok());
            assertTrue(engine.insert(id, egg, 1L).ok());
            assertTrue(engine.insert(id, wheat, 3L).ok());
            CanonicalKey[] grid = new CanonicalKey[9];
            grid[0] = milk;
            grid[1] = milk;
            grid[2] = milk;
            grid[3] = sugar;
            grid[4] = egg;
            grid[5] = sugar;
            grid[6] = wheat;
            grid[7] = wheat;
            grid[8] = wheat;
            GhostRecipeEngine.Evaluation cakeEval = onServer(server, () -> evaluate(server, engine, id, grid));
            assertTrue(cakeEval.ok(), "cake recipe status was " + cakeEval.status());
            assertEquals(1L, cakeEval.plan().craftable());
            assertTrue(cakeEval.plan().result().is(Items.CAKE));
            assertEquals(3L, cakeEval.plan().netPerCraft().get(bucket));
            assertEquals(1L, cakeEval.plan().netPerCraft().get(cake));
            assertEquals(0L, engine.getAmount(id, bucket).amount());
            CompoundResult baked = engine.executeCompound(id,
                    cakeEval.plan().netPerCraft().entrySet().stream()
                            .map(entry -> new KeyDelta(entry.getKey(), entry.getValue())).toList(), false);
            assertTrue(baked.applied());
            assertEquals(0L, engine.getAmount(id, milk).amount());
            assertEquals(3L, engine.getAmount(id, bucket).amount());
            assertEquals(1L, engine.getAmount(id, cake).amount());
            // No longer enough milk: a second cake is refused and changes nothing.
            GhostRecipeEngine.Evaluation again = onServer(server, () -> evaluate(server, engine, id, grid));
            assertTrue(again.ok());
            assertEquals(0L, again.plan().craftable());
        }
    }

    @Test
    void unknownUnresolvableAndEmptyGhostGridsAreReportedHonestly(MinecraftServer server) throws Exception {
        RecordId id = RecordId.random();
        try (StorageEngine engine = StorageEngine.open(tempDir.resolve("status.db"), StorageEngine.EngineConfig.defaults(false))) {
            assertTrue(engine.createRecord(id));
            CanonicalKey stick = onServer(server, () -> ItemKeyCodec.encode(new ItemStack(Items.STICK), server.registryAccess()));
            assertEquals("empty", onServer(server, () -> evaluate(server, engine, id, new CanonicalKey[9])).status());
            assertEquals("unresolvable", onServer(server, () -> evaluate(server, engine, id, 0,
                    new CanonicalKey("not-a-real-key".getBytes(java.nio.charset.StandardCharsets.UTF_8), "missingmod:x")))
                    .status());
            assertFalse(onServer(server, () -> evaluate(server, engine, id, 0, stick)).ok());
        }
    }

    @Test
    void generatedStorageRecipesResolveThroughTheLiveRecipeManager(MinecraftServer server) throws Exception {
        RecordId id = RecordId.of(0x5151L, 0x7373L);
        onServer(server, () -> {
            var chest = new ItemStack(Items.CHEST);
            var table = new ItemStack(Items.CRAFTING_TABLE);
            var grid = java.util.Arrays.asList(chest.copy(), chest.copy(), chest.copy(), chest.copy(), table,
                    chest.copy(), chest.copy(), chest.copy(), chest.copy());
            var input = net.minecraft.world.item.crafting.CraftingInput.of(3, 3, grid);
            var holder = server.getRecipeManager().getRecipeFor(
                    net.minecraft.world.item.crafting.RecipeType.CRAFTING, input, server.overworld());
            assertTrue(holder.isPresent(), "storage block recipe must load from generated data");
            ItemStack result = holder.get().value().assemble(input, server.registryAccess());
            assertTrue(result.is(com.ggrgg.simpleinfinistorage.registry.ModBlocks.STORAGE_ITEM.get()));
            assertEquals(1, result.getCount());
            assertFalse(result.has(com.ggrgg.simpleinfinistorage.registry.ModComponents.RECORD_ID.get()),
                    "a newly crafted block must be unbound");

            var fresh = com.ggrgg.simpleinfinistorage.item.BoundStacks.storage(null);
            var bound = com.ggrgg.simpleinfinistorage.item.BoundStacks.storage(id);
            var copyGrid = java.util.Arrays.asList(fresh, bound, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY,
                    ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY);
            var copyInput = net.minecraft.world.item.crafting.CraftingInput.of(3, 3, copyGrid);
            var copyHolder = server.getRecipeManager().getRecipeFor(
                    net.minecraft.world.item.crafting.RecipeType.CRAFTING, copyInput, server.overworld());
            assertTrue(copyHolder.isPresent(), "copy recipe must load from generated data");
            ItemStack copies = copyHolder.get().value().assemble(copyInput, server.registryAccess());
            assertEquals(2, copies.getCount());
            assertEquals(id, copies.get(com.ggrgg.simpleinfinistorage.registry.ModComponents.RECORD_ID.get()));
            return null;
        });
    }

    private static GhostRecipeEngine.Evaluation evaluate(MinecraftServer server, StorageEngine engine, RecordId id,
                                                        int slot, CanonicalKey key) {
        CanonicalKey[] grid = new CanonicalKey[9];
        grid[slot] = key;
        return evaluate(server, engine, id, grid);
    }

    private static GhostRecipeEngine.Evaluation evaluate(MinecraftServer server, StorageEngine engine, RecordId id,
                                                        CanonicalKey[] grid) {
        GhostRecipeEngine.RecipeIndex index = new GhostRecipeEngine.RecipeIndex(server.getRecipeManager());
        return GhostRecipeEngine.evaluate(server, index, engine, id, grid);
    }
}
