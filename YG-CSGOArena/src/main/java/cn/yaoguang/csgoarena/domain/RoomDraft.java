package cn.yaoguang.csgoarena.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Mutable server-side arena editor draft; never used as live match state. */
public final class RoomDraft {
    public record Point(String world, double x, double y, double z, float yaw, float pitch) {}
    public record Zone(Point center, double radius) {}

    private final String id;
    private String displayName;
    private String world;
    private int minPlayers = 2;
    private int maxPlayers = 10;
    private int targetWins = 5;
    private int freezeSeconds = 15;
    private int roundSeconds = 115;
    private int bombSeconds = 40;
    private final List<Point> tSpawns = new ArrayList<>();
    private final List<Point> ctSpawns = new ArrayList<>();
    private Point lobby;
    private Point spectator;
    private Point siteA;
    private Point siteB;
    private Point bombReset;
    private Zone tBuyzone;
    private Zone ctBuyzone;
    private Point boundsMin;
    private Point boundsMax;
    private String basedOnFingerprint = "";
    private boolean replaceTSpawnsOnNextCapture;
    private boolean replaceCtSpawnsOnNextCapture;

    /** Bomb-site trigger radius used when publishing A/B points. */
    public static final double SITE_RADIUS = 12.0;
    /** Buy area around every T/CT spawn; no separate buyzone capture. */
    public static final double BUYZONE_RADIUS = 8.0;

    public RoomDraft(String id, String world) {
        this.id = Objects.requireNonNull(id);
        this.world = Objects.requireNonNull(world);
        this.displayName = id;
    }
    public String id() { return id; }
    public String displayName() { return displayName; }
    public String world() { return world; }
    public int minPlayers() { return minPlayers; }
    public int maxPlayers() { return maxPlayers; }
    public int targetWins() { return targetWins; }
    public int freezeSeconds() { return freezeSeconds; }
    public int roundSeconds() { return roundSeconds; }
    public int bombSeconds() { return bombSeconds; }
    public List<Point> tSpawns() { return List.copyOf(tSpawns); }
    public List<Point> ctSpawns() { return List.copyOf(ctSpawns); }
    public Point lobby() { return lobby; }
    public Point spectator() { return spectator; }
    public Point siteA() { return siteA; }
    public Point siteB() { return siteB; }
    public Point bombReset() { return bombReset; }
    public Zone tBuyzone() { return tBuyzone; }
    public Zone ctBuyzone() { return ctBuyzone; }
    public Point boundsMin() { return boundsMin; }
    public Point boundsMax() { return boundsMax; }
    public String basedOnFingerprint() { return basedOnFingerprint; }

    public RoomDraft displayName(String v) { displayName = Objects.requireNonNull(v); return this; }
    public RoomDraft world(String v) { world = Objects.requireNonNull(v); return this; }
    public RoomDraft limits(int min, int max) { minPlayers = min; maxPlayers = max; return this; }
    public RoomDraft targetWins(int v) { targetWins = v; return this; }
    public RoomDraft timings(int freeze, int round, int bomb) { freezeSeconds = freeze; roundSeconds = round; bombSeconds = bomb; return this; }
    public RoomDraft setLobby(Point p) { lobby = p; return this; }
    public RoomDraft setSpectator(Point p) { spectator = p; return this; }
    public RoomDraft setSiteA(Point p) { siteA = p; return this; }
    public RoomDraft setSiteB(Point p) { siteB = p; return this; }
    public RoomDraft setBombReset(Point p) { bombReset = p; return this; }
    public RoomDraft addTSpawn(Point p) { tSpawns.add(p); return this; }
    public RoomDraft addCtSpawn(Point p) { ctSpawns.add(p); return this; }
    public RoomDraft clearTSpawns() { tSpawns.clear(); return this; }
    public RoomDraft clearCtSpawns() { ctSpawns.clear(); return this; }
    public RoomDraft buyzones(Zone t, Zone ct) { tBuyzone = t; ctBuyzone = ct; return this; }
    public RoomDraft bounds(Point min, Point max) { boundsMin = min; boundsMax = max; normalizeBounds(); return this; }
    public RoomDraft basedOnFingerprint(String fingerprint) {
        basedOnFingerprint = fingerprint == null ? "" : fingerprint;
        return this;
    }

    /**
     * Next GUI {@code T_SPAWN}/{@code CT_SPAWN} capture replaces the hydrated
     * first-version list instead of appending to it. Later captures in the
     * same edit session still append.
     */
    public RoomDraft markReplaceSpawnsOnNextCapture() {
        replaceTSpawnsOnNextCapture = true;
        replaceCtSpawnsOnNextCapture = true;
        return this;
    }

