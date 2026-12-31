package com.tacz.guns.csgo.client;

import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.client.gui.overlay.GunHudOverlay;
import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Icons;
import com.tacz.guns.csgo.client.hud.Line;
import com.tacz.guns.csgo.client.hud.MatchHudLayout;
import com.tacz.guns.csgo.client.hud.Rect;
import com.tacz.guns.csgo.client.hud.Shape;
import com.tacz.guns.cs2data.Cs2Match;
import com.tacz.guns.cs2data.Cs2WeaponDefinition;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Right of a match, in place of the hotbar: guns and knife one below the other, then grenades and the bomb in a row, each with its key. */
final class CsgoWeaponHud {
    private static final int SLOTS = 9;
    private static final int OTHER = 140;
    private static final int GRENADE = 217;
    private static final WeaponKeys.Kind[] KINDS = WeaponKeys.Kind.values();

    private static final class Slot {
        private ItemStack stack = ItemStack.EMPTY;
        private boolean gun;
        /** Shown elsewhere: the defuse kit beside the money, the shop as a hint. */
        private boolean elsewhere;
        private WeaponKeys.Kind kind;
        /** What the pack calls it; the picture may come later, when it was read. */
        private String id = "";
        private final Line name = new Line();
        private final Line key = new Line();
        private final Line count = new Line();

        private boolean shown() { return !stack.isEmpty() && !elsewhere; }
    }

    private static final Slot[] ALL = new Slot[SLOTS];
    /** The places in the order they are shown. */
    private static final int[] ORDER = new int[SLOTS];
    private static int guns;
    private static int grenades;
    /** The version of the shop's names that is shown. */
    private static int names = -1;

    private static final Line AMMO = new Line();
    private static final Line RESERVE = new Line();
    private static final Line INFINITE = new Line("∞");

    static {
        for (int i = 0; i < SLOTS; i++) ALL[i] = new Slot();
    }

    private CsgoWeaponHud() {}

    /** Once per tick: what is in the hotbar. */
    static void collect(LocalPlayer player) {
        int long_ = 0;
        int small = 0;
        for (int i = 0; i < SLOTS; i++) {
            Slot slot = ALL[i];
            ItemStack stack = player.getInventory().getItem(i);
            if (stack != slot.stack || names != CsgoBuyClientState.namesVersion()) {
                slot.stack = stack;
                slot.gun = stack.getItem() instanceof IGun;
                slot.elsewhere = stack.is(Items.SHEARS) || stack.is(Items.EMERALD);
                slot.id = CsgoWatchHud.idOf(stack);
                slot.name.set(CsgoWatchHud.nameOf(stack, slot.id));
                slot.kind = CsgoWeaponKeys.kindOf(stack, i);
            }
            slot.key.set(slot.kind == null ? "" : CsgoWeaponKeys.label(slot.kind));
            if (!slot.shown()) continue;
            if (slot.gun) {
                long_++;
            } else {
                small++;
                slot.count.set("×", stack.getCount());
            }
        }
        int place = 0;
        for (WeaponKeys.Kind kind : KINDS) for (int i = 0; i < SLOTS; i++) if (ALL[i].kind == kind) ORDER[place++] = i;
        for (int i = 0; i < SLOTS; i++) if (ALL[i].kind == null) ORDER[place++] = i;
        names = CsgoBuyClientState.namesVersion();
        guns = long_;
        grenades = small;
    }

    static int guns() { return guns; }

    static int grenades() { return grenades; }

    static void render(Canvas c, MatchHudLayout at, LocalPlayer player, int color) {
        ammo(c, at, player, color);
        int selected = player.getInventory().getSelectedSlot();
        int name = at.scale.text(18);
        int key = at.scale.text(15);
        int shadow = Math.max(2, at.scale.px(3));
        if (!at.weapons.empty()) {
            Rect r = at.weapons;
            int right = at.input.width() - at.scale.px(26, 9);
            boolean held = selected < SLOTS && ALL[selected].shown() && ALL[selected].gun;
            int y = r.bottom() + at.scale.px(19, 4) - guns * at.otherStep - (held ? at.gunStep - at.otherStep : 0);
            for (int i : ORDER) {
                Slot slot = ALL[i];
                if (!slot.shown() || !slot.gun) continue;
                boolean now = i == selected;
                int w = at.scale.px(now ? 168 : 120);
                int h = at.scale.px(now ? 54 : 40, now ? 18 : 13);
                c.opacity(now ? 255 : OTHER);
                Shape shape = Icons.of(slot.id);
                if (shape != null) c.shape(shape, new Rect(right - w, y, w, h), shadow, 1.0f, color);
                else if (!now) c.right(slot.name, right, y + h / 2, name, r.w(), color, true);
                c.right(slot.key, r.right(), y - at.scale.px(8) + key / 2 + 1, key, r.w(), HudStyle.WHITE, true);
                if (now) c.right(slot.name, right, y + h + at.scale.px(2) + at.scale.px(12, 8), name, at.weapons.w() * 2, HudStyle.WHITE, true);
                y += now ? at.gunStep : at.otherStep;
            }
        }
        if (!at.grenades.empty()) {
            Rect r = at.grenades;
            int x = r.x();
            int y = r.bottom() - at.grenade;
            int small = at.scale.text(14);
            for (int i : ORDER) {
                Slot slot = ALL[i];
                if (!slot.shown() || slot.gun) continue;
                boolean now = i == selected;
                // It lights up where it can be planted.
                boolean plant = slot.id.contains("c4") && CsgoRadar.inSite(player);
                c.opacity(now || plant ? 255 : GRENADE);
                Shape shape = slot.id.isEmpty() ? null : Icons.of(slot.id);
                if (shape != null) c.shape(shape, new Rect(x, y, at.grenade, at.grenade), shadow, plant ? CsgoMatchHudOverlay.bombTint() : now ? HudStyle.WHITE : color);
                else item(c, slot.stack, x, y, at.grenade);
                int corner = x + at.grenade + at.scale.px(9, 5);
                c.right(slot.key, corner, r.y() + small / 2, small, at.grenadeStep, HudStyle.WHITE, true);
                int below = Math.max(r.bottom() - small / 2, r.y() + small / 2 + Math.ceilDiv(4 * small, 5));
                if (slot.stack.getCount() > 1) c.right(slot.count, corner, below, small, at.grenadeStep, HudStyle.WHITE, true);
                if (now) {
                    c.fill(x, r.bottom() + at.scale.px(4, 2), at.grenade, at.scale.px(3, 1), color);
                    Rect named = at.grenadeName;
                    c.right(slot.name, named.right(), named.y() + named.h() / 2, name, named.w(), HudStyle.WHITE, true);
                }
                x += at.grenadeStep;
            }
        }
        c.opacity(255);
    }

