package com.tacz.guns.client.bridge;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.client.model.BedrockAnimatedModel;
import com.tacz.guns.client.renderer.item.ThrowableItemRenderer;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.init.ModItems;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public final class BridgeBombClient {
   public static final int STATE_PLANTED = 1;
   public static final int STATE_DEFUSED = 2;
   public static final int STATE_EXPLODED = 3;
   public static final int STATE_CLEARED = 4;
   public static final int STATE_CARRIED = 5;
   public static final int STATE_DROPPED = 6;
   private static final Identifier C4_ID = Identifier.fromNamespaceAndPath("lrtactical", "c4");
   private static final Map<UUID, BridgeBombClient.VisualBomb> ACTIVE = new HashMap<>();
   private static final Map<UUID, String> CLEARED_ROUNDS = new HashMap<>();
   private static ResourceKey<Level> dimension;

   private BridgeBombClient() {
   }

   public static void update(UUID roomId, String roundId, int state, int site, double x, double y, double z, int remainingTicks, long revision) {
      update(roomId, roundId, state, site, x, y, z, remainingTicks, revision, null, true);
   }

   public static void update(UUID roomId, String roundId, int state, int site, double x, double y, double z, int remainingTicks, long revision, UUID carrierId) {
      update(roomId, roundId, state, site, x, y, z, remainingTicks, revision, carrierId, true);
   }

   public static void update(
      UUID roomId, String roundId, int state, int site, double x, double y, double z, int remainingTicks, long revision, UUID carrierId, boolean grounded
   ) {
      Minecraft client = Minecraft.getInstance();
      client.execute(
         () -> {
            if (client.level != null) {
               if (state == 3) {
                  C4ExplosionClient.play(new Vec3(x, y, z));
               }

               if (state == 2 || state == 4) {
                  stopFuse(client);
               }

               if (state == 5) {
                  ACTIVE.remove(roomId);
               } else if (state == 6) {
                  BridgeBombClient.VisualBomb current = ACTIVE.get(roomId);
                  if (current == null || current.revision <= revision) {
                     ACTIVE.put(
                        roomId,
                        new BridgeBombClient.VisualBomb(client.level.dimension(), roundId, site, new Vec3(x, y, z), remainingTicks, revision, true, true)
                     );
                     dimension = client.level.dimension();
                  }
               } else if (state != 1) {
                  if (roundId != null && !roundId.isBlank()) {
                     CLEARED_ROUNDS.put(roomId, roundId);
                  }

                  ACTIVE.remove(roomId);
               } else {
                  BridgeBombClient.VisualBomb current = ACTIVE.get(roomId);
                  if (current == null || current.revision <= revision) {
                     CLEARED_ROUNDS.remove(roomId);
                     ACTIVE.put(
                        roomId,
                        new BridgeBombClient.VisualBomb(client.level.dimension(), roundId, site, new Vec3(x, y, z), remainingTicks, revision, false, grounded)
                     );
                     dimension = client.level.dimension();
                  }
               }
            }
         }
      );
   }

   public static void tick(Minecraft client) {
      if (client.level != null && dimension == client.level.dimension()) {
         ACTIVE.values().forEach(BridgeBombClient.VisualBomb::tick);
      } else {
         clear();
      }
   }

   public static void collectSubmits(LevelRenderContext context) {
      Minecraft client = Minecraft.getInstance();
      if (client.level != null && !ACTIVE.isEmpty()) {
         Vec3 camera = client.gameRenderer.getMainCamera().position();
         ThrowableItemRenderer renderer = new ThrowableItemRenderer();
         ItemStack stack = ModItems.LRTACTICAL_THROWABLE.createStack(C4_ID);
         BedrockAnimatedModel model = renderer.getModel(stack);
         Identifier texture = renderer.getTextureLocation(stack);
         if (model != null && texture != null) {
            for (BridgeBombClient.VisualBomb bomb : List.copyOf(ACTIVE.values())) {
               if (bomb.dimension == client.level.dimension()) {
                  PoseStack pose = context.poseStack();
                  pose.pushPose();
                  pose.translate(bomb.position.x - camera.x, bomb.position.y - camera.y, bomb.position.z - camera.z);
                  if (bomb.dropped) {
                     pose.scale(0.72F, 0.72F, 0.72F);
                     pose.translate(0.0, 0.28, 0.0);
                  } else {
                     pose.mulPose(Axis.YP.rotationDegrees(bomb.site == 0 ? 0.0F : 90.0F));
                     pose.translate(0.0, bomb.grounded ? 0.12F : 0.08F, 0.0);
                  }

                  pose.translate(0.0, 1.5, 0.0);
                  pose.mulPose(Axis.ZP.rotationDegrees(180.0F));
                  if (!bomb.dropped) {
                     pose.mulPose(Axis.XP.rotationDegrees(45.0F));
                     pose.translate(0.0, 0.3125, 0.0);
                  }

                  model.submit(
                     pose, ItemDisplayContext.GROUND, context.submitNodeCollector(), RenderTypes.entityCutout(texture), 15728880, OverlayTexture.NO_OVERLAY
                  );
                  pose.popPose();
                  model.cleanAnimationTransform();
               }
            }
         }
      }
   }

   public static boolean canHoldDefuse(LocalPlayer player) {
      if (player != null && !player.isSpectator() && !(player.getHealth() <= 0.0F)) {
         if (CsgoMatchHudState.matchActive() && !CsgoMatchHudState.isCounterTerrorist(player.getUUID())) {
            return false;
         }

         for (BridgeBombClient.VisualBomb bomb : ACTIVE.values()) {
            if (!bomb.dropped && bomb.position.distanceToSqr(player.position()) <= 4.0) {
               return true;
            }
         }

         return false;
      } else {
         return false;
      }
   }

   private static void stopFuse(Minecraft client) {
      if (client.getSoundManager() != null) {
         client.getSoundManager().stop(Identifier.fromNamespaceAndPath("tacz", "csgo.c4_fuse"), SoundSource.MASTER);
      }
   }

   public static void clear() {
      ACTIVE.clear();
      CLEARED_ROUNDS.clear();
      dimension = null;
   }

   private static final class VisualBomb {
      private final ResourceKey<Level> dimension;
      private final String roundId;
      private final int site;
      private final Vec3 position;
      private final long revision;
      private final boolean dropped;
      private final boolean grounded;
      private int remainingTicks;

      private VisualBomb(
         ResourceKey<Level> dimension, String roundId, int site, Vec3 position, int remainingTicks, long revision, boolean dropped, boolean grounded
      ) {
         this.dimension = dimension;
         this.roundId = roundId;
         this.site = site;
         this.position = position;
         this.remainingTicks = remainingTicks;
         this.revision = revision;
         this.dropped = dropped;
         this.grounded = grounded;
      }

      private void tick() {
         if (this.remainingTicks > 0) {
            this.remainingTicks--;
         }
      }
   }
}
