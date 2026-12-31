package cn.yaoguang.taczbridge.throwables;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * How the fire of a molotov or an incendiary grenade spreads and burns, without any world of its own.
 * <p>
 * Numbers from convars.txt (SteamTracking/GameTracking-CS2, 980913a3), a unit is 0.0254 blocks:
 * inferno_max_flames 16, inferno_flame_spacing 42, inferno_max_range 150 and _ct 110, inferno_flame_lifetime 7 and
 * _incendiary 5.5, inferno_initial_spawn_interval 0.02, inferno_child_spawn_interval_multiplier 0.1,
 * inferno_max_child_spawn_interval 0.5, inferno_child_spawn_max_depth 4, inferno_per_flame_spawn_duration 3,
 * inferno_spawn_angle 45, inferno_spread_speed_mult 1 and _ct 10, inferno_damage 40 each inferno_damage_timer 0.2.
 * How they work together is our own reading of their names, and so is how near a flame burns somebody.
 */
public final class Cs2Inferno {
    public static final int MAX_FLAMES = 16;
    public static final double SPACING = 42 * 0.0254;
    public static final double DAMAGE = 40 * 0.2;
    /** Game ticks between two times it hurts. */
    public static final int DAMAGE_TICKS = 4;
    private static final double FIRST_INTERVAL = 0.02;
    private static final double INTERVAL_MORE = 0.1;
    private static final double INTERVAL_MOST = 0.5;
    private static final int MAX_DEPTH = 4;
    private static final double SPREADS_FOR = 3.0;
    private static final double TURN = Math.toRadians(45);
    private static final int TRIES_PER_TICK = 16;
    /** Half the spacing, so that nobody stands unhurt between two flames. */
    private static final double REACH = SPACING / 2;
    private static final double ABOVE = 1.4;
    private static final double BELOW = 0.6;
    /** How high above the floor a flame looks for its way. */
    private static final double KNEE = 0.6;

    /** The blocks and the smoke around the fire. */
    public interface Place {
        /** @return the height of the floor at x, z that a flame at the height y reaches by a step up or a small drop, NaN without one */
        double floor(double x, double y, double z);

        boolean clear(double x1, double y1, double z1, double x2, double y2, double z2);

        boolean smoke(double x, double y, double z);
    }

    public static final class Flame {
        /** Counts up from 0 within a fire. */
        public final int number;
        public final double x;
        public final double y;
        public final double z;
        final double angle;
        final int depth;
        final double born;
        double next;
        double interval = FIRST_INTERVAL;

        Flame(int number, double x, double y, double z, double angle, int depth, double born) {
            this.number = number;
            this.x = x;
            this.y = y;
            this.z = z;
            this.angle = angle;
            this.depth = depth;
            this.born = born;
            this.next = born + FIRST_INTERVAL;
        }
    }

    private final boolean incendiary;
    private final Place place;
    private final Random random;
    private final double range;
    private final double speed;
    private final double lifetime;
    private final double x;
    private final double z;
    private final List<Flame> flames = new ArrayList<>();
    /** With those that are out: what has burned does not catch fire again. */
    private int lit;
    private double time;

    /** @param y the floor below the bottle, see {@link Place#floor} */
    public Cs2Inferno(boolean incendiary, double x, double y, double z, Place place, Random random) {
        this.incendiary = incendiary;
        this.place = place;
        this.random = random;
        this.x = x;
        this.z = z;
        range = (incendiary ? 110 : 150) * 0.0254;
        speed = incendiary ? 10 : 1;
        lifetime = incendiary ? 5.5 : 7.0;
        if (!place.smoke(x, y + KNEE, z)) light(new Flame(0, x, y, z, Double.NaN, 0, 0.0));
    }

    private void light(Flame flame) {
        flames.add(flame);
        lit++;
    }

    public List<Flame> flames() { return flames; }

    public boolean incendiary() { return incendiary; }

    public boolean out() { return flames.isEmpty() || time >= lifetime; }

    public double left() { return Math.max(0.0, lifetime - time); }

    /** @return the flames that a smoke has put out just now */
    public List<Flame> smother() {
        List<Flame> gone = new ArrayList<>();
        for (Flame flame : flames) if (place.smoke(flame.x, flame.y + KNEE, flame.z)) gone.add(flame);
        flames.removeAll(gone);
        return gone;
    }

    /** @param seconds since the last time. @return the flames that are new */
    public List<Flame> tick(double seconds) {
        time += seconds;
        List<Flame> fresh = new ArrayList<>();
        int tries = TRIES_PER_TICK;
        for (int i = 0; i < flames.size() && lit < MAX_FLAMES && tries > 0; i++) {
            Flame parent = flames.get(i);
            if (parent.depth >= MAX_DEPTH) continue;
            while (tries > 0 && lit < MAX_FLAMES && parent.next <= time && parent.next <= parent.born + SPREADS_FOR) {
                tries--;
                Flame child = child(parent);
                if (child != null) {
                    light(child);
                    fresh.add(child);
                    parent.interval = Math.min(INTERVAL_MOST, parent.interval + INTERVAL_MORE);
                }
                parent.next += parent.interval / speed;
            }
        }
        return fresh;
    }

    private Flame child(Flame parent) {
        double angle = Double.isNaN(parent.angle) ? random.nextDouble() * 2 * Math.PI : parent.angle + (random.nextDouble() * 2 - 1) * TURN;
        double far = SPACING * (1.0 + 0.25 * random.nextDouble());
        double atX = parent.x + Math.cos(angle) * far;
        double atZ = parent.z + Math.sin(angle) * far;
        if (Math.hypot(atX - x, atZ - z) > range) return null;
        double atY = place.floor(atX, parent.y, atZ);
        if (Double.isNaN(atY)) return null;
        for (Flame other : flames) {
            if (Math.abs(other.y - atY) < 1.5 && Math.hypot(other.x - atX, other.z - atZ) < SPACING) return null;
        }
        double over = Math.max(parent.y, atY) + KNEE;
        if (!place.clear(parent.x, over, parent.z, atX, over, atZ) || place.smoke(atX, atY + KNEE, atZ)) return null;
        return new Flame(lit, atX, atY, atZ, angle, parent.depth + 1, time);
    }

    /** Whether a body of this half width with its feet there stands in a flame. */
    public boolean burns(double bodyX, double feetY, double bodyZ, double half) {
        for (Flame flame : flames) {
            if (feetY - flame.y > ABOVE || flame.y - feetY > BELOW) continue;
            double dx = Math.max(0.0, Math.abs(bodyX - flame.x) - half);
            double dz = Math.max(0.0, Math.abs(bodyZ - flame.z) - half);
            if (dx * dx + dz * dz > REACH * REACH) continue;
            // A door or a pane of glass is thinner than the flame reaches.
            if (Math.hypot(bodyX - flame.x, bodyZ - flame.z) < 0.05 || place.clear(flame.x, flame.y + KNEE, flame.z, bodyX, feetY + KNEE, bodyZ)) return true;
        }
        return false;
    }
}
