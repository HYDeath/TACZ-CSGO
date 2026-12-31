package cn.yaoguang.csgoarena.domain;

import org.bukkit.Bukkit;
import org.bukkit.Location;

import java.util.Optional;

/**
 * Axis-aligned bounding box for an arena region.
 *
 * IMPORTANT: This NEVER uses Minecraft WorldBorder — only soft teleport correction
 * on arena participants. Ordinary players outside the arena are completely unaffected.
 *
 * Parsed from the stored boundsSpec format: "world:x1:y1:z1:x2:y2:z2"
 */
public final class ArenaBoundary {
    private final String world;
    private final double minX, minY, minZ;
    private final double maxX, maxY, maxZ;

    public ArenaBoundary(String world, double x1, double y1, double z1,
                         double x2, double y2, double z2) {
        this.world = world;
        this.minX = Math.min(x1, x2);
        this.minY = Math.min(y1, y2);
        this.minZ = Math.min(z1, z2);
        this.maxX = Math.max(x1, x2);
        this.maxY = Math.max(y1, y2);
        this.maxZ = Math.max(z1, z2);
    }

    public String world() {
        return world;
    }

    /** The lowest block of the area in each direction: x, y, z. */
    public int[] from() { return new int[]{(int) Math.floor(minX), (int) Math.floor(minY), (int) Math.floor(minZ)}; }

    /** The highest block that belongs to it. */
    public int[] to() { return new int[]{(int) Math.floor(maxX), (int) Math.floor(maxY), (int) Math.floor(maxZ)}; }

    public boolean contains(Location location) {
        if (location == null || location.getWorld() == null) return false;
        if (!location.getWorld().getName().equals(world)) return false;
        return location.getX() >= minX && location.getX() <= maxX
                && location.getY() >= minY && location.getY() <= maxY
                && location.getZ() >= minZ && location.getZ() <= maxZ;
    }

    /** Clamp location to safely inside the boundary (0.5 block padding x/z, 1 block padding y). */
    public Location clamp(Location location) {
        var w = Bukkit.getWorld(world);
        if (w == null) return location;
        double x = Math.max(minX + 0.5, Math.min(maxX - 0.5, location.getX()));
        double y = Math.max(minY + 1.0, Math.min(maxY - 1.0, location.getY()));
        double z = Math.max(minZ + 0.5, Math.min(maxZ - 0.5, location.getZ()));
        return new Location(w, x, y, z, location.getYaw(), location.getPitch());
    }

    /** Parse from stored spec "world:x1:y1:z1:x2:y2:z2", returns empty if malformed. */
    public static Optional<ArenaBoundary> parse(String spec) {
        if (spec == null || spec.isBlank()) return Optional.empty();
        String[] parts = spec.split(":");
        if (parts.length < 7) return Optional.empty();
        try {
            return Optional.of(new ArenaBoundary(parts[0],
                    Double.parseDouble(parts[1]), Double.parseDouble(parts[2]), Double.parseDouble(parts[3]),
                    Double.parseDouble(parts[4]), Double.parseDouble(parts[5]), Double.parseDouble(parts[6])));
        } catch (NumberFormatException ignored) {
            return Optional.empty();
        }
    }

    /** Serialize to "world:x1:y1:z1:x2:y2:z2". */
    public String toSpec() {
        return world + ":" + minX + ":" + minY + ":" + minZ + ":" + maxX + ":" + maxY + ":" + maxZ;
    }

    /** Maximum horizontal separation within the arena. */
    public double horizontalDiagonal() {
        return Math.hypot(maxX - minX, maxZ - minZ);
    }
}
