package com.tacz.guns.client.bridge;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.PoseStack.Pose;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public final class SmokeVisualStore {
   private static final int VERSION = 1;
   private static final int START = 1;
   private static final int SNAPSHOT = 2;
   private static final int REMOVE = 3;
   private static final int MAX_VOLUMES = 12;
   private static final int EXPAND_TICKS = 20;
   private static final int FADE_TICKS = 20;
   private static final int SLICES = 18;
   private static final int PUFFS = 28;
   private static final double HEIGHT = 4.2;
   private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("tacz", "textures/misc/cs_smoke.png");
   private static final Map<UUID, SmokeVisualStore.Volume> ACTIVE = new LinkedHashMap<>();

   private SmokeVisualStore() {
   }

   public static void apply(int version, int operation, UUID id, double x, double y, double z, double radius, int ageTicks, int durationTicks) {
      Minecraft client = Minecraft.getInstance();
      client.execute(() -> {
         if (version == 1 && id != null && operation >= 1 && operation <= 3) {
            if (operation == 3) {
               ACTIVE.remove(id);
            } else if (finite(x, y, z, radius) && !(radius < 2.0) && !(radius > 13.0) && ageTicks >= 0 && durationTicks > 0 && ageTicks < durationTicks) {
               if (!ACTIVE.containsKey(id) && ACTIVE.size() >= 12) {
                  Iterator<UUID> oldest = ACTIVE.keySet().iterator();
                  if (oldest.hasNext()) {
                     oldest.next();
                     oldest.remove();
                  }
               }

               ResourceKey<Level> dimension = client.level == null ? null : client.level.dimension();
               ACTIVE.put(id, new SmokeVisualStore.Volume(id, dimension, x, y, z, radius, ageTicks, durationTicks));
            }
         }
      });
   }

   public static void tick(Minecraft client) {
      if (client.level == null) {
         clear();
      } else {
         Iterator<SmokeVisualStore.Volume> iterator = ACTIVE.values().iterator();

         while (iterator.hasNext()) {
            SmokeVisualStore.Volume volume = iterator.next();
            if (volume.dimension != client.level.dimension() || ++volume.ageTicks >= volume.durationTicks) {
               iterator.remove();
            }
         }
      }
   }

   public static void collectSubmits(LevelRenderContext context) {
      Minecraft client = Minecraft.getInstance();
      if (client.level != null && !ACTIVE.isEmpty() && client.player != null) {
         if (!client.player.isSpectator()) {
            Camera camera = client.gameRenderer.getMainCamera();
            Vec3 cameraPos = camera.position();
            float partialTick = client.getDeltaTracker().getGameTimeDeltaPartialTick(true);
            PoseStack pose = context.poseStack();
            SubmitNodeCollector collector = context.submitNodeCollector();
            RenderType renderType = RenderTypes.entityTranslucent(TEXTURE, true);
            List<SmokeVisualStore.Billboard> billboards = new ArrayList<>();

            for (SmokeVisualStore.Volume volume : ACTIVE.values()) {
               if (volume.dimension == client.level.dimension()) {
                  float age = volume.ageTicks + partialTick;
                  float growth = (float)Math.min(1.0, age / 20.0F);
                  float currentRadius = (float)(volume.radius * (0.45 + 0.55 * growth));
                  float height = (float)(4.2 * (0.55 + 0.45 * growth));
                  float life = lifeAlpha(age, volume.durationTicks);
                  if (!(life < 0.003921569F)) {
                     double dx = cameraPos.x - volume.x;
                     double dy = cameraPos.y - volume.y;
                     double dz = cameraPos.z - volume.z;
                     double occupancy = occupancy(dx, dy, dz, currentRadius);
                     float disk = SmokeOverlayMath.diskFade(occupancy) * life;
                     if (!(disk < 0.003921569F)) {
                        billboards.add(new SmokeVisualStore.Billboard(volume.x, volume.y, volume.z, currentRadius * 1.1F, packedGray(1.0F * disk), cameraPos));
                        billboards.add(
                           new SmokeVisualStore.Billboard(
                              volume.x, volume.y + height * 0.12, volume.z, currentRadius * 0.95F, packedGray(1.0F * disk), cameraPos
                           )
                        );

                        for (int i = 0; i < 28; i++) {
                           long sample = mix(volume.seed + i * 17L);
                           double u = unit(sample);
                           double v = unit(mix(sample));
                           double w = unit(mix(sample ^ -7046029254386353131L));
                           double r = currentRadius * 0.72 * Math.sqrt(u);
                           double phi = (Math.PI * 2) * v;
                           double px = volume.x + r * Math.cos(phi);
                           double pz = volume.z + r * Math.sin(phi);
                           double py = volume.y + (w - 0.5) * height * 0.55;
                           float puffRadius = currentRadius * (0.48F + 0.22F * (float)unit(mix(sample + 3L)));
                           billboards.add(new SmokeVisualStore.Billboard(px, py, pz, puffRadius, packedGray(0.96F * disk), cameraPos));
                        }
                     }
                  }
               }
            }

            billboards.sort((a, b) -> Double.compare(b.distanceSqr, a.distanceSqr));

            for (SmokeVisualStore.Billboard billboard : billboards) {
               pose.pushPose();
               pose.translate(billboard.x - cameraPos.x, billboard.y - cameraPos.y, billboard.z - cameraPos.z);
               pose.mulPose(camera.rotation());
               PoseStack snapshot = copyPose(pose);
               float radius = billboard.radius;
               int color = billboard.color;
               collector.submitCustomGeometry(snapshot, renderType, (entry, buffer) -> drawDisk(entry, buffer, radius, color));
               pose.popPose();
            }
         }
      }
   }

   public static void renderOverlay(GuiGraphicsExtractor g, float partialTick) {
      Minecraft client = Minecraft.getInstance();
      if (client.level != null && client.player != null && !client.player.isSpectator() && !(client.player.getHealth() <= 0.0F)) {
         Camera camera = client.gameRenderer.getMainCamera();
         Vec3 cameraPos = camera.position();
         float strongest = 0.0F;

         for (SmokeVisualStore.Volume volume : ACTIVE.values()) {
            if (volume.dimension == client.level.dimension()) {
               float age = volume.ageTicks + partialTick;
               float growth = (float)Math.min(1.0, age / 20.0F);
               float currentRadius = (float)(volume.radius * (0.45 + 0.55 * growth));
               float life = lifeAlpha(age, volume.durationTicks);
               double occupancy = occupancy(cameraPos.x - volume.x, cameraPos.y - volume.y, cameraPos.z - volume.z, currentRadius);
               if (!(occupancy <= 0.0)) {
                  strongest = Math.max(strongest, SmokeOverlayMath.overlayAlpha(occupancy, life));
               }
            }
         }

         if (!(strongest < 0.003921569F)) {
            int alpha = Math.round(Math.min(0.995F, strongest) * 255.0F);
            g.fill(0, 0, g.guiWidth(), g.guiHeight(), alpha << 24 | 7764610);
         }
      }
   }

   public static boolean obscured() {
      Minecraft client = Minecraft.getInstance();
      if (client.level != null && client.player != null && !client.player.isSpectator() && !ACTIVE.isEmpty()) {
         Vec3 cameraPos = client.gameRenderer.getMainCamera().position();

         for (SmokeVisualStore.Volume volume : ACTIVE.values()) {
            if (volume.dimension == client.level.dimension()) {
               float growth = (float)Math.min(1.0, volume.ageTicks / 20.0F);
               float currentRadius = (float)(volume.radius * (0.45 + 0.55 * growth));
               double occupancy = occupancy(cameraPos.x - volume.x, cameraPos.y - volume.y, cameraPos.z - volume.z, currentRadius);
               if (occupancy > 0.08) {
                  return true;
               }
            }
         }

         return false;
      } else {
         return false;
      }
   }

   public static void clear() {
      ACTIVE.clear();
   }

   private static float lifeAlpha(float age, int durationTicks) {
      float remaining = durationTicks - age;
      return remaining >= 20.0F ? 1.0F : Math.max(0.0F, remaining / 20.0F);
   }

   private static double occupancy(double dx, double dy, double dz, double radius) {
      if (!(radius > 0.0)) {
         return 0.0;
      }

      double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
      return distance >= radius ? 0.0 : 1.0 - distance / radius;
   }

   private static void drawDisk(Pose pose, VertexConsumer buffer, float radius, int color) {
      int alpha = color >>> 24;
      int red = color >> 16 & 0xFF;
      int green = color >> 8 & 0xFF;
      int blue = color & 0xFF;

      for (int i = 0; i < 18; i++) {
         float a0 = (float)((Math.PI * 2) * i / 18.0);
         float a1 = (float)((Math.PI * 2) * (i + 1) / 18.0);
         float x0 = radius * (float)Math.cos(a0);
         float y0 = radius * (float)Math.sin(a0);
         float x1 = radius * (float)Math.cos(a1);
         float y1 = radius * (float)Math.sin(a1);
         vertex(buffer, pose, 0.0F, 0.0F, 0.5F, 0.5F, red, green, blue, alpha);
         vertex(buffer, pose, x0, y0, 0.5F + 0.5F * (float)Math.cos(a0), 0.5F + 0.5F * (float)Math.sin(a0), red, green, blue, alpha);
         vertex(buffer, pose, x1, y1, 0.5F + 0.5F * (float)Math.cos(a1), 0.5F + 0.5F * (float)Math.sin(a1), red, green, blue, alpha);
         vertex(buffer, pose, x1 * 0.02F, y1 * 0.02F, 0.5F, 0.5F, red, green, blue, alpha);
      }
   }

   private static void vertex(VertexConsumer buffer, Pose pose, float x, float y, float u, float v, int red, int green, int blue, int alpha) {
      buffer.addVertex(pose, x, y, 0.0F)
         .setColor(red, green, blue, alpha)
         .setUv(u, v)
         .setOverlay(OverlayTexture.NO_OVERLAY)
         .setLight(15728880)
         .setNormal(pose, 0.0F, 0.0F, 1.0F);
   }

   private static PoseStack copyPose(PoseStack source) {
      PoseStack copy = new PoseStack();
      copy.last().pose().set(source.last().pose());
      copy.last().normal().set(source.last().normal());
      return copy;
   }

   private static int packedGray(float alpha) {
      int a = Math.round(Math.max(0.0F, Math.min(1.0F, alpha)) * 255.0F);
      return a << 24 | 8027782;
   }

   private static boolean finite(double... values) {
      for (double value : values) {
         if (!Double.isFinite(value)) {
            return false;
         }
      }

      return true;
   }

   private static long mix(long value) {
      value ^= value >>> 30;
      value *= -4658895280553007687L;
      value ^= value >>> 27;
      value *= -7723592293110705685L;
      return value ^ value >>> 31;
   }

   private static double unit(long value) {
      return (value >>> 11) * 1.110223E-16F;
   }

   private record Billboard(double x, double y, double z, float radius, int color, double distanceSqr) {
      private Billboard(double x, double y, double z, float radius, int color, Vec3 camera) {
         this(x, y, z, radius, color, (x - camera.x) * (x - camera.x) + (y - camera.y) * (y - camera.y) + (z - camera.z) * (z - camera.z));
      }
   }

   private static final class Volume {
      final ResourceKey<Level> dimension;
      final double x;
      final double y;
      final double z;
      final double radius;
      final int durationTicks;
      final long seed;
      int ageTicks;

      Volume(UUID id, ResourceKey<Level> dimension, double x, double y, double z, double radius, int ageTicks, int durationTicks) {
         this.dimension = dimension;
         this.x = x;
         this.y = y;
         this.z = z;
         this.radius = radius;
         this.ageTicks = ageTicks;
         this.durationTicks = durationTicks;
         this.seed = id.getMostSignificantBits() ^ id.getLeastSignificantBits();
      }
   }
}
