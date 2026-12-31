package cn.yaoguang.csgoarena.service;

import org.bukkit.World;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.NumberConversions;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;

/** Picks non-overlapping offsets within 2 blocks of a single team spawn. */
public final class SpawnScatter {
    public static final double RADIUS = 2.0;
    public static final double MIN_SEPARATION = 0.85;

    public record Offset(double x, double z) {}

    private SpawnScatter() {}

    public static List<Offset> place(int count) { return place(count, offset -> true); }

    /** @param free whether somebody fits there; who finds no such place stands on the spawn itself */
    public static List<Offset> place(int count, Predicate<Offset> free) {
        List<Offset> placed = new ArrayList<>();
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int i = 0; i < count; i++) {
            Offset chosen = null;
            for (int attempt = 0; attempt < 64; attempt++) {
                double distance = attempt == 0 && placed.isEmpty() ? 0.0 : random.nextDouble(0.35, RADIUS);
                double angle = random.nextDouble() * Math.PI * 2;
                Offset candidate = new Offset(Math.cos(angle) * distance, Math.sin(angle) * distance);
                if (clear(placed, candidate) && (distance == 0.0 || free.test(candidate))) {
                    chosen = candidate;
                    break;
                }
            }
            if (chosen == null) {
                chosen = new Offset(Math.min(RADIUS, i * MIN_SEPARATION), 0);
                if (!free.test(chosen)) chosen = new Offset(0, 0);
            }
            placed.add(chosen);
        }
        return List.copyOf(placed);
    }

    /** Nothing in the way of a standing player and something under his feet. Only in the region of this place. */
    static boolean fits(World world, double x, double y, double z) {
        // A carpet or the like is stepped upon
        return !blocked(world, new BoundingBox(x - 0.3, y + 0.1, z - 0.3, x + 0.3, y + 1.8, z + 0.3))
                && blocked(world, new BoundingBox(x - 0.3, y - 1.0, z - 0.3, x + 0.3, y - 0.01, z + 0.3));
    }

    private static boolean blocked(World world, BoundingBox box) {
        for (int bx = NumberConversions.floor(box.getMinX()); bx <= NumberConversions.floor(box.getMaxX()); bx++)
            for (int bz = NumberConversions.floor(box.getMinZ()); bz <= NumberConversions.floor(box.getMaxZ()); bz++)
                // A fence reaches half a block into the one above it
                for (int by = NumberConversions.floor(box.getMinY()) - 1; by <= NumberConversions.floor(box.getMaxY()); by++)
                    if (world.getBlockAt(bx, by, bz).getCollisionShape().overlaps(box.clone().shift(-bx, -by, -bz))) return true;
        return false;
    }

    private static boolean clear(List<Offset> placed, Offset candidate) {
        double minSq = MIN_SEPARATION * MIN_SEPARATION;
        for (Offset existing : placed) {
            double dx = existing.x() - candidate.x();
            double dz = existing.z() - candidate.z();
            if (dx * dx + dz * dz < minSq) return false;
        }
        return true;
    }
}
