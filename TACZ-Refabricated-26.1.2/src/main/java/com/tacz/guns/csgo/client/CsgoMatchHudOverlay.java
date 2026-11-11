package com.tacz.guns.csgo.client;

import com.mojang.authlib.GameProfile;
import com.tacz.guns.compat.lrtactical.MeleeCompatClient;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

public final class CsgoMatchHudOverlay {
   private static final int FACE = 16;
   private static final int GAP = 3;
   private static final Map<UUID, Identifier> SKINS = new ConcurrentHashMap<>();

   private CsgoMatchHudOverlay() {
   }

   public static void render(GuiGraphicsExtractor g, float partialTick) {
      drawMeleeCooldown(g);
      if (CsgoMatchHudState.visible()) {
         Minecraft mc = Minecraft.getInstance();
         if (mc.player != null && !mc.options.hideGui) {
            int width = g.guiWidth();
            int center = width / 2;
            int top = 4;
            int panelLeft = center - 68;
            int panelRight = center + 68;
            g.fill(panelLeft, top, panelRight, top + 32, -938470374);
            g.fill(panelLeft, top, panelRight, top + 1, -11639945);
            g.fill(center - 1, top + 3, center + 1, top + 29, 860775287);
            Font font = mc.font;
            int timerColor = CsgoMatchHudState.bombPlanted() ? -38342 : ("FREEZE".equals(CsgoMatchHudState.phase()) ? -15801 : -1577228);
            String timer = formatTime(CsgoMatchHudState.secondsLeft());
            drawCentered(g, font, timer, center, top + 5, timerColor);
            drawCentered(g, font, String.valueOf(CsgoMatchHudState.tScore()), center - 36, top + 5, -1741973);
            drawCentered(g, font, String.valueOf(CsgoMatchHudState.ctScore()), center + 36, top + 5, -9324545);
            drawCentered(g, font, caption(), center, top + 18, -7694427);
            List<CsgoMatchHudState.Face> tFaces = CsgoMatchHudState.terrorists();

            for (int i = 0; i < tFaces.size(); i++) {
               int x = panelLeft - 8 - (i + 1) * 19;
               drawFace(g, tFaces.get(i), x, top + 8, -1741973);
            }

            List<CsgoMatchHudState.Face> ctFaces = CsgoMatchHudState.counterTerrorists();

            for (int i = 0; i < ctFaces.size(); i++) {
               int x = panelRight + 8 + i * 19;
               drawFace(g, ctFaces.get(i), x, top + 8, -9324545);
            }
         }
      }
   }

   private static String caption() {
      String phase = switch (CsgoMatchHudState.phase()) {
         case "FREEZE" -> {
            int left = CsgoMatchHudState.secondsLeft();
            yield left > 0 ? "购买装备  " + left + "s" : "购买装备阶段";
         }
         case "LIVE" -> CsgoMatchHudState.bombPlanted() ? "拆弹" : "战斗";
         case "ENDED" -> "回合结束";
         default -> "对局";
      };
      if (CsgoMatchHudState.tdm()) {
         return phase + "  " + CsgoMatchHudState.tScore() + "/" + CsgoMatchHudState.winTarget();
      }

      int maxRounds = Math.max(Math.max(2, CsgoMatchHudState.winTarget() * 2), CsgoMatchHudState.roundNumber());
      return "第 " + CsgoMatchHudState.roundNumber() + "/" + maxRounds + " 回合  " + phase;
   }

   private static void drawFace(GuiGraphicsExtractor g, CsgoMatchHudState.Face face, int x, int y, int team) {
      Identifier skin = skinOf(face.id(), face.name());
      int tint = face.alive() ? -1 : -10855846;
      g.blit(RenderPipelines.GUI_TEXTURED, skin, x, y, 8.0F, 8.0F, 16, 16, 8, 8, 64, 64, tint);
      g.blit(RenderPipelines.GUI_TEXTURED, skin, x, y, 40.0F, 8.0F, 16, 16, 8, 8, 64, 64, tint);
      g.fill(x, y + 16, x + 16, y + 16 + 1, face.alive() ? team : -12961222);
      if (!face.alive()) {
         g.fill(x + 2, y + 8, x + 16 - 2, y + 8 + 1, -4961718);
      }

      if (face.hasBomb()) {
         g.fill(x + 16 - 5, y - 1, x + 16 + 1, y + 5, -15068664);
         g.fill(x + 16 - 4, y, x + 16, y + 4, -15801);
      }
   }

   private static Identifier skinOf(UUID id, String name) {
      Minecraft mc = Minecraft.getInstance();
      if (mc.level != null && mc.level.getPlayerByUUID(id) instanceof AbstractClientPlayer client) {
         Identifier path = client.getSkin().body().texturePath();
         SKINS.put(id, path);
         return path;
      }

      if (mc.getConnection() != null) {
         PlayerInfo info = mc.getConnection().getPlayerInfo(id);
         if (info != null) {
            Identifier path = info.getSkin().body().texturePath();
            SKINS.put(id, path);
            return path;
         }
      }

      Identifier cached = SKINS.get(id);
      if (cached != null) {
         return cached;
      }

      String profileName = name != null && !name.isBlank() ? name : "Player";
      GameProfile profile = new GameProfile(id, profileName);
      mc.getSkinManager().get(profile).thenAccept(opt -> opt.ifPresent(skin -> SKINS.put(id, skin.body().texturePath())));
      return DefaultPlayerSkin.get(profile).body().texturePath();
   }

   private static void drawCentered(GuiGraphicsExtractor g, Font font, String text, int x, int y, int color) {
      int left = x - font.width(text) / 2;
      g.text(font, Component.literal(text), left, y, color, false);
   }

   private static void drawMeleeCooldown(GuiGraphicsExtractor g) {
      if (CsgoNametagHider.matchActive()) {
         Minecraft mc = Minecraft.getInstance();
         if (mc.player != null && !mc.options.hideGui) {
            float remain = MeleeCompatClient.cooldownProgress();
            if (!(remain <= 0.0F)) {
               int width = 28;
               int height = 2;
               int x = g.guiWidth() / 2 - width / 2;
               int y = g.guiHeight() / 2 + 14;
               g.fill(x, y, x + width, y + height, 1711276032);
               g.fill(x, y, x + Math.max(1, Math.round(width * remain)), y + height, -15801);
            }
         }
      }
   }

   private static String formatTime(int seconds) {
      int safe = Math.max(0, seconds);
      return String.format("%d:%02d", safe / 60, safe % 60);
   }
}
