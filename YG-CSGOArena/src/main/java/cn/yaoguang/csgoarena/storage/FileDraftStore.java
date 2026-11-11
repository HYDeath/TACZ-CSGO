package cn.yaoguang.csgoarena.storage;

import cn.yaoguang.csgoarena.domain.RoomDraft;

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
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Unpublished map drafts. Published maps live in SQL; these files keep an
 * in-progress editor across restarts until {@code admin_publish_map} succeeds.
 */
public final class FileDraftStore {
    private final File directory;
    private final ConcurrentHashMap<String, RoomDraft> drafts = new ConcurrentHashMap<>();
    private final Object lock = new Object();

    public FileDraftStore(File directory) {
        this.directory = directory;
        load();
    }

    public List<RoomDraft> list() {
        return List.copyOf(drafts.values());
    }

    public Optional<RoomDraft> find(String id) {
        if (id == null || id.isBlank()) return Optional.empty();
        return Optional.ofNullable(drafts.get(key(id)));
    }

    public void save(RoomDraft draft) {
        synchronized (lock) {
            drafts.put(key(draft.id()), draft);
            write(draft, fileOf(draft.id()));
        }
    }

    public void delete(String id) {
        synchronized (lock) {
            drafts.remove(key(id));
            try {
                Files.deleteIfExists(fileOf(id).toPath());
            } catch (IOException ignored) {
            }
        }
    }

    private void load() {
        try {
            Files.createDirectories(directory.toPath());
        } catch (IOException ignored) {
            return;
        }
        File[] files = directory.listFiles((dir, name) -> name.endsWith(".properties"));
        if (files == null) return;
        for (File file : files) {
            try {
                RoomDraft draft = read(file);
                drafts.put(key(draft.id()), draft);
            } catch (Exception ignored) {
            }
        }
    }

