package cn.yaoguang.taczbridge.objective;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Folia-safe C4 flash and a light stem. The full mushroom lives on the
 * client so the two sides do not fight the particle quota.
 */
public final class C4ExplosionVisual {
    private static final int DURATION_TICKS = C4MushroomCloud.DURATION_TICKS;

    private C4ExplosionVisual() {
    }

    public static void play(Plugin plugin, Location center) {
        World world = center == null ? null : center.getWorld();
        if (plugin == null || world == null) return;
        Location origin = center.clone().add(0.0, C4MushroomCloud.originLift(), 0.0);
        spawnFlash(world, origin);
        int[] tick = {0};
        plugin.getServer().getRegionScheduler().runAtFixedRate(plugin, world,
                origin.getBlockX() >> 4, origin.getBlockZ() >> 4,
                task -> {
                    if (tick[0] > DURATION_TICKS) {
                        task.cancel();
                        return;
                    }
                    spawnColumn(world, origin, tick[0]);
                    tick[0]++;
                }, 1L, 1L);
    }

    private static void spawnFlash(World world, Location origin) {
        force(world, Particle.EXPLOSION_EMITTER, origin, 2, 0.35, 0.25, 0.35, 0);
        force(world, Particle.FLASH, origin.clone().add(0, 0.8, 0), 1, 0, 0, 0, 0, Color.WHITE);
        force(world, Particle.FLAME, origin, 12, 0.4, 0.3, 0.4, 0.04);
    }

    private static void spawnColumn(World world, Location origin, int tick) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        double column = C4MushroomCloud.height(tick);
        int layers = Math.max(2, C4MushroomCloud.stemLayers() / 2);
        for (int i = 0; i < layers; i++) {
            double y = column * (i + 1) / layers;
            Location ember = origin.clone().add(
                    (random.nextDouble() - 0.5) * C4MushroomCloud.stemCoreSpread(),
                    y,
                    (random.nextDouble() - 0.5) * C4MushroomCloud.stemCoreSpread());
            force(world, Particle.FLAME, ember, 1, 0.03, 0.06, 0.03, 0.015);
            if (i % 2 == 0) {
                force(world, Particle.LARGE_SMOKE, ember, 1, 0.08, 0.08, 0.08, 0.01);
            }
        }
    }

    private static void force(World world, Particle particle, Location loc,
                              int count, double ox, double oy, double oz, double extra) {
        force(world, particle, loc, count, ox, oy, oz, extra, null);
    }

    private static void force(World world, Particle particle, Location loc,
                              int count, double ox, double oy, double oz, double extra, Object data) {
        world.spawnParticle(particle, loc, count, ox, oy, oz, extra, dataFor(particle, data), true);
    }

    static Object dataFor(Particle particle, Object data) {
        if (data != null) return data;
        return particle == Particle.FLASH ? Color.WHITE : null;
    }
}
