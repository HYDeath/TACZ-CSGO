package com.tacz.guns.client.bridge;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Client-side CS2-style C4 blast. Smoke is {@code LARGE_SMOKE} placed on a stem
 * and a wider cap. Campfire smoke is not used: those sprites are scaled up and
 * keep rising, so a cap smears into a cone. 26.3 drops ordinary particles past
 * 32 blocks, which cut the cap off, so every puff is forced.
 */
@Environment(EnvType.CLIENT)
public final class C4ExplosionClient {
    private static final List<Burst> ACTIVE = new ArrayList<>();

    private C4ExplosionClient() {}

    public static void play(Vec3 origin) {
        Minecraft client = Minecraft.getInstance();
        client.execute(() -> ACTIVE.add(new Burst(origin.add(0.0, C4MushroomCloud.originLift(), 0.0))));
    }

    public static void tick(Minecraft client) {
        Level level = client.level;
        if (!(level instanceof ClientLevel clientLevel)) {
            ACTIVE.clear();
            return;
        }
        Iterator<Burst> iterator = ACTIVE.iterator();
        while (iterator.hasNext()) {
            Burst burst = iterator.next();
            burst.tick(clientLevel);
            if (burst.done()) iterator.remove();
        }
    }

    private static void puff(ClientLevel level, SimpleParticleType type,
                             double x, double y, double z, double vx, double vy, double vz) {
        if (type == ParticleTypes.LARGE_SMOKE || type == ParticleTypes.SMOKE) {
            // More than ten thousand of them live at once: looking for walls for each would take most of a tick.
            var smoke = Minecraft.getInstance().particleEngine.createParticle(type, x, y, z, vx, vy, vz);
            if (smoke != null) smoke.hasPhysics = false;
            return;
        }
        level.addAlwaysVisibleParticle(type, true, x, y, z, vx, vy, vz);
    }

    private static final class Burst {
        private final Vec3 origin;
        private int tick;

        private Burst(Vec3 origin) {
            this.origin = origin;
        }

        private boolean done() {
            return tick > C4MushroomCloud.DURATION_TICKS;
        }

        private void tick(ClientLevel level) {
            ThreadLocalRandom random = ThreadLocalRandom.current();
            if (tick == 0) {
                puff(level, ParticleTypes.EXPLOSION_EMITTER, origin.x, origin.y + 0.4, origin.z, 0, 0, 0);
                puff(level, ParticleTypes.EXPLOSION, origin.x, origin.y + 1.1, origin.z, 0, 0, 0);
                for (int i = 0; i < 28; i++) {
                    double angle = random.nextDouble() * Math.PI * 2;
                    double speed = 0.08 + random.nextDouble() * 0.22;
                    puff(level, ParticleTypes.FLAME,
                            origin.x, origin.y + 0.4, origin.z,
                            Math.cos(angle) * speed,
                            0.05 + random.nextDouble() * 0.28,
                            Math.sin(angle) * speed);
                    if (i % 4 == 0) {
                        puff(level, ParticleTypes.LAVA, origin.x, origin.y + 0.3, origin.z,
                                (random.nextDouble() - 0.5) * 0.4, 0.15, (random.nextDouble() - 0.5) * 0.4);
                    }
                }
            }

            double shock = 1.4 + tick * 0.85;
            if (shock <= C4MushroomCloud.shockwaveMaxRadius()) {
                int points = Math.max(10, (int) (shock * 2.4));
                for (int i = 0; i < points; i++) {
                    double angle = Math.PI * 2 * i / points;
                    double x = origin.x + shock * Math.cos(angle);
                    double z = origin.z + shock * Math.sin(angle);
                    puff(level, ParticleTypes.SMOKE, x, origin.y + 0.15, z,
                            Math.cos(angle) * 0.08, 0.01, Math.sin(angle) * 0.08);
                    if (i % 5 == 0 && shock < 5.0) {
                        puff(level, ParticleTypes.FLAME, x, origin.y + 0.2, z, 0, 0.02, 0);
                    }
                }
            }

            spawnStem(level, random);
            spawnCap(level, random);
            tick++;
        }

