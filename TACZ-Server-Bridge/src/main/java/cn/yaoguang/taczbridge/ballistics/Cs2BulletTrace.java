package cn.yaoguang.taczbridge.ballistics;

import cn.yaoguang.taczbridge.cs2data.Cs2Accuracy;
import cn.yaoguang.taczbridge.cs2data.Cs2DamagePipeline;
import cn.yaoguang.taczbridge.cs2data.Cs2Materials;
import cn.yaoguang.taczbridge.cs2data.Cs2WeaponDefinition;
import cn.yaoguang.taczbridge.damage.GunDamageResolver;
import cn.yaoguang.taczbridge.damage.HitZones;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The way of one CS2 bullet in a match: through bodies and thin walls until its damage is used up. */
public final class Cs2BulletTrace {
    /** A body is thinner in CS2 than the 0.6 blocks of a Minecraft player. */
    private static final double BODY_THICKNESS_CS = 14.0;
    private static final double GAP = 0.01;

    /** Somebody who can be hit, where the shooter saw them. */
    public record Target(LivingEntity entity, BoundingBox box) {}

    /**
     * @param damage      after distance, walls and hit zone, before armour
     * @param throughWall the bullet went through a wall on its way
     */
    public record Hit(LivingEntity target, double damage, GunDamageResolver.HitZone zone, double distance,
                      boolean throughWall) {}

    public record Wall(Vector position, Block block, BlockFace face) {}

    public record Result(List<Hit> hits, List<Wall> walls, Location end) {}

    private Cs2BulletTrace() {}

    public static Result trace(Location eye, Vector direction, Cs2WeaponDefinition weapon,
                               Cs2Materials materials, List<Target> targets, Barriers barriers) {
        World world = eye.getWorld();
        Vector dir = direction.clone().normalize();
        Vector start = eye.toVector();
        double range = weapon.maxRangeBlocks();
        double damage = weapon.baseDamage;
        double at = 0.0;
        double measuredTo = 0.0;
        int surfacesLeft = weapon.maxSurfaces;
        List<Hit> hits = new ArrayList<>();
        List<Wall> walls = new ArrayList<>();
        Set<LivingEntity> passed = new HashSet<>();

        for (int step = 0; step < 48 && at < range; step++) {
            Vector from = start.clone().add(dir.clone().multiply(at));
            RayTraceResult block = barriers.trace(world, from.toLocation(world), dir, range - at);
            boolean solid = block != null && block.getHitBlock() != null && block.getHitPosition() != null;
            double blockAt = solid ? at + from.distance(block.getHitPosition()) : range;

            Target target = null;
            double targetAt = blockAt;
            for (Target candidate : targets) {
                if (passed.contains(candidate.entity())) continue;
                double entry = entry(candidate.box(), start, dir);
                if (entry < at - GAP || entry > targetAt) continue;
                target = candidate;
                targetAt = entry;
            }
            if (target != null) {
                damage *= falloff(weapon, targetAt - measuredTo);
                measuredTo = at = Math.max(at, targetAt);
                GunDamageResolver.HitZone zone = zone(target.box(), start, dir, targetAt);
                hits.add(new Hit(target.entity(), damage * Cs2DamagePipeline.hitboxMultiplier(weapon, zone),
                        zone, targetAt, !walls.isEmpty()));
                passed.add(target.entity());
                damage = surfacesLeft-- <= 0 ? 0.0 : BulletPenetration.damageAfter(damage,
                        weapon.penetrationPower, BODY_THICKNESS_CS, Cs2Materials.FLESH, Cs2Materials.FLESH);
                if (damage <= 0.0) return new Result(hits, walls, point(world, start, dir, at));
                continue;
            }
            if (!solid) break;
            Block hitBlock = block.getHitBlock();
            if (hitBlock.getType().name().endsWith("_LEAVES")) {
                at = blockAt + 0.05;
                continue;
            }
            damage *= falloff(weapon, blockAt - measuredTo);
            measuredTo = blockAt;
            walls.add(new Wall(block.getHitPosition(), hitBlock, block.getHitBlockFace()));
            Span span = surfacesLeft-- <= 0 ? null : solidFrom(world, start, dir, blockAt, barriers);
            damage = span == null ? 0.0 : BulletPenetration.damageAfter(damage, weapon.penetrationPower,
                    (span.to() - blockAt) / Cs2Accuracy.BLOCKS_PER_CS_UNIT,
                    materials.of(hitBlock.getType().name()), materials.of(span.block()));
            if (damage <= 0.0) return new Result(hits, walls, point(world, start, dir, blockAt));
            at = span.to() + 0.001;
        }
        return new Result(hits, walls, point(world, start, dir, range));
    }

