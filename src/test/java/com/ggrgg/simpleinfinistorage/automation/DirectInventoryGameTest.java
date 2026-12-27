package com.ggrgg.simpleinfinistorage.automation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import com.ggrgg.simpleinfinistorage.block.MainStorageBlockEntity;
import com.ggrgg.simpleinfinistorage.block.ExtenderBlockEntity;
import com.ggrgg.simpleinfinistorage.config.ModConfig;
import com.ggrgg.simpleinfinistorage.item.ItemKeyCodec;
import com.ggrgg.simpleinfinistorage.registry.ModBlocks;
import com.ggrgg.simpleinfinistorage.runtime.StorageService;
import com.ggrgg.simpleinfinistorage.storage.CanonicalKey;
import com.ggrgg.simpleinfinistorage.storage.RecordId;
import com.ggrgg.simpleinfinistorage.storage.StorageEngine;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(EphemeralTestServerProvider.class)
@SuppressWarnings("deprecation")
class DirectInventoryGameTest {
    private static final java.util.concurrent.atomic.AtomicBoolean LEVEL_INITIALIZED =
            new java.util.concurrent.atomic.AtomicBoolean();

    private static <T> T onServer(MinecraftServer server, Supplier<T> action) throws Exception {
        return onServerChecked(server, action::get);
    }

    private static void runOnServer(MinecraftServer server, Runnable action) throws Exception {
        onServer(server, () -> {
            action.run();
            return null;
        });
    }

