package com.tacz.guns.csgo.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

public final class CsgoFreecamOverlay {
   private CsgoFreecamOverlay() {
   }

   public static void render(GuiGraphicsExtractor g, float partialTick) {
      Minecraft mc = Minecraft.getInstance();
      LocalPlayer player = mc.player;
      if (player != null) {
         Vec3 camera = mc.gameRenderer.getMainCamera().position();
         Vec3 eye = player.getEyePosition(partialTick);
         if (CsgoFreecamPolicy.shouldBlackout(
            CsgoNametagHider.matchActive(), player.isSpectator(), mc.options.getCameraType().isFirstPerson(), camera.distanceToSqr(eye)
         )) {
            g.fill(0, 0, g.guiWidth(), g.guiHeight(), -16777216);
            String hint = "竞技模式已锁定视角";
            int left = g.guiWidth() / 2 - mc.font.width(hint) / 2;
            int top = g.guiHeight() / 2 - 4;
            g.text(mc.font, Component.literal(hint), left, top, -4669240, false);
         }
      }
   }
}
