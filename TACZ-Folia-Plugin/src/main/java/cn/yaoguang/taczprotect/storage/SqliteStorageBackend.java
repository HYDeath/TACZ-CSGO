package cn.yaoguang.taczprotect.storage;

import cn.yaoguang.taczprotect.domain.GunEligibilityRecord;
import cn.yaoguang.taczprotect.domain.ModStatus;
import cn.yaoguang.taczprotect.payment.PaymentTransaction;
import org.sqlite.SQLiteConfig;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public final class SqliteStorageBackend implements StorageBackend {
    /** Must stay identical to schema.sql (checked by SchemaTest). */
    public static final java.util.List<String> SCHEMA = java.util.List.of(
            "CREATE TABLE IF NOT EXISTS eligibility(player_uuid TEXT PRIMARY KEY,mod_status TEXT NOT NULL,active_until INTEGER NOT NULL,paused INTEGER NOT NULL DEFAULT 0,auto_renew INTEGER NOT NULL DEFAULT 0,last_key TEXT NOT NULL,updated_at INTEGER NOT NULL)",
            "CREATE TABLE IF NOT EXISTS operations(operation_key TEXT PRIMARY KEY,player_uuid TEXT NOT NULL,created_at INTEGER NOT NULL)",
            "CREATE TABLE IF NOT EXISTS payment_ledger(operation_key TEXT PRIMARY KEY,player_uuid TEXT NOT NULL,kind TEXT NOT NULL,amount REAL NOT NULL,state TEXT NOT NULL CHECK(state IN ('PREPARED','PROCESSING','CHARGED','APPLIED','FAILED','REFUNDED','RECONCILE')),detail TEXT NOT NULL,updated_at INTEGER NOT NULL)");
    private final String jdbcUrl;

    private final SQLiteConfig config;

    public SqliteStorageBackend(Path file) {
        this.jdbcUrl = "jdbc:sqlite:" + file.toAbsolutePath();
        config = new SQLiteConfig();
        config.setBusyTimeout(5000);
        config.setJournalMode(SQLiteConfig.JournalMode.WAL);
        // Write transactions run on several Folia async threads at once. IMMEDIATE takes the write
        // lock at BEGIN, so a read-then-write transaction waits for the other writer (busy_timeout)
        // instead of failing with SQLITE_BUSY_SNAPSHOT after a payment has already been charged.
        config.setTransactionMode(SQLiteConfig.TransactionMode.IMMEDIATE);
    }

    /** Opens through the bundled (relocated) driver directly; it is never registered with DriverManager. */
    private Connection open() throws SQLException {
        return config.createConnection(jdbcUrl);
    }
    @Override public void initialize() {
        try (var c = open(); var s = c.createStatement()) {
            for (String ddl : SCHEMA) s.executeUpdate(ddl);
        } catch (SQLException e) { throw new StorageException(e); }
    }
    @Override public Optional<GunEligibilityRecord> find(UUID id) {
        try (var c = open()) { return find(c, id); } catch (SQLException e) { throw new StorageException(e); }
    }
    @Override public Collection<GunEligibilityRecord> findAll() {
        try (var c = open(); var p = c.prepareStatement("SELECT * FROM eligibility"); var r = p.executeQuery()) {
            var records = new ArrayList<GunEligibilityRecord>();
            while (r.next()) records.add(read(r));
            return records;
        } catch (SQLException e) { throw new StorageException(e); }
    }
    @Override public GunEligibilityRecord transactRenew(UUID id, Duration duration, String key, Instant now) {
        if (duration.isNegative() || duration.isZero()) throw new IllegalArgumentException("duration");
        try (var c = open()) {
            c.setAutoCommit(false);
            try {
                GunEligibilityRecord old = find(c, id).orElse(new GunEligibilityRecord(id, ModStatus.UNKNOWN, now, false, key, now));
                if (operationExists(c, key)) { c.rollback(); return old; }
                GunEligibilityRecord next = old.renew(duration, key, now);
                upsert(c, next); insertOperation(c, id, key, now); c.commit(); return next;
            } catch (Exception e) { c.rollback(); throw e; }
        } catch (SQLException e) { throw new StorageException(e); }
    }
    @Override public GunEligibilityRecord setPaused(UUID id, boolean paused, String key, Instant now) {
        try (var c = open()) {
            c.setAutoCommit(false);
            try {
                GunEligibilityRecord old = find(c, id).orElseThrow(() -> new IllegalStateException("no eligibility"));
                if (operationExists(c, key)) { c.rollback(); return old; }
                GunEligibilityRecord next = new GunEligibilityRecord(id, old.modStatus(), old.activeUntil(), paused, key, now);
                upsert(c, next); insertOperation(c, id, key, now); c.commit(); return next;
            } catch (Exception e) { c.rollback(); throw e; }
        } catch (SQLException e) { throw new StorageException(e); }
    }
    @Override public boolean setAutoRenew(UUID id, boolean enabled) {
        try (var c = open(); var p = c.prepareStatement("UPDATE eligibility SET auto_renew=? WHERE player_uuid=?")) { p.setInt(1, enabled ? 1 : 0); p.setString(2, id.toString()); return p.executeUpdate() == 1; } catch (SQLException e) { throw new StorageException(e); }
    }
    @Override public boolean isAutoRenew(UUID id) {
        try (var c = open(); var p = c.prepareStatement("SELECT auto_renew FROM eligibility WHERE player_uuid=?")) { p.setString(1, id.toString()); try (var r = p.executeQuery()) { return r.next() && r.getInt(1) != 0; } } catch (SQLException e) { throw new StorageException(e); }
    }
    @Override public Collection<GunEligibilityRecord> findAutoRenewDue(Instant deadline) {
        try (var c = open(); var p = c.prepareStatement("SELECT * FROM eligibility WHERE auto_renew=1 AND paused=0 AND active_until<=?")) {
            p.setLong(1, deadline.toEpochMilli());
            try (var r = p.executeQuery()) { var records = new ArrayList<GunEligibilityRecord>(); while (r.next()) records.add(read(r)); return records; }
        } catch (SQLException e) { throw new StorageException(e); }
    }
    @Override public Optional<PaymentTransaction> findPayment(String key) {
        try (var c = open(); var p = c.prepareStatement("SELECT * FROM payment_ledger WHERE operation_key=?")) {
            p.setString(1, key); try (var r = p.executeQuery()) { return r.next() ? Optional.of(readPayment(r)) : Optional.empty(); }
        } catch (SQLException e) { throw new StorageException(e); }
    }
    @Override public Collection<PaymentTransaction> findRecoverablePayments() {
        try (var c = open(); var p = c.prepareStatement("SELECT * FROM payment_ledger WHERE state IN ('PREPARED','PROCESSING','CHARGED','RECONCILE')"); var r = p.executeQuery()) {
            var payments = new ArrayList<PaymentTransaction>(); while (r.next()) payments.add(readPayment(r)); return payments;
        } catch (SQLException e) { throw new StorageException(e); }
    }
    @Override public PaymentTransaction preparePayment(String key, UUID id, String kind, double amount, Instant now) {
        try (var c = open(); var p = c.prepareStatement("INSERT OR IGNORE INTO payment_ledger VALUES(?,?,?,?,?,?,?)")) {
            p.setString(1, key); p.setString(2, id.toString()); p.setString(3, kind); p.setDouble(4, amount);
            p.setString(5, PaymentTransaction.State.PREPARED.name()); p.setString(6, ""); p.setLong(7, now.toEpochMilli()); p.executeUpdate();
            return findPayment(key).orElseThrow();
        } catch (SQLException e) { throw new StorageException(e); }
    }
    @Override public boolean claimPayment(String key, Instant now) {
        try (var c = open(); var p = c.prepareStatement("UPDATE payment_ledger SET state='PROCESSING',updated_at=? WHERE operation_key=? AND state IN ('PREPARED','FAILED')")) {
            p.setLong(1, now.toEpochMilli()); p.setString(2, key); return p.executeUpdate() == 1;
        } catch (SQLException e) { throw new StorageException(e); }
    }
    @Override public void updatePayment(String key, PaymentTransaction.State state, String detail, Instant now) {
        try (var c = open(); var p = c.prepareStatement("UPDATE payment_ledger SET state=?,detail=?,updated_at=? WHERE operation_key=?")) {
            p.setString(1, state.name()); p.setString(2, detail == null ? "" : detail); p.setLong(3, now.toEpochMilli()); p.setString(4, key);
            if (p.executeUpdate() != 1) throw new IllegalStateException("payment not found: " + key);
        } catch (SQLException e) { throw new StorageException(e); }
    }
    private Optional<GunEligibilityRecord> find(Connection c, UUID id) throws SQLException {
        try (var p = c.prepareStatement("SELECT * FROM eligibility WHERE player_uuid=?")) { p.setString(1, id.toString()); try (var r = p.executeQuery()) { return r.next() ? Optional.of(read(r)) : Optional.empty(); } }
    }
    private boolean operationExists(Connection c, String key) throws SQLException { try (var p = c.prepareStatement("SELECT 1 FROM operations WHERE operation_key=?")) { p.setString(1, key); try (var r = p.executeQuery()) { return r.next(); } } }
    private void insertOperation(Connection c, UUID id, String key, Instant now) throws SQLException { try (var p = c.prepareStatement("INSERT INTO operations VALUES(?,?,?)")) { p.setString(1, key); p.setString(2, id.toString()); p.setLong(3, now.toEpochMilli()); p.executeUpdate(); } }
    private void upsert(Connection c, GunEligibilityRecord r) throws SQLException {
        try (var p = c.prepareStatement("INSERT INTO eligibility(player_uuid,mod_status,active_until,paused,auto_renew,last_key,updated_at) VALUES(?,?,?,?,COALESCE((SELECT auto_renew FROM eligibility WHERE player_uuid=?),0),?,?) ON CONFLICT(player_uuid) DO UPDATE SET mod_status=excluded.mod_status,active_until=excluded.active_until,paused=excluded.paused,last_key=excluded.last_key,updated_at=excluded.updated_at")) {
            p.setString(1, r.playerId().toString()); p.setString(2, r.modStatus().name()); p.setLong(3, r.activeUntil().toEpochMilli()); p.setInt(4, r.paused() ? 1 : 0); p.setString(5, r.playerId().toString()); p.setString(6, r.idempotencyKey()); p.setLong(7, r.updatedAt().toEpochMilli()); p.executeUpdate();
        }
    }
    private GunEligibilityRecord read(ResultSet r) throws SQLException { return new GunEligibilityRecord(UUID.fromString(r.getString("player_uuid")), ModStatus.valueOf(r.getString("mod_status")), Instant.ofEpochMilli(r.getLong("active_until")), r.getInt("paused") != 0, r.getString("last_key"), Instant.ofEpochMilli(r.getLong("updated_at"))); }
    private PaymentTransaction readPayment(ResultSet r) throws SQLException {
        return new PaymentTransaction(r.getString("operation_key"), UUID.fromString(r.getString("player_uuid")),
                r.getString("kind"), r.getDouble("amount"), PaymentTransaction.State.valueOf(r.getString("state")),
                r.getString("detail"), Instant.ofEpochMilli(r.getLong("updated_at")));
    }
    @Override public void close() { }
    public static final class StorageException extends RuntimeException { public StorageException(Throwable cause) { super(cause); } }
}
