package com.tacz.guns.csgo.client;

import com.tacz.guns.compat.lrtactical.MeleeCompatClient;
import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class CsgoMatchHudOverlay {
    private static final int FACE = 16;
    private static final int GAP = 3;
    private static final Map<UUID, Identifier> SKINS = new ConcurrentHashMap<>();

    private CsgoMatchHudOverlay() {}

    public static void render(GuiGraphicsExtractor g, float partialTick) {
        drawMeleeCooldown(g);
        if (!CsgoMatchHudState.visible()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || false) return;
        int width = g.guiWidth();
        int center = width / 2;
        int top = 4;
        int panelLeft = center - 68;
        int panelRight = center + 68;

        g.fill(panelLeft, top, panelRight, top + 32, 0xC810141A);
        g.fill(panelLeft, top, panelRight, top + 1, 0xFF4E6377);
        g.fill(center - 1, top + 3, center + 1, top + 29, 0x334E6377);

        Font font = mc.font;
        int timerColor = CsgoMatchHudState.bombPlanted() ? 0xFFFF6A3A
                : "FREEZE".equals(CsgoMatchHudState.phase()) ? 0xFFFFC247 : 0xFFE7EEF4;
        String timer = formatTime(CsgoMatchHudState.secondsLeft());
        drawCentered(g, font, timer, center, top + 5, timerColor);
        drawCentered(g, font, String.valueOf(CsgoMatchHudState.tScore()), center - 36, top + 5, 0xFFE56B6B);
        drawCentered(g, font, String.valueOf(CsgoMatchHudState.ctScore()), center + 36, top + 5, 0xFF71B7FF);
        drawCentered(g, font, caption(), center, top + 18, 0xFF8A97A5);

        List<CsgoMatchHudState.Face> tFaces = CsgoMatchHudState.terrorists();
        for (int i = 0; i < tFaces.size(); i++) {
            int x = panelLeft - 8 - (i + 1) * (FACE + GAP);
            drawFace(g, tFaces.get(i), x, top + 8, 0xFFE56B6B);
        }
        List<CsgoMatchHudState.Face> ctFaces = CsgoMatchHudState.counterTerrorists();
        for (int i = 0; i < ctFaces.size(); i++) {
            int x = panelRight + 8 + i * (FACE + GAP);
            drawFace(g, ctFaces.get(i), x, top + 8, 0xFF71B7FF);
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
        // Effective first-to-N: regulation 13 → 26, OT 16 → 32, then 38…
        int maxRounds = Math.max(Math.max(2, CsgoMatchHudState.winTarget() * 2),
                CsgoMatchHudState.roundNumber());
        return "第 " + CsgoMatchHudState.roundNumber() + "/" + maxRounds + " 回合  " + phase;
    }

    private static void drawFace(GuiGraphicsExtractor g, CsgoMatchHudState.Face face, int x, int y, int team) {
        Identifier skin = skinOf(face.id(), face.name());
        int tint = face.alive() ? 0xFFFFFFFF : 0xFF5A5A5A;
        g.blit(RenderPipelines.GUI_TEXTURED, skin, x, y, 8.0F, 8.0F, FACE, FACE, 8, 8, 64, 64, tint);
        g.blit(RenderPipelines.GUI_TEXTURED, skin, x, y, 40.0F, 8.0F, FACE, FACE, 8, 8, 64, 64, tint);
        g.fill(x, y + FACE, x + FACE, y + FACE + 1, face.alive() ? team : 0xFF3A3A3A);
        if (!face.alive()) {
            g.fill(x + 2, y + FACE / 2, x + FACE - 2, y + FACE / 2 + 1, 0xFFB44A4A);
        }
        if (face.hasBomb()) {
            g.fill(x + FACE - 5, y - 1, x + FACE + 1, y + 5, 0xFF1A1208);
            g.fill(x + FACE - 4, y, x + FACE, y + 4, 0xFFFFC247);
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
            var info = mc.getConnection().getPlayerInfo(id);
            if (info != null) {
                Identifier path = info.getSkin().body().texturePath();
                SKINS.put(id, path);
                return path;
            }
        }
        Identifier cached = SKINS.get(id);
        if (cached != null) return cached;
        String profileName = name == null || name.isBlank() ? "Player" : name;
        GameProfile profile = new GameProfile(id, profileName);
        mc.getSkinManager().get(profile).thenAccept(opt ->
                opt.ifPresent(skin -> SKINS.put(id, skin.body().texturePath())));
        return DefaultPlayerSkin.get(profile).body().texturePath();
    }

    private static void drawCentered(GuiGraphicsExtractor g, Font font, String text, int x, int y, int color) {
        int left = x - font.width(text) / 2;
        g.text(font, Component.literal(text), left, y, color, false);
    }

    private static void drawMeleeCooldown(GuiGraphicsExtractor g) {
        if (!CsgoNametagHider.matchActive()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || false) return;
        float remain = MeleeCompatClient.cooldownProgress();
        if (remain <= 0.0f) return;
        int width = 28;
        int height = 2;
        int x = g.guiWidth() / 2 - width / 2;
        int y = g.guiHeight() / 2 + 14;
        g.fill(x, y, x + width, y + height, 0x66000000);
        g.fill(x, y, x + Math.max(1, Math.round(width * remain)), y + height, 0xFFFFC247);
    }

    private static String formatTime(int seconds) {
        int safe = Math.max(0, seconds);
        return String.format("%d:%02d", safe / 60, safe % 60);
    }
}
