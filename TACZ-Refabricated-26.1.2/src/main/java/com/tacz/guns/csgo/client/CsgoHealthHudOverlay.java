package com.tacz.guns.csgo.client;

import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Icons;
import com.tacz.guns.csgo.client.hud.Line;
import com.tacz.guns.csgo.client.hud.MatchHudLayout;
import com.tacz.guns.csgo.client.hud.Rect;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;

/** Bottom centre of a match: health, armor and the sign of the side. Bottom left: money, the defuse kit and the shop. */
public final class CsgoHealthHudOverlay {
    private static final int LOW_HEALTH = 20;
    /** The slot whose item opens the shop; the key does it, too. */
    private static final int SHOP_SLOT = 8;

    private static int armor;
    private static boolean helmet;
    private static boolean kit;
    private static final Line MONEY = new Line();
    private static final Line GAIN = new Line();
    private static final Line HEALTH = new Line();
    private static final Line ARMOR = new Line();
    private static final Line KILLS = new Line();
    private static final Line SHOP = new Line("商店");
    private static final Line KEY = new Line();
    private static Component keyOf;
    private static String shopKey = "";

    private CsgoHealthHudOverlay() {}

    /** Once per tick: the items that tell about armor and the defuse kit. */
    static void collect(LocalPlayer player) {
        armor = armorPoints(player);
        helmet = armor > 0 && isKevlar(player, EquipmentSlot.HEAD);
        kit = false;
        for (int slot = 0; slot < 36 && !kit; slot++) kit = player.getInventory().getItem(slot).is(Items.SHEARS);
        Component key = CsgoBuyKey.BUY_KEY.getTranslatedKeyMessage();
        if (key != keyOf) {
            keyOf = key;
            shopKey = CsgoBuyKey.BUY_KEY.isUnbound() ? "" : key.getString().toUpperCase(java.util.Locale.ROOT);
            KEY.set(shopKey);
        }
    }

    /** The key that opens the shop, empty when there is none. */
    static String shopKey() { return shopKey; }

    static void vitals(Canvas c, MatchHudLayout at, LocalPlayer player, int color) {
        int health = Math.max(0, (int) Math.ceil(player.getHealth()));
        int most = Math.max(1, Math.round(player.getMaxHealth()));
        int healthColor = health <= LOW_HEALTH * most / 100 ? HudStyle.WARN : color;
        Rect r = at.health;
        c.centered(HEALTH.set("", health), r.x() + r.w() / 2, at.row, at.scale.text(42), r.w(), healthColor, true);
        int thick = at.scale.px(5, 2);
        c.fill(r.x(), r.bottom() - thick, r.w(), thick, 0x59000000);
        c.fill(r.x(), r.bottom() - thick, Math.round(r.w() * Math.clamp(health / (float) most, 0.0f, 1.0f)), thick, healthColor);

        int icon = at.scale.px(25, 12);
        int armorColor = armor > 0 ? color : HudStyle.OFF;
        c.icon(helmet ? Icons.SHIELD_HELMET : Icons.SHIELD, at.armor.x(), at.row - icon / 2, icon, 2, armorColor);
        int number = at.armor.x() + icon + at.scale.px(7, 3);
        c.text(ARMOR.set("", armor), number, at.row, at.scale.text(27), at.armor.right() - number, armorColor, true);

        int clear = color & 0xFFFFFF;
        c.across(at.lineLeft, clear, color);
        c.across(at.lineRight, color, clear);
        Rect sign = at.emblem;
        sign(c, at, sign, CsgoMatchHudState.sideOf(player.getUUID()));

        int kills = CsgoKillFeed.ownKills();
        if (kills > 0) {
            // The enemies killed in this round, over the sign.
            int size = at.scale.text(18);
            int skull = at.scale.px(20, 11);
            int gap = at.scale.px(5, 2);
            int width = skull + gap + KILLS.set("", kills).full(size);
            int x = sign.x() + (sign.w() - width) / 2;
            int y = sign.y() - at.scale.px(16, 8);
            c.icon(Icons.SKULL, x, y - skull / 2, skull, 2, color);
            c.text(KILLS, x + skull + gap, y, size, width, color, true);
        }
    }