    /** Something this HUD has no drawing for, as the hotbar would show it. */
    private static void item(Canvas c, ItemStack stack, int x, int y, int size) {
        GuiGraphicsExtractor g = c.graphics();
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(size / 16.0f, size / 16.0f);
        g.item(stack, 0, 0);
        g.pose().popMatrix();
    }

    /** Guns that take a magazine have so many left; a rest counts as one. @return -1 for a gun loaded shell by shell, and for one CS2 does not have */
    static int magazines(Cs2WeaponDefinition weapon, int rounds) {
        return weapon == null || weapon.singleShell || weapon.magazine <= 0 ? -1 : Math.ceilDiv(Math.max(0, rounds), weapon.magazine);
    }

    private static void ammo(Canvas c, MatchHudLayout at, LocalPlayer player, int color) {
        ItemStack stack = player.getMainHandItem();
        if (!(stack.getItem() instanceof IGun) || com.tacz.guns.client.gameplay.KnifeGunClient.holdsKnifeGun(player)
                || !GunHudOverlay.read(player, stack)) return;
        int space = at.scale.px(12, 4);
        if (ZeusCharge.isZeus(stack) && ZeusCharge.share() >= 0.0f) {
            // A bar that fills, and how long it still takes.
            int thick = at.scale.px(6, 3);
            int width = at.ammo.right() - at.divider;
            c.right(AMMO.set("", ZeusCharge.secondsLeft()), at.divider - space, at.row, at.scale.text(44), at.ammo.w(), HudStyle.MUTED, true);
            c.fill(at.divider, at.row - thick / 2, width, thick, 0x59000000);
            c.fill(at.divider, at.row - thick / 2, Math.round(width * ZeusCharge.share()), thick, color);
            return;
        }
        c.right(AMMO.set("", GunHudOverlay.ammo()), at.divider - space, at.row, at.scale.text(44), at.ammo.w(),
                GunHudOverlay.ammoLow() ? HudStyle.WARN : color, true);
        int height = at.scale.px(30, 12);
        c.fill(at.divider, at.row - height / 2, at.scale.px(2, 1), height, color);
        int rounds = Math.max(0, GunHudOverlay.reserve());
        Cs2WeaponDefinition weapon = Cs2Match.weapon(((IGun) stack.getItem()).getGunId(stack));
        int magazines = rounds == Integer.MAX_VALUE ? -1 : magazines(weapon, rounds);
        Line reserve = rounds == Integer.MAX_VALUE ? INFINITE : RESERVE.set("", magazines < 0 ? rounds : magazines);
        if (weapon != null && weapon.magazine > 0) {
            // How full the magazine is: what is left in it is lost with a reload.
            int width = Math.min(at.scale.px(78, 30), at.divider - space - at.ammo.x());
            int thick = at.scale.px(4, 2);
            int y = at.health.bottom() - thick;
            c.fill(at.divider - space - width, y, width, thick, 0x59000000);
            c.fill(at.divider - space - width, y, Math.round(width * Math.clamp(GunHudOverlay.ammo() / (float) weapon.magazine, 0.0f, 1.0f)), thick,
                    GunHudOverlay.ammoLow() ? HudStyle.WARN : color);
        }
        int x = at.divider + space;
        x += c.text(reserve, x, at.row, at.scale.text(27), at.ammo.right() - x, color, true) + at.scale.px(6, 2);
        if (magazines >= 0) {
            int size = at.scale.px(24, 11);
            c.icon(Icons.MAGAZINE, x, at.row - size / 2, size, 2, color);
            x += size + at.scale.px(4, 1);
            // Only a burst has to be told, where there is room for it.
            if (IGun.getMainHandFireMode(player) != FireMode.BURST || x + at.scale.px(24, 12) + 2 * at.scale.px(8, 4) > at.ammo.right()) return;
        }
        // One bullet, or three when a pull of the trigger fires a burst.
        int bullet = at.scale.px(24, 12);
        int step = at.scale.px(8, 4);
        int bullets = IGun.getMainHandFireMode(player) == FireMode.BURST ? 3 : 1;
        for (int i = 0; i < bullets; i++) {
            c.turned(Icons.BULLET, x + bullet / 2.0f + i * step, at.row, bullet, 0.819f, -0.574f, 2, color);
        }
    }
}
