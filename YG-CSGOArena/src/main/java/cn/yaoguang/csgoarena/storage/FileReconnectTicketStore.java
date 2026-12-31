package cn.yaoguang.csgoarena.storage;

import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.port.ReconnectPort;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Durable one-ticket-per-player reconnect store backed by tiny
 * {@link Properties} files, so it works and is testable without a Bukkit
 * runtime. All mutations are atomic under a single lock and are persisted
 * before returning, so a claim can never be replayed across a restart.
 */
public final class FileReconnectTicketStore implements ReconnectPort, AutoCloseable {

    private record Entry(Ticket ticket, boolean claimed) {}

    private final File directory;
    private final Logger logger;
    private final Map<UUID, Entry> entries = new ConcurrentHashMap<>();
    private final Object lock = new Object();

    public FileReconnectTicketStore(File directory, Logger logger) {
        this.directory = directory;
        this.logger = logger;
        load();
    }

    @Override
    public void save(Ticket ticket) {
        synchronized (lock) {
            Entry entry = new Entry(ticket, false);
            entries.put(ticket.playerId(), entry);
            persist(entry);
        }
    }

    @Override
    public Optional<Ticket> peek(UUID playerId, Instant now) {
        synchronized (lock) {
            Entry entry = entries.get(playerId);
            if (entry == null) return Optional.empty();
            if (entry.ticket().expired(now)) {
                deleteEntry(playerId);
                return Optional.empty();
            }
            return Optional.of(entry.ticket());
        }
    }

    @Override
    public Claim claim(UUID playerId, String matchId, long rosterRevision, String nonce, Instant now) {
        synchronized (lock) {
            Entry entry = entries.get(playerId);
            if (entry == null) return new Claim(ClaimStatus.NOT_FOUND, null);
            Ticket ticket = entry.ticket();
            if (ticket.expired(now)) {
                deleteEntry(playerId);
                return new Claim(ClaimStatus.EXPIRED, ticket);
            }
            if (!ticket.nonce().equals(nonce) || !ticket.matchId().equals(matchId)
                    || ticket.rosterRevision() != rosterRevision) {
                return new Claim(ClaimStatus.MISMATCH, ticket);
            }
            if (entry.claimed()) return new Claim(ClaimStatus.ALREADY_CLAIMED, ticket);
            Entry claimed = new Entry(ticket, true);
            entries.put(playerId, claimed);
            persist(claimed);
            return new Claim(ClaimStatus.CLAIMED, ticket);
        }
    }

    @Override
    public void acknowledge(UUID playerId, String nonce) {
        synchronized (lock) {
            Entry entry = entries.get(playerId);
            if (entry != null && entry.ticket().nonce().equals(nonce)) deleteEntry(playerId);
        }
    }

    @Override
    public void releaseClaim(UUID playerId, String nonce) {
        synchronized (lock) {
            Entry entry = entries.get(playerId);
            if (entry == null || !entry.ticket().nonce().equals(nonce) || !entry.claimed()) return;
            Entry released = new Entry(entry.ticket(), false);
            entries.put(playerId, released);
            persist(released);
        }
    }

    @Override
    public void remove(UUID playerId) {
        synchronized (lock) {
            deleteEntry(playerId);
        }
    }

    @Override
    public void close() {
        // All writes are synchronous; nothing to drain.
    }

    // ── Persistence ────────────────────────────────────────────────────────────

    private void load() {
        try {
            Files.createDirectories(directory.toPath());
        } catch (IOException error) {
            logger.log(Level.SEVERE, "Unable to create reconnect ticket directory", error);
            return;
        }
        File[] files = directory.listFiles((dir, name) -> name.endsWith(".properties"));
        if (files == null) return;
        Instant now = Instant.now();
        for (File file : files) {
            try {
                Entry entry = read(file);
                if (entry.ticket().expired(now)) {
                    Files.deleteIfExists(file.toPath());
                    continue;
                }
                entries.put(entry.ticket().playerId(), entry);
            } catch (Exception error) {
                logger.log(Level.WARNING, "Dropping unreadable reconnect ticket " + file.getName(), error);
                try { Files.deleteIfExists(file.toPath()); } catch (IOException ignored) {}
            }
        }
    }

    private void persist(Entry entry) {
        Properties props = new Properties();
        Ticket t = entry.ticket();
        props.setProperty("room-id", t.roomId().toString());
        props.setProperty("match-id", t.matchId());
        props.setProperty("round-id", t.roundId());
        props.setProperty("player-id", t.playerId().toString());
        props.setProperty("team", t.team().name());
        props.setProperty("alive", Boolean.toString(t.alive()));
        props.setProperty("roster-revision", Long.toString(t.rosterRevision()));
        props.setProperty("nonce", t.nonce());
        props.setProperty("created-at", Long.toString(t.createdAt().toEpochMilli()));
        props.setProperty("expires-at", Long.toString(t.expiresAt().toEpochMilli()));
        props.setProperty("claimed", Boolean.toString(entry.claimed()));
        if (t.position() != null) {
            props.setProperty("world", t.position().world());
            props.setProperty("x", Double.toString(t.position().x()));
            props.setProperty("y", Double.toString(t.position().y()));
            props.setProperty("z", Double.toString(t.position().z()));
            props.setProperty("yaw", Float.toString(t.position().yaw()));
            props.setProperty("pitch", Float.toString(t.position().pitch()));
        }
        File target = fileOf(t.playerId());
        Path temp = Path.of(target + ".tmp");
        try {
            try (OutputStream out = Files.newOutputStream(temp)) {
                props.store(out, "csgo reconnect ticket");
            }
            moveReplace(temp, target.toPath());
        } catch (IOException error) {
            throw new IllegalStateException("Failed to persist reconnect ticket for " + t.playerId(), error);
        }
    }

    private Entry read(File file) throws IOException {
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(file.toPath())) {
            props.load(in);
        }
        Position position = null;
        String world = props.getProperty("world");
        if (world != null && !world.isBlank()) {
            position = new Position(world,
                    Double.parseDouble(props.getProperty("x", "0")),
                    Double.parseDouble(props.getProperty("y", "0")),
                    Double.parseDouble(props.getProperty("z", "0")),
                    Float.parseFloat(props.getProperty("yaw", "0")),
                    Float.parseFloat(props.getProperty("pitch", "0")));
        }
        Ticket ticket = new Ticket(
                UUID.fromString(require(props, "room-id")),
                require(props, "match-id"),
                props.getProperty("round-id", ""), // a team deathmatch has no rounds
                UUID.fromString(require(props, "player-id")),
                Team.valueOf(require(props, "team")),
                Boolean.parseBoolean(props.getProperty("alive", "false")),
                Long.parseLong(props.getProperty("roster-revision", "0")),
                require(props, "nonce"),
                Instant.ofEpochMilli(Long.parseLong(require(props, "created-at"))),
                Instant.ofEpochMilli(Long.parseLong(require(props, "expires-at"))),
                position);
        return new Entry(ticket, Boolean.parseBoolean(props.getProperty("claimed", "false")));
    }

    private void deleteEntry(UUID playerId) {
        entries.remove(playerId);
        try {
            Files.deleteIfExists(fileOf(playerId).toPath());
        } catch (IOException error) {
            logger.log(Level.WARNING, "Failed to delete reconnect ticket file for " + playerId, error);
        }
    }

    private File fileOf(UUID playerId) { return new File(directory, playerId + ".properties"); }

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
}
