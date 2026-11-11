package com.tacz.guns.csgo.client;

import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

public final class CsgoHealthHudOverlay {
   private static final int PANEL = -1877994470;
   private static final int HEALTH_TRACK = -12770264;
   private static final int HEALTH_FILL = -522167455;
   private static final int HEALTH_TEXT = -38029;
   private static final int ARMOR_TRACK = -14272440;
   private static final int ARMOR_FILL = -529680408;
   private static final int ARMOR_TEXT = -8140555;

   private CsgoHealthHudOverlay() {
   }

   public static void render(GuiGraphicsExtractor g, float partialTick) {
      if (CsgoNametagHider.matchActive()) {
         Minecraft mc = Minecraft.getInstance();
         LocalPlayer player = mc.player;
         if (player != null && !player.isSpectator() && !mc.options.hideGui) {
            int current = Math.max(0, Math.min(100, (int)Math.ceil(player.getHealth())));
            int armor = hasKevlar(player) ? 100 : 0;
            int barW = 92;
            int barH = 7;
            int gap = 18;
            int labelW = 42;
            int x = 8;
            int y = g.guiHeight() - 26;
            int armorX = x + labelW + barW + gap;
            int panelRight = armorX + labelW + barW + 6;
            g.fill(x - 6, y - 6, panelRight, y + barH + 6, -1877994470);
            g.text(mc.font, Component.literal("❤ " + current), x, y - 1, -38029, false);
            int healthBarX = x + labelW;
            g.fill(healthBarX, y, healthBarX + barW, y + barH, -12770264);
            g.fill(healthBarX, y, healthBarX + Math.round(barW * current / 100.0F), y + barH, -522167455);
            g.text(mc.font, Component.literal("▣ " + armor), armorX, y - 1, -8140555, false);
            int armorBarX = armorX + labelW;
            g.fill(armorBarX, y, armorBarX + barW, y + barH, -14272440);
            g.fill(armorBarX, y, armorBarX + Math.round(barW * armor / 100.0F), y + barH, -529680408);
         }
      }
   }

   private static boolean hasKevlar(LocalPlayer player) {
      for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST}) {
         ItemStack stack = player.getItemBySlot(slot);
         if (!stack.isEmpty()) {
            String name = stack.getHoverName().getString().toLowerCase(Locale.ROOT);
            if (name.contains("凯夫拉") || name.contains("kevlar")) {
               return true;
            }
         }
      }

      return false;
   }
}
