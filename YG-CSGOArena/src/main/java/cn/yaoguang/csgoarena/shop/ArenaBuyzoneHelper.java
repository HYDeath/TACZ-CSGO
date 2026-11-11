package cn.yaoguang.csgoarena.shop;

import org.bukkit.Location;

/**
 * Buyzone spec stored on {@code RoomDefinition}.
 * Format: {@code world:x:y:z:radius} repeated for every team spawn
 * ({@code world:x1:y1:z1:r:x2:y2:z2:r}). A player is in the zone if they are
 * inside any of those spheres. Blank spec means no restriction.
 */
public final class ArenaBuyzoneHelper {
    private ArenaBuyzoneHelper() {}

    public static boolean isInBuyzone(String spec, Location playerLocation) {
        if (playerLocation == null || playerLocation.getWorld() == null) return false;
        return contains(spec, playerLocation.getWorld().getName(),
                playerLocation.getX(), playerLocation.getY(), playerLocation.getZ());
    }

    public static boolean contains(String spec, String world, double x, double y, double z) {
        if (spec == null || spec.isBlank()) return true;
        String[] parts = spec.split(":");
        if (parts.length < 5 || (parts.length - 1) % 4 != 0) return true;
        String zoneWorld = parts[0];
        if (world == null || !world.equals(zoneWorld)) return false;
        try {
            for (int i = 1; i + 3 < parts.length; i += 4) {
                double cx = Double.parseDouble(parts[i]);
                double cy = Double.parseDouble(parts[i + 1]);
                double cz = Double.parseDouble(parts[i + 2]);
                double radius = Double.parseDouble(parts[i + 3]);
                double dx = x - cx, dy = y - cy, dz = z - cz;
                if (dx * dx + dy * dy + dz * dz <= radius * radius) return true;
            }
            return false;
        } catch (NumberFormatException ignored) {
            return true;
        }
    }
}
