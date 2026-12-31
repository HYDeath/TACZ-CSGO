package cn.yaoguang.taczbridge.objective;

import cn.yaoguang.taczbridge.ballistics.Barriers;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.Vector;

import java.util.function.Supplier;

/**
 * Blast LOS counts each air-to-solid wall once. Floor graze, plants, and
 * one-block cover below the chest/eye ray do not stack extra walls.
 */
public final class C4ExplosionRay {
    private static final double STEP = 0.35;
    public static final double NEAR_SKIP = 1.5;
    public static final double OPEN_FLOOR = 0.55;
    public static final int MAX_ORDINARY_WALLS = 2;

    private enum Cover { AIR, LIGHT, HEAVY, STOP }

    private C4ExplosionRay() {
    }

    public static double best(World world, Location from, LivingEntity target, Barriers barriers) {
        if (target == null) return 1.0;
        Location feet = target.getLocation();
        double floorY = Math.min(from.getY(), feet.getY());
        Location chest = feet.clone().add(0.0, 1.0, 0.0);
        return Math.max(transmission(world, from, target.getEyeLocation(), floorY, barriers),
                transmission(world, from, chest, floorY, barriers));
    }

    public static double transmission(World world, Location from, Location to) {
        double floorY = from == null || to == null ? Double.NaN : Math.min(from.getY(), to.getY());
        return transmission(world, from, to, floorY, Barriers.BLOCK);
    }

    public static double transmission(World world, Location from, Location to, double floorY, Barriers barriers) {
        if (world == null || from == null || to == null || from.getWorld() != world || to.getWorld() != world) {
            return 1.0;
        }
        Vector delta = to.toVector().subtract(from.toVector());
        double distance = delta.length();
        if (!Double.isFinite(distance) || distance < NEAR_SKIP) return 1.0;
        Vector step = delta.normalize().multiply(STEP);
        int bombX = from.getBlockX();
        int bombY = from.getBlockY();
        int bombZ = from.getBlockZ();
        Location cursor = from.clone().add(0.0, 0.55, 0.0);
        double traveled = 0.0;
        Cover wall = Cover.AIR;
        int light = 0;
        int heavy = 0;
        int stop = 0;
        int limit = (int) Math.ceil(distance / STEP);
        double rayY = to.getY();
        for (int i = 0; i < limit; i++) {
            cursor.add(step);
            traveled += STEP;
            if (traveled < NEAR_SKIP) continue;
            int bx = cursor.getBlockX();
            int by = cursor.getBlockY();
            int bz = cursor.getBlockZ();
            if (bx == bombX && bz == bombZ && by <= bombY) continue;
            if (skipSample(by, floorY, rayY)) continue;
            Cover kind = classify(readOwnedBlockName(
                    ownsChunk(world, bx >> 4, bz >> 4),
                    () -> barriers.skips(cursor.getBlock().getType()) ? "AIR" : cursor.getBlock().getType().name()));
            if (kind == Cover.AIR) {
                if (wall != Cover.AIR) {
                    if (wall == Cover.STOP) stop++;
                    else if (wall == Cover.HEAVY) heavy++;
                    else light++;
                    wall = Cover.AIR;
                }
                continue;
            }
            wall = worse(wall, kind);
        }
        if (wall != Cover.AIR) {
            if (wall == Cover.STOP) stop++;
            else if (wall == Cover.HEAVY) heavy++;
            else light++;
        }
        return fromCounts(light, heavy, stop);
    }

    /**
     * Folia: never call {@code getType()} on a chunk this region does not own.
     * Unowned samples count as air so the ray does not invent a full wall.
     */
    public static String readOwnedBlockName(boolean owned, Supplier<String> reader) {
        if (!owned) {
            return "AIR";
        }
        String name = reader == null ? null : reader.get();
        return name == null || name.isBlank() ? "AIR" : name;
    }

    public static boolean ownsChunk(World world, int chunkX, int chunkZ) {
        if (world == null) {
            return false;
        }
        try {
            var method = world.getClass().getMethod("isOwnedByCurrentRegion", int.class, int.class);
            Object owned = method.invoke(world, chunkX, chunkZ);
            return Boolean.TRUE.equals(owned);
        } catch (ReflectiveOperationException ignored) {
            return world.isChunkLoaded(chunkX, chunkZ);
        }
    }

    /** Ignore ground under the shared floor and 1-block cover below the ray. */
    public static boolean skipSample(double blockY, double floorY, double rayY) {
        if (Double.isFinite(floorY) && blockY + 1.0 <= floorY + 1.0e-6) return true;
        return Double.isFinite(rayY) && blockY + 1.0 < rayY - 0.35;
    }

    /** Test helper: one name per sample along a ray. */
    public static double fromMaterials(String... materials) {
        Cover wall = Cover.AIR;
        int light = 0;
        int heavy = 0;
        int stop = 0;
        if (materials != null) {
            for (String material : materials) {
                Cover kind = classify(material);
                if (kind == Cover.AIR) {
                    if (wall != Cover.AIR) {
                        if (wall == Cover.STOP) stop++;
                        else if (wall == Cover.HEAVY) heavy++;
                        else light++;
                        wall = Cover.AIR;
                    }
                    continue;
                }
                wall = worse(wall, kind);
            }
        }
        if (wall != Cover.AIR) {
            if (wall == Cover.STOP) stop++;
            else if (wall == Cover.HEAVY) heavy++;
            else light++;
        }
        return fromCounts(light, heavy, stop);
    }

    public static double fromCounts(int lightWalls, int heavyWalls, int stopWalls) {
        int ordinary = Math.min(MAX_ORDINARY_WALLS, Math.max(0, lightWalls) + Math.max(0, heavyWalls));
        int applyHeavy = Math.min(Math.max(0, heavyWalls), ordinary);
        int applyLight = ordinary - applyHeavy;
        double factor = Math.pow(C4ExplosionDamage.LIGHT_TRANSMISSION, applyLight)
                * Math.pow(C4ExplosionDamage.HEAVY_TRANSMISSION, applyHeavy)
                * Math.pow(C4ExplosionDamage.STOP_TRANSMISSION, Math.max(0, stopWalls));
        if (stopWalls <= 0) factor = Math.max(OPEN_FLOOR, factor);
        return factor;
    }

    private static Cover worse(Cover current, Cover next) {
        if (current == Cover.AIR) return next;
        if (current == Cover.STOP || next == Cover.STOP) return Cover.STOP;
        if (current == Cover.HEAVY || next == Cover.HEAVY) return Cover.HEAVY;
        return Cover.LIGHT;
    }

    private static Cover classify(String materialName) {
        if (materialName == null || materialName.isBlank()) return Cover.AIR;
        double factor = C4ExplosionDamage.blockTransmission(materialName);
        if (Math.abs(factor - C4ExplosionDamage.STOP_TRANSMISSION) < 1.0e-9) return Cover.STOP;
        if (factor >= 1.0) return Cover.AIR;
        if (Math.abs(factor - C4ExplosionDamage.LIGHT_TRANSMISSION) < 1.0e-9) return Cover.LIGHT;
        return Cover.HEAVY;
    }
}
