package com.ggrgg.simpleinfinistorage.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import com.ggrgg.simpleinfinistorage.registry.ModBlocks;
import com.ggrgg.simpleinfinistorage.registry.ModTags;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(EphemeralTestServerProvider.class)
class RecipeTagsIntegrationTest {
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

    private static String resource(String path) throws Exception {
        try (InputStream stream = RecipeTagsIntegrationTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(stream, "missing generated resource " + path);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void everyIngredientOfEveryShapedRecipeIsATag() throws Exception {
        for (String recipe : List.of("storage_block", "io_block", "extender_block")) {
            JsonObject json = JsonParser.parseString(resource(
                    "data/simple_infinite_storage/recipe/" + recipe + ".json")).getAsJsonObject();
            JsonObject keys = json.getAsJsonObject("key");
            assertFalse(keys.entrySet().isEmpty(), recipe + " must have ingredients");
            for (var entry : keys.entrySet()) {
                JsonObject ingredient = entry.getValue().getAsJsonObject();
                assertTrue(ingredient.has("tag"), recipe + " ingredient " + entry.getKey() + " must be a tag");
                assertFalse(ingredient.has("item"), recipe + " ingredient " + entry.getKey() + " must not be an item");
            }
        }
    }

    @Test
    void generatedPresentationResourcesKeepParticleNamesAndSaveTooltip(MinecraftServer server) throws Exception {
        JsonObject mainModel = JsonParser.parseString(resource(
                "assets/simple_infinite_storage/models/block/storage_block.json")).getAsJsonObject();
        assertEquals("simple_infinite_storage:block/storage_block_side",
                mainModel.getAsJsonObject("textures").get("particle").getAsString(),
                "break particles must resolve to the existing vortex texture, never missingno");
        // The generated datapack tag merges with vanilla at reload; inspect the live registry
        // binding rather than the classpath resource, which can resolve to vanilla's own file.
        assertTrue(onServer(server, () -> ModBlocks.STORAGE_BLOCK.get().defaultBlockState()
                .is(BlockTags.MINEABLE_WITH_AXE)), "storage block must be in mineable/axe");
        assertTrue(onServer(server, () -> ModBlocks.EXTENDER_BLOCK.get().defaultBlockState()
                .is(BlockTags.MINEABLE_WITH_AXE)), "extender must be in mineable/axe");
        assertTrue(onServer(server, () -> ModBlocks.IO_BLOCK.get().defaultBlockState()
                .is(BlockTags.MINEABLE_WITH_AXE)), "I/O port must be in mineable/axe");

        JsonObject en = JsonParser.parseString(resource(
                "assets/simple_infinite_storage/lang/en_us.json")).getAsJsonObject();
        JsonObject zh = JsonParser.parseString(resource(
                "assets/simple_infinite_storage/lang/zh_cn.json")).getAsJsonObject();
        assertEquals("Infinite Storage Block", en.get("block.simple_infinite_storage.storage_block").getAsString());
        assertEquals("无限存储方块", zh.get("block.simple_infinite_storage.storage_block").getAsString());
        assertEquals("Infinite Storage Extender", en.get("block.simple_infinite_storage.extender_block").getAsString());
        assertEquals("无限存储扩展方块", zh.get("block.simple_infinite_storage.extender_block").getAsString());
        assertEquals("Infinite Storage IO Port", en.get("block.simple_infinite_storage.io_block").getAsString());
        assertEquals("无限存储输入输出端口", zh.get("block.simple_infinite_storage.io_block").getAsString());
        assertEquals("无限存储输入输出端口", zh.get("screen.simple_infinite_storage.io_settings").getAsString());
        assertEquals("Apply & Save", en.get("io.apply").getAsString());
        assertEquals("应用并保存", zh.get("io.apply").getAsString());
        assertEquals("输出速度", zh.get("io.output.speed").getAsString());
        assertEquals("输出频率", zh.get("io.output.frequency").getAsString());
        for (String side : List.of("en", "zh")) {
            JsonObject lang = side.equals("en") ? en : zh;
            assertTrue(lang.has("io.output.speed.tooltip"));
            assertTrue(lang.has("io.output.frequency.tooltip"));
            assertTrue(lang.has("io.notice.invalid_number"));
            assertTrue(lang.has("io.notice.speed_range"));
            assertTrue(lang.has("io.notice.frequency_range"));
        }
        // Safety: both station-like blocks must be craftable without any storage-block ingredient.
        for (String recipe : List.of("io_block", "extender_block")) {
            JsonObject json = JsonParser.parseString(resource(
                    "data/simple_infinite_storage/recipe/" + recipe + ".json")).getAsJsonObject();
            for (var entry : json.getAsJsonObject("key").entrySet()) {
                assertFalse(entry.getValue().getAsJsonObject().get("tag").getAsString()
                                .equals("simple_infinite_storage:storage_blocks"),
                        recipe + " must never consume a stored storage block");
            }
        }
        assertEquals(8, JsonParser.parseString(resource(
                "data/simple_infinite_storage/recipe/extender_block.json")).getAsJsonObject()
                .getAsJsonObject("result").get("count").getAsInt());
        assertEquals(1, JsonParser.parseString(resource(
                "data/simple_infinite_storage/recipe/io_block.json")).getAsJsonObject()
                .getAsJsonObject("result").get("count").getAsInt());
        for (String mode : List.of("on", "off", "ignore")) {
            assertTrue(en.has("io.redstone.value." + mode));
            assertTrue(zh.has("io.redstone.value." + mode));
            assertTrue(en.has("io.redstone.tooltip." + mode));
            assertTrue(zh.has("io.redstone.tooltip." + mode));
        }
    }

    @Test
    void ownedTagsProvideDefaultsForVanillaAndCanBeExtendedByPacks(MinecraftServer server) throws Exception {
        assertTrue(onServer(server, () -> new ItemStack(Items.HOPPER).is(ModTags.Items.HOPPERS)));
        assertTrue(onServer(server, () -> new ItemStack(ModBlocks.STORAGE_ITEM.get()).is(ModTags.Items.STORAGE_BLOCKS)));
        assertTrue(onServer(server, () -> new ItemStack(Items.CHEST).is(Tags.Items.CHESTS)));
        assertTrue(onServer(server, () -> new ItemStack(Items.TRAPPED_CHEST).is(Tags.Items.CHESTS)));
        // 1.21.1 has no second vanilla workstation; modded tables join the shared c: tag.
        assertTrue(onServer(server, () -> new ItemStack(Items.CRAFTING_TABLE).is(
                Tags.Items.PLAYER_WORKSTATIONS_CRAFTING_TABLES)));
        assertTrue(onServer(server, () -> new ItemStack(Items.IRON_INGOT).is(Tags.Items.INGOTS_IRON)));
        assertTrue(onServer(server, () -> new ItemStack(Items.REDSTONE).is(Tags.Items.DUSTS_REDSTONE)));
    }

    @Test
    void storageRecipeAcceptsAlternativeTaggedChestsAtRuntime(MinecraftServer server) throws Exception {
        ItemStack alternativeChest = new ItemStack(Items.TRAPPED_CHEST);
        ItemStack table = new ItemStack(Items.CRAFTING_TABLE);
        List<ItemStack> grid = new ArrayList<>(List.of(
                alternativeChest, alternativeChest.copy(), alternativeChest.copy(),
                alternativeChest.copy(), table, alternativeChest.copy(),
                alternativeChest.copy(), alternativeChest.copy(), alternativeChest.copy()));
        CraftingInput input = CraftingInput.of(3, 3, grid);
        ItemStack result = onServer(server, () -> {
            RecipeHolder<CraftingRecipe> holder = server.getRecipeManager()
                    .getRecipeFor(RecipeType.CRAFTING, input, server.overworld()).orElse(null);
            return holder == null ? ItemStack.EMPTY : holder.value().assemble(input, server.registryAccess());
        });
        assertTrue(result.is(ModBlocks.STORAGE_ITEM.get()), "expected storage block, got " + result);

        // The oak default recipe still works through the same c:chests and c:player_workstations tags.
        grid.replaceAll(stack -> new ItemStack(Items.CHEST));
        grid.set(4, new ItemStack(Items.CRAFTING_TABLE));
        CraftingInput oakInput = CraftingInput.of(3, 3, grid);
        ItemStack oakResult = onServer(server, () -> {
            RecipeHolder<CraftingRecipe> holder = server.getRecipeManager()
                    .getRecipeFor(RecipeType.CRAFTING, oakInput, server.overworld()).orElse(null);
            return holder == null ? ItemStack.EMPTY : holder.value().assemble(oakInput, server.registryAccess());
        });
        assertTrue(oakResult.is(ModBlocks.STORAGE_ITEM.get()), "expected storage block, got " + oakResult);
    }

    @Test
    void ioAndExtenderRecipesStillResolveToTheirExpectedOutputs(MinecraftServer server) throws Exception {
        List<ItemStack> ioGrid = new ArrayList<>(List.of(
                new ItemStack(Items.OAK_PLANKS), new ItemStack(Items.IRON_INGOT), new ItemStack(Items.OAK_PLANKS),
                new ItemStack(Items.IRON_INGOT), new ItemStack(Items.HOPPER), new ItemStack(Items.IRON_INGOT),
                new ItemStack(Items.OAK_PLANKS), new ItemStack(Items.IRON_INGOT), new ItemStack(Items.OAK_PLANKS)));
        CraftingInput ioInput = CraftingInput.of(3, 3, ioGrid);
        ItemStack ioResult = onServer(server, () -> {
            RecipeHolder<CraftingRecipe> holder = server.getRecipeManager()
                    .getRecipeFor(RecipeType.CRAFTING, ioInput, server.overworld()).orElse(null);
            return holder == null ? ItemStack.EMPTY : holder.value().assemble(ioInput, server.registryAccess());
        });
        assertTrue(ioResult.is(ModBlocks.IO_ITEM.get()), "expected I/O port, got " + ioResult);
        assertEquals(1, ioResult.getCount());

        List<ItemStack> extenderGrid = new ArrayList<>(List.of(
                new ItemStack(Items.OAK_PLANKS), new ItemStack(Items.IRON_INGOT), new ItemStack(Items.OAK_PLANKS),
                new ItemStack(Items.IRON_INGOT), new ItemStack(Items.CRAFTING_TABLE), new ItemStack(Items.IRON_INGOT),
                new ItemStack(Items.OAK_PLANKS), new ItemStack(Items.IRON_INGOT), new ItemStack(Items.OAK_PLANKS)));
        CraftingInput extenderInput = CraftingInput.of(3, 3, extenderGrid);
        ItemStack extenderResult = onServer(server, () -> {
            RecipeHolder<CraftingRecipe> holder = server.getRecipeManager()
                    .getRecipeFor(RecipeType.CRAFTING, extenderInput, server.overworld()).orElse(null);
            return holder == null ? ItemStack.EMPTY : holder.value().assemble(extenderInput, server.registryAccess());
        });
        assertTrue(extenderResult.is(ModBlocks.EXTENDER_ITEM.get()), "expected extender, got " + extenderResult);
        assertEquals(8, extenderResult.getCount());
    }
}
