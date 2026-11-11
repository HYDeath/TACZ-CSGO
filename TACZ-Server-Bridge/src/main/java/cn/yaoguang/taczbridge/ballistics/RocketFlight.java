package cn.yaoguang.taczbridge.ballistics;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

/**
 * Top-level rocket sim. A nested {@code TaczShootHandler$RocketFlight} was
 * missing from some published jars ({@code ClassNotFoundException} on RPG fire).
 *
 * <p>{@code gun_ammo.yml} {@code speed} is already TACZ JSON {@code bullet.speed / 20}
 * (blocks per tick). Do not divide by 20 again.
 */
public record RocketFlight(Location impact, int ticks) {
    /** Below this speed the rocket is treated as stalled and detonates immediately. */
    public static final double STALL_SPEED = 0.05;
    public static final int RPG_LIFE_TICKS = 60;
    public static final int GRENADE_LAUNCHER_LIFE_TICKS = 100;

    public static RocketFlight at(Location impact, int ticks) {
        return new RocketFlight(impact.clone(), Math.max(0, ticks));
    }

    /** YAML {@code speed} is already blocks/tick. */
    public static double blocksPerTick(double yamlSpeed) {
        return Math.max(0.1, yamlSpeed);
    }

    public static int lifeTicks(double lifeSeconds) {
        return Math.max(1, (int) Math.round(lifeSeconds * 20.0));
    }

    public static int lifeTicksForAmmo(String ammoId) {
        if (ammoId != null && "tacz:40mm".equalsIgnoreCase(ammoId)) {
            return GRENADE_LAUNCHER_LIFE_TICKS;
        }
        return RPG_LIFE_TICKS;
    }

    public static double speedAfterTicks(double speed, double friction, int ticks) {
        double velocity = Math.max(0.0, speed);
        double drag = dragFactor(friction);
        int bounded = Math.max(0, ticks);
        for (int i = 0; i < bounded; i++) {
            velocity *= drag;
        }
        return velocity;
    }

    public static double travelAfterTicks(double speed, double friction, int ticks) {
        double velocity = Math.max(0.0, speed);
        double drag = dragFactor(friction);
        double traveled = 0.0;
        int bounded = Math.max(0, ticks);
        for (int i = 0; i < bounded; i++) {
            traveled += velocity;
            velocity *= drag;
        }
        return traveled;
    }

    public static double dragFactor(double friction) {
        return 1.0 - Math.max(0.0, Math.min(1.0, friction));
    }

    public static RocketFlight simulate(Player shooter, Location start, Vector initialVelocity,
                                        double speed, double gravity, double friction,
                                        double maxRange, int maxTicks, double hitBox) {
        World world = start.getWorld();
        if (world == null) return at(start, 0);
        Location position = start.clone();
        Vector velocity = initialVelocity.clone().normalize().multiply(Math.max(0.1, speed));
        double drag = dragFactor(friction);
        for (int tick = 0; tick < maxTicks; tick++) {
            double distance = Math.min(maxRange, velocity.length());
            if (distance <= STALL_SPEED) return at(position, tick + 1);
            Vector dir = velocity.clone().normalize();
            RayTraceResult block = world.rayTraceBlocks(position, dir, distance,
                    org.bukkit.FluidCollisionMode.NEVER, true);
            RayTraceResult entity = world.rayTraceEntities(position, dir, distance,
                    hitBox, candidate -> candidate instanceof LivingEntity && candidate != shooter);
            if (entity != null && entity.getHitPosition() != null
                    && (block == null || block.getHitPosition() == null
                    || entity.getHitPosition().distanceSquared(position.toVector())
                    <= block.getHitPosition().distanceSquared(position.toVector()))) {
                return at(entity.getHitPosition().toLocation(world), tick + 1);
            }
            if (block != null && block.getHitPosition() != null) {
                return at(block.getHitPosition().toLocation(world), tick + 1);
            }
            position.add(velocity.clone());
            velocity.multiply(drag).setY(velocity.getY() - gravity);
        }
        return at(position, maxTicks);
    }
}