    /** Stable geometry id used to detect leftover drafts against a published template. */
    public String geometryFingerprint() {
        StringBuilder out = new StringBuilder();
        append(out, "min", boundsMin);
        append(out, "max", boundsMax);
        append(out, "a", siteA);
        append(out, "b", siteB);
        append(out, "reset", bombReset);
        append(out, "lobby", lobby);
        append(out, "spec", spectator);
        for (int i = 0; i < tSpawns.size(); i++) append(out, "t" + i, tSpawns.get(i));
        for (int i = 0; i < ctSpawns.size(); i++) append(out, "ct" + i, ctSpawns.get(i));
        return out.toString();
    }

    private static void append(StringBuilder out, String label, Point point) {
        out.append(label).append('=');
        if (point == null) {
            out.append("null;");
            return;
        }
        out.append(point.world()).append('|').append(point.x()).append('|').append(point.y())
                .append('|').append(point.z()).append('|').append(point.yaw()).append('|')
                .append(point.pitch()).append(';');
    }

    /**
     * Applies a named capture from the admin GUI or chat confirm flow.
     * Missing companion points get safe defaults so a GUI-created map can publish.
     *
     * @return {@code null} on success, otherwise a human-readable error
     */
    public String applyPoint(String target, Point p) {
        if (p == null) return "位置无效";
        if (target == null || target.isBlank()) return "点位类型无效";
        String name = target.trim().toUpperCase(java.util.Locale.ROOT);
        switch (name) {
            case "LOBBY" -> {
                setLobby(p);
                if (spectator == null) setSpectator(p);
            }
            case "SPECTATOR" -> setSpectator(p);
            case "T_SPAWN", "T_BUYZONE" -> {
                if (replaceTSpawnsOnNextCapture) {
                    tSpawns.clear();
                    replaceTSpawnsOnNextCapture = false;
                }
                addTSpawn(p);
                syncBuyzonesFromSpawns();
            }
            case "CT_SPAWN", "CT_BUYZONE" -> {
                if (replaceCtSpawnsOnNextCapture) {
                    ctSpawns.clear();
                    replaceCtSpawnsOnNextCapture = false;
                }
                addCtSpawn(p);
                syncBuyzonesFromSpawns();
            }
            case "A" -> {
                setSiteA(p);
                if (bombReset == null) setBombReset(p);
            }
            case "B" -> setSiteB(p);
            case "BOMB_RESET" -> setBombReset(p);
            case "BOUNDS_1", "BOUNDS_MIN" -> bounds(p, boundsMax);
            case "BOUNDS_2", "BOUNDS_MAX" -> bounds(boundsMin, p);
            default -> { return "未知点位: " + name; }
        }
        return null;
    }

    public String checklist() {
        syncBuyzonesFromSpawns();
        return "T×" + tSpawns.size()
                + " CT×" + ctSpawns.size()
                + " A" + mark(siteA)
                + " B" + mark(siteB)
                + " RESET" + mark(bombReset)
                + " SPEC" + mark(spectator)
                + " 边界" + ((boundsMin != null && boundsMax != null) ? "✓" : "✗");
    }

    public void syncBuyzonesFromSpawns() {
        tBuyzone = tSpawns.isEmpty() ? null : new Zone(tSpawns.get(0), BUYZONE_RADIUS);
        ctBuyzone = ctSpawns.isEmpty() ? null : new Zone(ctSpawns.get(0), BUYZONE_RADIUS);
    }

    public String tBuyzoneSpec() {
        return buyzoneSpec(tSpawns);
    }

    public String ctBuyzoneSpec() {
        return buyzoneSpec(ctSpawns);
    }

    public static String buyzoneSpec(List<Point> spawns) {
        if (spawns == null || spawns.isEmpty()) return "";
        StringBuilder spec = new StringBuilder(spawns.get(0).world());
        for (Point spawn : spawns) {
            spec.append(':').append(spawn.x()).append(':').append(spawn.y()).append(':')
                    .append(spawn.z()).append(':').append(BUYZONE_RADIUS);
        }
        return spec.toString();
    }

    private static String mark(Object value) { return value == null ? "✗" : "✓"; }

    private void normalizeBounds() {
        if (boundsMin == null || boundsMax == null) return;
        double minX = Math.min(boundsMin.x(), boundsMax.x());
        double minY = Math.min(boundsMin.y(), boundsMax.y());
        double minZ = Math.min(boundsMin.z(), boundsMax.z());
        double maxX = Math.max(boundsMin.x(), boundsMax.x());
        double maxY = Math.max(boundsMin.y(), boundsMax.y());
        double maxZ = Math.max(boundsMin.z(), boundsMax.z());
        String world = boundsMin.world() != null ? boundsMin.world() : boundsMax.world();
        boundsMin = new Point(world, minX, minY, minZ, boundsMin.yaw(), boundsMin.pitch());
        boundsMax = new Point(world, maxX, maxY, maxZ, boundsMax.yaw(), boundsMax.pitch());
    }

