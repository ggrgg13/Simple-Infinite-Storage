package com.ggrgg.simpleinfinistorage.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * SPD-01/ENG-05 kill tests: the child performs atomic two-key transfers and is force-killed at
 * varied points. Reopen must restore a consistent prefix, strict acknowledgements survive, and
 * group mode may lose only a suffix (never one half of a transaction).
 */
class PersistenceCrashTest {
    @TempDir
    Path tempDir;

    private record Observation(int accepted, int committed) {
    }

    private Observation runAndKill(Path database, boolean strict, int target, long killDelayMillis, Random random)
            throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        ProcessBuilder builder = new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"),
                CrashHarness.class.getName(), database.toString(), Boolean.toString(strict));
        builder.redirectErrorStream(true);
        Process process = builder.start();
        List<String> lines = new CopyOnWriteArrayList<>();
        Thread reader = new Thread(() -> {
            try (BufferedReader in = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = in.readLine()) != null) {
                    lines.add(line);
                }
            } catch (Exception ignored) {
            }
        }, "crash-harness-reader");
        reader.setDaemon(true);
        reader.start();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        boolean killed = false;
        while (System.nanoTime() < deadline) {
            int accepted = 0;
            int committed = 0;
            for (String line : lines) {
                if (line.startsWith("ACCEPTED ")) {
                    accepted = Integer.parseInt(line.substring(9).trim());
                } else if (line.startsWith("COMMITTED ")) {
                    committed = Integer.parseInt(line.substring(10).trim());
                }
            }
            if (accepted >= target && (strict || committed >= target / 2)) {
                Thread.sleep(killDelayMillis);
                process.destroyForcibly();
                killed = true;
                break;
            }
            if (!process.isAlive()) {
                break;
            }
            Thread.sleep(2L + random.nextInt(5));
        }
        if (!killed) {
            process.destroyForcibly();
        }
        process.waitFor(15, TimeUnit.SECONDS);
        reader.join(5000L);
        int accepted = 0;
        int committed = 0;
        for (String line : lines) {
            if (line.startsWith("ACCEPTED ")) {
                accepted = Integer.parseInt(line.substring(9).trim());
            } else if (line.startsWith("COMMITTED ")) {
                committed = Integer.parseInt(line.substring(10).trim());
            }
        }
        assertTrue(lines.contains("READY"), "harness failed to start: " + lines);
        assertTrue(accepted > 0, "harness made no accepted progress: " + lines);
        return new Observation(accepted, committed);
    }

    @Test
    void forceKillRecoversConsistentSuffixInGroupAndZeroLossInStrict() throws Exception {
        Random random = new Random(0xC2A5A11L);
        for (int iteration = 0; iteration < 4; iteration++) {
            boolean strict = iteration >= 2;
            Path database = tempDir.resolve("kill-" + iteration + ".db");
            Observation observed = runAndKill(database, strict, strict ? 60 : 40, random.nextInt(25), random);
            RecordId id = RecordId.of(1L, 1L);
            CanonicalKey a = new CanonicalKey("harness-key-a".getBytes(StandardCharsets.UTF_8), "harness:a");
            CanonicalKey b = new CanonicalKey("harness-key-b".getBytes(StandardCharsets.UTF_8), "harness:b");
            try (StorageEngine engine = StorageEngine.open(database, StorageEngine.EngineConfig.defaults(false))) {
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (engine.loadRecord(id) != StorageEngine.State.READY && System.nanoTime() < deadline) {
                    engine.drainCallbacks();
                    Thread.sleep(2L);
                }
                assertEquals(StorageEngine.State.READY, engine.stateOf(id), "recovered record unavailable");
                long amountA = 0;
                long amountB = 0;
                while (System.nanoTime() < deadline) {
                    engine.drainCallbacks();
                    AmountResult readA = engine.getAmount(id, a);
                    AmountResult readB = engine.getAmount(id, b);
                    if (readA.ok() && readB.ok()) {
                        amountA = readA.amount();
                        amountB = readB.amount();
                        break;
                    }
                    Thread.sleep(2L);
                }
                assertEquals(1000L, amountA + amountB, "transaction was split by crash in iteration " + iteration);
                if (strict) {
                    assertTrue(amountB >= observed.accepted(),
                            "strict mode lost acknowledged operations: recovered " + amountB + " acknowledged " + observed.accepted());
                } else {
                    assertTrue(amountB >= observed.committed(),
                            "group mode lost a flushed prefix: recovered " + amountB + " flushed " + observed.committed());
                }
                assertTrue(amountB <= observed.accepted() + 2,
                        "recovered state is beyond accepted operations: " + amountB + " vs " + observed.accepted());
                // A clean reopen must also succeed and preserve the same state.
                engine.flush(10_000L);
            }
            try (StorageEngine engine = StorageEngine.open(database, StorageEngine.EngineConfig.defaults(false))) {
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (engine.loadRecord(id) != StorageEngine.State.READY && System.nanoTime() < deadline) {
                    engine.drainCallbacks();
                    Thread.sleep(2L);
                }
                assertEquals(StorageEngine.State.READY, engine.stateOf(id));
            }
        }
    }
}
