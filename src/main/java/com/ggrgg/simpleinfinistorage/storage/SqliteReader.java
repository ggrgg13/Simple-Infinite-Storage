package com.ggrgg.simpleinfinistorage.storage;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * Read-only database connection used solely by the engine's I/O executor. WAL lets these reads
 * run concurrently with the single writer without putting disk latency on the server thread.
 */
final class SqliteReader implements AutoCloseable {
    record PersistedEntry(long keyId, long fpHigh, long fpLow, long amount, String itemId) {
    }

    private final Connection connection;

    SqliteReader(Path path) throws SQLException {
        this.connection = DriverManager.getConnection("jdbc:sqlite:" + path.toAbsolutePath());
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA busy_timeout=5000");
            statement.execute("PRAGMA query_only=ON");
            statement.execute("PRAGMA temp_store=MEMORY");
            statement.execute("PRAGMA cache_size=-4096");
        }
    }

    long maxKeyId() throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COALESCE(MAX(key_id), 0) FROM keys")) {
            rs.next();
            return rs.getLong(1);
        }
    }

    List<PersistedEntry> loadRecord(RecordId recordId) throws SQLException {
        List<PersistedEntry> result = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT e.key_id, k.fp_hi, k.fp_lo, e.amount, k.item_id "
                        + "FROM entries e JOIN keys k ON k.key_id=e.key_id WHERE e.record_id=? ORDER BY e.key_id")) {
            ps.setBytes(1, recordId.toBytes());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long amount = rs.getLong(4);
                    if (amount <= 0L) {
                        throw new SQLException("record " + recordId + " contains a non-positive amount");
                    }
                    result.add(new PersistedEntry(rs.getLong(1), rs.getLong(2), rs.getLong(3), amount, rs.getString(5)));
                }
            }
        }
        return result;
    }

    boolean recordExists(RecordId recordId) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT 1 FROM records WHERE record_id=?")) {
            ps.setBytes(1, recordId.toBytes());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    byte[] loadKey(long keyId) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT encoded_key FROM keys WHERE key_id=?")) {
            ps.setLong(1, keyId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getBytes(1) : null;
            }
        }
    }

    Optional<String> loadPort(PortId portId) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT settings_json FROM io_ports WHERE port_id=?")) {
            ps.setBytes(1, portId.toBytes());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.ofNullable(rs.getString(1)) : Optional.empty();
            }
        }
    }

    /** Exact full-key lookup from durable state, used by the read-only administration inspect path. */
    OptionalLong lookupAmount(RecordId recordId, byte[] canonicalKey) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT e.amount FROM entries e JOIN keys k ON k.key_id=e.key_id "
                        + "WHERE e.record_id=? AND k.encoded_key=?")) {
            ps.setBytes(1, recordId.toBytes());
            ps.setBytes(2, canonicalKey);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? OptionalLong.of(rs.getLong(1)) : OptionalLong.empty();
            }
        }
    }

    int totalRecords() throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM records")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    List<RecordSummary> listRecords(int offset, int limit) throws SQLException {
        List<RecordSummary> result = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement("""
                SELECT r.record_id, r.created_at,
                       COUNT(e.key_id) AS type_count,
                       COALESCE(SUM(LENGTH(k.encoded_key) + LENGTH(k.item_id) + 56), 16) AS logical_size,
                       (SELECT COUNT(*) FROM bindings b WHERE b.record_id=r.record_id) AS binding_count
                FROM records r
                LEFT JOIN entries e ON e.record_id=r.record_id
                LEFT JOIN keys k ON k.key_id=e.key_id
                GROUP BY r.record_id, r.created_at
                ORDER BY r.created_at, r.record_id
                LIMIT ? OFFSET ?""")) {
            ps.setInt(1, limit);
            ps.setInt(2, offset);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new RecordSummary(RecordId.fromBytes(rs.getBytes(1)), rs.getLong(2), rs.getInt(3),
                            rs.getLong(4), rs.getInt(5)));
                }
            }
        }
        return result;
    }

    Optional<RecordSummary> describeRecord(RecordId recordId) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("""
                SELECT r.record_id, r.created_at,
                       COUNT(e.key_id) AS type_count,
                       COALESCE(SUM(LENGTH(k.encoded_key) + LENGTH(k.item_id) + 56), 16) AS logical_size,
                       (SELECT COUNT(*) FROM bindings b WHERE b.record_id=r.record_id) AS binding_count
                FROM records r
                LEFT JOIN entries e ON e.record_id=r.record_id
                LEFT JOIN keys k ON k.key_id=e.key_id
                WHERE r.record_id=?
                GROUP BY r.record_id, r.created_at""")) {
            ps.setBytes(1, recordId.toBytes());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(new RecordSummary(RecordId.fromBytes(rs.getBytes(1)), rs.getLong(2),
                            rs.getInt(3), rs.getLong(4), rs.getInt(5)));
                }
                return Optional.empty();
            }
        }
    }

    List<BlockRef> bindingsOf(RecordId recordId) throws SQLException {
        List<BlockRef> result = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT dimension, x, y, z FROM bindings WHERE record_id=? ORDER BY dimension, x, y, z")) {
            ps.setBytes(1, recordId.toBytes());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new BlockRef(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getInt(4)));
                }
            }
        }
        return result;
    }

    java.util.Map<BlockRef, RecordId> loadAllBindings() throws SQLException {
        java.util.Map<BlockRef, RecordId> result = new java.util.LinkedHashMap<>();
        try (Statement statement = connection.createStatement();
             ResultSet rs = statement.executeQuery(
                     "SELECT dimension, x, y, z, record_id FROM bindings ORDER BY dimension, x, y, z")) {
            while (rs.next()) {
                result.put(new BlockRef(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getInt(4)),
                        RecordId.fromBytes(rs.getBytes(5)));
            }
        }
        return result;
    }

    @Override
    public void close() throws SQLException {
        connection.close();
    }
}