    /**
     * Strict publish validation: every failure is reported, nothing is ever
     * silently clamped. World existence is checked by the publish service
     * (requires a live server).
     */
    public List<String> validate() {
        List<String> errors = new ArrayList<>();
        if (!id.matches("[a-z0-9][a-z0-9_-]{1,63}")) errors.add("竞技场 ID 必须是小写字母、数字、下划线或短横线");
        if (world.isBlank()) errors.add("未绑定世界");
        if (minPlayers < 2 || maxPlayers < minPlayers) errors.add("人数范围无效");
        if (targetWins != RoomRule.ROUNDS_TO_WIN.clamp(targetWins)) {
            errors.add("目标胜场必须为 " + RoomRule.ROUNDS_TO_WIN.min() + "-" + RoomRule.ROUNDS_TO_WIN.max());
        }
        if (freezeSeconds < 1 || freezeSeconds > 300) errors.add("冻结时间必须为 1-300 秒");
        if (roundSeconds < 20 || roundSeconds > 1800) errors.add("回合时间必须为 20-1800 秒");
        if (bombSeconds < 5 || bombSeconds > 300) errors.add("C4 时间必须为 5-300 秒");
        if (tSpawns.isEmpty()) errors.add("缺少 T 出生点");
        if (ctSpawns.isEmpty()) errors.add("缺少 CT 出生点");
        if (siteA == null) errors.add("缺少 A 包点");
        if (siteB == null) errors.add("缺少 B 包点");
        if (bombReset == null) errors.add("缺少炸弹重置点 BOMB_RESET");
        syncBuyzonesFromSpawns();
        if (boundsMin == null || boundsMax == null) {
            errors.add("缺少地图边界（bounds min/max）");
        } else {
            if (boundsMin.x() > boundsMax.x() || boundsMin.y() > boundsMax.y() || boundsMin.z() > boundsMax.z()) {
                errors.add("边界 min 不能大于 max");
            }
            checkInside(errors, "SPECTATOR", spectator);
            checkInside(errors, "A 包点", siteA);
            checkInside(errors, "B 包点", siteB);
            checkInside(errors, "炸弹重置点", bombReset);
            for (int i = 0; i < tSpawns.size(); i++) checkInside(errors, "T 出生点 " + (i + 1), tSpawns.get(i));
            for (int i = 0; i < ctSpawns.size(); i++) checkInside(errors, "CT 出生点 " + (i + 1), ctSpawns.get(i));
            if (tBuyzone != null) checkInside(errors, "T Buyzone", tBuyzone.center());
            if (ctBuyzone != null) checkInside(errors, "CT Buyzone", ctBuyzone.center());
        }
        checkWorld(errors, "SPECTATOR", spectator);
        checkWorld(errors, "A 包点", siteA);
        checkWorld(errors, "B 包点", siteB);
        checkWorld(errors, "炸弹重置点", bombReset);
        tSpawns.forEach(p -> checkWorld(errors, "T 出生点", p));
        ctSpawns.forEach(p -> checkWorld(errors, "CT 出生点", p));
        if (tBuyzone != null) checkWorld(errors, "T Buyzone", tBuyzone.center());
        if (ctBuyzone != null) checkWorld(errors, "CT Buyzone", ctBuyzone.center());
        if (siteA != null && siteB != null && distance(siteA, siteB) < SITE_RADIUS * 2) {
            errors.add("A/B 包点距离过近，判定区域会重叠（至少需 " + (int) (SITE_RADIUS * 2) + " 格）");
        }
        return List.copyOf(errors);
    }

    private void checkInside(List<String> errors, String label, Point p) {
        if (p == null || boundsMin == null || boundsMax == null) return;
        boolean inside = p.x() >= boundsMin.x() && p.x() <= boundsMax.x()
                && p.y() >= boundsMin.y() && p.y() <= boundsMax.y()
                && p.z() >= boundsMin.z() && p.z() <= boundsMax.z();
        if (!inside) errors.add(label + " 位于地图边界之外");
    }

    private void checkWorld(List<String> errors, String label, Point p) {
        if (p != null && !world.equals(p.world())) errors.add(label + " 不在绑定世界 " + world + " 中");
    }

    private static double distance(Point a, Point b) {
        double dx = a.x() - b.x(), dy = a.y() - b.y(), dz = a.z() - b.z();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