    private static <T> T onServerChecked(MinecraftServer server, java.util.concurrent.Callable<T> action) throws Exception {
        CompletableFuture<T> future = new CompletableFuture<>();
        server.execute(() -> {
            try {
                ensureLevel(server);
                future.complete(action.call());
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return future.get(15, TimeUnit.SECONDS);
    }

    private static void ensureLevel(MinecraftServer server) throws Exception {
        if (server.overworld() != null) {
            return;
        }
        synchronized (LEVEL_INITIALIZED) {
            if (server.overworld() != null) {
                return;
            }
            java.lang.reflect.Method loadLevel = net.minecraft.server.MinecraftServer.class
                    .getDeclaredMethod("loadLevel");
            loadLevel.setAccessible(true);
            loadLevel.invoke(server);
            LEVEL_INITIALIZED.set(true);
        }
    }

    private static void await(MinecraftServer server, String what, BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            if (onServerChecked(server, condition::getAsBoolean)) {
                return;
            }
            Thread.sleep(20L);
        }
        throw new AssertionError("timed out waiting for " + what);
    }

    private static ServerLevel overworld(MinecraftServer server) {
        return server.overworld();
    }

    private static RecordId placeMain(ServerLevel level, BlockPos pos) {
        RecordId id = StorageService.current().allocateRecord();
        assertNotNull(id);
        level.setBlockAndUpdate(pos, ModBlocks.STORAGE_BLOCK.get().defaultBlockState());
        MainStorageBlockEntity be = (MainStorageBlockEntity) level.getBlockEntity(pos);
        assertNotNull(be);
        be.bind(id);
        StorageService.current().bindBlock(StorageService.refOf(level, pos), id);
        return id;
    }

    private static CanonicalKey key(ItemStack stack, MinecraftServer server) {
        return ItemKeyCodec.encode(stack, server.registryAccess());
    }

    private static void clear(ServerLevel level, BlockPos min, BlockPos max) {
        level.getChunkAt(min);
        for (int x = min.getX(); x <= max.getX(); x++) {
            for (int y = min.getY(); y <= max.getY(); y++) {
                for (int z = min.getZ(); z <= max.getZ(); z++) {
                    level.setBlockAndUpdate(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
                }
            }
        }
    }

    private static long hopperCount(HopperBlockEntity hopper, Item item) {
        long count = 0L;
        for (int i = 0; i < hopper.getContainerSize(); i++) {
            ItemStack stack = hopper.getItem(i);
            if (stack.is(item)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    @Test
    void mainBlockDirectInventoryReadsInsertsExtractsAndSelfGates(MinecraftServer server) throws Exception {
        BlockPos mainPos = new BlockPos(260, 110, 260);
        RecordId record = onServerChecked(server, () -> {
            ServerLevel level = overworld(server);
            clear(level, mainPos.offset(-1, -1, -1), mainPos.offset(1, 2, 1));
            return placeMain(level, mainPos);
        });
        await(server, "direct-inventory record ready", () -> {
            StorageEngine engine = StorageService.current().engine();
            return engine.stateOf(record) == StorageEngine.State.READY;
        });
        int previousLimit = ModConfig.MAX_SEARCHABLE_TYPES.get();
        ModConfig.MAX_SEARCHABLE_TYPES.set(4);
        try {
            IItemHandler direct = onServerChecked(server, () ->
                    overworld(server).getCapability(Capabilities.ItemHandler.BLOCK, mainPos, Direction.UP));
            assertNotNull(direct, "main storage block must expose a direct item handler");
            runOnServer(server, () -> {
                StorageEngine engine = StorageService.current().engine();
                assertEquals(1, direct.getSlots(), "empty storage exposes only its insertion slot");
                assertTrue(direct.getStackInSlot(0).isEmpty());
                assertTrue(direct.extractItem(0, 64, false).isEmpty());

                ItemStack simulated = direct.insertItem(0, new ItemStack(Items.IRON_INGOT, 32), true);
                assertTrue(simulated.isEmpty(), "simulation must accept the whole legal stack");
                assertEquals(0L, engine.getAmount(record, key(new ItemStack(Items.IRON_INGOT), server)).amount(),
                        "simulated insertion must not change stored amounts");

                assertTrue(direct.insertItem(0, new ItemStack(Items.IRON_INGOT, 32), false).isEmpty());
                assertEquals(32L, engine.getAmount(record, key(new ItemStack(Items.IRON_INGOT), server)).amount());
                assertEquals(2, direct.getSlots(), "one virtual type slot plus the insertion slot");
                assertTrue(direct.getStackInSlot(1).isEmpty(), "trailing insertion slot always reads empty");
            });
            await(server, "direct inventory materialises iron", () -> {
                ItemStack shown = direct.getStackInSlot(0);
                return shown.is(Items.IRON_INGOT) && shown.getCount() == 32;
            });
            runOnServer(server, () -> {
                StorageEngine engine = StorageService.current().engine();
                CanonicalKey iron = key(new ItemStack(Items.IRON_INGOT), server);
                ItemStack simulated = direct.extractItem(0, 10, true);
                assertTrue(simulated.is(Items.IRON_INGOT));
                assertEquals(10, simulated.getCount());
                assertEquals(32L, engine.getAmount(record, iron).amount(), "simulated extraction is read-only");

                ItemStack taken = direct.extractItem(0, 10, false);
                assertEquals(10, taken.getCount());
                assertEquals(22L, engine.getAmount(record, iron).amount());
                assertEquals(22, direct.getStackInSlot(0).getCount(), "slot count follows remaining amount");

                ItemStack rest = direct.extractItem(0, 64, false);
                assertEquals(22, rest.getCount(), "one call returns at most the remaining normal stack");
                assertEquals(0L, engine.getAmount(record, iron).amount());
                assertEquals(1, direct.getSlots(), "removing the last type restores the single insertion slot");
                assertTrue(direct.getStackInSlot(0).isEmpty());

                assertTrue(direct.insertItem(0, new ItemStack(Items.IRON_INGOT, 10), false).isEmpty());
                assertTrue(direct.insertItem(direct.getSlots() - 1,
                        new ItemStack(Items.GOLD_INGOT, 20), false).isEmpty());
                assertTrue(direct.insertItem(0, new ItemStack(Items.DIAMOND, 5), false).isEmpty());
                assertTrue(direct.insertItem(0, new ItemStack(Items.EMERALD, 7), false).isEmpty());
                assertEquals(4, engine.typeCount(record));
                assertEquals(5, direct.getSlots());

                // At the inclusive ceiling, existing types still top up and extract.
                assertTrue(direct.insertItem(0, new ItemStack(Items.GOLD_INGOT, 16), false).isEmpty());
                assertEquals(36L, engine.getAmount(record, key(new ItemStack(Items.GOLD_INGOT), server)).amount());
                assertTrue(direct.isItemValid(direct.getSlots() - 1, new ItemStack(Items.GOLD_INGOT)));
                ItemStack diamond = direct.extractItem(2, 2, false);
                assertTrue(diamond.is(Items.DIAMOND));
                assertEquals(2, diamond.getCount());

                // A new identity is refused at the ceiling, in both simulated and real insertion.
                ItemStack coal = new ItemStack(Items.COAL, 4);
                assertFalse(direct.isItemValid(direct.getSlots() - 1, coal));
                assertEquals(4, direct.insertItem(direct.getSlots() - 1, coal, true).getCount());
                assertEquals(4, direct.insertItem(direct.getSlots() - 1, coal, false).getCount());
                assertTrue(engine.getAmount(record, key(coal, server)).amount() == 0L);
                assertEquals(4, engine.typeCount(record));
            });

            // Any other path may take the record above the ceiling. The same handler reference
            // obtained earlier must immediately stop publishing or accepting anything.
            runOnServer(server, () -> {
                StorageEngine engine = StorageService.current().engine();
                assertTrue(engine.insert(record, key(new ItemStack(Items.COAL), server), 3L).ok());
                assertEquals(5, engine.typeCount(record));
                assertEquals(0, direct.getSlots());
                assertTrue(direct.getStackInSlot(0).isEmpty());
                assertEquals(0, direct.getSlotLimit(0));
                assertFalse(direct.isItemValid(0, new ItemStack(Items.IRON_INGOT)));
                assertEquals(4, direct.insertItem(0, new ItemStack(Items.IRON_INGOT, 4), false).getCount());
                assertEquals(4, direct.insertItem(0, new ItemStack(Items.IRON_INGOT, 4), true).getCount());
                assertTrue(direct.extractItem(0, 1, false).isEmpty());
                assertTrue(direct.extractItem(0, 1, true).isEmpty());
                assertNotNull(overworld(server).getCapability(Capabilities.ItemHandler.BLOCK, mainPos, Direction.WEST));
            });

            // Dropping back to the ceiling restores direct access without reacquiring a capability.
            runOnServer(server, () -> {
                StorageEngine engine = StorageService.current().engine();
                assertTrue(engine.extract(record, key(new ItemStack(Items.COAL), server), 3L, false).ok());
                assertEquals(4, engine.typeCount(record));
                assertEquals(5, direct.getSlots());
                ItemStack recovered = direct.extractItem(0, 64, false);
                assertTrue(recovered.is(Items.IRON_INGOT));
                assertEquals(10, recovered.getCount());
                assertEquals(0L, engine.getAmount(record, key(new ItemStack(Items.IRON_INGOT), server)).amount());
            });

            // -1 removes the ceiling entirely and also keeps the same facade live.
            ModConfig.MAX_SEARCHABLE_TYPES.set(-1);
            runOnServer(server, () -> {
                StorageEngine engine = StorageService.current().engine();
                assertTrue(engine.insert(record, key(new ItemStack(Items.COAL), server), 3L).ok());
                assertEquals(4, engine.typeCount(record));
                assertEquals(5, direct.getSlots());
                assertTrue(direct.insertItem(direct.getSlots() - 1, new ItemStack(Items.APPLE, 6), false).isEmpty());
                assertEquals(5, engine.typeCount(record));
                assertEquals(6, direct.getSlots());
            });
        } finally {
            ModConfig.MAX_SEARCHABLE_TYPES.set(previousLimit);
        }
    }

    @Test
    void extendersProxyDirectInventoryOnlyWhileStructureIsValid(MinecraftServer server) throws Exception {
        BlockPos mainPos = new BlockPos(280, 110, 280);
        BlockPos firstExtender = mainPos.east();
        BlockPos secondExtender = firstExtender.east();
        BlockPos conflictingMain = secondExtender.north();
        RecordId record = onServerChecked(server, () -> {
            ServerLevel level = overworld(server);
            clear(level, mainPos.offset(-1, -1, -1), conflictingMain.offset(1, 2, 1));
            RecordId id = placeMain(level, mainPos);
            level.setBlockAndUpdate(firstExtender, ModBlocks.EXTENDER_BLOCK.get().defaultBlockState());
            level.setBlockAndUpdate(secondExtender, ModBlocks.EXTENDER_BLOCK.get().defaultBlockState());
            assertTrue(level.getBlockEntity(firstExtender) instanceof ExtenderBlockEntity,
                    "Extenders need a marker block entity for third-party inventory discovery filters");
            assertTrue(level.getBlockEntity(secondExtender) instanceof ExtenderBlockEntity);
            StorageService.current().structures().invalidate(level.dimension());
            return id;
        });
        await(server, "extender record ready", () -> {
            StorageEngine engine = StorageService.current().engine();
            return engine.stateOf(record) == StorageEngine.State.READY;
        });
        IItemHandler main = onServerChecked(server, () ->
                overworld(server).getCapability(Capabilities.ItemHandler.BLOCK, mainPos, Direction.UP));
        IItemHandler viaFirst = onServerChecked(server, () ->
                overworld(server).getCapability(Capabilities.ItemHandler.BLOCK, firstExtender, Direction.DOWN));
        IItemHandler viaSecond = onServerChecked(server, () ->
                overworld(server).getCapability(Capabilities.ItemHandler.BLOCK, secondExtender, Direction.NORTH));
        assertNotNull(main);
        assertNotNull(viaFirst);
        assertNotNull(viaSecond);
        runOnServer(server, () -> {
            StorageEngine engine = StorageService.current().engine();
            assertEquals(1, viaFirst.getSlots());
            assertEquals(1, viaSecond.getSlots());
            assertTrue(viaSecond.insertItem(0, new ItemStack(Items.DIAMOND, 12), false).isEmpty());
            assertEquals(12L, engine.getAmount(record, key(new ItemStack(Items.DIAMOND), server)).amount());

            assertEquals(2, main.getSlots());
            ItemStack throughMain = main.extractItem(0, 5, false);
            assertTrue(throughMain.is(Items.DIAMOND));
            assertEquals(5, throughMain.getCount());
            assertEquals(7L, engine.getAmount(record, key(new ItemStack(Items.DIAMOND), server)).amount());
            assertEquals(7, viaFirst.getStackInSlot(0).getCount(), "all faces proxy the same stored stack");
        });

        // A second loaded main in the same Extender component invalidates every Extender proxy,
        // never the original main's own inventory.
        runOnServer(server, () -> {
            ServerLevel level = overworld(server);
            level.setBlockAndUpdate(conflictingMain, ModBlocks.STORAGE_BLOCK.get().defaultBlockState());
            StorageService.current().structures().invalidate(level.dimension());
        });
        runOnServer(server, () -> {
            ServerLevel level = overworld(server);
            StorageEngine engine = StorageService.current().engine();
            assertEquals(0, viaFirst.getSlots());
            assertEquals(0, viaSecond.getSlots());
            assertEquals(4, viaFirst.insertItem(0, new ItemStack(Items.IRON_INGOT, 4), false).getCount());
            assertTrue(viaSecond.extractItem(0, 1, false).isEmpty());
            assertEquals(2, main.getSlots(), "the valid main keeps its own direct inventory");
            ItemStack stillThere = main.extractItem(0, 2, false);
            assertTrue(stillThere.is(Items.DIAMOND));
            assertEquals(2, stillThere.getCount());
            assertEquals(5L, engine.getAmount(record, key(new ItemStack(Items.DIAMOND), server)).amount());

            level.setBlockAndUpdate(conflictingMain, Blocks.AIR.defaultBlockState());
            StorageService.current().structures().invalidate(level.dimension());
            assertEquals(2, viaSecond.getSlots(), "removing the conflict revalidates the extensible structure");
            ItemStack rest = viaSecond.extractItem(0, 64, false);
            assertTrue(rest.is(Items.DIAMOND));
            assertEquals(5, rest.getCount());
            assertEquals(0L, engine.getAmount(record, key(new ItemStack(Items.DIAMOND), server)).amount());
            assertTrue(viaFirst.insertItem(0, new ItemStack(Items.GOLD_INGOT, 3), false).isEmpty());
            assertEquals(3L, engine.getAmount(record, key(new ItemStack(Items.GOLD_INGOT), server)).amount());
        });
    }

    @Test
    void directInventoryPublishesLargeCountsButExtractsNormalStacks(MinecraftServer server) throws Exception {
        BlockPos mainPos = new BlockPos(320, 110, 320);
        RecordId record = onServerChecked(server, () -> {
            ServerLevel level = overworld(server);
            clear(level, mainPos.offset(-1, -1, -1), mainPos.offset(1, 2, 1));
            return placeMain(level, mainPos);
        });
        await(server, "large-count record ready", () -> {
            StorageEngine engine = StorageService.current().engine();
            return engine.stateOf(record) == StorageEngine.State.READY;
        });
        runOnServer(server, () -> {
            StorageEngine engine = StorageService.current().engine();
            assertTrue(engine.insert(record, key(new ItemStack(Items.IRON_INGOT), server), 128L).ok());
            assertTrue(engine.insert(record, key(new ItemStack(Items.GOLD_INGOT), server), 65L).ok());
            assertTrue(engine.insert(record, key(new ItemStack(Items.COAL), server),
                    (long) Integer.MAX_VALUE + 5L).ok());
        });
        IItemHandler direct = onServerChecked(server, () ->
                overworld(server).getCapability(Capabilities.ItemHandler.BLOCK, mainPos, Direction.UP));
        assertNotNull(direct);
        runOnServer(server, () -> {
            assertEquals(4, direct.getSlots());
            assertEquals(Integer.MAX_VALUE, direct.getSlotLimit(0),
                    "a virtual slot represents an engine amount beyond a normal stack");
            ItemStack iron = direct.getStackInSlot(0);
            assertTrue(iron.is(Items.IRON_INGOT));
            assertEquals(128, iron.getCount(), "the handler interface permits counts above max stack size");
            ItemStack gold = direct.getStackInSlot(1);
            assertTrue(gold.is(Items.GOLD_INGOT));
            assertEquals(65, gold.getCount());
            assertEquals(Integer.MAX_VALUE, direct.getStackInSlot(2).getCount(),
                    "amounts above the int ceiling saturate instead of wrapping");

            // Display count is wide, but transfer stays within the standard per-call contract.
            ItemStack simulated = direct.extractItem(0, 128, true);
            assertTrue(simulated.is(Items.IRON_INGOT));
            assertEquals(64, simulated.getCount());
            assertEquals(128L, StorageService.current().engine()
                    .getAmount(record, key(new ItemStack(Items.IRON_INGOT), server)).amount());
            assertEquals(64, direct.extractItem(0, 128, false).getCount());
            assertEquals(64, direct.extractItem(0, 128, false).getCount());
            assertEquals(0L, StorageService.current().engine()
                    .getAmount(record, key(new ItemStack(Items.IRON_INGOT), server)).amount());
        });
    }

    @Test
    void projectionWarmsColdPersistedKeysBeforeTheFirstDisplayScan(MinecraftServer server) throws Exception {
        BlockPos mainPos = new BlockPos(340, 110, 340);
        RecordId record = onServerChecked(server, () -> {
            ServerLevel level = overworld(server);
            clear(level, mainPos.offset(-1, -1, -1), mainPos.offset(1, 2, 1));
            return placeMain(level, mainPos);
        });
        await(server, "projection-test record ready", () -> {
            StorageEngine engine = StorageService.current().engine();
            return engine.stateOf(record) == StorageEngine.State.READY;
        });
        runOnServer(server, () -> {
            StorageEngine engine = StorageService.current().engine();
            assertTrue(engine.insert(record, key(new ItemStack(Items.IRON_INGOT), server), 65L).ok());
            assertTrue(engine.insert(record, key(new ItemStack(Items.GOLD_INGOT), server), 2L).ok());
            assertTrue(engine.insert(record, key(new ItemStack(Items.DIAMOND), server), 1L).ok());
        });
        DirectInventoryProjection projection = onServerChecked(server, () -> StorageService.current().directInventory());
        // Simulate a fresh process: no decoded projection and no engine hot-key entries.
        runOnServer(server, () -> {
            projection.clear();
            try {
                evictEngineKeyCache(StorageService.current().engine());
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        runOnServer(server, () -> {
            projection.request(record);
        });
        await(server, "projection warmed from disk", () -> projection.cachedKeyCount() == 3);
        IItemHandler direct = onServerChecked(server, () ->
                overworld(server).getCapability(Capabilities.ItemHandler.BLOCK, mainPos, Direction.WEST));
        runOnServer(server, () -> {
            // A first consumer scan after world load reads real stacks without waiting for a tick.
            ItemStack iron = direct.getStackInSlot(0);
            assertTrue(iron.is(Items.IRON_INGOT));
            assertEquals(65, iron.getCount());
            ItemStack gold = direct.getStackInSlot(1);
            assertTrue(gold.is(Items.GOLD_INGOT));
            assertEquals(2, gold.getCount());
            ItemStack diamond = direct.getStackInSlot(2);
            assertTrue(diamond.is(Items.DIAMOND));
            assertEquals(1, diamond.getCount());
            assertTrue(direct.getStackInSlot(3).isEmpty(), "trailing insertion slot stays empty");
        });
    }

    private static void evictEngineKeyCache(StorageEngine engine) throws ReflectiveOperationException {
        Field cacheField = StorageEngine.class.getDeclaredField("keyCache");
        cacheField.setAccessible(true);
        Object keyCache = cacheField.get(engine);
        Field entriesField = keyCache.getClass().getDeclaredField("entries");
        entriesField.setAccessible(true);
        ((Map<?, ?>) entriesField.get(keyCache)).clear();
    }

    @Test
    void clientDiscoveryProbeAdvertisesPresenceWithoutExposingOrMovingItems() {
        IItemHandler probe = DirectStorageHandler.clientDiscoveryProbe();
        assertNotNull(probe, "client capability discovery must see the direct storage block types");
        assertEquals(0, probe.getSlots(), "the client probe must not fabricate or mirror slots");
        assertTrue(probe.getStackInSlot(0).isEmpty());
        assertEquals(0, probe.getSlotLimit(0));
        assertFalse(probe.isItemValid(0, new ItemStack(Items.IRON_INGOT)));

        ItemStack offered = new ItemStack(Items.IRON_INGOT, 7);
        assertEquals(7, probe.insertItem(0, offered, true).getCount(),
                "the discovery probe must never claim to accept items");
        assertEquals(7, probe.insertItem(0, offered, false).getCount());
        assertTrue(probe.extractItem(0, 1, true).isEmpty());
        assertTrue(probe.extractItem(0, 1, false).isEmpty());
    }

    @Test
    void vanillaHopperPushesIntoExtenderAndPullsFromMain(MinecraftServer server) throws Exception {
        BlockPos mainPos = new BlockPos(300, 110, 300);
        BlockPos extenderPos = mainPos.east();
        BlockPos upperHopperPos = extenderPos.above();
        BlockPos lowerHopperPos = mainPos.below();
        RecordId record = onServerChecked(server, () -> {
            ServerLevel level = overworld(server);
            clear(level, mainPos.offset(-1, -2, -1), extenderPos.offset(1, 2, 1));
            RecordId id = placeMain(level, mainPos);
            level.setBlockAndUpdate(extenderPos, ModBlocks.EXTENDER_BLOCK.get().defaultBlockState());
            StorageService.current().structures().invalidate(level.dimension());
            level.setBlockAndUpdate(upperHopperPos, Blocks.HOPPER.defaultBlockState());
            HopperBlockEntity hopper = (HopperBlockEntity) level.getBlockEntity(upperHopperPos);
            hopper.setItem(0, new ItemStack(Items.IRON_INGOT, 16));
            hopper.setChanged();
            return id;
        });
        await(server, "hopper-test record ready", () -> {
            StorageEngine engine = StorageService.current().engine();
            return engine.stateOf(record) == StorageEngine.State.READY;
        });
        CanonicalKey iron = onServerChecked(server, () -> key(new ItemStack(Items.IRON_INGOT), server));
        for (int i = 0; i < 60; i++) {
            boolean done = onServerChecked(server, () -> {
                ServerLevel level = overworld(server);
                HopperBlockEntity hopper = (HopperBlockEntity) level.getBlockEntity(upperHopperPos);
                if (hopper.isEmpty()) {
                    return true;
                }
                hopper.setCooldown(0);
                HopperBlockEntity.pushItemsTick(level, upperHopperPos, level.getBlockState(upperHopperPos), hopper);
                return hopper.isEmpty();
            });
            if (done) {
                break;
            }
            Thread.sleep(25L);
        }
        await(server, "vanilla hopper pushed all iron through the Extender", () -> {
            StorageEngine engine = StorageService.current().engine();
            return engine.getAmount(record, iron).amount() == 16L;
        });
        runOnServer(server, () -> {
            ServerLevel level = overworld(server);
            HopperBlockEntity upper = (HopperBlockEntity) level.getBlockEntity(upperHopperPos);
            assertEquals(0L, hopperCount(upper, Items.IRON_INGOT));
            level.setBlockAndUpdate(upperHopperPos, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(lowerHopperPos, Blocks.HOPPER.defaultBlockState());
            StorageService.current().structures().invalidate(level.dimension());
        });
        for (int i = 0; i < 60; i++) {
            boolean more = onServerChecked(server, () -> {
                ServerLevel level = overworld(server);
                HopperBlockEntity lower = (HopperBlockEntity) level.getBlockEntity(lowerHopperPos);
                return HopperBlockEntity.suckInItems(level, lower);
            });
            if (!more) {
                break;
            }
            Thread.sleep(25L);
        }
        await(server, "vanilla hopper pulled all iron from the main block", () -> {
            ServerLevel level = overworld(server);
            HopperBlockEntity lower = (HopperBlockEntity) level.getBlockEntity(lowerHopperPos);
            StorageEngine engine = StorageService.current().engine();
            return hopperCount(lower, Items.IRON_INGOT) == 16L
                    && engine.getAmount(record, iron).amount() == 0L;
        });
    }
}
