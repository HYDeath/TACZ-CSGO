package com.tacz.guns.csgo.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;

/** Single-row CS2-style 100-health / 100-armor HUD, match-only. */
public final class CsgoHealthHudOverlay {
    private static final int PANEL = 0x9010141A;
    private static final int HEALTH_TRACK = 0xFF3D2428;
    private static final int HEALTH_FILL = 0xE0E05B61;
    private static final int HEALTH_TEXT = 0xFFFF6B73;
    private static final int ARMOR_TRACK = 0xFF263848;
    private static final int ARMOR_FILL = 0xE06DB7E8;
    private static final int ARMOR_TEXT = 0xFF83C8F5;

    private CsgoHealthHudOverlay() {}

    public static void render(GuiGraphicsExtractor g, float partialTick) {
        if (!CsgoNametagHider.matchActive()) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || player.isSpectator() || false) return;

        int current = Math.max(0, Math.min(100, (int) Math.ceil(player.getHealth())));
        int armor = armorPoints(player);
        int barW = 92;
        int barH = 7;
        int gap = 18;
        int labelW = 42;
        int x = 8;
        int y = g.guiHeight() - 26;
        int armorX = x + labelW + barW + gap;
        int panelRight = armorX + labelW + barW + 6;

        g.fill(x - 6, y - 6, panelRight, y + barH + 6, PANEL);

        g.text(mc.font, Component.literal("❤ " + current), x, y - 1, HEALTH_TEXT, false);
        int healthBarX = x + labelW;
        g.fill(healthBarX, y, healthBarX + barW, y + barH, HEALTH_TRACK);
        g.fill(healthBarX, y, healthBarX + Math.round(barW * current / 100.0f), y + barH, HEALTH_FILL);

        g.text(mc.font, Component.literal("▣ " + armor), armorX, y - 1, ARMOR_TEXT, false);
        int armorBarX = armorX + labelW;
        g.fill(armorBarX, y, armorBarX + barW, y + barH, ARMOR_TRACK);
        g.fill(armorBarX, y, armorBarX + Math.round(barW * armor / 100.0f), y + barH, ARMOR_FILL);
    }

    /**
     * Armor points of the match vest. The server appends the remaining points to
     * the vest's name as hits wear it down; a vest without a number is full.
     */
    private static int armorPoints(LocalPlayer player) {
        if (!hasKevlar(player)) return 0;
        var vest = player.getItemBySlot(EquipmentSlot.CHEST);
        if (vest.isEmpty()) return 100;
        String name = vest.getHoverName().getString();
        int end = name.length();
        while (end > 0 && !Character.isDigit(name.charAt(end - 1))) end--;
        int start = end;
        while (start > 0 && Character.isDigit(name.charAt(start - 1))) start--;
        if (start == end || end - start > 3) return 100;
        return Math.max(0, Math.min(100, Integer.parseInt(name.substring(start, end))));
    }

    private static boolean hasKevlar(LocalPlayer player) {
        for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.HEAD, EquipmentSlot.CHEST}) {
            var stack = player.getItemBySlot(slot);
            if (stack.isEmpty()) continue;
            String name = stack.getHoverName().getString().toLowerCase(java.util.Locale.ROOT);
            if (name.contains("凯夫拉") || name.contains("kevlar")) return true;
        }
        return false;
    }
}
