package com.ggrgg.simpleinfinistorage.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import com.ggrgg.simpleinfinistorage.block.ExtenderBlock;
import com.ggrgg.simpleinfinistorage.block.MainStorageBlock;
import com.ggrgg.simpleinfinistorage.block.MainStorageBlockEntity;
import com.ggrgg.simpleinfinistorage.config.ModConfig;
import com.ggrgg.simpleinfinistorage.item.BoundStacks;
import com.ggrgg.simpleinfinistorage.item.ItemKeyCodec;
import com.ggrgg.simpleinfinistorage.registry.ModBlocks;
import com.ggrgg.simpleinfinistorage.registry.ModComponents;
import com.ggrgg.simpleinfinistorage.runtime.StorageService;
import com.ggrgg.simpleinfinistorage.storage.AmountResult;
import com.ggrgg.simpleinfinistorage.storage.CanonicalKey;
import com.ggrgg.simpleinfinistorage.storage.IoPortSettings;
import com.ggrgg.simpleinfinistorage.storage.OperationStatus;
import com.ggrgg.simpleinfinistorage.storage.OutputClassification;
import com.ggrgg.simpleinfinistorage.storage.RecordId;
import com.ggrgg.simpleinfinistorage.storage.RedstoneMode;
import com.ggrgg.simpleinfinistorage.storage.StorageEngine;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(EphemeralTestServerProvider.class)
@SuppressWarnings("deprecation")
class GameFeaturesTest {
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

    /**
     * NeoForge's JUnit-only ephemeral server skips level creation for speed. These integration
     * checks need a real ServerLevel, so trigger the protected vanilla loadLevel once on its thread.
     */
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

