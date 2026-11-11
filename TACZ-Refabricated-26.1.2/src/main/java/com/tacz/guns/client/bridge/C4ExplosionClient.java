package com.tacz.guns.client.bridge;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

@Environment(EnvType.CLIENT)
public final class C4ExplosionClient {
   private static final List<C4ExplosionClient.Burst> ACTIVE = new ArrayList<>();

   private C4ExplosionClient() {
   }

   public static void play(Vec3 origin) {
      Minecraft client = Minecraft.getInstance();
      client.execute(() -> ACTIVE.add(new C4ExplosionClient.Burst(origin.add(0.0, C4MushroomCloud.originLift(), 0.0))));
   }

   public static void tick(Minecraft client) {
      Level level = client.level;
      if (level == null) {
         ACTIVE.clear();
      } else {
         Iterator<C4ExplosionClient.Burst> iterator = ACTIVE.iterator();

         while (iterator.hasNext()) {
            C4ExplosionClient.Burst burst = iterator.next();
            burst.tick(level);
            if (burst.done()) {
               iterator.remove();
            }
         }
      }
   }

   private static final class Burst {
      private final Vec3 origin;
      private int tick;

      private Burst(Vec3 origin) {
         this.origin = origin;
      }

      private boolean done() {
         return this.tick > 40;
      }

      private void tick(Level level) {
         ThreadLocalRandom random = ThreadLocalRandom.current();
         if (this.tick == 0) {
            level.addParticle(ParticleTypes.EXPLOSION_EMITTER, this.origin.x, this.origin.y, this.origin.z, 0.0, 0.0, 0.0);
            level.addParticle(ParticleTypes.EXPLOSION_EMITTER, this.origin.x, this.origin.y + 0.8, this.origin.z, 0.0, 0.0, 0.0);
            level.addParticle(ParticleTypes.EXPLOSION, this.origin.x, this.origin.y + 1.2, this.origin.z, 0.0, 0.0, 0.0);
            level.addParticle(ParticleTypes.FIREWORK, this.origin.x, this.origin.y + 1.4, this.origin.z, 0.0, 0.05, 0.0);

            for (int i = 0; i < 36; i++) {
               level.addParticle(
                  ParticleTypes.FLAME,
                  this.origin.x + (random.nextDouble() - 0.5) * 2.2,
                  this.origin.y + random.nextDouble() * 1.4,
                  this.origin.z + (random.nextDouble() - 0.5) * 2.2,
                  (random.nextDouble() - 0.5) * 0.45,
                  random.nextDouble() * 0.4,
                  (random.nextDouble() - 0.5) * 0.45
               );
               level.addParticle(ParticleTypes.LAVA, this.origin.x, this.origin.y + 0.5, this.origin.z, 0.0, 0.0, 0.0);
            }
         }

         double radius = 1.0 + this.tick * 1.75;
         if (radius <= C4MushroomCloud.shockwaveMaxRadius()) {
            int points = Math.max(16, (int)(radius * 10.0));

            for (int i = 0; i < points; i++) {
               double angle = (Math.PI * 2) * i / points;
               double x = this.origin.x + radius * Math.cos(angle);
               double z = this.origin.z + radius * Math.sin(angle);
               level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, x, this.origin.y + 0.3, z, 0.0, 0.01, 0.0);
               if (radius < 6.0) {
                  level.addParticle(ParticleTypes.FLAME, x, this.origin.y + 0.25, z, 0.0, 0.01, 0.0);
               }
            }
         }

         double height = C4MushroomCloud.height(this.tick);
         double spread = C4MushroomCloud.spread(this.tick);
         int layers = C4MushroomCloud.stemLayers();
         double stemSpread = C4MushroomCloud.stemCoreSpread();

         for (int layer = 0; layer < layers; layer++) {
            double y = this.origin.y + height * (layer + 1) / layers;

            for (int i = 0; i < 4; i++) {
               double x = this.origin.x + (random.nextDouble() - 0.5) * stemSpread;
               double z = this.origin.z + (random.nextDouble() - 0.5) * stemSpread;
               level.addParticle(ParticleTypes.FLAME, x, y, z, 0.0, 0.04, 0.0);
               level.addParticle(ParticleTypes.LARGE_SMOKE, x, y, z, 0.0, 0.02, 0.0);
               if (layer > layers / 2) {
                  level.addParticle(ParticleTypes.SQUID_INK, x, y, z, 0.0, 0.01, 0.0);
               }
            }
         }

         this.spawnNightFire(level, random);
         if (C4MushroomCloud.capVisible(this.tick)) {
            double topRadius = Math.max(C4MushroomCloud.topRadius(this.tick), spread);
            double capY = this.origin.y + height + C4MushroomCloud.capLift();
            int rings = C4MushroomCloud.capRings();
            if (C4MushroomCloud.capIncludesCenter()) {
               level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, this.origin.x, capY, this.origin.z, 0.0, 0.02, 0.0);
               level.addParticle(ParticleTypes.FLAME, this.origin.x, capY, this.origin.z, 0.0, 0.03, 0.0);
               int disk = C4MushroomCloud.capDiskPoints();

               for (int j = 0; j < disk; j++) {
                  double angle = (Math.PI * 2) * j / disk;
                  double diskR = topRadius * 0.22;
                  double cx = this.origin.x + diskR * Math.cos(angle);
                  double cz = this.origin.z + diskR * Math.sin(angle);
                  level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, cx, capY, cz, 0.0, 0.02, 0.0);
               }
            }

            for (int ring = 0; ring <= rings; ring++) {
               double ringR = topRadius * ring / rings;
               int points = ring == 0 ? C4MushroomCloud.capDiskPoints() : Math.max(8, ring * 6);

               for (int j = 0; j < points; j++) {
                  double angle = (Math.PI * 2) * j / points + random.nextDouble() * 0.2;
                  double cx = this.origin.x + ringR * Math.cos(angle);
                  double cz = this.origin.z + ringR * Math.sin(angle);
                  double lift = capY + (random.nextDouble() - 0.3) * 0.35;
                  level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, cx, lift, cz, 0.0, 0.02, 0.0);
                  level.addParticle(ParticleTypes.FLAME, cx, lift, cz, 0.0, 0.03, 0.0);
                  if (j % 3 == 0) {
                     level.addParticle(ParticleTypes.SOUL_FIRE_FLAME, cx, lift + 0.1, cz, 0.0, 0.02, 0.0);
                  }
               }
            }
         }

         this.tick++;
      }

      private void spawnNightFire(Level level, ThreadLocalRandom random) {
         level.addParticle(
            ParticleTypes.FLAME,
            this.origin.x + (random.nextDouble() - 0.5) * 2.8,
            this.origin.y + 0.25,
            this.origin.z + (random.nextDouble() - 0.5) * 2.8,
            0.0,
            0.04,
            0.0
         );
         double column = C4MushroomCloud.height(this.tick);

         for (int i = 0; i < 3; i++) {
            level.addParticle(
               ParticleTypes.FLAME,
               this.origin.x + (random.nextDouble() - 0.5) * 0.6,
               this.origin.y + random.nextDouble() * Math.max(0.6, column),
               this.origin.z + (random.nextDouble() - 0.5) * 0.6,
               0.0,
               0.05,
               0.0
            );
         }
      }
   }
}