        private void spawnStem(ClientLevel level, ThreadLocalRandom random) {
            double height = C4MushroomCloud.height(tick);
            if (height < 0.4) {
                return;
            }
            int layers = C4MushroomCloud.stemLayers();
            double stemRadius = C4MushroomCloud.stemRadius();
            for (int layer = 0; layer < layers; layer++) {
                double along = (layer + 1.0) / layers;
                double y = origin.y + height * along;
                double radius = stemRadius * (0.72 + 0.45 * along);
                int points = 8;
                for (int i = 0; i < points; i++) {
                    double angle = Math.PI * 2 * i / points + tick * 0.15;
                    double jitter = (random.nextDouble() - 0.5) * 0.25;
                    double x = origin.x + Math.cos(angle) * (radius + jitter);
                    double z = origin.z + Math.sin(angle) * (radius + jitter);
                    puff(level, ParticleTypes.LARGE_SMOKE, x, y, z,
                            Math.cos(angle) * 0.01, 0.012, Math.sin(angle) * 0.01);
                    if (i % 2 == 0) {
                        puff(level, ParticleTypes.SQUID_INK,
                                origin.x + Math.cos(angle) * radius * 0.35,
                                y,
                                origin.z + Math.sin(angle) * radius * 0.35,
                                0, 0.02, 0);
                    }
                }
                if (along < 0.55) {
                    puff(level, ParticleTypes.FLAME,
                            origin.x + (random.nextDouble() - 0.5) * stemRadius,
                            y,
                            origin.z + (random.nextDouble() - 0.5) * stemRadius,
                            0, 0.03, 0);
                }
            }
        }

        private void spawnCap(ClientLevel level, ThreadLocalRandom random) {
            if (!C4MushroomCloud.capVisible(tick)) {
                return;
            }
            double capRadius = C4MushroomCloud.topRadius(tick);
            if (capRadius < 0.4) {
                return;
            }
            double neck = origin.y + C4MushroomCloud.height(tick);
            int rings = C4MushroomCloud.capRings();
            double dome = C4MushroomCloud.capDome();
            if (C4MushroomCloud.capIncludesCenter()) {
                puff(level, ParticleTypes.LARGE_SMOKE, origin.x, neck + dome, origin.z, 0, 0.01, 0);
                puff(level, ParticleTypes.SQUID_INK, origin.x, neck + dome * 0.35, origin.z, 0, 0.01, 0);
            }
            for (int ring = 1; ring <= rings; ring++) {
                double u = ring / (double) rings;
                double ringRadius = capRadius * u;
                double domeY = Math.sqrt(Math.max(0.0, 1.0 - u * u)) * dome;
                double curl = u > 0.7 ? (u - 0.7) * 4.2 : 0.0;
                double y = neck + domeY - curl;
                int points = Math.max(C4MushroomCloud.capDiskPoints(), (int) (ringRadius * 5.0));
                for (int j = 0; j < points; j++) {
                    double angle = Math.PI * 2 * j / points + random.nextDouble() * 0.08;
                    double x = origin.x + Math.cos(angle) * ringRadius;
                    double z = origin.z + Math.sin(angle) * ringRadius;
                    puff(level, ParticleTypes.LARGE_SMOKE, x, y, z,
                            Math.cos(angle) * 0.02, 0.008, Math.sin(angle) * 0.02);
                    if (u > 0.55 && j % 3 == 0) {
                        puff(level, ParticleTypes.FLAME, x, y - 0.45, z, 0, 0.01, 0);
                    }
                    if (u > 0.8 && j % 2 == 0) {
                        puff(level, ParticleTypes.SMOKE, x, y - curl * 0.4, z,
                                Math.cos(angle) * 0.03, -0.01, Math.sin(angle) * 0.03);
                    }
                }
            }
        }
    }
}
