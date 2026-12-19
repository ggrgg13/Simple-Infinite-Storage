package com.ggrgg.simpleinfinistorage.storage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;

/**
 * Reproducible raw engine measurements for PERFORMANCE.md. Run through the Gradle engineBench
 * task; it is a standalone workload, not part of the correctness test suite.
 */
public final class StorageBenchmark {
    private StorageBenchmark() {
    }

    public static void main(String[] args) throws Exception {
        Path base = Path.of(args[0]).toAbsolutePath();
        if (Files.exists(base)) {
            try (var walk = Files.walk(base)) {
                walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (Exception ignored) {
                    }
                });
            }
        }
        Files.createDirectories(base);
        System.out.println("ENV java=" + System.getProperty("java.version") + " os=" + System.getProperty("os.name")
                + " arch=" + System.getProperty("os.arch") + " maxHeapMiB="
                + (Runtime.getRuntime().maxMemory() / (1024L * 1024L)));
        for (String spec : args[1].split(",")) {
            String[] parts = spec.split(":");
            int n = Integer.parseInt(parts[0]);
            int keyBytes = parts.length > 1 ? Integer.parseInt(parts[1]) : 128;
            boolean strict = parts.length > 2 && "strict".equals(parts[2]);
            runInsertAndLoad(base, n, keyBytes, strict);
        }
        for (String count : args.length > 2 ? args[2].split(",") : new String[0]) {
            runRecordBurst(base, Integer.parseInt(count));
        }
    }

    private static CanonicalKey key(int index, int size, String prefix) {
        byte[] bytes = new byte[size];
        for (int i = 0; i < size; i++) {
            bytes[i] = (byte) ((index * 31L + i * 17L + prefix.hashCode()) & 0xFF);
        }
        int at = Math.min(bytes.length - 4, 8);
        bytes[at] = (byte) (index >>> 24);
        bytes[at + 1] = (byte) (index >>> 16);
        bytes[at + 2] = (byte) (index >>> 8);
        bytes[at + 3] = (byte) index;
        return new CanonicalKey(bytes, prefix + "item" + (index % 1000));
    }

    private static long usedHeap() throws InterruptedException {
        for (int i = 0; i < 3; i++) {
            System.gc();
            Thread.sleep(60L);
        }
        Runtime runtime = Runtime.getRuntime();
        return runtime.totalMemory() - runtime.freeMemory();
    }

    private static long dbBytes(Path base, String prefix) throws Exception {
        long total = 0;
        for (String suffix : new String[]{"", "-wal", "-shm"}) {
            Path path = base.resolve(prefix + ".db" + suffix);
            if (Files.exists(path)) {
                total += Files.size(path);
            }
        }
        return total;
    }

    private static void runInsertAndLoad(Path base, int n, int keyBytes, boolean strict) throws Exception {
        String tag = (strict ? "strict" : "group") + "-" + keyBytes + "B-" + n;
        RecordId id = RecordId.random();
        Path db = base.resolve(tag + ".db");
        long baseline = usedHeap();
        long started = System.nanoTime();
        StorageEngine engine = StorageEngine.open(db, StorageEngine.EngineConfig.defaults(strict));
        if (!engine.createRecord(id)) {
            throw new IllegalStateException("createRecord failed");
        }
        String prefix = "bench" + keyBytes + "x" + n + "mod:";
        long backpressure = 0L;
        for (int i = 0; i < n; i++) {
            CanonicalKey canonical = key(i, keyBytes, prefix);
            AmountResult result = engine.insert(id, canonical, 1L);
            while (result.status() == OperationStatus.BACKPRESSURE) {
                backpressure++;
                engine.drainCallbacks();
                Thread.sleep(1L);
                result = engine.insert(id, canonical, 1L);
            }
            if (!result.ok() || result.accepted() != 1L) {
                throw new IllegalStateException("insert failed at " + i + ": " + result);
            }
        }
        long insertNanos = System.nanoTime() - started;
        engine.flush(60_000L);
        long durableNanos = System.nanoTime() - started;
        long commits = engine.commitCount();
        long heapAfterInsert = usedHeap() - baseline;
        engine.close();
        long diskBytes = dbBytes(base, tag);
        long reopenStart = System.nanoTime();
        StorageEngine reopened = StorageEngine.open(db, StorageEngine.EngineConfig.defaults(false));
        long deadline = System.nanoTime() + 120_000_000_000L;
        while (reopened.loadRecord(id) != StorageEngine.State.READY && System.nanoTime() < deadline) {
            reopened.drainCallbacks();
            Thread.sleep(1L);
        }
        long loadNanos = System.nanoTime() - reopenStart;
        if (reopened.stateOf(id) != StorageEngine.State.READY) {
            throw new IllegalStateException("record did not reload");
        }
        int loadedTypes = reopened.typeCount(id);
        long heapLoaded = usedHeap() - baseline;
        reopened.close();
        System.out.printf(java.util.Locale.ROOT,
                "RESULT mode=%s keyBytes=%d types=%d loaded=%d insertSec=%.3f insertsPerSec=%.0f durableSec=%.3f commits=%d backpressureRetries=%d heapInsertMiB=%.1f heapLoadedMiB=%.1f bytesPerType=%.1f loadSec=%.3f diskMiB=%.2f%n",
                strict ? "strict" : "group", keyBytes, n, loadedTypes, insertNanos / 1e9, n / (insertNanos / 1e9),
                durableNanos / 1e9, commits, backpressure, heapAfterInsert / 1048576.0, heapLoaded / 1048576.0,
                heapLoaded / (double) n, loadNanos / 1e9, diskBytes / 1048576.0);
        System.out.flush();
    }

    private static void runRecordBurst(Path base, int count) throws Exception {
        String tag = "records-" + count;
        Path db = base.resolve(tag + ".db");
        long started = System.nanoTime();
        StorageEngine engine = StorageEngine.open(db, StorageEngine.EngineConfig.defaults(false));
        for (int i = 0; i < count; i++) {
            RecordId record = new RecordId(0x524543L, i);
            while (!engine.createRecord(record)) {
                engine.drainCallbacks();
                Thread.sleep(1L);
            }
        }
        long acceptedNanos = System.nanoTime() - started;
        engine.flush(60_000L);
        long durableNanos = System.nanoTime() - started;
        long commits = engine.commitCount();
        engine.close();
        System.out.printf(java.util.Locale.ROOT,
                "RESULT records=%d acceptedMsec=%.2f durableMsec=%.2f commits=%d diskMiB=%.2f%n",
                count, acceptedNanos / 1e6, durableNanos / 1e6, commits, dbBytes(base, tag) / 1048576.0);
        System.out.flush();
    }
}
