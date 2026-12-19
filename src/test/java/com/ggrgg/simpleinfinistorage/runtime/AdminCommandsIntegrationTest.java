package com.ggrgg.simpleinfinistorage.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import com.ggrgg.simpleinfinistorage.item.ItemKeyCodec;
import com.ggrgg.simpleinfinistorage.item.BoundStacks;
import com.ggrgg.simpleinfinistorage.registry.ModComponents;
import com.ggrgg.simpleinfinistorage.storage.BlockRef;
import com.ggrgg.simpleinfinistorage.storage.CanonicalKey;
import com.ggrgg.simpleinfinistorage.storage.OperationStatus;
import com.ggrgg.simpleinfinistorage.storage.RecordId;
import com.ggrgg.simpleinfinistorage.storage.StorageEngine;
import com.mojang.brigadier.CommandDispatcher;

import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

/**
 * REC-02/REC-03 acceptance on the live Brigadier dispatcher: permissions, bounded summaries,
 * existing-id give refusal, explicit confirmation/force delete, and no command creation path.
 */
@ExtendWith(EphemeralTestServerProvider.class)
@SuppressWarnings("deprecation")
class AdminCommandsIntegrationTest {
    @TempDir
    java.nio.file.Path tempDir;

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

    private static void await(MinecraftServer server, String what, BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            if (onServer(server, condition::getAsBoolean)) {
                return;
            }
            Thread.sleep(20L);
        }
        throw new AssertionError("timed out waiting for " + what);
    }

    private static CommandSourceStack source(MinecraftServer server, int permission, List<String> messages) {
        CommandSource collector = new CommandSource() {
            @Override
            public void sendSystemMessage(Component component) {
                messages.add(component.getString());
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        };
        return server.createCommandSourceStack().withPermission(permission).withSource(collector);
    }

    private static void run(MinecraftServer server, int permission, List<String> messages, String command) throws Exception {
        onServer(server, () -> {
            server.getCommands().performPrefixedCommand(source(server, permission, messages), command);
            return null;
        });
    }

    @Test
    void adminCommandsGatePermissionsSummariseAndRequireExplicitDeletion(MinecraftServer server) throws Exception {
        StorageService service = onServer(server, StorageService::current);
        assertTrue(service != null && service.available());
        StorageEngine engine = service.engine();
        RecordId id = new RecordId(0x0A11CE01L, 0x12345678L);
        RecordId emptyBound = new RecordId(0x0A11CE02L, 0x12345678L);
        RecordId untouched = new RecordId(0x0A11CE03L, 0x12345678L);
        BlockRef binding = new BlockRef("minecraft:overworld", 11, 22, 33);
        CanonicalKey diamond;
        CanonicalKey gold;
        try (StorageEngine isolated = StorageEngine.open(tempDir.resolve("keys.db"), StorageEngine.EngineConfig.defaults(false))) {
            // Only used to derive canonical keys with the game codec on the server thread.
            diamond = onServer(server, () -> ItemKeyCodec.encode(new ItemStack(Items.DIAMOND), server.registryAccess()));
            gold = onServer(server, () -> ItemKeyCodec.encode(new ItemStack(Items.GOLD_INGOT), server.registryAccess()));
        }
        onServer(server, () -> {
            assertTrue(engine.createRecord(id));
            assertTrue(engine.createRecord(emptyBound));
            assertTrue(engine.createRecord(untouched));
            assertTrue(engine.insert(id, diamond, 17L).ok());
            assertTrue(engine.insert(id, gold, 3L).ok());
            assertTrue(engine.putBinding(binding, id));
            assertTrue(engine.putBinding(new BlockRef("minecraft:the_nether", 1, 2, 3), emptyBound));
            assertTrue(engine.insert(untouched, diamond, 99L).ok());
            engine.flush(10_000L);
            return null;
        });

        // Permission gate: a level-0 source cannot even resolve the namespaced root or alias.
        List<String> denied = new CopyOnWriteArrayList<>();
        run(server, 0, denied, "simpleinfinistorage list");
        run(server, 0, denied, "sis list");
        assertFalse(denied.stream().anyMatch(m -> m.contains(id.toString()) || m.contains("Storage records")));

        // Paginated summary output with id, type count, logical size and known bindings.
        int page = onServer(server, () -> {
            var summaries = engine.listRecords(0, 100).join();
            for (int i = 0; i < summaries.size(); i++) {
                if (summaries.get(i).id().equals(id)) {
                    return i / 8 + 1;
                }
            }
            return 1;
        });
        List<String> listMessages = new CopyOnWriteArrayList<>();
        run(server, 2, listMessages, "simpleinfinistorage list " + page);
        await(server, "list header and id summary", () -> listMessages.stream().anyMatch(m -> m.contains(id.toString()))
                && listMessages.stream().anyMatch(m -> m.contains("Storage records page " + page + "/")));
        String entry = listMessages.stream().filter(m -> m.contains(id.toString())).findFirst().orElseThrow();
        assertTrue(entry.contains("2 types"), entry);
        assertTrue(entry.contains("logical size"), entry);
        assertTrue(entry.contains("known bindings 1"), entry);
        assertTrue(listMessages.size() <= 11, "list output must stay bounded to a page plus header");

        // Inspect named type amount without dumping the inventory.
        List<String> inspectMessages = new CopyOnWriteArrayList<>();
        run(server, 2, inspectMessages, "simpleinfinistorage inspect " + id + " minecraft:diamond");
        await(server, "inspect amount", () -> inspectMessages.stream().anyMatch(m -> m.contains("Stored amount of minecraft:diamond: 17")));
        assertTrue(inspectMessages.stream().anyMatch(m -> m.contains(id.toString()) && m.contains("2 types")));
        assertFalse(inspectMessages.stream().anyMatch(m -> m.contains("minecraft:gold_ingot")));

        // Malformed and unknown ids are refused; the unknown path never creates a record.
        List<String> malformed = new CopyOnWriteArrayList<>();
        run(server, 2, malformed, "simpleinfinistorage inspect not-an-id");
        await(server, "malformed id failure", () -> malformed.stream().anyMatch(m -> m.contains("Invalid record id")));
        List<String> unknown = new CopyOnWriteArrayList<>();
        String ghost = new RecordId(0xDEADL, 0xBEEFL).toString();
        run(server, 2, unknown, "simpleinfinistorage give @a " + ghost);
        // No player online makes the player argument fail before give; use delete to exercise the
        // unknown-id path and prove no creation. Inspect also exercises it without a player.
        unknown.clear();
        run(server, 2, unknown, "simpleinfinistorage inspect " + ghost);
        await(server, "unknown id failure", () -> unknown.stream().anyMatch(m -> m.contains("does not exist")));
        RecordId ghostId = new RecordId(0xDEADL, 0xBEEFL);
        await(server, "unknown id is not created", () -> {
            engine.loadRecord(ghostId);
            return engine.stateOf(ghostId) == StorageEngine.State.MISSING;
        });

        // Non-empty deletion without confirm is refused and nothing changes.
        List<String> needConfirm = new CopyOnWriteArrayList<>();
        run(server, 2, needConfirm, "simpleinfinistorage delete " + id);
        await(server, "non-empty needs confirm", () -> needConfirm.stream().anyMatch(m -> m.contains("append confirm")));
        assertEquals(17L, onServer(server, () -> engine.getAmount(id, diamond).amount()));

        // Non-empty + bound: confirm alone is refused because still bound.
        List<String> boundRefusal = new CopyOnWriteArrayList<>();
        run(server, 2, boundRefusal, "simpleinfinistorage delete " + id + " confirm");
        await(server, "bound needs force", () -> boundRefusal.stream().anyMatch(m -> m.contains("append force")));
        assertEquals(17L, onServer(server, () -> engine.getAmount(id, diamond).amount()));

        // Force alone on non-empty is refused because confirm is missing.
        List<String> forceNoConfirm = new CopyOnWriteArrayList<>();
        run(server, 2, forceNoConfirm, "simpleinfinistorage delete " + id + " force");
        await(server, "force without confirm still needs confirm", () -> forceNoConfirm.stream().anyMatch(m -> m.contains("append confirm")));
        assertEquals(17L, onServer(server, () -> engine.getAmount(id, diamond).amount()));

        // Both explicitly: warning and deletion. Data really gone; other records untouched.
        List<String> deleted = new CopyOnWriteArrayList<>();
        run(server, 2, deleted, "sis delete " + id + " force confirm");
        await(server, "forced confirmed deletion", () -> deleted.stream().anyMatch(m -> m.contains("Deleted record " + id)));
        assertTrue(deleted.stream().anyMatch(m -> m.contains("become invalid")));
        await(server, "deleted record absent", () -> engine.describeRecord(id).join().isEmpty());
        assertEquals(OperationStatus.NOT_FOUND, onServer(server, () -> engine.insert(id, diamond, 1L).status()));
        assertEquals(99L, onServer(server, () -> engine.getAmount(untouched, diamond).amount()));

        // Empty but bound requires force; force deletes it without requiring confirm.
        List<String> emptyNeedForce = new CopyOnWriteArrayList<>();
        run(server, 2, emptyNeedForce, "simpleinfinistorage delete " + emptyBound);
        await(server, "bound empty needs force", () -> emptyNeedForce.stream().anyMatch(m -> m.contains("append force")));
        List<String> emptyDeleted = new CopyOnWriteArrayList<>();
        run(server, 2, emptyDeleted, "simpleinfinistorage delete " + emptyBound + " force");
        await(server, "empty bound forced deletion", () -> emptyDeleted.stream().anyMatch(m -> m.contains("Deleted record " + emptyBound)));
        await(server, "empty bound gone", () -> engine.describeRecord(emptyBound).join().isEmpty());
        assertEquals(99L, onServer(server, () -> engine.getAmount(untouched, diamond).amount()));
    }

    @Test
    void giveOnlyProducesItemsForExistingIdsAndNeverCreates(MinecraftServer server) throws Exception {
        StorageService service = onServer(server, StorageService::current);
        StorageEngine engine = service.engine();
        RecordId existing = new RecordId(0x61FE0001L, 0xCAFEBABEL);
        RecordId unknown = new RecordId(0x61FE0002L, 0xCAFEBABEL);
        onServer(server, () -> {
            assertTrue(engine.createRecord(existing));
            engine.flush(10_000L);
            return null;
        });
        FakePlayer player = onServer(server, () -> FakePlayerFactory.get(server.overworld(),
                new com.mojang.authlib.GameProfile(java.util.UUID.fromString("00000000-0000-0000-0000-00000000a11b"),
                        "Tester")));
        var playersField = net.minecraft.server.players.PlayerList.class.getDeclaredField("players");
        playersField.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<ServerPlayer> online = (List<ServerPlayer>) playersField.get(server.getPlayerList());
        onServer(server, () -> {
            online.add(player);
            return null;
        });
        try {
            List<String> given = new CopyOnWriteArrayList<>();
            String playerName = onServer(server, () -> player.getGameProfile().getName());
            run(server, 2, given, "simpleinfinistorage give " + playerName + " " + existing);
            await(server, "give existing id", () -> given.stream().anyMatch(m -> m.contains("Gave") && m.contains(existing.toString())));
            assertTrue(onServer(server, () -> {
                for (ItemStack stack : player.getInventory().items) {
                    if (!stack.isEmpty() && stack.is(com.ggrgg.simpleinfinistorage.registry.ModBlocks.STORAGE_ITEM.get())
                            && existing.equals(stack.get(ModComponents.RECORD_ID.get()))) {
                        return true;
                    }
                }
                return false;
            }), "given item must carry the existing id");

            List<String> refused = new CopyOnWriteArrayList<>();
            run(server, 2, refused, "simpleinfinistorage give " + playerName + " " + unknown);
            await(server, "give unknown id refused", () -> refused.stream().anyMatch(m -> m.contains("does not exist")));
            RecordId unknownCopy = new RecordId(0x61FE0002L, 0xCAFEBABEL);
            await(server, "give unknown never creates", () -> {
                engine.loadRecord(unknownCopy);
                return engine.stateOf(unknownCopy) == StorageEngine.State.MISSING;
            });
            assertFalse(player.getInventory().contains(stack -> stack.is(
                    com.ggrgg.simpleinfinistorage.registry.ModBlocks.STORAGE_ITEM.get())
                    && unknownCopy.equals(stack.get(ModComponents.RECORD_ID.get()))));
        } finally {
            onServer(server, () -> {
                online.remove(player);
                return null;
            });
        }
    }
}
