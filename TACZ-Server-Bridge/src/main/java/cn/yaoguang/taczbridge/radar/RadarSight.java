package cn.yaoguang.taczbridge.radar;

import cn.yaoguang.taczbridge.throwables.FlashLineOfSight;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Which enemies a side sees now, and where it last saw the others. Only this may reach its clients.
 *
 * <p>An enemy is seen by a living player of the side who looks at them with nothing in between. How closely
 * one has to look follows the three numbers of CS2 (convars.txt: radarvisdistance 1000, radarvismaxdot 0.996,
 * radarvispow 0.4). What they are for is written there; the curve between them is our reading of it.
 */
public final class RadarSight {
    /** From here on one has to point right at somebody: 1000 units. */
    static final double FAR = 1000 * 0.0254;
    static final double CLOSEST_LOOK = 0.996;
    static final double WIDENING = 0.4;
    /** How long a last place is shown. CS2 has no number for it in its files. */
    public static final int REMEMBERED_TICKS = 100;

    /** Where somebody is: eyes, feet, and where they look. */
    public record Body(double x, double eyeY, double z, double feetY, float yaw, float pitch) {}

    /** @param age ticks since the enemy was last seen, 0 while they are seen */
    public record Spotted(int key, double x, double y, double z, int age) {}

    public interface Smoke { boolean between(UUID a, UUID b); }

    private static final class Track {
        double x;
        double y;
        double z;
        long at;
        boolean now;
    }

    private final Map<UUID, Track> tracks = new HashMap<>();

    /** The smallest cosine between the look and the way to somebody this far away, at which they are noticed. */
    static double look(double distance) { return CLOSEST_LOOK * Math.pow(Math.min(1.0, distance / FAR), WIDENING); }

    static boolean looksAt(Body viewer, double x, double y, double z) {
        double dx = x - viewer.x();
        double dy = y - viewer.eyeY();
        double dz = z - viewer.z();
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (distance < 1.0e-3) return true;
        double yaw = Math.toRadians(viewer.yaw());
        double pitch = Math.toRadians(viewer.pitch());
        double flat = Math.cos(pitch);
        double dot = (-Math.sin(yaw) * flat * dx - Math.sin(pitch) * dy + Math.cos(yaw) * flat * dz) / distance;
        return dot >= look(distance);
    }

    private static boolean clear(RadarGround ground, Body viewer, double x, double y, double z) {
        return !FlashLineOfSight.crosses(viewer.x(), viewer.eyeY(), viewer.z(), x, y, z, ground::dark);
    }

    /** Whether this place itself is seen, such as the planted C4. */
    public static boolean sees(RadarGround ground, Body viewer, double x, double y, double z) {
        return ground != null && looksAt(viewer, x, y, z) && clear(ground, viewer, x, y, z);
    }

    /** Whether something of this player is seen: head, chest, both shoulders or legs. */
    public static boolean sees(RadarGround ground, Body viewer, Body target) {
        if (ground == null) return false;
        double chest = target.feetY() + 1.0;
        if (!looksAt(viewer, target.x(), target.eyeY(), target.z()) && !looksAt(viewer, target.x(), chest, target.z())) return false;
        if (clear(ground, viewer, target.x(), target.eyeY(), target.z()) || clear(ground, viewer, target.x(), chest, target.z())
                || clear(ground, viewer, target.x(), target.feetY() + 0.3, target.z())) return true;
        double dx = target.x() - viewer.x();
        double dz = target.z() - viewer.z();
        double far = Math.hypot(dx, dz);
        if (far < 1.0e-3) return false;
        double sideX = -dz / far * 0.3;
        double sideZ = dx / far * 0.3;
        return clear(ground, viewer, target.x() + sideX, chest, target.z() + sideZ)
                || clear(ground, viewer, target.x() - sideX, chest, target.z() - sideZ);
    }

    /** A new round: nobody remembers anything. */
    public void forget() { tracks.clear(); }

    /**
     * @param viewers the living players of this side
     * @param enemies the living enemies; whoever is missing here is forgotten
     */
    public void look(RadarGround ground, Map<UUID, Body> viewers, Map<UUID, Body> enemies, Smoke smoke, long tick) {
        tracks.keySet().retainAll(enemies.keySet());
        enemies.forEach((id, enemy) -> {
            boolean seen = false;
            for (Map.Entry<UUID, Body> viewer : viewers.entrySet()) {
                if (!sees(ground, viewer.getValue(), enemy) || smoke.between(viewer.getKey(), id)) continue;
                seen = true;
                break;
            }
            Track track = tracks.get(id);
            if (seen) {
                if (track == null) tracks.put(id, track = new Track());
                track.x = enemy.x();
                track.y = enemy.feetY();
                track.z = enemy.z();
                track.at = tick;
                track.now = true;
            } else if (track != null) {
                track.now = false;
                if (tick - track.at > REMEMBERED_TICKS) tracks.remove(id);
            }
        });
    }

    /** @param keys numbers that stand for the enemies, so that a client can tell one from the other but not who it is */
    public Collection<Spotted> spotted(Map<UUID, Integer> keys, long tick) {
        java.util.List<Spotted> all = new java.util.ArrayList<>();
        tracks.forEach((id, track) -> all.add(new Spotted(keys.getOrDefault(id, 0), track.x, track.y, track.z,
                track.now ? 0 : (int) Math.max(1, tick - track.at))));
        all.sort(java.util.Comparator.comparingInt(Spotted::key));
        return all;
    }
}
