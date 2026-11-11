package cn.yaoguang.csgoarena.shop;

import java.util.UUID;

/**
 * Next-round wipe of this-round death/Q drops. Only registered entities that
 * still sit inside the room AABB are removed — never a world scan, never
 * inventories, never items outside {@code boundsSpec}.
 *
 * <p>Bounds format matches {@code ArenaBoundary}: {@code world:x1:y1:z1:x2:y2:z2}.
 * Parse lives here so unit tests stay off the Bukkit classpath.
 */
public final class ArenaDropCleanupPolicy {

    private ArenaDropCleanupPolicy() {}

    /**
     * @param cleanupRoomId   room whose round is starting
     * @param dropRoomId      room that registered this ground item
     * @param dropWorld       current entity world name, or null if unknown
     * @param boundsSpec      that room's site AABB
     * @param entityStillValid false when the Item entity is already gone
     */
    public static boolean shouldRemove(
            UUID cleanupRoomId,
            UUID dropRoomId,
            String dropWorld,
            double x,
            double y,
            double z,
            String boundsSpec,
            boolean entityStillValid) {
        if (!entityStillValid) return false;
        if (cleanupRoomId == null || dropRoomId == null || !cleanupRoomId.equals(dropRoomId)) return false;
        Region region = Region.parse(boundsSpec);
        if (region == null) return false;
        return region.contains(dropWorld, x, y, z);
    }

    record Region(String world, double minX, double minY, double minZ,
                  double maxX, double maxY, double maxZ) {

        static Region parse(String spec) {
            if (spec == null || spec.isBlank()) return null;
            String[] parts = spec.split(":");
            if (parts.length < 7) return null;
            try {
                double x1 = Double.parseDouble(parts[1]);
                double y1 = Double.parseDouble(parts[2]);
                double z1 = Double.parseDouble(parts[3]);
                double x2 = Double.parseDouble(parts[4]);
                double y2 = Double.parseDouble(parts[5]);
                double z2 = Double.parseDouble(parts[6]);
                return new Region(parts[0],
                        Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2),
                        Math.max(x1, x2), Math.max(y1, y2), Math.max(z1, z2));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }

        boolean contains(String worldName, double x, double y, double z) {
            if (worldName == null || !worldName.equals(world)) return false;
            return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
        }
    }
}