    private void write(RoomDraft draft, File target) {
        Properties props = new Properties();
        props.setProperty("id", draft.id());
        props.setProperty("display-name", draft.displayName());
        props.setProperty("world", draft.world());
        props.setProperty("min-players", Integer.toString(draft.minPlayers()));
        props.setProperty("max-players", Integer.toString(draft.maxPlayers()));
        props.setProperty("target-wins", Integer.toString(draft.targetWins()));
        props.setProperty("freeze-seconds", Integer.toString(draft.freezeSeconds()));
        props.setProperty("round-seconds", Integer.toString(draft.roundSeconds()));
        props.setProperty("bomb-seconds", Integer.toString(draft.bombSeconds()));
        if (draft.basedOnFingerprint() != null && !draft.basedOnFingerprint().isBlank()) {
            props.setProperty("based-on-fingerprint", draft.basedOnFingerprint());
        }
        putPoint(props, "lobby", draft.lobby());
        putPoint(props, "spectator", draft.spectator());
        putPoint(props, "site-a", draft.siteA());
        putPoint(props, "site-b", draft.siteB());
        putPoint(props, "bomb-reset", draft.bombReset());
        putPoint(props, "bounds-min", draft.boundsMin());
        putPoint(props, "bounds-max", draft.boundsMax());
        if (draft.tBuyzone() != null) {
            putPoint(props, "t-buyzone", draft.tBuyzone().center());
            props.setProperty("t-buyzone-radius", Double.toString(draft.tBuyzone().radius()));
        }
        if (draft.ctBuyzone() != null) {
            putPoint(props, "ct-buyzone", draft.ctBuyzone().center());
            props.setProperty("ct-buyzone-radius", Double.toString(draft.ctBuyzone().radius()));
        }
        List<RoomDraft.Point> t = draft.tSpawns();
        props.setProperty("t-spawn-count", Integer.toString(t.size()));
        for (int i = 0; i < t.size(); i++) putPoint(props, "t-spawn." + i, t.get(i));
        List<RoomDraft.Point> ct = draft.ctSpawns();
        props.setProperty("ct-spawn-count", Integer.toString(ct.size()));
        for (int i = 0; i < ct.size(); i++) putPoint(props, "ct-spawn." + i, ct.get(i));
        Path temp = Path.of(target + ".tmp");
        try {
            Files.createDirectories(target.toPath().getParent());
            try (OutputStream out = Files.newOutputStream(temp)) {
                props.store(out, "csgo map draft");
            }
            try {
                Files.move(temp, target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temp, target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException error) {
            throw new IllegalStateException("Failed to persist map draft " + draft.id(), error);
        }
    }

    private static RoomDraft read(File file) throws IOException {
        Properties props = new Properties();
        try (InputStream in = Files.newInputStream(file.toPath())) {
            props.load(in);
        }
        String id = require(props, "id");
        RoomDraft draft = new RoomDraft(id, props.getProperty("world", "world"));
        draft.displayName(props.getProperty("display-name", id));
        draft.limits(Integer.parseInt(props.getProperty("min-players", "2")),
                Integer.parseInt(props.getProperty("max-players", "10")));
        draft.targetWins(Integer.parseInt(props.getProperty("target-wins", "5")));
        draft.timings(Integer.parseInt(props.getProperty("freeze-seconds", "15")),
                Integer.parseInt(props.getProperty("round-seconds", "115")),
                Integer.parseInt(props.getProperty("bomb-seconds", "40")));
        draft.basedOnFingerprint(props.getProperty("based-on-fingerprint", ""));
        draft.setLobby(point(props, "lobby"));
        draft.setSpectator(point(props, "spectator"));
        draft.setSiteA(point(props, "site-a"));
        draft.setSiteB(point(props, "site-b"));
        draft.setBombReset(point(props, "bomb-reset"));
        RoomDraft.Point min = point(props, "bounds-min");
        RoomDraft.Point max = point(props, "bounds-max");
        if (min != null && max != null) draft.bounds(min, max);
        RoomDraft.Point tZone = point(props, "t-buyzone");
        RoomDraft.Point ctZone = point(props, "ct-buyzone");
        if (tZone != null || ctZone != null) {
            double tRadius = Double.parseDouble(props.getProperty("t-buyzone-radius", "8"));
            double ctRadius = Double.parseDouble(props.getProperty("ct-buyzone-radius", "8"));
            draft.buyzones(tZone == null ? null : new RoomDraft.Zone(tZone, tRadius),
                    ctZone == null ? null : new RoomDraft.Zone(ctZone, ctRadius));
        }
        int tCount = Integer.parseInt(props.getProperty("t-spawn-count", "0"));
        for (int i = 0; i < tCount; i++) {
            RoomDraft.Point spawn = point(props, "t-spawn." + i);
            if (spawn != null) draft.addTSpawn(spawn);
        }
        int ctCount = Integer.parseInt(props.getProperty("ct-spawn-count", "0"));
        for (int i = 0; i < ctCount; i++) {
            RoomDraft.Point spawn = point(props, "ct-spawn." + i);
            if (spawn != null) draft.addCtSpawn(spawn);
        }
        return draft;
    }

    private File fileOf(String id) {
        return new File(directory, key(id).replaceAll("[^a-z0-9._-]", "_") + ".properties");
    }

    private static String key(String id) {
        return id.toLowerCase(Locale.ROOT);
    }

    private static void putPoint(Properties props, String key, RoomDraft.Point point) {
        if (point == null) return;
        props.setProperty(key, point.world() + "|" + point.x() + "|" + point.y() + "|" + point.z()
                + "|" + point.yaw() + "|" + point.pitch());
    }

    private static RoomDraft.Point point(Properties props, String key) {
        String raw = props.getProperty(key);
        if (raw == null || raw.isBlank()) return null;
        String[] parts = raw.split("\\|", -1);
        if (parts.length < 6) return null;
        return new RoomDraft.Point(parts[0],
                Double.parseDouble(parts[1]), Double.parseDouble(parts[2]), Double.parseDouble(parts[3]),
                Float.parseFloat(parts[4]), Float.parseFloat(parts[5]));
    }

    private static String require(Properties props, String key) throws IOException {
        String value = props.getProperty(key);
        if (value == null || value.isBlank()) throw new IOException("Missing " + key);
        return value;
    }
}