    /** The sign of a side: a star, for the counter-terrorists on a shield. */
    static void sign(Canvas c, MatchHudLayout at, Rect r, int side) {
        int color = HudStyle.SIDE[side];
        c.round(r, r.w() / 2, 0x8C0C0E11);
        c.frame(r, r.w() / 2, at.scale.px(3, 2), color);
        int star = Math.max(at.scale.px(16, 10), Math.round(r.w() * 0.65f));
        c.icon(side == 1 ? Icons.COUNTER_TERRORISTS : Icons.STAR, r.x() + (r.w() - star) / 2, r.y() + (r.h() - star) / 2, star, 0, color);
    }

    static void money(Canvas c, MatchHudLayout at, LocalPlayer player, int color) {
        // Somebody who only watches has none.
        if (CsgoMatchHudState.sideOf(player.getUUID()) > 1) return;
        if (!CsgoMatchHudState.tdm()) {
            Rect r = at.money;
            int middle = r.y() + r.h() / 2;
            int icon = at.scale.px(34, 14);
            MONEY.set("$", CsgoBuyClientState.balance());
            int x = r.x() + c.text(MONEY, r.x(), middle, at.scale.text(36), r.w() - icon, color, true) + at.scale.px(12, 4);
            if (kit) c.icon(Icons.KIT, x, middle - icon / 2, icon, 2, color);
        }
        int gain = CsgoMatchHudState.tdm() ? 0 : CsgoBuyClientState.gain();
        if (gain > 0) {
            // For a moment in place of the hint: what a kill, a refund or the round paid.
            c.text(GAIN.set("+$", gain), at.shop.x(), at.shop.y() + at.shop.h() / 2, at.scale.text(26), at.shop.w(), HudStyle.READY, true);
            return;
        }
        if (player.isSpectator()) return;
        boolean held = player.getInventory().getSelectedSlot() == SHOP_SLOT && player.getMainHandItem().is(Items.EMERALD);
        if (!held && !(buying() && CsgoBuyClientState.canBuy())) return;
        Rect r = at.shop;
        int size = at.scale.text(18);
        int middle = r.y() + r.h() / 2;
        int x = r.x();
        if (!KEY.empty()) {
            // A square for a single letter, longer for a key with a name.
            int edge = Math.min(r.h(), r.w());
            int room = r.w() - edge;
            int width = Math.max(edge, KEY.fit(size, room) + edge / 2);
            Rect key = new Rect(x, r.y(), width, r.h());
            c.round(key, at.scale.px(4, 2), 0x8C0C0E11);
            c.frame(key, at.scale.px(4, 2), 1, HudStyle.fade(HudStyle.WHITE, held ? 255 : 130));
            c.centered(KEY, x + width / 2, middle, size, room, HudStyle.WHITE, false);
            x += width + at.scale.px(8, 3);
        }
        int cart = at.scale.px(24, 12);
        if (x + cart > r.right()) return;
        c.icon(Icons.CART, x, middle - cart / 2, cart, 2, HudStyle.WHITE);
        x += cart + at.scale.px(6, 2);
        c.text(SHOP, x, middle, size, r.right() + at.gap - x, HudStyle.WHITE, true);
    }

    /** Whether the time to buy still runs. */
    static boolean buying() {
        if ("FREEZE".equals(CsgoMatchHudState.phase())) return true;
        return !CsgoMatchHudState.tdm() && !CsgoMatchHudState.bombPlanted()
                && CsgoMatchDetails.buySecondsLeft(CsgoMatchHudState.phase(), CsgoMatchHudState.secondsLeft()) > 0;
    }

    /**
     * Armor points of the match vest. The server appends the remaining points to
     * the vest's name as hits wear it down; a vest without a number is full.
     */
    static int armorPoints(Player player) {
        if (!isKevlar(player, EquipmentSlot.HEAD) && !isKevlar(player, EquipmentSlot.CHEST)) return 0;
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

    static boolean hasHelmet(Player player) { return isKevlar(player, EquipmentSlot.HEAD); }

    private static boolean isKevlar(Player player, EquipmentSlot slot) {
        var stack = player.getItemBySlot(slot);
        if (stack.isEmpty()) return false;
        String name = stack.getHoverName().getString().toLowerCase(java.util.Locale.ROOT);
        return name.contains("凯夫拉") || name.contains("kevlar");
    }
}