    /** The first body on this line, for weapons that stop there; the damage is for the caller. */
    public static Hit first(List<Target> targets, Location eye, Vector direction, double range) {
        Vector start = eye.toVector();
        Vector dir = direction.clone().normalize();
        Target first = null;
        double at = range;
        for (Target candidate : targets) {
            double entry = entry(candidate.box(), start, dir);
            if (entry > at) continue;
            first = candidate;
            at = entry;
        }
        return first == null ? null : new Hit(first.entity(), 0.0, zone(first.box(), start, dir, at), at, false);
    }

    /** Distance to the box, or infinity. A shooter who stands inside it hits at once. */
    static double entry(BoundingBox box, Vector start, Vector dir) {
        double[] span = span(box, start, dir);
        return span == null ? Double.POSITIVE_INFINITY : Math.max(0.0, span[0]);
    }

    private static GunDamageResolver.HitZone zone(BoundingBox box, Vector start, Vector dir, double at) {
        return HitZones.resolve(start.getX(), start.getY(), start.getZ(), dir.getX(), dir.getY(), dir.getZ(),
                box.getCenterX(), box.getMinY(), box.getCenterZ(), box.getHeight(),
                start.getY() + dir.getY() * at);
    }

    private static double falloff(Cs2WeaponDefinition weapon, double blocks) {
        return Math.pow(weapon.rangeModifier,
                Math.max(0.0, blocks) / Cs2Accuracy.BLOCKS_PER_CS_UNIT / weapon.rangeIntervalCsUnits);
    }

    private static Location point(World world, Vector start, Vector dir, double at) {
        return start.clone().add(dir.clone().multiply(at)).toLocation(world);
    }

    record Span(double from, double to, String block) {}

    /** The solid stretch that begins at {@code at}, or null when no bullet gets through it. */
    private static Span solidFrom(World world, Vector start, Vector dir, double at, Barriers barriers) {
        double reach = BulletPenetration.MAX_THICKNESS_CS * Cs2Accuracy.BLOCKS_PER_CS_UNIT;
        Vector a = start.clone().add(dir.clone().multiply(at));
        Vector b = a.clone().add(dir.clone().multiply(reach));
        List<Span> spans = new ArrayList<>();
        for (int x = floorMin(a.getX(), b.getX()); x <= floorMax(a.getX(), b.getX()); x++) {
            for (int y = floorMin(a.getY(), b.getY()) - 1; y <= floorMax(a.getY(), b.getY()); y++) {
                for (int z = floorMin(a.getZ(), b.getZ()); z <= floorMax(a.getZ(), b.getZ()); z++) {
                    Block block = world.getBlockAt(x, y, z);
                    if (block.isPassable() || barriers.skips(block.getType())) continue;
                    for (BoundingBox part : block.getCollisionShape().getBoundingBoxes()) {
                        double[] span = span(part.clone().shift(x, y, z), start, dir);
                        if (span != null) spans.add(new Span(span[0], span[1], block.getType().name()));
                    }
                }
            }
        }
        return join(spans, at, at + reach);
    }

    /** Joins the pieces that touch each other from {@code at} on. */
    static Span join(List<Span> spans, double at, double limit) {
        List<Span> sorted = new ArrayList<>(spans);
        sorted.sort(Comparator.comparingDouble(Span::from));
        double end = at;
        String last = null;
        for (Span span : sorted) {
            if (span.to() <= at + GAP / 10.0) continue;
            if (span.from() > end + GAP) break;
            if (span.to() > end) {
                end = span.to();
                last = span.block();
            }
        }
        return last == null || end >= limit ? null : new Span(at, end, last);
    }

    /** Where the line enters and leaves the box, or null when it misses or the box lies behind. */
    static double[] span(BoundingBox box, Vector start, Vector dir) {
        double[] range = {Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY};
        if (!clip(range, start.getX(), dir.getX(), box.getMinX(), box.getMaxX())
                || !clip(range, start.getY(), dir.getY(), box.getMinY(), box.getMaxY())
                || !clip(range, start.getZ(), dir.getZ(), box.getMinZ(), box.getMaxZ())) return null;
        return range[1] < 0.0 ? null : range;
    }

    private static boolean clip(double[] range, double start, double dir, double min, double max) {
        if (Math.abs(dir) < 1.0e-9) return start >= min && start <= max;
        double a = (min - start) / dir;
        double b = (max - start) / dir;
        range[0] = Math.max(range[0], Math.min(a, b));
        range[1] = Math.min(range[1], Math.max(a, b));
        return range[0] <= range[1];
    }

    private static int floorMin(double a, double b) { return (int) Math.floor(Math.min(a, b)); }

    private static int floorMax(double a, double b) { return (int) Math.floor(Math.max(a, b)); }
}
