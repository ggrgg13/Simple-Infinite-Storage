package com.ggrgg.simpleinfinistorage.runtime.terminal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.inventory.ClickType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Exercises the real crafting grid through the same menu click path as vanilla: pick up from
 * a player slot, place into the 3x3 matrix, take the result, consume ingredients and insert
 * container remainders. No ghost logic or engine mutation is involved in these operations.
 */
@ExtendWith(EphemeralTestServerProvider.class)
@SuppressWarnings("deprecation")
class TerminalCraftingTest {
    private static <T> T onServer(MinecraftServer server, Callable<T> action) throws Exception {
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

    private static FakePlayer freshPlayer(MinecraftServer server) {
        FakePlayer player = FakePlayerFactory.getMinecraft(server.overworld());
        player.getInventory().clearContent();
        player.containerMenu.setCarried(ItemStack.EMPTY);
        return player;
    }

    private static int count(FakePlayer player, Item item) {
        int total = 0;
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(item)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    @Test
    void pickupPlaceIntoVanillaGridAndTakeResult(MinecraftServer server) throws Exception {
        assertTrue(onServer(server, () -> {
            FakePlayer player = freshPlayer(server);
            TerminalMenu menu = new TerminalMenu(1, player.getInventory(), 42L);
            player.getInventory().setItem(0, new ItemStack(Items.OAK_LOG));

            // Left-click the hotbar stack: vanilla carried stack gets the log.
            menu.clicked(TerminalMenu.HOTBAR_START, 0, ClickType.PICKUP, player);
            assertTrue(menu.getCarried().is(Items.OAK_LOG));
            assertEquals(1, menu.getCarried().getCount());
            // Left-click the centre crafting cell: vanilla places the carried item there.
            menu.clicked(TerminalMenu.CRAFT_START + 4, 0, ClickType.PICKUP, player);
            assertTrue(menu.getCarried().isEmpty());
            assertTrue(menu.craftingGrid().getItem(4).is(Items.OAK_LOG));
            assertEquals(1, menu.craftingGrid().getItem(4).getCount());
            ItemStack result = menu.slots.get(TerminalMenu.RESULT_SLOT).getItem();
            assertTrue(result.is(Items.OAK_PLANKS));
            assertEquals(4, result.getCount());

            // Taking the result consumes exactly one log and puts four planks on the cursor.
            menu.clicked(TerminalMenu.RESULT_SLOT, 0, ClickType.PICKUP, player);
            assertTrue(menu.getCarried().is(Items.OAK_PLANKS));
            assertEquals(4, menu.getCarried().getCount());
            assertTrue(menu.craftingGrid().getItem(4).isEmpty());
            assertTrue(menu.slots.get(TerminalMenu.RESULT_SLOT).getItem().isEmpty());
            return true;
        }));
    }

    @Test
    void realRecipeRemaindersStayInTheGridLikeAVanillaCraftingTable(MinecraftServer server) throws Exception {
        assertTrue(onServer(server, () -> {
            FakePlayer player = freshPlayer(server);
            TerminalMenu menu = new TerminalMenu(2, player.getInventory(), 43L);
            menu.craftingGrid().setItem(0, new ItemStack(Items.MILK_BUCKET));
            menu.craftingGrid().setItem(1, new ItemStack(Items.MILK_BUCKET));
            menu.craftingGrid().setItem(2, new ItemStack(Items.MILK_BUCKET));
            menu.craftingGrid().setItem(3, new ItemStack(Items.SUGAR));
            menu.craftingGrid().setItem(4, new ItemStack(Items.EGG));
            menu.craftingGrid().setItem(5, new ItemStack(Items.SUGAR));
            menu.craftingGrid().setItem(6, new ItemStack(Items.WHEAT));
            menu.craftingGrid().setItem(7, new ItemStack(Items.WHEAT));
            menu.craftingGrid().setItem(8, new ItemStack(Items.WHEAT));
            ItemStack preview = menu.slots.get(TerminalMenu.RESULT_SLOT).getItem();
            assertTrue(preview.is(Items.CAKE), "expected cake recipe, got " + preview);
            assertEquals(1, preview.getCount());

            menu.clicked(TerminalMenu.RESULT_SLOT, 0, ClickType.PICKUP, player);
            assertTrue(menu.getCarried().is(Items.CAKE));
            assertEquals(1, menu.getCarried().getCount());
            // Real vanilla ResultSlot handling: three empty buckets are inserted where milk was.
            for (int cell : new int[]{0, 1, 2}) {
                assertTrue(menu.craftingGrid().getItem(cell).is(Items.BUCKET), "bucket remainder in " + cell);
                assertEquals(1, menu.craftingGrid().getItem(cell).getCount());
            }
            for (int cell : new int[]{3, 4, 5, 6, 7, 8}) {
                assertTrue(menu.craftingGrid().getItem(cell).isEmpty(), "consumed cell " + cell);
            }
            assertTrue(menu.slots.get(TerminalMenu.RESULT_SLOT).getItem().isEmpty());
            return true;
        }));
    }

    @Test
    void shiftClickResultCraftsRepeatedlyIntoPlayerInventory(MinecraftServer server) throws Exception {
        assertTrue(onServer(server, () -> {
            FakePlayer player = freshPlayer(server);
            TerminalMenu menu = new TerminalMenu(3, player.getInventory(), 44L);
            menu.craftingGrid().setItem(4, new ItemStack(Items.OAK_LOG, 4));
            assertTrue(menu.slots.get(TerminalMenu.RESULT_SLOT).getItem().is(Items.OAK_PLANKS));

            menu.clicked(TerminalMenu.RESULT_SLOT, 0, ClickType.QUICK_MOVE, player);
            assertEquals(16, count(player, Items.OAK_PLANKS), "four logs should yield four crafts of four planks");
            assertTrue(menu.getCarried().isEmpty());
            assertTrue(menu.craftingGrid().getItem(4).isEmpty());
            assertTrue(menu.slots.get(TerminalMenu.RESULT_SLOT).getItem().isEmpty());
            assertEquals(0, count(player, Items.OAK_LOG));
            return true;
        }));
    }

    @Test
    void shiftClickCraftingSlotReturnsStackToPlayerInventory(MinecraftServer server) throws Exception {
        assertTrue(onServer(server, () -> {
            FakePlayer player = freshPlayer(server);
            TerminalMenu menu = new TerminalMenu(4, player.getInventory(), 45L);
            menu.craftingGrid().setItem(0, new ItemStack(Items.STICK, 7));
            menu.clicked(TerminalMenu.CRAFT_START, 0, ClickType.QUICK_MOVE, player);
            // Seven sticks do not form a recipe, so the stack is returned unchanged to the player.
            assertEquals(7, count(player, Items.STICK));
            assertTrue(menu.craftingGrid().getItem(0).isEmpty());
            return true;
        }));
    }

    @Test
    void closingWithNoStorageSessionReturnsGridItemsToPlayerInsteadOfVoiding(MinecraftServer server) throws Exception {
        assertTrue(onServer(server, () -> {
            FakePlayer player = freshPlayer(server);
            TerminalMenu menu = new TerminalMenu(5, player.getInventory(), 999_999L);
            menu.craftingGrid().setItem(2, new ItemStack(Items.GOLD_INGOT, 5));
            menu.craftingGrid().setItem(6, new ItemStack(Items.OAK_PLANKS, 3));
            menu.removed(player);
            assertEquals(5, count(player, Items.GOLD_INGOT));
            assertEquals(3, count(player, Items.OAK_PLANKS));
            for (int i = 0; i < 9; i++) {
                assertTrue(menu.craftingGrid().getItem(i).isEmpty());
            }
            assertFalse(menu.getCarried().is(Items.GOLD_INGOT));
            return true;
        }));
    }

    @Test
    void dynamicRowMenusKeepCraftingResultAndPlayerIndicesConsistent(MinecraftServer server) throws Exception {
        assertTrue(onServer(server, () -> {
            FakePlayer player = freshPlayer(server);
            for (int rows : new int[]{1, 4, 7, 9, 12}) {
                TerminalMenu menu = new TerminalMenu(20 + rows, player.getInventory(), 77L, rows, 4);
                int storageSlots = rows * 9;
                assertEquals(rows, menu.rows());
                assertEquals(storageSlots, menu.storageSlots());
                assertEquals(storageSlots, menu.craftStart());
                assertEquals(storageSlots + 9, menu.resultSlotIndex());
                assertEquals(rows * 9 + 10 + 36, menu.slots.size());
                // The result must recompute after the server rebuilt a smaller/larger viewport.
                menu.craftingGrid().setItem(4, new ItemStack(Items.OAK_LOG));
                assertTrue(menu.slots.get(menu.resultSlotIndex()).getItem().is(Items.OAK_PLANKS));
                assertTrue(menu.getCarried().isEmpty());
            }
            return true;
        }));
    }
}
