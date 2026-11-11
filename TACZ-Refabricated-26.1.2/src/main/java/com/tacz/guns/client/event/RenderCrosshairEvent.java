package com.tacz.guns.client.event;

import cn.sh1rocu.simplebedrockmodel.api.event.RenderTickEvent;
import com.mojang.blaze3d.platform.Window;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.animation.statemachine.AnimationStateContext;
import com.tacz.guns.api.client.animation.statemachine.AnimationStateMachine;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.gameplay.ClientAimCapability;
import com.tacz.guns.client.gui.GunRefitScreen;
import com.tacz.guns.client.render.scope.CsgoSniperScopeOverlay;
import com.tacz.guns.client.renderer.crosshair.CrosshairType;
import com.tacz.guns.compat.shouldersurfing.ShoulderSurfingCompat;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.csgo.client.CsgoNametagHider;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;

@Environment(EnvType.CLIENT)
public class RenderCrosshairEvent {
   private static final Identifier HIT_ICON = Identifier.fromNamespaceAndPath("tacz", "textures/crosshair/hit/hit_marker.png");
   private static final long KEEP_TIME = 300L;
   private static boolean isRefitScreen = false;
   private static long hitTimestamp = -1L;
   private static long killTimestamp = -1L;
   private static long headShotTimestamp = -1L;

   public static void onRenderOverlay(GuiGraphicsExtractor guiGraphics, Window window) {
      LocalPlayer player = Minecraft.getInstance().player;
      if (player != null) {
         if (IGun.mainHandHoldGun(player)) {
            renderHitMarker(guiGraphics, window);
            if (!IClientPlayerGunOperator.fromLocalPlayer(player).getDataHolder().isReloadBlockingActions()) {
               if (!isRefitScreen) {
                  ItemStack stack = player.getMainHandItem();
                  if (stack.getItem() instanceof IGun) {
                     if (!CsgoSniperScopeOverlay.handleHud(guiGraphics, window.getGuiScaledWidth(), window.getGuiScaledHeight(), player, stack)) {
                        TimelessAPI.getGunDisplay(stack).ifPresent(gunIndex -> {
                           if (!ClientAimCapability.canAim(stack)) {
                              renderCrosshair(guiGraphics, window);
                           } else {
                              AnimationStateMachine<?> animationStateMachine = gunIndex.getAnimationStateMachine();
                              if (animationStateMachine == null) {
                                 renderCrosshair(guiGraphics, window);
                              } else {
                                 AnimationStateContext context = animationStateMachine.getContext();
                                 if (context == null || !context.shouldHideCrossHair()) {
                                    renderCrosshair(guiGraphics, window);
                                 }
                              }
                           }
                        });
                     }
                  }
               }
            }
         }
      }
   }

   public static void onRenderTick(RenderTickEvent event) {
      isRefitScreen = Minecraft.getInstance().screen instanceof GunRefitScreen;
   }

   private static void renderCrosshair(GuiGraphicsExtractor graphics, Window window) {
      Options options = Minecraft.getInstance().options;
      boolean shoulderSurfingForceShow = ShoulderSurfingCompat.showCrosshair();
      if (options.getCameraType().isFirstPerson() || shoulderSurfingForceShow) {
         if (!options.hideGui) {
            MultiPlayerGameMode gameMode = Minecraft.getInstance().gameMode;
            if (gameMode != null) {
               if (gameMode.getPlayerMode() != GameType.SPECTATOR) {
                  int width = window.getGuiScaledWidth();
                  int height = window.getGuiScaledHeight();
                  LocalPlayer player = Minecraft.getInstance().player;
                  if (player != null && CsgoNametagHider.matchActive() && !CsgoSniperScopeOverlay.clientAiming(player)) {
                     renderArenaBloom(graphics, width, height, player);
                  } else {
                     Identifier location = CrosshairType.getTextureLocation(RenderConfig.CROSSHAIR_TYPE.get());
                     int color = ARGB.colorFromFloat(0.9F, 1.0F, 1.0F, 1.0F);
                     float x = width / 2.0F - 8.0F;
                     float y = height / 2.0F - 8.0F;
                     graphics.blit(RenderPipelines.GUI_TEXTURED, location, (int)x, (int)y, 0.0F, 0.0F, 16, 16, 16, 16, color);
                  }
               }
            }
         }
      }
   }

   private static void renderArenaBloom(GuiGraphicsExtractor graphics, int width, int height, LocalPlayer player) {
      double speed = Math.hypot(player.getDeltaMovement().x, player.getDeltaMovement().z);
      int gap = CsgoArenaCrosshair.gap(speed, !player.onGround());
      int arm = 4;
      int cx = width / 2;
      int cy = height / 2;
      int color = -419430401;
      graphics.fill(cx - gap - arm, cy, cx - gap, cy + 1, color);
      graphics.fill(cx + gap + 1, cy, cx + gap + 1 + arm, cy + 1, color);
      graphics.fill(cx, cy - gap - arm, cx + 1, cy - gap, color);
      graphics.fill(cx, cy + gap + 1, cx + 1, cy + gap + 1 + arm, color);
      graphics.fill(cx, cy, cx + 1, cy + 1, color);
   }

   private static void renderHitMarker(GuiGraphicsExtractor graphics, Window window) {
      long remainHitTime = System.currentTimeMillis() - hitTimestamp;
      long remainKillTime = System.currentTimeMillis() - killTimestamp;
      long remainHeadShotTime = System.currentTimeMillis() - headShotTimestamp;
      float offset = RenderConfig.HIT_MARKET_START_POSITION.get().floatValue();
      float fadeTime;
      if (remainKillTime > 300L) {
         if (remainHitTime > 300L) {
            return;
         }

         fadeTime = (float)remainHitTime;
      } else {
         offset += (float)remainKillTime * 4.0F / 300.0F;
         fadeTime = (float)remainKillTime;
      }

      int width = window.getGuiScaledWidth();
      int height = window.getGuiScaledHeight();
      float x = width / 2.0F - 8.0F;
      float y = height / 2.0F - 8.0F;
      int color;
      if (remainHeadShotTime > 300L) {
         color = ARGB.colorFromFloat(1.0F - fadeTime / 300.0F, 1.0F, 1.0F, 1.0F);
      } else {
         color = ARGB.colorFromFloat(1.0F - fadeTime / 300.0F, 1.0F, 0.0F, 0.0F);
      }

      graphics.blit(RenderPipelines.GUI_TEXTURED, HIT_ICON, (int)(x - offset), (int)(y - offset), 0.0F, 0.0F, 8, 8, 16, 16, color);
      graphics.blit(RenderPipelines.GUI_TEXTURED, HIT_ICON, (int)(x + 8.0F + offset), (int)(y - offset), 8.0F, 0.0F, 8, 8, 16, 16, color);
      graphics.blit(RenderPipelines.GUI_TEXTURED, HIT_ICON, (int)(x - offset), (int)(y + 8.0F + offset), 0.0F, 8.0F, 8, 8, 16, 16, color);
      graphics.blit(RenderPipelines.GUI_TEXTURED, HIT_ICON, (int)(x + 8.0F + offset), (int)(y + 8.0F + offset), 8.0F, 8.0F, 8, 8, 16, 16, color);
   }

   public static void markHitTimestamp() {
      hitTimestamp = System.currentTimeMillis();
   }

   public static void markKillTimestamp() {
      killTimestamp = System.currentTimeMillis();
   }

   public static void markHeadShotTimestamp() {
      headShotTimestamp = System.currentTimeMillis();
   }
}
