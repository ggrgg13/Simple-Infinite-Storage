package com.ggrgg.simpleinfinistorage.storage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The single database writer. It owns one connection, applies small engine-computed changes in
 * grouped transactions and never decides item arithmetic. A failed transaction marks all affected
 * records unavailable through the listener; nothing falls back to block-entity NBT.
 */
final class PersistenceWorker implements AutoCloseable {
    static final int SCHEMA_VERSION = 1;
    private static final Logger LOGGER = LoggerFactory.getLogger("SimpleInfiniteStorage/Persistence");

    interface Listener {
        void onBatchesCommitted(List<PersistBatch> batches);

        void onBatchesFailed(List<PersistBatch> batches, Throwable cause);
    }

    private final Path path;
    private final Connection connection;
    private final ArrayBlockingQueue<PersistBatch> queue;
    private final int maxBatch;
    private final long lingerMillis;
    private final Listener listener;
    private final Thread thread;
    private final AtomicLong commits = new AtomicLong();
    private final java.util.concurrent.atomic.AtomicInteger pendingData = new java.util.concurrent.atomic.AtomicInteger();
    private volatile boolean running = true;

    PersistenceWorker(Path path, int queueCapacity, int maxBatch, long lingerMillis, Listener listener)
            throws SQLException, java.io.IOException {
        this.path = path.toAbsolutePath();
        Path parent = this.path.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        // Load the driver explicitly so a packaging problem fails at startup with a clear cause,
        // including when this class is loaded by a mod class loader.
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("bundled SQLite JDBC driver is missing", e);
        }
        this.connection = DriverManager.getConnection("jdbc:sqlite:" + this.path);
        this.queue = new ArrayBlockingQueue<>(queueCapacity);
        this.maxBatch = maxBatch;
        this.lingerMillis = lingerMillis;
        this.listener = listener;
        configureAndMigrate();
        this.thread = new Thread(this::runLoop, "SimpleInfiniteStorage-DBWriter");
        this.thread.setDaemon(true);
        this.thread.start();
    }

    private void configureAndMigrate() throws SQLException {
        connection.setAutoCommit(true);
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA busy_timeout=5000");
            try (ResultSet rs = statement.executeQuery("PRAGMA journal_mode=WAL")) {
                if (!rs.next() || !"wal".equalsIgnoreCase(rs.getString(1))) {
                    throw new SQLException("SQLite refused WAL journal mode");
                }
            }
            statement.execute("PRAGMA synchronous=FULL");
            statement.execute("PRAGMA foreign_keys=ON");
            statement.execute("PRAGMA temp_store=MEMORY");
            statement.execute("PRAGMA wal_autocheckpoint=1000");
        }
        try (Statement statement = connection.createStatement();
             ResultSet check = statement.executeQuery("PRAGMA quick_check")) {
            if (!check.next() || !"ok".equalsIgnoreCase(check.getString(1))) {
                throw new SQLException("SQLite quick_check failed: "
                        + (check.isClosed() ? "no result" : check.getString(1)));
            }
        }
        connection.setAutoCommit(false);
        try {
            try (Statement statement = connection.createStatement()) {
                statement.execute("CREATE TABLE IF NOT EXISTS meta(key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL)");
            }
            int version = 0;
            try (PreparedStatement query = connection.prepareStatement("SELECT value FROM meta WHERE key='schema_version'");
                 ResultSet rs = query.executeQuery()) {
                if (rs.next()) {
                    try {
                        version = Integer.parseInt(rs.getString(1));
                    } catch (NumberFormatException e) {
                        throw new SQLException("invalid schema version in database", e);
                    }
                }
            }
            if (version > SCHEMA_VERSION) {
                throw new SchemaTooNewException(version, SCHEMA_VERSION);
            }
            if (version == 0) {
                try (Statement statement = connection.createStatement();
                     ResultSet rs = statement.executeQuery(
                             "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name NOT IN ('meta','sqlite_sequence')")) {
                    if (rs.next() && rs.getInt(1) != 0) {
                        throw new SQLException("database has tables but no schema version; refusing to guess its format");
                    }
                }
                createVersionOne();
                try (PreparedStatement insert = connection.prepareStatement("INSERT INTO meta(key,value) VALUES('schema_version',?)")) {
                    insert.setString(1, Integer.toString(SCHEMA_VERSION));
                    insert.executeUpdate();
                }
            } else if (version < SCHEMA_VERSION) {
                // Only one schema exists today. Future migrations are applied here, in order, inside
                // this same transaction, so an interrupted upgrade rolls back completely.
                throw new SQLException("no migration path from schema " + version + " to " + SCHEMA_VERSION);
            }
            connection.commit();
        } catch (SQLException | RuntimeException e) {
            try {
                connection.rollback();
            } catch (SQLException rollbackFailure) {
                e.addSuppressed(rollbackFailure);
            }
            try {
                connection.close();
            } catch (SQLException closeFailure) {
                e.addSuppressed(closeFailure);
            }
            throw e;
        }
    }

    private void createVersionOne() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    CREATE TABLE records(
                        record_id BLOB PRIMARY KEY NOT NULL,
                        created_at INTEGER NOT NULL
                    )""");
            statement.executeUpdate("""
                    CREATE TABLE keys(
                        key_id INTEGER PRIMARY KEY NOT NULL,
                        fp_hi INTEGER NOT NULL,
                        fp_lo INTEGER NOT NULL,
                        item_id TEXT NOT NULL,
                        encoded_key BLOB NOT NULL
                    )""");
            statement.executeUpdate("CREATE INDEX keys_fp ON keys(fp_hi, fp_lo)");
            statement.executeUpdate("CREATE INDEX keys_item ON keys(item_id)");
            statement.executeUpdate("""
                    CREATE TABLE entries(
                        record_id BLOB NOT NULL REFERENCES records(record_id) ON DELETE CASCADE,
                        key_id INTEGER NOT NULL,
                        amount INTEGER NOT NULL CHECK(amount > 0),
                        PRIMARY KEY(record_id, key_id)
                    ) WITHOUT ROWID""");
            statement.executeUpdate("""
                    CREATE TABLE bindings(
                        dimension TEXT NOT NULL,
                        x INTEGER NOT NULL,
                        y INTEGER NOT NULL,
                        z INTEGER NOT NULL,
                        record_id BLOB NOT NULL,
                        PRIMARY KEY(dimension, x, y, z)
                    ) WITHOUT ROWID""");
            statement.executeUpdate("CREATE INDEX bindings_record ON bindings(record_id)");
            statement.executeUpdate("""
                    CREATE TABLE io_ports(
                        port_id BLOB PRIMARY KEY NOT NULL,
                        settings_json TEXT NOT NULL
                    )""");
        }
    }

    boolean submit(PersistBatch batch) {
        if (!running) {
            return false;
        }
        boolean offered = queue.offer(batch);
        if (offered && !batch.barrier()) {
            pendingData.incrementAndGet();
        }
        return offered;
    }

    boolean hasPendingData() {
        return pendingData.get() > 0;
    }

    void flush(long timeoutMillis) throws InterruptedException, TimeoutException, ExecutionException {
        CompletableFuture<Void> done = new CompletableFuture<>();
        PersistBatch barrier = new PersistBatch(List.of(), Set.of(), false, true, done);
        try {
            if (!queue.offer(barrier, timeoutMillis, TimeUnit.MILLISECONDS)) {
                throw new TimeoutException("persistence queue stayed full while flushing");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw e;
        }
        try {
            done.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw e;
        } catch (ExecutionException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw e;
        }
    }

    long commits() {
        return commits.get();
    }

    private void runLoop() {
        try {
            while (running || !queue.isEmpty()) {
                PersistBatch first = queue.poll(50, TimeUnit.MILLISECONDS);
                if (first == null) {
                    continue;
                }
                List<PersistBatch> combined = new ArrayList<>(Math.min(maxBatch, 64));
                combined.add(first);
                if (!first.barrier() && lingerMillis > 0L) {
                    // A short linger lets same-tick bursts share one WAL commit. It never delays
                    // strict-mode completion beyond the commit itself.
                    Thread.sleep(lingerMillis);
                }
                queue.drainTo(combined, maxBatch - 1);
                commitCombined(combined);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            LOGGER.error("database writer stopped unexpectedly", e);
            failRemaining(e);
        } finally {
            try {
                if (!connection.isClosed()) {
                    try (Statement statement = connection.createStatement()) {
                        statement.execute("PRAGMA wal_checkpoint(TRUNCATE)");
                    } catch (SQLException e) {
                        LOGGER.warn("final WAL checkpoint did not complete: {}", e.getMessage());
                    }
                    connection.close();
                }
            } catch (SQLException e) {
                LOGGER.warn("closing database failed: {}", e.getMessage());
            }
        }
    }

    private void commitCombined(List<PersistBatch> combined) {
        Throwable failure = null;
        try {
            for (PersistBatch batch : combined) {
                for (WriteOp op : batch.ops()) {
                    apply(op);
                }
            }
            connection.commit();
            commits.incrementAndGet();
        } catch (SQLException | RuntimeException e) {
            failure = e;
            try {
                connection.rollback();
            } catch (SQLException rollbackFailure) {
                e.addSuppressed(rollbackFailure);
            }
        }
        List<PersistBatch> dataBatches = combined.stream().filter(batch -> !batch.barrier()).toList();
        if (failure == null) {
            pendingData.addAndGet(-dataBatches.size());
            for (PersistBatch batch : combined) {
                batch.completion().complete(null);
            }
            if (!dataBatches.isEmpty()) {
                listener.onBatchesCommitted(dataBatches);
            }
            if (commits.get() % 256L == 0L) {
                try (Statement statement = connection.createStatement()) {
                    statement.execute("PRAGMA wal_checkpoint(PASSIVE)");
                } catch (SQLException e) {
                    LOGGER.warn("periodic WAL checkpoint failed: {}", e.getMessage());
                }
            }
        } else {
            pendingData.addAndGet(-dataBatches.size());
            LOGGER.error("database commit failed; affected records become unavailable", failure);
            for (PersistBatch batch : combined) {
                batch.completion().completeExceptionally(failure);
            }
            if (!dataBatches.isEmpty()) {
                listener.onBatchesFailed(dataBatches, failure);
            }
        }
    }

    private void failRemaining(Throwable cause) {
        List<PersistBatch> remaining = new ArrayList<>();
        queue.drainTo(remaining);
        for (PersistBatch batch : remaining) {
            batch.completion().completeExceptionally(cause);
        }
        List<PersistBatch> data = remaining.stream().filter(batch -> !batch.barrier()).toList();
        if (!data.isEmpty()) {
            pendingData.addAndGet(-data.size());
            listener.onBatchesFailed(data, cause);
        }
    }

    private void apply(WriteOp op) throws SQLException {
        switch (op) {
            case WriteOp.CreateRecord create -> {
                try (PreparedStatement ps = connection.prepareStatement(
                        "INSERT INTO records(record_id, created_at) VALUES(?, ?)")) {
                    ps.setBytes(1, create.recordId().toBytes());
                    ps.setLong(2, create.createdAt());
                    ps.executeUpdate();
                }
            }
            case WriteOp.PutKey key -> {
                try (PreparedStatement ps = connection.prepareStatement(
                        "INSERT INTO keys(key_id, fp_hi, fp_lo, item_id, encoded_key) VALUES(?, ?, ?, ?, ?)")) {
                    ps.setLong(1, key.keyId());
                    ps.setLong(2, key.fingerprint().high());
                    ps.setLong(3, key.fingerprint().low());
                    ps.setString(4, key.itemId());
                    ps.setBytes(5, key.canonicalKey());
                    ps.executeUpdate();
                }
            }
            case WriteOp.SetEntry entry -> {
                try (PreparedStatement ps = connection.prepareStatement(
                        "INSERT INTO entries(record_id, key_id, amount) VALUES(?, ?, ?) "
                                + "ON CONFLICT(record_id, key_id) DO UPDATE SET amount=excluded.amount")) {
                    ps.setBytes(1, entry.recordId().toBytes());
                    ps.setLong(2, entry.keyId());
                    ps.setLong(3, entry.amount());
                    ps.executeUpdate();
                }
            }
            case WriteOp.RemoveEntry entry -> {
                try (PreparedStatement ps = connection.prepareStatement(
                        "DELETE FROM entries WHERE record_id=? AND key_id=?")) {
                    ps.setBytes(1, entry.recordId().toBytes());
                    ps.setLong(2, entry.keyId());
                    ps.executeUpdate();
                }
            }
            case WriteOp.PutBinding binding -> {
                try (PreparedStatement ps = connection.prepareStatement(
                        "INSERT INTO bindings(dimension, x, y, z, record_id) VALUES(?, ?, ?, ?, ?) "
                                + "ON CONFLICT(dimension, x, y, z) DO UPDATE SET record_id=excluded.record_id")) {
                    ps.setString(1, binding.block().dimension());
                    ps.setInt(2, binding.block().x());
                    ps.setInt(3, binding.block().y());
                    ps.setInt(4, binding.block().z());
                    ps.setBytes(5, binding.recordId().toBytes());
                    ps.executeUpdate();
                }
            }
            case WriteOp.RemoveBinding binding -> {
                try (PreparedStatement ps = connection.prepareStatement(
                        "DELETE FROM bindings WHERE dimension=? AND x=? AND y=? AND z=?")) {
                    ps.setString(1, binding.block().dimension());
                    ps.setInt(2, binding.block().x());
                    ps.setInt(3, binding.block().y());
                    ps.setInt(4, binding.block().z());
                    ps.executeUpdate();
                }
            }
            case WriteOp.PutPort port -> {
                try (PreparedStatement ps = connection.prepareStatement(
                        "INSERT INTO io_ports(port_id, settings_json) VALUES(?, ?) "
                                + "ON CONFLICT(port_id) DO UPDATE SET settings_json=excluded.settings_json")) {
                    ps.setBytes(1, port.portId().toBytes());
                    ps.setString(2, port.settingsJson());
                    ps.executeUpdate();
                }
            }
            case WriteOp.DeletePort port -> {
                try (PreparedStatement ps = connection.prepareStatement("DELETE FROM io_ports WHERE port_id=?")) {
                    ps.setBytes(1, port.portId().toBytes());
                    ps.executeUpdate();
                }
            }
            case WriteOp.DeleteRecord deleted -> {
                byte[] id = deleted.recordId().toBytes();
                try (PreparedStatement ps = connection.prepareStatement("DELETE FROM entries WHERE record_id=?")) {
                    ps.setBytes(1, id);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = connection.prepareStatement("DELETE FROM bindings WHERE record_id=?")) {
                    ps.setBytes(1, id);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = connection.prepareStatement("DELETE FROM records WHERE record_id=?")) {
                    ps.setBytes(1, id);
                    int removed = ps.executeUpdate();
                    if (removed == 0) {
                        throw new SQLException("record " + deleted.recordId() + " disappeared before deletion");
                    }
                }
                // Key dictionary rows are retained deliberately: selectors refer to exact types
                // by durable key id, and reusing an id after deletion could match a new type.
                // Unreferenced key rows are small; dictionary GC is optional future maintenance.
            }
        }
    }

    @Override
    public void close() {
        if (!running) {
            return;
        }
        try {
            try {
                flush(30_000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (TimeoutException | ExecutionException e) {
                LOGGER.warn("flush before shutdown did not complete cleanly: {}", e.toString());
            }
            running = false;
            thread.interrupt();
            thread.join(30_000L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
