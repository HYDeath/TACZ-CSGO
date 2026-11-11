package cn.yaoguang.csgoarena.storage;

import cn.yaoguang.csgoarena.domain.StakeEscrow;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Durable stake escrow ledger backed by one {@link Properties} file per
 * escrow. Mutations persist before returning, terminal escrows move to a
 * {@code history} folder, and unterminated escrows are reloaded at startup
 * for crash recovery. Pure JDK so the money path is unit-testable.
 */
public final class FileStakeLedger implements AutoCloseable {
    private final File activeDirectory;
    private final File historyDirectory;
    private final Logger logger;
    private final Map<String, StakeEscrow> escrows = new ConcurrentHashMap<>();
    private final Object lock = new Object();

    public FileStakeLedger(File root, Logger logger) {
        this.activeDirectory = new File(root, "active");
        this.historyDirectory = new File(root, "history");
        this.logger = logger;
        load();
    }

    public static String escrowId(UUID roomId, UUID playerId) { return roomId + "_" + playerId; }

    public Optional<StakeEscrow> find(UUID roomId, UUID playerId) {
        return Optional.ofNullable(escrows.get(escrowId(roomId, playerId)));
    }

    public List<StakeEscrow> byRoom(UUID roomId) {
        return escrows.values().stream().filter(e -> e.roomId().equals(roomId)).toList();
    }

    public List<StakeEscrow> all() { return List.copyOf(escrows.values()); }

    /** Persists the escrow; terminal states are archived to history. */
    public void save(StakeEscrow escrow) {
        synchronized (lock) {
            if (escrow.state().terminal()) {
                escrows.remove(escrow.escrowId());
                write(escrow, new File(historyDirectory,
                        System.currentTimeMillis() + "-" + safe(escrow.escrowId()) + ".properties"));
                try {
                    Files.deleteIfExists(activeFile(escrow.escrowId()).toPath());
                } catch (IOException error) {
                    logger.log(Level.WARNING, "Failed to delete settled stake file " + escrow.escrowId(), error);
                }
                return;
            }
            escrows.put(escrow.escrowId(), escrow);
            write(escrow, activeFile(escrow.escrowId()));
        }
    }

    private void load() {
        try {
            Files.createDirectories(activeDirectory.toPath());
            Files.createDirectories(historyDirectory.toPath());
        } catch (IOException error) {
            logger.log(Level.SEVERE, "Unable to create stake ledger directories", error);
            return;
        }
        File[] files = activeDirectory.listFiles((dir, name) -> name.endsWith(".properties"));
        if (files == null) return;
        for (File file : files) {
            try {
                StakeEscrow escrow = read(file);
                escrows.put(escrow.escrowId(), escrow);
            } catch (Exception error) {
                logger.log(Level.SEVERE, "Unreadable stake escrow " + file.getName()
                        + " kept on disk for manual review", error);
            }
        }
    }

    private void write(StakeEscrow escrow, File target) {
        Properties props = new Properties();
        props.setProperty("escrow-id", escrow.escrowId());
        props.setProperty("room-id", escrow.roomId().toString());
        props.setProperty("player-id", escrow.playerId().toString());
        props.setProperty("amount", Long.toString(escrow.amount()));
        props.setProperty("item-snapshot", escrow.itemSnapshot());
        props.setProperty("state", escrow.state().name());
        props.setProperty("stake-version", Long.toString(escrow.stakeVersion()));
        props.setProperty("match-id", escrow.matchId());
        List<String> audit = escrow.audit();
        props.setProperty("audit-count", Integer.toString(audit.size()));
        for (int i = 0; i < audit.size(); i++) props.setProperty("audit." + i, audit.get(i));
        Path temp = Path.of(target + ".tmp");
        try {
            Files.createDirectories(target.toPath().getParent());
            try (OutputStream out = Files.newOutputStream(temp)) {
                props.store(out, "csgo stake escrow");
            }
            moveReplace(temp, target.toPath());
        } catch (IOException error) {
            throw new IllegalStateException("Failed to persist stake escrow " + escrow.escrowId(), error);
        }
    }

    private StakeEscrow read(File file) throws IOException {
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(file.toPath())) {
            props.load(in);
        }
        int auditCount = Integer.parseInt(props.getProperty("audit-count", "0"));
        List<String> audit = new ArrayList<>(auditCount);
        for (int i = 0; i < auditCount; i++) audit.add(props.getProperty("audit." + i, ""));
        return new StakeEscrow(
                require(props, "escrow-id"),
                UUID.fromString(require(props, "room-id")),
                UUID.fromString(require(props, "player-id")),
                Long.parseLong(props.getProperty("amount", "0")),
                props.getProperty("item-snapshot", ""),
                StakeEscrow.State.valueOf(require(props, "state")),
                Long.parseLong(props.getProperty("stake-version", "0")),
                props.getProperty("match-id", ""),
                audit);
    }

    private File activeFile(String escrowId) {
        return new File(activeDirectory, safe(escrowId) + ".properties");
    }

    private static String safe(String value) { return value.replaceAll("[^A-Za-z0-9._-]", "_"); }

    private static String require(Properties props, String key) throws IOException {
        String value = props.getProperty(key);
        if (value == null || value.isBlank()) throw new IOException("Missing " + key);
        return value;
    }

    private static void moveReplace(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    @Override
    public void close() {
        // Writes are synchronous; nothing to drain.
    }
}
