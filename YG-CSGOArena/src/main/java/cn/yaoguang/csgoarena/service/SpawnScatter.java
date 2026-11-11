package cn.yaoguang.csgoarena.service;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Picks non-overlapping offsets within 2 blocks of a single team spawn. */
public final class SpawnScatter {
    public static final double RADIUS = 2.0;
    public static final double MIN_SEPARATION = 0.85;

    public record Offset(double x, double z) {}

    private SpawnScatter() {}

    public static List<Offset> place(int count) {
        List<Offset> placed = new ArrayList<>();
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int i = 0; i < count; i++) {
            Offset chosen = null;
            for (int attempt = 0; attempt < 24; attempt++) {
                double distance = attempt == 0 && placed.isEmpty() ? 0.0 : random.nextDouble(0.35, RADIUS);
                double angle = random.nextDouble() * Math.PI * 2;
                Offset candidate = new Offset(Math.cos(angle) * distance, Math.sin(angle) * distance);
                if (clear(placed, candidate)) {
                    chosen = candidate;
                    break;
                }
            }
            if (chosen == null) {
                chosen = new Offset(Math.min(RADIUS, i * MIN_SEPARATION), 0);
            }
            placed.add(chosen);
        }
        return List.copyOf(placed);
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
