package com.ggrgg.simpleinfinistorage.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StorageEngineTest {
    @TempDir
    Path tempDir;

    private static CanonicalKey key(String name) {
        return new CanonicalKey(("key:" + name).getBytes(StandardCharsets.UTF_8), "test:" + name);
    }

    private StorageEngine open(String name, boolean strict) throws Exception {
        return StorageEngine.open(tempDir.resolve(name + ".db"), StorageEngine.EngineConfig.defaults(strict));
    }

    private static void awaitReady(StorageEngine engine, RecordId id) throws Exception {
        long deadline = System.nanoTime() + 10_000_000_000L;
        while (System.nanoTime() < deadline) {
            engine.drainCallbacks();
            StorageEngine.State state = engine.loadRecord(id);
            if (state == StorageEngine.State.READY) {
                return;
            }
            if (state == StorageEngine.State.UNAVAILABLE || state == StorageEngine.State.MISSING) {
                throw new AssertionError("record ended in " + state);
            }
            Thread.sleep(2L);
        }
        throw new AssertionError("record did not become ready");
    }

    private static AmountResult awaitAmount(StorageEngine engine, RecordId id, CanonicalKey key, long inserted)
            throws Exception {
        long deadline = System.nanoTime() + 10_000_000_000L;
        AmountResult result = null;
        while (System.nanoTime() < deadline) {
            engine.drainCallbacks();
            if (engine.stateOf(id) == StorageEngine.State.READY) {
                result = engine.insert(id, key, inserted);
                if (result.status() != OperationStatus.NOT_READY) {
                    return result;
                }
            }
            Thread.sleep(2L);
        }
        throw new AssertionError("insert stayed not ready: " + result);
    }

    private static AmountResult awaitRead(StorageEngine engine, RecordId id, CanonicalKey key) throws Exception {
        long deadline = System.nanoTime() + 10_000_000_000L;
        AmountResult result = null;
        while (System.nanoTime() < deadline) {
            engine.drainCallbacks();
            if (engine.stateOf(id) == StorageEngine.State.READY) {
                result = engine.getAmount(id, key);
                if (result.status() == OperationStatus.OK) {
                    return result;
                }
            }
            Thread.sleep(2L);
        }
        throw new AssertionError("read stayed not ready: " + result);
    }

    private static AmountResult awaitExtract(StorageEngine engine, RecordId id, CanonicalKey key, long requested,
                                              boolean simulate) throws Exception {
        long deadline = System.nanoTime() + 10_000_000_000L;
        AmountResult result = null;
        while (System.nanoTime() < deadline) {
            engine.drainCallbacks();
            result = engine.extract(id, key, requested, simulate);
            if (result.status() != OperationStatus.NOT_READY) {
                return result;
            }
            Thread.sleep(2L);
        }
        throw new AssertionError("extract stayed not ready: " + result);
    }

    @Test
    void insertAndExtractRoundTripAcrossReopen() throws Exception {
        RecordId id = RecordId.of(7L, 9L);
        CanonicalKey cobble = key("cobble");
        try (StorageEngine engine = open("roundtrip", false)) {
            assertTrue(engine.createRecord(id));
            AmountResult inserted = engine.insert(id, cobble, 100L);
            assertTrue(inserted.ok());
            assertEquals(100L, inserted.accepted());
            assertEquals(0L, engine.insert(id, key("diamond"), Long.MAX_VALUE).remainder());
            engine.flush(5000L);
        }
        try (StorageEngine engine = open("roundtrip", false)) {
            awaitReady(engine, id);
            assertEquals(100L, awaitRead(engine, id, cobble).amount());
            assertEquals(Long.MAX_VALUE, awaitRead(engine, id, key("diamond")).amount());
            AmountResult extracted = engine.extract(id, cobble, 40L, false);
            assertEquals(40L, extracted.amount());
            assertEquals(60L, extracted.resultingAmount());
            assertEquals(60L, engine.extract(id, cobble, 999L, true).amount());
            assertEquals(60L, engine.getAmount(id, cobble).amount());
            assertEquals(60L, engine.extract(id, cobble, 60L, false).amount());
            assertEquals(0L, engine.getAmount(id, cobble).amount());
            assertEquals(OperationStatus.OK, engine.getAmount(id, cobble).status());
        }
    }

    @Test
    void overflowRefusesExcessAndNeverWraps() throws Exception {
        try (StorageEngine engine = open("overflow", false)) {
            RecordId id = RecordId.random();
            assertTrue(engine.createRecord(id));
            CanonicalKey key = key("dust");
            assertEquals(Long.MAX_VALUE - 5L, engine.insert(id, key, Long.MAX_VALUE - 5L).accepted());
            AmountResult second = engine.insert(id, key, 10L);
            assertTrue(second.ok());
            assertEquals(5L, second.accepted());
            assertEquals(5L, second.remainder());
            assertEquals(Long.MAX_VALUE, second.resultingAmount());
            AmountResult full = engine.insert(id, key, 1L);
            assertEquals(0L, full.accepted());
            assertEquals(1L, full.remainder());
            assertEquals(Long.MAX_VALUE, full.resultingAmount());
            CompoundResult lost = engine.executeCompound(id,
                    List.of(new KeyDelta(key, 1L)), false);
            assertTrue(lost.ok());
            assertFalse(lost.applied());
            assertEquals("amount_overflow", lost.reason());
            assertEquals(Long.MAX_VALUE, engine.getAmount(id, key).amount());
        }
    }

    @Test
    void compoundOperationIsAllOrNothingAndMatchesSimulation() throws Exception {
        try (StorageEngine engine = open("compound", false)) {
            RecordId id = RecordId.random();
            assertTrue(engine.createRecord(id));
            CanonicalKey logs = key("log");
            CanonicalKey planks = key("planks");
            engine.insert(id, logs, 3L);
            List<KeyDelta> craft = List.of(new KeyDelta(logs, -1L), new KeyDelta(planks, 4L));
            CompoundResult preview = engine.executeCompound(id, craft, true);
            assertTrue(preview.ok());
            assertTrue(preview.applied());
            assertEquals(3L, engine.getAmount(id, logs).amount());
            assertEquals(0L, engine.getAmount(id, planks).amount());
            CompoundResult tooMany = engine.executeCompound(id,
                    List.of(new KeyDelta(logs, -4L), new KeyDelta(planks, 16L)), false);
            assertTrue(tooMany.ok());
            assertFalse(tooMany.applied());
            assertEquals("insufficient", tooMany.reason());
            assertEquals(0L, engine.getAmount(id, planks).amount());
            CompoundResult real = engine.executeCompound(id, craft, false);
            assertTrue(real.applied());
            assertEquals(2L, engine.getAmount(id, logs).amount());
            assertEquals(4L, engine.getAmount(id, planks).amount());
            // Same key consumed and produced: net count change only.
            CompoundResult net = engine.executeCompound(id,
                    List.of(new KeyDelta(planks, -4L), new KeyDelta(planks, 10L)), false);
            assertTrue(net.applied());
            assertEquals(10L, engine.getAmount(id, planks).amount());
            // A refused compound never leaves a zero residue or creates a new key.
            CanonicalKey wood = key("wood");
            CompoundResult refused = engine.executeCompound(id,
                    List.of(new KeyDelta(planks, -11L), new KeyDelta(wood, 1L)), false);
            assertFalse(refused.applied());
            assertEquals(10L, engine.getAmount(id, planks).amount());
            assertEquals(0L, engine.getAmount(id, wood).amount());
        }
    }

    @Test
    void randomOperationsMatchReferenceModelAcrossRestart() throws Exception {
        Random random = new Random(0x51A5EEDL);
        List<CanonicalKey> keys = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            keys.add(key("k" + i));
        }
        Map<CanonicalKey, Long> model = new HashMap<>();
        RecordId id = RecordId.random();
        for (int round = 0; round < 2; round++) {
            try (StorageEngine engine = open("model", false)) {
                if (round == 0) {
                    assertTrue(engine.createRecord(id));
                } else {
                    awaitReady(engine, id);
                }
                for (int step = 0; step < 3000; step++) {
                    int choice = random.nextInt(10);
                    CanonicalKey key = keys.get(random.nextInt(keys.size()));
                    long current = model.getOrDefault(key, 0L);
                    if (choice < 5) {
                        long request = switch (random.nextInt(6)) {
                            case 0 -> 1L;
                            case 1 -> 64L;
                            case 2 -> Long.MAX_VALUE;
                            case 3 -> Long.MAX_VALUE - current;
                            case 4 -> 1L << 40;
                            default -> 1L + random.nextInt(1000);
                        };
                        if (request <= 0L) {
                            request = 1L;
                        }
                        long accepted = Math.min(request, Long.MAX_VALUE - current);
                        AmountResult result = awaitAmount(engine, id, key, request);
                        assertTrue(result.ok(), result.toString());
                        assertEquals(accepted, result.accepted());
                        assertEquals(request - accepted, result.remainder());
                        model.put(key, current + accepted);
                        assertEquals(current + accepted, result.resultingAmount());
                    } else if (choice < 9) {
                        long request = switch (random.nextInt(5)) {
                            case 0 -> 1L;
                            case 1 -> 64L;
                            case 2 -> Long.MAX_VALUE;
                            case 3 -> 1L << 40;
                            default -> 1L + random.nextInt(1000);
                        };
                        long taken = Math.min(request, current);
                        AmountResult result = awaitExtract(engine, id, key, request, false);
                        assertTrue(result.ok(), result.toString());
                        assertEquals(taken, result.amount());
                        model.put(key, current - taken);
                        assertEquals(current - taken, result.resultingAmount());
                    } else {
                        AmountResult result = awaitExtract(engine, id, key, Long.MAX_VALUE, true);
                        assertTrue(result.ok());
                        assertEquals(current, result.amount());
                    }
                    assertEquals(model.getOrDefault(key, 0L), awaitRead(engine, id, key).amount());
                }
                engine.flush(10_000L);
            }
            try (StorageEngine engine = open("model", true)) {
                awaitReady(engine, id);
                for (CanonicalKey key : keys) {
                    assertEquals(model.getOrDefault(key, 0L), awaitRead(engine, id, key).amount());
                }
            }
        }
    }

    @Test
    void newerSchemaIsRefusedWithoutModification() throws Exception {
        Path database = tempDir.resolve("future.db");
        try (StorageEngine engine = StorageEngine.open(database, StorageEngine.EngineConfig.defaults(false))) {
            assertTrue(engine.createRecord(RecordId.of(1L, 2L)));
        }
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + database);
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE meta SET value='999' WHERE key='schema_version'");
        }
        try {
            StorageEngine.open(database, StorageEngine.EngineConfig.defaults(false));
            throw new AssertionError("newer schema was accepted");
        } catch (SchemaTooNewException expected) {
            assertTrue(expected.getMessage().contains("999"));
        }
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + database);
             Statement statement = connection.createStatement();
             var rs = statement.executeQuery("SELECT value FROM meta WHERE key='schema_version'")) {
            assertTrue(rs.next());
            assertEquals("999", rs.getString(1));
        }
    }

    @Test
    void unavailableRecordRefusesEverythingAndMissingIsNotConfusedWithEmpty() throws Exception {
        try (StorageEngine engine = open("states", false)) {
            RecordId missing = RecordId.random();
            engine.loadRecord(missing);
            long deadline = System.nanoTime() + 5_000_000_000L;
            while (engine.stateOf(missing) == StorageEngine.State.LOADING && System.nanoTime() < deadline) {
                engine.drainCallbacks();
                Thread.sleep(2L);
            }
            assertEquals(StorageEngine.State.MISSING, engine.stateOf(missing));
            assertEquals(OperationStatus.NOT_FOUND, engine.insert(missing, key("x"), 1L).status());
            RecordId empty = RecordId.random();
            assertTrue(engine.createRecord(empty));
            assertEquals(StorageEngine.State.READY, engine.stateOf(empty));
            assertEquals(OperationStatus.OK, engine.getAmount(empty, key("x")).status());
            assertEquals(0L, engine.getAmount(empty, key("x")).amount());
        }
    }

    @Test
    void idleEvictionDropsDirectoryAndReloadPreservesExactContents() throws Exception {
        try (StorageEngine engine = open("evict", false)) {
            RecordId id = RecordId.random();
            assertTrue(engine.createRecord(id));
            CanonicalKey key = key("evict-me");
            assertEquals(500L, engine.insert(id, key, 500L).accepted());
            engine.flush(5000L);
            int evicted = 0;
            long deadline = System.nanoTime() + 2_000_000_000L;
            while (evicted == 0 && System.nanoTime() < deadline) {
                engine.drainCallbacks();
                evicted = engine.evictIdle(0L);
                if (evicted == 0) {
                    Thread.sleep(1L);
                }
            }
            assertEquals(1, evicted, "commit completion may arrive just after flush returns");
            assertEquals(StorageEngine.State.LOADING, engine.stateOf(id));
            // Not loaded is distinct from empty; a fresh load restores the exact amount.
            awaitReady(engine, id);
            assertEquals(500L, awaitRead(engine, id, key).amount());
            AmountResult partial = engine.extract(id, key, 200L, false);
            assertEquals(200L, partial.amount());
            assertEquals(300L, partial.resultingAmount());
            engine.flush(5000L);
        }
    }

    @Test
    void stoppedSaveFolderBackupRestoresIdenticalContents() throws Exception {
        java.nio.file.Path source = tempDir.resolve("original.db");
        RecordId id = RecordId.random();
        CanonicalKey key = key("backup-key");
        try (StorageEngine engine = StorageEngine.open(source, StorageEngine.EngineConfig.defaults(false))) {
            assertTrue(engine.createRecord(id));
            assertEquals(1_234_567_890_123L, engine.insert(id, key, 1_234_567_890_123L).accepted());
            assertTrue(engine.putBinding(new BlockRef("minecraft:overworld", 4, 5, 6), id));
            engine.flush(5000L);
        }
        java.nio.file.Path backupDir = tempDir.resolve("backup-folder");
        java.nio.file.Files.createDirectories(backupDir);
        // A clean shutdown checkpoints and truncates the WAL, so copying the single database
        // file is a complete offline backup. The backup can live in another absolute folder.
        java.nio.file.Files.copy(source, backupDir.resolve("storage.db"));
        try (StorageEngine restored = StorageEngine.open(backupDir.resolve("storage.db"),
                StorageEngine.EngineConfig.defaults(false))) {
            awaitReady(restored, id);
            assertEquals(1_234_567_890_123L, awaitRead(restored, id, key).amount());
            assertTrue(restored.bindingsOf(id).join().contains(new BlockRef("minecraft:overworld", 4, 5, 6)));
        }
    }

    @Test
    void revisionsSeparateAmountChangesFromMembershipChanges() throws Exception {
        try (StorageEngine engine = open("revisions", false)) {
            RecordId id = RecordId.random();
            assertTrue(engine.createRecord(id));
            awaitReady(engine, id);
            CanonicalKey iron = key("revision-iron");
            CanonicalKey gold = key("revision-gold");
            assertEquals(0L, engine.contentRevision(id));
            assertEquals(0L, engine.topologyRevision(id));

            assertTrue(engine.insert(id, iron, 10L).ok());
            assertEquals(1L, engine.contentRevision(id));
            assertEquals(1L, engine.topologyRevision(id));

            assertTrue(engine.insert(id, iron, 5L).ok());
            assertEquals(2L, engine.contentRevision(id));
            assertEquals(1L, engine.topologyRevision(id), "topping up an existing type is not a topology change");

            assertEquals(4L, engine.simulateInsert(id, gold, 4L).accepted());
            assertEquals(4L, engine.extract(id, iron, 4L, true).amount());
            assertEquals(2L, engine.contentRevision(id), "simulations must not emit change revisions");
            assertEquals(1L, engine.topologyRevision(id));

            assertTrue(engine.insert(id, gold, 3L).ok());
            assertEquals(3L, engine.contentRevision(id));
            assertEquals(2L, engine.topologyRevision(id));

            CompoundResult changed = engine.executeCompound(id, List.of(
                    new KeyDelta(iron, 2L), new KeyDelta(gold, -3L)), false);
            assertTrue(changed.ok() && changed.applied());
            assertEquals(4L, engine.contentRevision(id));
            assertEquals(3L, engine.topologyRevision(id), "compound removal of the last gold is a topology change");

            CompoundResult noChange = engine.executeCompound(id, List.of(
                    new KeyDelta(iron, 2L), new KeyDelta(iron, -2L)), false);
            assertTrue(noChange.ok());
            assertEquals(4L, engine.contentRevision(id));
            assertEquals(3L, engine.topologyRevision(id));

            assertEquals(17L, engine.extract(id, iron, 100L, false).amount());
            assertEquals(5L, engine.contentRevision(id));
            assertEquals(4L, engine.topologyRevision(id), "removing the last iron type is a topology change");

            assertTrue(engine.deleteKnownRecord(id));
            assertEquals(6L, engine.contentRevision(id), "deletion advances both revisions without resetting");
            assertEquals(5L, engine.topologyRevision(id));
        }
    }
}