    private static RecordId placeMain(ServerLevel level, BlockPos pos) throws Exception {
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

    @Test
    void freshPlacementAllocatesOnceAndBoundPlacementObeysCopySwitch(MinecraftServer server) throws Exception {
        BlockPos base = new BlockPos(24, 110, 24);
        RecordId freshId = onServerChecked(server, () -> {
            ServerLevel level = overworld(server);
            level.getChunkAt(base);
            for (BlockPos p : List.of(base, base.east(), base.west(), base.north())) {
                level.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(p.below(), Blocks.STONE.defaultBlockState());
            }
            FakePlayer player = FakePlayerFactory.getMinecraft(level);
            ItemStack fresh = BoundStacks.storage(null);
            assertNull(fresh.get(ModComponents.RECORD_ID.get()));
            player.setItemInHand(InteractionHand.MAIN_HAND, fresh);
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(base.below()), Direction.UP, base.below(), false);
            InteractionResult result = ((BlockItem) ModBlocks.STORAGE_ITEM.get())
                    .place(new BlockPlaceContext(level, player, InteractionHand.MAIN_HAND, fresh, hit));
            assertTrue(result.consumesAction(), "fresh block placement failed: " + result);
            MainStorageBlockEntity be = (MainStorageBlockEntity) level.getBlockEntity(base);
            assertNotNull(be);
            assertNotNull(be.recordId());
            // Survival consumed the stack and the still-held creative-style stack must not stay bound.
            assertTrue(fresh.isEmpty() || fresh.get(ModComponents.RECORD_ID.get()) == null);
            StorageEngine engine = StorageService.current().engine();
            assertNotNull(engine);
            return be.recordId();
        });
        assertNotNull(freshId);
        await(server, "fresh record ready", () -> {
            StorageService service = StorageService.current();
            return service != null && service.engine().loadRecord(freshId) == StorageEngine.State.READY;
        });

        boolean wasCopying = ModConfig.COPYING_ENABLED.get();
        try {
            runOnServer(server, () -> {
                ServerLevel level = overworld(server);
                FakePlayer player = FakePlayerFactory.getMinecraft(level);
                // Bound placement with copying enabled (default): second active block, same record.
                ItemStack bound = BoundStacks.storage(freshId);
                bound.setCount(2);
                player.setItemInHand(InteractionHand.MAIN_HAND, bound.copy());
                ItemStack inHand = player.getItemInHand(InteractionHand.MAIN_HAND);
                BlockPos east = base.east();
                BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(east.below()), Direction.UP, east.below(), false);
                InteractionResult allowed = ((BlockItem) ModBlocks.STORAGE_ITEM.get())
                        .place(new BlockPlaceContext(level, player, InteractionHand.MAIN_HAND, inHand, hit));
                assertTrue(allowed.consumesAction(), "copy placement should succeed while enabled");
                assertEquals(freshId, ((MainStorageBlockEntity) level.getBlockEntity(east)).recordId());
                assertTrue(StorageService.current().configCopyingEnabled());
                assertEquals(2, StorageService.current().activeBindingCount(freshId));
                // Creative pick-block returns the same id only while copying is enabled.
                ItemStack picked = ((net.neoforged.neoforge.common.extensions.IBlockExtension) ModBlocks.STORAGE_BLOCK.get())
                        .getCloneItemStack(level.getBlockState(base),
                                new BlockHitResult(Vec3.atCenterOf(base), Direction.UP, base, false), level, base, player);
                assertEquals(freshId, picked.get(ModComponents.RECORD_ID.get()));
            });

            ModConfig.COPYING_ENABLED.set(false);
            runOnServer(server, () -> {
                ServerLevel level = overworld(server);
                FakePlayer player = FakePlayerFactory.getMinecraft(level);
                ItemStack bound = BoundStacks.storage(freshId);
                player.setItemInHand(InteractionHand.MAIN_HAND, bound);
                BlockPos west = base.west();
                BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(west.below()), Direction.UP, west.below(), false);
                InteractionResult refused = ((BlockItem) ModBlocks.STORAGE_ITEM.get())
                        .place(new BlockPlaceContext(level, player, InteractionHand.MAIN_HAND, bound, hit));
                assertFalse(refused.consumesAction(), "second active binding must be refused with copying off");
                assertEquals(Blocks.AIR, level.getBlockState(west).getBlock());
                assertEquals(1, bound.getCount());
                assertEquals(freshId, bound.get(ModComponents.RECORD_ID.get()));
                ItemStack picked = ((net.neoforged.neoforge.common.extensions.IBlockExtension) ModBlocks.STORAGE_BLOCK.get())
                        .getCloneItemStack(level.getBlockState(base),
                                new BlockHitResult(Vec3.atCenterOf(base), Direction.UP, base, false), level, base, player);
                assertTrue(picked.isEmpty());
                // Existing copies keep working; disabling copying never splits or removes data.
                assertEquals(2, StorageService.current().activeBindingCount(freshId));
                // A fresh unbound block still places normally with copying off and creates a new id.
                ItemStack fresh = BoundStacks.storage(null);
                player.setItemInHand(InteractionHand.MAIN_HAND, fresh);
                BlockPos north = base.north();
                BlockHitResult freshHit = new BlockHitResult(Vec3.atCenterOf(north.below()), Direction.UP, north.below(), false);
                InteractionResult placed = ((BlockItem) ModBlocks.STORAGE_ITEM.get())
                        .place(new BlockPlaceContext(level, player, InteractionHand.MAIN_HAND, fresh, freshHit));
                assertTrue(placed.consumesAction());
                RecordId other = ((MainStorageBlockEntity) level.getBlockEntity(north)).recordId();
                assertNotNull(other);
                assertFalse(freshId.equals(other));
            });
            // Survival copy recipe: fresh + bound -> two bound, never matches two fresh or two bound.
            runOnServer(server, () -> {
                var fresh = BoundStacks.storage(null);
                var bound = BoundStacks.storage(freshId);
                var recipe = new com.ggrgg.simpleinfinistorage.item.crafting.StorageCopyRecipe(
                        net.minecraft.world.item.crafting.CraftingBookCategory.MISC);
                var mixed = net.minecraft.world.item.crafting.CraftingInput.of(3, 3, List.of(fresh, ItemStack.EMPTY,
                        bound, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY));
                assertFalse(recipe.matches(mixed, null));
                ModConfig.COPYING_ENABLED.set(true);
                assertTrue(recipe.matches(mixed, null));
                ItemStack result = recipe.assemble(mixed, server.registryAccess());
                assertEquals(2, result.getCount());
                assertEquals(freshId, result.get(ModComponents.RECORD_ID.get()));
                var twoFresh = net.minecraft.world.item.crafting.CraftingInput.of(3, 3, List.of(
                        BoundStacks.storage(null), BoundStacks.storage(null), ItemStack.EMPTY, ItemStack.EMPTY,
                        ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY));
                assertFalse(recipe.matches(twoFresh, null));
                var twoBound = net.minecraft.world.item.crafting.CraftingInput.of(3, 3, List.of(
                        BoundStacks.storage(freshId), BoundStacks.storage(freshId), ItemStack.EMPTY, ItemStack.EMPTY,
                        ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY));
                assertFalse(recipe.matches(twoBound, null));
            });
        } finally {
            ModConfig.COPYING_ENABLED.set(wasCopying);
        }
    }

    @Test
    void blockEntityNbtIsFixedBindingAndDropCarriesId(MinecraftServer server) throws Exception {
        BlockPos pos = new BlockPos(36, 110, 36);
        runOnServer(server, () -> {
            ServerLevel level = overworld(server);
            level.getChunkAt(pos);
            level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
            RecordId id = null;
            try {
                id = placeMain(level, pos);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
            StorageEngine engine = StorageService.current().engine();
            CanonicalKey key = key(new ItemStack(Items.DIAMOND, 64), server);
            assertTrue(engine.insert(id, key, 1000L).ok());
            MainStorageBlockEntity be = (MainStorageBlockEntity) level.getBlockEntity(pos);
            var tag = be.saveWithFullMetadata(server.registryAccess());
            assertEquals(16, tag.getByteArray("RecordId").length);
            assertFalse(tag.contains("Items"));
            assertFalse(tag.contains("amounts"));
            assertTrue(tag.getAllKeys().size() <= 6, "unexpected block entity payload keys " + tag.getAllKeys());
            // Survival-style break path.
            FakePlayer player = FakePlayerFactory.getMinecraft(level);
            BlockState state = level.getBlockState(pos);
            MainStorageBlock block = (MainStorageBlock) state.getBlock();
            block.playerWillDestroy(level, pos, state, player);
            assertTrue(level.removeBlock(pos, false));
            block.playerDestroy(level, player, pos, state, be, new ItemStack(Items.IRON_PICKAXE));
            List<ItemEntity> drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2.0));
            boolean found = false;
            for (ItemEntity drop : drops) {
                if (drop.getItem().is(ModBlocks.STORAGE_ITEM.get()) && id.equals(drop.getItem().get(ModComponents.RECORD_ID.get()))) {
                    found = true;
                }
            }
            assertTrue(found, "bound block item was not dropped");
            assertEquals(OperationStatus.OK, engine.getAmount(id, key).status());
            assertEquals(1000L, engine.getAmount(id, key).amount());
            assertEquals(0, StorageService.current().activeBindingCount(id));

            // Creative break also drops the bound item and never deletes the record.
            level.setBlockAndUpdate(pos, ModBlocks.STORAGE_BLOCK.get().defaultBlockState());
            MainStorageBlockEntity creativeBe = (MainStorageBlockEntity) level.getBlockEntity(pos);
            creativeBe.bind(id);
            StorageService.current().bindBlock(StorageService.refOf(level, pos), id);
            player.getAbilities().instabuild = true;
            BlockState creativeState = level.getBlockState(pos);
            creativeState.getBlock().playerWillDestroy(level, pos, creativeState, player);
            assertTrue(level.removeBlock(pos, false));
            List<ItemEntity> afterCreative = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2.0));
            boolean foundCreativeDrop = false;
            for (ItemEntity drop : afterCreative) {
                if (drop.getItem().is(ModBlocks.STORAGE_ITEM.get()) && id.equals(drop.getItem().get(ModComponents.RECORD_ID.get()))) {
                    foundCreativeDrop = true;
                }
            }
            assertTrue(foundCreativeDrop, "creative break must drop an item carrying the record id");
            assertEquals(1000L, engine.getAmount(id, key).amount(), "creative break must retain the record");
            assertEquals(0, StorageService.current().activeBindingCount(id));
            player.getAbilities().instabuild = false;
        });
    }

    @Test
    void hopperPushesIntoInsertOnlyPortAndOutputFillsChestConservatively(MinecraftServer server) throws Exception {
        BlockPos mainPos = new BlockPos(60, 110, 60);
        BlockPos ioPos = mainPos.east();
        BlockPos hopperPos = ioPos.above();
        BlockPos chestPos = ioPos.east();
        RecordId id = onServerChecked(server, () -> {
            ServerLevel level = overworld(server);
            level.getChunkAt(mainPos);
            for (int dx = -1; dx <= 4; dx++) {
                for (int dy = -1; dy <= 2; dy++) {
                    level.setBlockAndUpdate(mainPos.offset(dx, dy, 0), Blocks.AIR.defaultBlockState());
                }
            }
            RecordId record = placeMain(level, mainPos);
            level.setBlockAndUpdate(ioPos, ModBlocks.IO_BLOCK.get().defaultBlockState());
            level.setBlockAndUpdate(hopperPos, Blocks.HOPPER.defaultBlockState());
            HopperBlockEntity hopper = (HopperBlockEntity) level.getBlockEntity(hopperPos);
            hopper.setItem(0, new ItemStack(Items.IRON_INGOT, 16));
            hopper.setChanged();
            return record;
        });
        IoBlockEntity io = onServerChecked(server, () -> (IoBlockEntity) overworld(server).getBlockEntity(ioPos));
        await(server, "I/O settings loaded", () -> io.runtime() != null && io.runtime().settingsLoaded);
        // Pump the real vanilla hopper tick until it has offered everything.
        for (int i = 0; i < 40; i++) {
            boolean done = onServerChecked(server, () -> {
                ServerLevel level = overworld(server);
                BlockState hopperState = level.getBlockState(hopperPos);
                HopperBlockEntity hopper = (HopperBlockEntity) level.getBlockEntity(hopperPos);
                if (hopper.isEmpty()) {
                    return true;
                }
                hopper.setCooldown(0);
                HopperBlockEntity.pushItemsTick(level, hopperPos, hopperState, hopper);
                return hopper.isEmpty();
            });
            if (done) {
                break;
            }
            Thread.sleep(25L);
        }
        CanonicalKey iron = onServerChecked(server, () -> key(new ItemStack(Items.IRON_INGOT), server));
        await(server, "hopper pushed iron into storage", () -> {
            StorageService service = StorageService.current();
            return service != null && service.engine().stateOf(id) == StorageEngine.State.READY
                    && service.engine().getAmount(id, iron).amount() == 16L;
        });
        // The I/O port stays insert-only, while the main block now exposes its own direct inventory.
        runOnServer(server, () -> {
            ServerLevel level = overworld(server);
            IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, ioPos, Direction.DOWN);
            assertNotNull(handler);
            assertEquals(1, handler.getSlots());
            assertTrue(handler.getStackInSlot(0).isEmpty());
            assertTrue(handler.extractItem(0, 64, false).isEmpty());
            assertNotNull(level.getCapability(Capabilities.ItemHandler.BLOCK, mainPos, Direction.UP));
            assertTrue(level.getCapability(Capabilities.ItemHandler.BLOCK, ioPos, Direction.UP) != null);
        });
        // Passive input has no rate allowance: a disabled face refuses everything, while other
        // enabled faces accept the complete offered stack immediately.
        onServer(server, () -> {
            IoPortSettings settings = new IoPortSettings();
            settings.face("up").inputEnabled = false;
            io.runtime().applySettings(settings);
            ServerLevel level = overworld(server);
            IItemHandler disabled = level.getCapability(Capabilities.ItemHandler.BLOCK, ioPos, Direction.UP);
            assertEquals(16, disabled.insertItem(0, new ItemStack(Items.GOLD_INGOT, 16), false).getCount());
            IItemHandler enabled = level.getCapability(Capabilities.ItemHandler.BLOCK, ioPos, Direction.DOWN);
            assertTrue(enabled.insertItem(0, new ItemStack(Items.GOLD_INGOT, 16), false).isEmpty());
            CanonicalKey gold = key(new ItemStack(Items.GOLD_INGOT), server);
            assertEquals(16L, StorageService.current().engine().getAmount(id, gold).amount());
            return null;
        });
        // Now enable active output of all stored types into a chest on the configured face.
        runOnServer(server, () -> {
            ServerLevel level = overworld(server);
            level.setBlockAndUpdate(chestPos, Blocks.CHEST.defaultBlockState());
            IoPortSettings settings = new IoPortSettings();
            settings.outputSpeed = -1L;
            settings.face("east").outputEnabled = true;
            settings.face("east").filter.setSearch("*");
            io.runtime().applySettings(settings);
        });
        await(server, "iron delivered to chest", () -> {
            ServerLevel level = overworld(server);
            if (!(level.getBlockEntity(chestPos) instanceof ChestBlockEntity chest)) {
                return false;
            }
            long inChest = 0;
            for (int i = 0; i < chest.getContainerSize(); i++) {
                ItemStack stack = chest.getItem(i);
                if (stack.is(Items.IRON_INGOT)) {
                    inChest += stack.getCount();
                }
            }
            long stored = StorageService.current().engine().getAmount(id, iron).amount();
            return inChest + stored == 16L && inChest > 0L;
        });
        // Fill every chest slot with a foreign item so iron is refused: storage must not change.
        long beforeRefusal = onServerChecked(server, () -> {
            ServerLevel level = overworld(server);
            ChestBlockEntity chest = (ChestBlockEntity) level.getBlockEntity(chestPos);
            for (int i = 0; i < chest.getContainerSize(); i++) {
                chest.setItem(i, new ItemStack(Items.DIRT, 64));
            }
            chest.setChanged();
            // Put a small fresh amount of iron in storage while the target is full, then select
            // only that type. The active output loop must leave every unit in storage.
            StorageService.current().engine().insert(id, iron, 7L);
            IoPortSettings settings = new IoPortSettings();
            settings.outputSpeed = -1L;
            settings.face("east").outputEnabled = true;
            long remainingIron = StorageService.current().engine().getAmount(id, iron).amount();
            settings.face("east").filter.row1.setSlot(0, new ItemStack(Items.IRON_INGOT));
            io.runtime().applySettings(settings);
            return remainingIron;
        });
        Thread.sleep(600L);
        long afterRefusal = onServerChecked(server, () -> StorageService.current().engine().getAmount(id, iron).amount());
        assertEquals(beforeRefusal, afterRefusal, "full chest must not consume stored iron");
    }

    @Test
    void extenderUsesExactlyOneLoadedMainAndConflictsNeverDisableMains(MinecraftServer server) throws Exception {
        BlockPos first = new BlockPos(80, 110, 80);
        BlockPos ext = first.east();
        BlockPos second = ext.east();
        runOnServer(server, () -> {
            ServerLevel level = overworld(server);
            level.getChunkAt(first);
            for (int dx = -1; dx <= 4; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    level.setBlockAndUpdate(first.offset(dx, dy, 0), Blocks.AIR.defaultBlockState());
                }
            }
            RecordId a;
            RecordId b;
            try {
                a = placeMain(level, first);
                level.setBlockAndUpdate(ext, ModBlocks.EXTENDER_BLOCK.get().defaultBlockState());
                var structures = StorageService.current().structures();
                var onlyFirst = structures.resolveExtender(level, ext);
                assertTrue(onlyFirst.valid());
                assertEquals(first, onlyFirst.mainPos());
                assertEquals(a, onlyFirst.recordId());
                b = placeMain(level, second);
                structures.invalidate(level.dimension());
                assertFalse(structures.resolveExtender(level, ext).valid(), "two loaded mains invalidate Extenders");
                // Main blocks remain independently usable during conflict.
                assertEquals(a, ((MainStorageBlockEntity) level.getBlockEntity(first)).recordId());
                assertEquals(b, ((MainStorageBlockEntity) level.getBlockEntity(second)).recordId());
                // I/O touching the conflicting Extender is inert; I/O touching a main directly is valid.
                BlockPos ioOnExt = ext.north();
                level.setBlockAndUpdate(ioOnExt, Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(first.north(), Blocks.AIR.defaultBlockState());
                assertEquals(com.ggrgg.simpleinfinistorage.runtime.structure.StructureService.Attachment.Status.INVALID,
                        structures.resolveAttachment(level, ioOnExt).status(),
                        "I/O attached through a conflicted Extender is inert");
                var directMain = structures.resolveAttachment(level, first.north());
                assertEquals(com.ggrgg.simpleinfinistorage.runtime.structure.StructureService.Attachment.Status.VALID,
                        directMain.status());
                assertEquals(a, directMain.recordId());
                // Remove the first main: unique loaded main becomes the second.
                level.removeBlock(first, false);
                structures.invalidate(level.dimension());
                var onlySecond = structures.resolveExtender(level, ext);
                assertTrue(onlySecond.valid());
                assertEquals(second, onlySecond.mainPos());
                assertEquals(b, onlySecond.recordId());
                // Restore first and remove second: Extender proxies first again.
                level.setBlockAndUpdate(first, ModBlocks.STORAGE_BLOCK.get().defaultBlockState());
                ((MainStorageBlockEntity) level.getBlockEntity(first)).bind(a);
                level.removeBlock(second, false);
                structures.invalidate(level.dimension());
                var backToFirst = structures.resolveExtender(level, ext);
                assertTrue(backToFirst.valid());
                assertEquals(first, backToFirst.mainPos());
                assertEquals(a, backToFirst.recordId());
                // Removing all mains leaves Extender dormant and records untouched.
                level.removeBlock(first, false);
                structures.invalidate(level.dimension());
                assertFalse(structures.resolveExtender(level, ext).valid());
                StorageEngine engine = StorageService.current().engine();
                assertTrue(engine.stateOf(a) == StorageEngine.State.READY);
                assertTrue(engine.stateOf(b) == StorageEngine.State.READY);
                assertEquals(0, engine.typeCount(b));
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    @Test
    void ioPortRowSurvivesReloadAndInvalidAttachmentRefusesInput(MinecraftServer server) throws Exception {
        BlockPos mainPos = new BlockPos(100, 110, 100);
        BlockPos ioPos = mainPos.east();
        IoBlockEntity io = onServerChecked(server, () -> {
            ServerLevel level = overworld(server);
            level.getChunkAt(mainPos);
            for (int dx = -1; dx <= 2; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    level.setBlockAndUpdate(mainPos.offset(dx, dy, 0), Blocks.AIR.defaultBlockState());
                }
            }
            level.setBlockAndUpdate(ioPos, ModBlocks.IO_BLOCK.get().defaultBlockState());
            return (IoBlockEntity) level.getBlockEntity(ioPos);
        });
        await(server, "unattached I/O settings loaded", () -> io.runtime() != null && io.runtime().settingsLoaded);
        // Unattached port holds no items and refuses everything honestly.
        onServer(server, () -> {
            IItemHandler handler = overworld(server).getCapability(Capabilities.ItemHandler.BLOCK, ioPos, Direction.UP);
            assertNotNull(handler);
            ItemStack remainder = handler.insertItem(0, new ItemStack(Items.IRON_INGOT, 16), false);
            assertEquals(16, remainder.getCount());
            assertTrue(handler.getStackInSlot(0).isEmpty());
            assertTrue(handler.insertItem(0, new ItemStack(Items.IRON_INGOT, 4), true).isEmpty() == false);
            return null;
        });
        RecordId record = onServerChecked(server, () -> placeMain(overworld(server), mainPos));
        await(server, "attached record ready", () -> StorageService.current().engine().loadRecord(record) == StorageEngine.State.READY);
        // Max-stack-1 item and 64-bit ceiling through the insert-only capability.
        onServer(server, () -> {
            ServerLevel level = overworld(server);
            IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, ioPos, Direction.UP);
            ItemStack shovels = new ItemStack(Items.DIAMOND_SHOVEL, 1);
            assertTrue(handler.insertItem(0, shovels.copy(), false).isEmpty());
            CanonicalKey shovelKey = key(shovels, server);
            assertEquals(1L, StorageService.current().engine().getAmount(record, shovelKey).amount());
            assertTrue(handler.insertItem(0, shovels.copy(), false).isEmpty());
            assertEquals(2L, StorageService.current().engine().getAmount(record, shovelKey).amount());
            // The port never exposes either stored shovel back to automation.
            assertTrue(handler.extractItem(0, 64, false).isEmpty());
            assertTrue(handler.getStackInSlot(0).isEmpty());

            ItemStack water = new ItemStack(Items.WATER_BUCKET, 1);
            CanonicalKey waterKey = key(water, server);
            StorageEngine engine = StorageService.current().engine();
            engine.insert(record, waterKey, Long.MAX_VALUE - 1L);
            assertTrue(handler.insertItem(0, water.copy(), false).isEmpty(), "one unit fits up to Long.MAX_VALUE");
            assertEquals(Long.MAX_VALUE, engine.getAmount(record, waterKey).amount());
            ItemStack refused = handler.insertItem(0, water.copy(), false);
            assertEquals(1, refused.getCount(), "overflow must return the whole excess");
            assertEquals(Long.MAX_VALUE, engine.getAmount(record, waterKey).amount());
            // Simulation never consumes allowance or mutates storage.
            long before = engine.getAmount(record, key(new ItemStack(Items.EMERALD), server)).amount();
            assertTrue(handler.insertItem(0, new ItemStack(Items.EMERALD, 3), true).isEmpty());
            assertEquals(before, engine.getAmount(record, key(new ItemStack(Items.EMERALD), server)).amount());
            return null;
        });
        // Settings are saved in the database row, while chunk NBT only holds the fixed port id.
        long portBinding;
        IoService.IoRuntime[] reloadedHolder = new IoService.IoRuntime[1];
        com.ggrgg.simpleinfinistorage.storage.PortId portId = onServerChecked(server, () -> io.portId());
        onServer(server, () -> {
            ServerLevel level = overworld(server);
            IoPortSettings settings = new IoPortSettings();
            settings.outputSpeed = 11L;
            settings.face("up").enabled = false;
            settings.face("south").outputEnabled = true;
            settings.face("south").filter.setSearch("#c:ingots !#c:copper");
            io.runtime().applySettings(settings);
            StorageEngine engine = StorageService.current().engine();
            assertTrue(StorageService.current().flush(10_000L));
            String stored = engine.loadPort(portId).join().orElseThrow();
            IoPortSettings loaded = IoPortSettings.fromJson(stored);
            assertFalse(loaded.face("up").enabled);
            assertTrue(loaded.face("south").outputEnabled);
            assertEquals(11L, loaded.outputSpeed);
            assertEquals("#c:ingots !#c:copper", loaded.face("south").filter.search());
            var tag = io.saveWithFullMetadata(server.registryAccess());
            assertEquals(16, tag.getByteArray("PortId").length);
            assertFalse(tag.contains("selector"));
            assertFalse(tag.contains("outputSpeed"));
            assertTrue(tag.getAllKeys().size() <= 6, "unexpected I/O block entity keys " + tag.getAllKeys());

            // A fresh block entity instance deserialised from NBT loads the same port row.
            IoBlockEntity reloaded = new IoBlockEntity(ioPos, level.getBlockState(ioPos));
            reloaded.loadWithComponents(tag, server.registryAccess());
            assertEquals(portId, reloaded.portId());
            IoService.IoRuntime reloadedRuntime = StorageService.current().io().runtimeFor(reloaded);
            reloadedHolder[0] = reloadedRuntime;
            StorageService.current().io().tick(null);
            return null;
        });
        await(server, "reloaded port runtime reads the same database row", () -> reloadedHolder[0] != null
                && reloadedHolder[0].settingsLoaded
                && !reloadedHolder[0].settings.face("up").enabled
                && reloadedHolder[0].settings.face("south").outputEnabled
                && "#c:ingots !#c:copper".equals(reloadedHolder[0].settings.face("south").filter.search()));
        // The database row survives independently of the live runtime. Read it again and
        // confirm the reload path restores selector, speeds and face.
        onServer(server, () -> {
            String stored = StorageService.current().engine().loadPort(portId).join().orElseThrow();
            IoPortSettings loaded = IoPortSettings.fromJson(stored);
            assertEquals("#c:ingots !#c:copper", loaded.face("south").filter.search());
            assertTrue(loaded.face("up").inputEnabled);
            // Break the only main while the port remains in the world: no record deletion,
            // no stale attachment, input returns the whole offer.
            ServerLevel level = overworld(server);
            level.removeBlock(mainPos, false);
            StorageService.current().structures().invalidate(level.dimension());
            IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, ioPos, Direction.UP);
            // Input on the up face is enabled in the saved row; detached structure still refuses.
            IoPortSettings enabled = loaded.copy();
            enabled.face("up").enabled = true;
            io.runtime().applySettings(enabled);
            // applySettings updates in-memory settings; capability uses current runtime.
            ItemStack remainder = handler.insertItem(0, new ItemStack(Items.IRON_INGOT, 5), false);
            assertEquals(5, remainder.getCount(), "detached port must refuse input");
            StorageEngine engine = StorageService.current().engine();
            assertTrue(engine.stateOf(record) == StorageEngine.State.READY || engine.loadRecord(record) == StorageEngine.State.READY);
            return null;
        });
    }

    @Test
    void outputRespectsPartialTargetCapacityRemovalAndTickWorkBudget(MinecraftServer server) throws Exception {
        BlockPos mainPos = new BlockPos(120, 110, 120);
        BlockPos ioPos = mainPos.east();
        BlockPos chestPos = ioPos.east();
        RecordId record = onServerChecked(server, () -> {
            ServerLevel level = overworld(server);
            level.getChunkAt(mainPos);
            for (int dx = -1; dx <= 3; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    level.setBlockAndUpdate(mainPos.offset(dx, dy, 0), Blocks.AIR.defaultBlockState());
                }
            }
            RecordId id = placeMain(level, mainPos);
            level.setBlockAndUpdate(ioPos, ModBlocks.IO_BLOCK.get().defaultBlockState());
            return id;
        });
        IoBlockEntity io = onServerChecked(server, () -> (IoBlockEntity) overworld(server).getBlockEntity(ioPos));
        await(server, "I/O runtime ready", () -> io.runtime() != null && io.runtime().settingsLoaded);
        CanonicalKey iron = onServerChecked(server, () -> key(new ItemStack(Items.IRON_INGOT), server));
        long ironKeyId = onServerChecked(server, () -> {
            StorageEngine engine = StorageService.current().engine();
            assertTrue(engine.insert(record, iron, 100L).ok());
            return engine.snapshotTypes(record).stream().filter(v -> v.itemId().equals("minecraft:iron_ingot"))
                    .findFirst().orElseThrow().keyId();
        });
        // Chest with only one free slot can accept exactly 64 iron from 100 stored.
        onServer(server, () -> {
            ServerLevel level = overworld(server);
            level.setBlockAndUpdate(chestPos, Blocks.CHEST.defaultBlockState());
            ChestBlockEntity chest = (ChestBlockEntity) level.getBlockEntity(chestPos);
            for (int i = 0; i < 26; i++) {
                chest.setItem(i, new ItemStack(Items.DIRT, 64));
            }
            chest.setChanged();
            IoPortSettings settings = new IoPortSettings();
            settings.outputSpeed = -1L;
            settings.face("east").outputEnabled = true;
            settings.face("east").filter.setSearch("*minecraft:iron_ingot");
            io.runtime().applySettings(settings);
            return null;
        });
        await(server, "partial target acceptance of exactly one stack", () -> {
            ServerLevel level = overworld(server);
            ChestBlockEntity chest = (ChestBlockEntity) level.getBlockEntity(chestPos);
            long inChest = 0;
            for (int i = 0; i < chest.getContainerSize(); i++) {
                if (chest.getItem(i).is(Items.IRON_INGOT)) {
                    inChest += chest.getItem(i).getCount();
                }
            }
            long stored = StorageService.current().engine().getAmount(record, iron).amount();
            return inChest == 64L && stored == 36L;
        });
        await(server, "refusing full target reaches backoff without further extraction", () -> true);
        Thread.sleep(350L);
        assertEquals(36L, onServerChecked(server, () -> StorageService.current().engine().getAmount(record, iron).amount()));
        // Remove target mid-transfer: remaining 36 stay stored. Put a new chest: they resume.
        onServer(server, () -> {
            ServerLevel level = overworld(server);
            level.removeBlock(chestPos, false);
            level.setBlockAndUpdate(chestPos, Blocks.AIR.defaultBlockState());
            return null;
        });
        Thread.sleep(250L);
        assertEquals(36L, onServerChecked(server, () -> StorageService.current().engine().getAmount(record, iron).amount()));
        onServer(server, () -> {
            ServerLevel level = overworld(server);
            level.setBlockAndUpdate(chestPos, Blocks.CHEST.defaultBlockState());
            return null;
        });
        await(server, "remaining iron resumes into replacement chest", () -> {
            ServerLevel level = overworld(server);
            ChestBlockEntity chest = (ChestBlockEntity) level.getBlockEntity(chestPos);
            long inChest = 0;
            for (int i = 0; i < chest.getContainerSize(); i++) {
                if (chest.getItem(i).is(Items.IRON_INGOT)) {
                    inChest += chest.getItem(i).getCount();
                }
            }
            return inChest == 36L && StorageService.current().engine().getAmount(record, iron).amount() == 0L;
        });
        // Unstackable output: three water buckets leave as three one-item offers.
        onServer(server, () -> {
            ServerLevel level = overworld(server);
            level.setBlockAndUpdate(chestPos, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(chestPos, Blocks.CHEST.defaultBlockState());
            return null;
        });
        CanonicalKey water = onServerChecked(server, () -> key(new ItemStack(Items.WATER_BUCKET), server));
        long waterKeyId = onServerChecked(server, () -> {
            StorageEngine engine = StorageService.current().engine();
            assertTrue(engine.insert(record, water, 3L).ok());
            return engine.snapshotTypes(record).stream().filter(v -> v.itemId().equals("minecraft:water_bucket"))
                    .findFirst().orElseThrow().keyId();
        });
        onServer(server, () -> {
            IoPortSettings settings = new IoPortSettings();
            settings.outputSpeed = -1L;
            settings.face("east").outputEnabled = true;
            settings.face("east").filter.setSearch("*minecraft:water_bucket");
            io.runtime().applySettings(settings);
            return null;
        });
        await(server, "three unstackable buckets delivered", () -> {
            ChestBlockEntity chest = (ChestBlockEntity) overworld(server).getBlockEntity(chestPos);
            long inChest = 0;
            for (int i = 0; i < chest.getContainerSize(); i++) {
                if (chest.getItem(i).is(Items.WATER_BUCKET)) {
                    inChest += chest.getItem(i).getCount();
                }
            }
            return inChest == 3L && StorageService.current().engine().getAmount(record, water).amount() == 0L;
        });
        // Work budget: 5000 iron into empty double chest. One explicit port tick may offer at
        // most 16 stacks (1024 units), even with unlimited configured rate.
        onServer(server, () -> {
            ServerLevel level = overworld(server);
            level.setBlockAndUpdate(chestPos, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(chestPos.east(), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(chestPos, Blocks.CHEST.defaultBlockState());
            level.setBlockAndUpdate(chestPos.east(), Blocks.CHEST.defaultBlockState());
            StorageEngine engine = StorageService.current().engine();
            assertTrue(engine.insert(record, iron, 5000L).ok());
            IoPortSettings settings = new IoPortSettings();
            settings.outputSpeed = -1L;
            settings.face("east").outputEnabled = true;
            settings.face("east").filter.setSearch("*minecraft:iron_ingot");
            io.runtime().applySettings(settings);
            io.runtime().tick();
            long remaining = engine.getAmount(record, iron).amount();
            assertTrue(remaining >= 5000L - 16L * 64L, "one tick must not exceed 16 target offers; remaining=" + remaining);
            return null;
        });
    }

    @Test
    void finiteOutputRateIsHonouredAndUnusedAllowanceIsNotBanked(MinecraftServer server) throws Exception {
        BlockPos mainPos = new BlockPos(140, 110, 140);
        BlockPos ioPos = mainPos.east();
        BlockPos chestPos = ioPos.east();
        RecordId record = onServerChecked(server, () -> {
            ServerLevel level = overworld(server);
            level.getChunkAt(mainPos);
            for (int dx = -1; dx <= 3; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    level.setBlockAndUpdate(mainPos.offset(dx, dy, 0), Blocks.AIR.defaultBlockState());
                }
            }
            RecordId id = placeMain(level, mainPos);
            level.setBlockAndUpdate(ioPos, ModBlocks.IO_BLOCK.get().defaultBlockState());
            level.setBlockAndUpdate(chestPos, Blocks.CHEST.defaultBlockState());
            return id;
        });
        IoBlockEntity io = onServerChecked(server, () -> (IoBlockEntity) overworld(server).getBlockEntity(ioPos));
        await(server, "rate test runtime", () -> io.runtime() != null && io.runtime().settingsLoaded);
        CanonicalKey iron = onServerChecked(server, () -> key(new ItemStack(Items.IRON_INGOT), server));
        onServer(server, () -> {
            StorageEngine engine = StorageService.current().engine();
            assertTrue(engine.insert(record, iron, 5000L).ok());
            long keyId = engine.snapshotTypes(record).stream().filter(v -> v.itemId().equals("minecraft:iron_ingot"))
                    .findFirst().orElseThrow().keyId();
            IoPortSettings settings = new IoPortSettings();
            settings.outputSpeed = 10L;
            settings.face("east").outputEnabled = true;
            settings.face("east").filter.setSearch("*minecraft:iron_ingot");
            io.runtime().applySettings(settings);
            // Both explicit ticks happen in one server tick, so the allowance cannot refill
            // between them and unused allowance must not have been banked.
            io.runtime().tick();
            ChestBlockEntity chest = (ChestBlockEntity) overworld(server).getBlockEntity(chestPos);
            assertEquals(10L, chestIron(chest));
            assertEquals(4990L, engine.getAmount(record, iron).amount());
            io.runtime().tick();
            assertEquals(10L, chestIron(chest), "second tick in the same server tick must not bank allowance");
            assertEquals(4990L, engine.getAmount(record, iron).amount());

            // Output frequency spaces whole-port passes in ticks. With speed 5 and frequency 3,
            // one pass delivers up to 5 per output face, then the next two ticks are cooldown.
            IoPortSettings paced = new IoPortSettings();
            paced.outputSpeed = 5L;
            paced.outputFrequencyTicks = 3L;
            paced.face("east").outputEnabled = true;
            paced.face("east").filter.setSearch("*minecraft:iron_ingot");
            io.runtime().applySettings(paced);
            IoService ioService = StorageService.current().io();
            ioService.advanceManualTickClock(1L);
            io.runtime().tick();
            assertEquals(15L, chestIron(chest));
            assertEquals(4985L, engine.getAmount(record, iron).amount());
            ioService.advanceManualTickClock(1L);
            io.runtime().tick();
            ioService.advanceManualTickClock(1L);
            io.runtime().tick();
            assertEquals(15L, chestIron(chest), "two cooldown ticks must not emit items");
            assertEquals(4985L, engine.getAmount(record, iron).amount());
            ioService.advanceManualTickClock(1L);
            io.runtime().tick();
            assertEquals(20L, chestIron(chest), "the pass after the cooldown emits another allowance");
            assertEquals(4980L, engine.getAmount(record, iron).amount());
            return null;
        });
    }

    @Test
    void typeLimitDoesNotRestrictIoBlockSearchInputOrExactExtraction(MinecraftServer server) throws Exception {
        BlockPos mainPos = new BlockPos(220, 110, 220);
        BlockPos ioPos = mainPos.east();
        BlockPos chestPos = ioPos.east();
        RecordId record = onServerChecked(server, () -> {
            ServerLevel level = overworld(server);
            level.getChunkAt(mainPos);
            for (int dx = -1; dx <= 3; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    level.setBlockAndUpdate(mainPos.offset(dx, dy, 0), Blocks.AIR.defaultBlockState());
                }
            }
            RecordId id = placeMain(level, mainPos);
            level.setBlockAndUpdate(ioPos, ModBlocks.IO_BLOCK.get().defaultBlockState());
            level.setBlockAndUpdate(chestPos, Blocks.CHEST.defaultBlockState());
            return id;
        });
        IoBlockEntity io = onServerChecked(server, () -> (IoBlockEntity) overworld(server).getBlockEntity(ioPos));
        await(server, "type-limit runtime ready", () -> io.runtime() != null && io.runtime().settingsLoaded);
        int previousLimit = ModConfig.MAX_SEARCHABLE_TYPES.get();
        ModConfig.MAX_SEARCHABLE_TYPES.set(4);
        try {
            CanonicalKey iron = onServerChecked(server, () -> key(new ItemStack(Items.IRON_INGOT), server));
            CanonicalKey lapis = onServerChecked(server, () -> key(new ItemStack(Items.LAPIS_LAZULI), server));
            runOnServer(server, () -> {
                StorageEngine engine = StorageService.current().engine();
                assertTrue(engine.insert(record, iron, 64L).ok());
                // Huge amount is still one type; finite output speed cannot drain it during await.
                assertTrue(engine.insert(record, key(new ItemStack(Items.GOLD_INGOT), server), 10_000L).ok());
                assertTrue(engine.insert(record, key(new ItemStack(Items.DIAMOND), server), 8L).ok());
                assertTrue(engine.insert(record, key(new ItemStack(Items.EMERALD), server), 8L).ok());
                assertEquals(4, engine.typeCount(record));
                IoPortSettings settings = new IoPortSettings();
                settings.outputSpeed = 16L;
                settings.face("east").outputEnabled = true;
                settings.face("east").filter.setSearch("*minecraft:gold_ingot");
                io.runtime().applySettings(settings);
            });
            await(server, "search output allowed at configured type boundary", () ->
                    chestCount((ChestBlockEntity) overworld(server).getBlockEntity(chestPos),
                            Items.GOLD_INGOT) > 0L);
            runOnServer(server, () -> {
                ServerLevel level = overworld(server);
                StorageEngine engine = StorageService.current().engine();
                assertTrue(engine.insert(record, key(new ItemStack(Items.COAL), server), 8L).ok());
                assertEquals(5, engine.typeCount(record));
                // Passive input inserts one concrete key and never searches existing contents.
                IItemHandler up = level.getCapability(Capabilities.ItemHandler.BLOCK, ioPos, Direction.UP);
                ItemStack remainder = up.insertItem(0, new ItemStack(Items.LAPIS_LAZULI, 16), false);
                assertTrue(remainder.isEmpty());
                assertEquals(16L, engine.getAmount(record, lapis).amount());
                assertEquals(6, engine.typeCount(record));
                IoPortSettings blockedSearch = new IoPortSettings();
                blockedSearch.outputSpeed = -1L;
                blockedSearch.face("east").outputEnabled = true;
                blockedSearch.face("east").filter.setSearch("*minecraft:iron_ingot");
                io.runtime().applySettings(blockedSearch);
            });
            // Six stored types are above the direct-inventory maximum of four. The I/O block is
            // deliberately independent of that limit, so its search output still delivers iron.
            await(server, "search output ignores the direct-inventory type limit", () -> {
                StorageEngine engine = StorageService.current().engine();
                ChestBlockEntity chest = (ChestBlockEntity) overworld(server).getBlockEntity(chestPos);
                return chestCount(chest, Items.IRON_INGOT) == 64L
                        && engine.getAmount(record, iron).amount() == 0L;
            });
            runOnServer(server, () -> {
                // The exact whitelist path remains available as well.
                IoPortSettings direct = new IoPortSettings();
                direct.outputSpeed = -1L;
                direct.face("east").outputEnabled = true;
                direct.face("east").filter.row1.setSlot(0, new ItemStack(Items.DIAMOND));
                io.runtime().applySettings(direct);
            });
            await(server, "exact whitelist extracts above the direct-inventory type limit", () -> {
                StorageEngine engine = StorageService.current().engine();
                ChestBlockEntity chest = (ChestBlockEntity) overworld(server).getBlockEntity(chestPos);
                return chestCount(chest, Items.DIAMOND) == 8L
                        && engine.getAmount(record, key(new ItemStack(Items.DIAMOND), server)).amount() == 0L;
            });
        } finally {
            ModConfig.MAX_SEARCHABLE_TYPES.set(previousLimit);
        }
    }

    private static long chestIron(ChestBlockEntity chest) {
        long count = 0;
        for (int i = 0; i < chest.getContainerSize(); i++) {
            if (chest.getItem(i).is(Items.IRON_INGOT)) {
                count += chest.getItem(i).getCount();
            }
        }
        return count;
    }

    private static long chestCount(ChestBlockEntity chest, net.minecraft.world.item.Item item) {
        long count = 0;
        for (int i = 0; i < chest.getContainerSize(); i++) {
            if (chest.getItem(i).is(item)) {
                count += chest.getItem(i).getCount();
            }
        }
        return count;
    }

    @Test
    void randomizedInputExtractionAndOutputConserveStoragePlusTargets(MinecraftServer server) throws Exception {
        BlockPos mainPos = new BlockPos(160, 110, 160);
        BlockPos ioPos = mainPos.east();
        BlockPos chestPos = ioPos.east();
        RecordId record = onServerChecked(server, () -> {
            ServerLevel level = overworld(server);
            level.getChunkAt(mainPos);
            for (int dx = -1; dx <= 3; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    level.setBlockAndUpdate(mainPos.offset(dx, dy, 0), Blocks.AIR.defaultBlockState());
                }
            }
            RecordId id = placeMain(level, mainPos);
            level.setBlockAndUpdate(ioPos, ModBlocks.IO_BLOCK.get().defaultBlockState());
            level.setBlockAndUpdate(chestPos, Blocks.CHEST.defaultBlockState());
            return id;
        });
        IoBlockEntity io = onServerChecked(server, () -> (IoBlockEntity) overworld(server).getBlockEntity(ioPos));
        await(server, "random conservation runtime", () -> io.runtime() != null && io.runtime().settingsLoaded);
        CanonicalKey iron = onServerChecked(server, () -> key(new ItemStack(Items.IRON_INGOT), server));
        CanonicalKey gold = onServerChecked(server, () -> key(new ItemStack(Items.GOLD_INGOT), server));
        onServer(server, () -> {
            ServerLevel level = overworld(server);
            StorageEngine engine = StorageService.current().engine();
            ChestBlockEntity chest = (ChestBlockEntity) level.getBlockEntity(chestPos);
            java.util.Random random = new java.util.Random(0x10C0A5EEDL);
            long modelIron = 0L;
            long modelGold = 0L;
            for (int step = 0; step < 250; step++) {
                int action = random.nextInt(10);
                boolean useIron = random.nextBoolean();
                CanonicalKey key = useIron ? iron : gold;
                if (action < 3) {
                    long request = 1L + random.nextInt(160);
                    AmountResult result = engine.insert(record, key, request);
                    assertTrue(result.ok());
                    if (useIron) {
                        modelIron += result.accepted();
                    } else {
                        modelGold += result.accepted();
                    }
                } else if (action < 5) {
                    long request = 1L + random.nextInt(120);
                    AmountResult result = engine.extract(record, key, request, false);
                    assertTrue(result.ok());
                    if (useIron) {
                        modelIron -= result.amount();
                    } else {
                        modelGold -= result.amount();
                    }
                }
                // Reconfigure each step to reset volatile backoff, then perform one bounded tick.
                IoPortSettings settings = new IoPortSettings();
                settings.outputSpeed = random.nextBoolean() ? -1L : 37L;
                settings.face("east").outputEnabled = true;
                settings.face("east").filter.setSearch(random.nextInt(4) == 0 ? "*"
                        : "*minecraft:iron_ingot | *minecraft:gold_ingot");
                io.runtime().applySettings(settings);
                io.runtime().tick();
                // Simulate a consumer taking some random target slot contents out of the system.
                int slot = random.nextInt(chest.getContainerSize());
                ItemStack removed = chest.getItem(slot);
                if (!removed.isEmpty() && random.nextInt(3) == 0) {
                    if (removed.is(Items.IRON_INGOT)) {
                        modelIron -= removed.getCount();
                    } else if (removed.is(Items.GOLD_INGOT)) {
                        modelGold -= removed.getCount();
                    }
                    chest.setItem(slot, ItemStack.EMPTY);
                    chest.setChanged();
                }
                long storedIron = engine.getAmount(record, iron).amount();
                long storedGold = engine.getAmount(record, gold).amount();
                assertEquals(modelIron, storedIron + chestCount(chest, Items.IRON_INGOT),
                        "iron conservation failed at step " + step);
                assertEquals(modelGold, storedGold + chestCount(chest, Items.GOLD_INGOT),
                        "gold conservation failed at step " + step);
                assertTrue(storedIron >= 0 && storedGold >= 0 && modelIron >= 0 && modelGold >= 0);
            }
            return null;
        });
    }

    @Test
    void twoOutputFacesUseIndependentClassificationsInTheSameTick(MinecraftServer server) throws Exception {
        BlockPos mainPos = new BlockPos(180, 110, 180);
        BlockPos ioPos = mainPos.east();
        BlockPos eastChestPos = ioPos.east();
        BlockPos northChestPos = ioPos.north();
        RecordId record = onServerChecked(server, () -> {
            ServerLevel level = overworld(server);
            level.getChunkAt(mainPos);
            for (int dx = -1; dx <= 3; dx++) {
                for (int dz = -2; dz <= 1; dz++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        level.setBlockAndUpdate(mainPos.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
                    }
                }
            }
            RecordId id = placeMain(level, mainPos);
            level.setBlockAndUpdate(ioPos, ModBlocks.IO_BLOCK.get().defaultBlockState());
            level.setBlockAndUpdate(eastChestPos, Blocks.CHEST.defaultBlockState());
            level.setBlockAndUpdate(northChestPos, Blocks.CHEST.defaultBlockState());
            return id;
        });
        IoBlockEntity io = onServerChecked(server, () -> (IoBlockEntity) overworld(server).getBlockEntity(ioPos));
        await(server, "multi-face I/O settings loaded", () -> io.runtime() != null && io.runtime().settingsLoaded);
        onServerChecked(server, () -> {
            StorageEngine engine = StorageService.current().engine();
            assertTrue(engine.insert(record, key(new ItemStack(Items.IRON_INGOT), server), 100L).ok());
            assertTrue(engine.insert(record, key(new ItemStack(Items.GOLD_INGOT), server), 100L).ok());
            IoPortSettings settings = new IoPortSettings();
            settings.outputSpeed = -1L;
            settings.face("east").outputEnabled = true;
            settings.face("east").filter.setSearch("*minecraft:iron_ingot");
            settings.face("north").outputEnabled = true;
            settings.face("north").filter.setSearch("*minecraft:gold_ingot");
            settings.face("south").outputEnabled = false;
            io.runtime().applySettings(settings);
            io.runtime().tick();
            ChestBlockEntity east = (ChestBlockEntity) overworld(server).getBlockEntity(eastChestPos);
            ChestBlockEntity north = (ChestBlockEntity) overworld(server).getBlockEntity(northChestPos);
            assertEquals(100L, chestCount(east, Items.IRON_INGOT));
            assertEquals(0L, chestCount(east, Items.GOLD_INGOT));
            assertEquals(100L, chestCount(north, Items.GOLD_INGOT));
            assertEquals(0L, chestCount(north, Items.IRON_INGOT));
            assertEquals(0L, engine.getAmount(record, key(new ItemStack(Items.IRON_INGOT), server)).amount());
            assertEquals(0L, engine.getAmount(record, key(new ItemStack(Items.GOLD_INGOT), server)).amount());
            return null;
        });
    }

    @Test
    void redstoneModeGloballyOverridesFacesForBothInputAndOutput(MinecraftServer server) throws Exception {
        BlockPos mainPos = new BlockPos(200, 110, 200);
        BlockPos ioPos = mainPos.east();
        BlockPos powerPos = ioPos.above();
        BlockPos chestPos = ioPos.north();
        RecordId record = onServerChecked(server, () -> {
            ServerLevel level = overworld(server);
            level.getChunkAt(mainPos);
            for (int dx = -1; dx <= 2; dx++) {
                for (int dy = -1; dy <= 2; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        level.setBlockAndUpdate(mainPos.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
                    }
                }
            }
            RecordId id = placeMain(level, mainPos);
            level.setBlockAndUpdate(ioPos, ModBlocks.IO_BLOCK.get().defaultBlockState());
            level.setBlockAndUpdate(chestPos, Blocks.CHEST.defaultBlockState());
            return id;
        });
        IoBlockEntity io = onServerChecked(server, () -> (IoBlockEntity) overworld(server).getBlockEntity(ioPos));
        await(server, "redstone test port settings loaded", () -> io.runtime() != null && io.runtime().settingsLoaded);
        onServerChecked(server, () -> {
            ServerLevel level = overworld(server);
            StorageEngine engine = StorageService.current().engine();
            CanonicalKey iron = key(new ItemStack(Items.IRON_INGOT), server);
            CanonicalKey gold = key(new ItemStack(Items.GOLD_INGOT), server);
            CanonicalKey emerald = key(new ItemStack(Items.EMERALD), server);
            IItemHandler north = level.getCapability(Capabilities.ItemHandler.BLOCK, ioPos, Direction.NORTH);
            ChestBlockEntity chest = (ChestBlockEntity) level.getBlockEntity(chestPos);
            assertNotNull(north);
            assertNotNull(chest);

            // Default IGNORE keeps old behaviour even while physically powered.
            level.setBlockAndUpdate(powerPos, Blocks.REDSTONE_BLOCK.defaultBlockState());
            assertTrue(level.hasNeighborSignal(ioPos));
            assertTrue(north.insertItem(0, new ItemStack(Items.IRON_INGOT, 4), false).isEmpty());
            assertEquals(4L, engine.getAmount(record, iron).amount());
            IoPortSettings ignored = new IoPortSettings();
            ignored.allFacesEnabled(false);
            io.runtime().applySettings(ignored);
            assertEquals(8, north.insertItem(0, new ItemStack(Items.GOLD_INGOT, 8), false).getCount());

            // ON overrides a configured disabled master only while powered.
            IoPortSettings onDisabledFaces = new IoPortSettings();
            onDisabledFaces.redstoneMode = RedstoneMode.ON;
            onDisabledFaces.allFacesEnabled(false);
            io.runtime().applySettings(onDisabledFaces);
            assertTrue(north.insertItem(0, new ItemStack(Items.GOLD_INGOT, 4), false).isEmpty());
            assertEquals(4L, engine.getAmount(record, gold).amount());
            IoPortSettings onEnabledFaces = new IoPortSettings();
            onEnabledFaces.redstoneMode = RedstoneMode.ON;
            io.runtime().applySettings(onEnabledFaces);
            level.setBlockAndUpdate(powerPos, Blocks.AIR.defaultBlockState());
            assertFalse(level.hasNeighborSignal(ioPos));
            assertEquals(4, north.insertItem(0, new ItemStack(Items.EMERALD, 4), false).getCount());

            // OFF is the complement: enabled without power even if all face masters are off.
            IoPortSettings offDisabledFaces = new IoPortSettings();
            offDisabledFaces.redstoneMode = RedstoneMode.OFF;
            offDisabledFaces.allFacesEnabled(false);
            io.runtime().applySettings(offDisabledFaces);
            assertTrue(north.insertItem(0, new ItemStack(Items.EMERALD, 4), false).isEmpty());
            assertEquals(4L, engine.getAmount(record, emerald).amount());
            IoPortSettings offEnabledFaces = new IoPortSettings();
            offEnabledFaces.redstoneMode = RedstoneMode.OFF;
            io.runtime().applySettings(offEnabledFaces);
            level.setBlockAndUpdate(powerPos, Blocks.REDSTONE_BLOCK.defaultBlockState());
            assertEquals(4, north.insertItem(0, new ItemStack(Items.COAL, 4), false).getCount());

            // The same global gate controls output on every face, not only passive input.
            IoPortSettings onOutput = new IoPortSettings();
            onOutput.redstoneMode = RedstoneMode.ON;
            onOutput.outputSpeed = -1L;
            onOutput.face("north").outputEnabled = true;
            onOutput.face("north").filter.setSearch("*");
            io.runtime().applySettings(onOutput);
            io.runtime().tick();
            assertEquals(4L, chestCount(chest, Items.IRON_INGOT));
            assertEquals(4L, chestCount(chest, Items.GOLD_INGOT));
            assertEquals(4L, chestCount(chest, Items.EMERALD));
            assertEquals(0L, engine.getAmount(record, iron).amount());

            // With ON selected, removing power stops output; restoring it resumes delivery.
            assertTrue(engine.insert(record, iron, 2L).ok());
            level.setBlockAndUpdate(powerPos, Blocks.AIR.defaultBlockState());
            io.runtime().tick();
            assertEquals(4L, chestCount(chest, Items.IRON_INGOT));
            assertEquals(2L, engine.getAmount(record, iron).amount());
            level.setBlockAndUpdate(powerPos, Blocks.REDSTONE_BLOCK.defaultBlockState());
            io.runtime().tick();
            assertEquals(6L, chestCount(chest, Items.IRON_INGOT));
            assertEquals(0L, engine.getAmount(record, iron).amount());
            return null;
        });
    }
}
