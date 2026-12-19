package com.ggrgg.simpleinfinistorage.storage;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

/**
 * Child-process workload for kill-at-arbitrary-point recovery tests. Every operation atomically
 * moves one unit from key A to key B, so conservation (A+B constant) detects partial transactions.
 */
public final class CrashHarness {
    private CrashHarness() {
    }

    public static void main(String[] args) throws Exception {
        Path database = Path.of(args[0]);
        boolean strict = Boolean.parseBoolean(args[1]);
        RecordId id = RecordId.of(1L, 1L);
        CanonicalKey a = new CanonicalKey("harness-key-a".getBytes(StandardCharsets.UTF_8), "harness:a");
        CanonicalKey b = new CanonicalKey("harness-key-b".getBytes(StandardCharsets.UTF_8), "harness:b");
        try (StorageEngine engine = StorageEngine.open(database, StorageEngine.EngineConfig.defaults(strict))) {
            if (!engine.createRecord(id) || !engine.insert(id, a, 1000L).ok()) {
                throw new IllegalStateException("harness setup failed");
            }
            System.out.println("READY");
            System.out.flush();
            List<KeyDelta> move = List.of(new KeyDelta(a, -1L), new KeyDelta(b, 1L));
            for (int i = 1; i <= 2_000_000; i++) {
                CompoundResult result = engine.executeCompound(id, move, false);
                if (!result.applied()) {
                    continue;
                }
                System.out.println("ACCEPTED " + i);
                System.out.flush();
                if (!strict && i % 5 == 0) {
                    engine.flush(30_000L);
                    System.out.println("COMMITTED " + i);
                    System.out.flush();
                }
            }
        }
    }
}
