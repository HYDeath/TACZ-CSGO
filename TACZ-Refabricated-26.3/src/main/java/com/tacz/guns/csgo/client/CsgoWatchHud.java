package com.tacz.guns.csgo.client;

import com.tacz.guns.api.item.IGun;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import com.tacz.guns.csgo.client.hud.Canvas;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Icons;
import com.tacz.guns.csgo.client.hud.Line;
import com.tacz.guns.csgo.client.hud.MatchHudLayout;
import com.tacz.guns.csgo.client.hud.Rect;
import com.tacz.guns.csgo.client.hud.Scale;
import com.tacz.guns.csgo.client.hud.Shape;
import com.tacz.guns.network.message.ServerMessageCsgoKill.Person;
import com.tacz.guns.cs2data.Cs2WeaponRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.UUID;

/** Bottom centre for a dead player: who killed them with what, and whom they watch now. */
public final class CsgoWatchHud {
    private static final int BACK = 0xCC0C0E11;
    private static final long KILLED_MS = 5_000L;
    private static final long FADE_MS = 300L;

    private static long killedSince;
    private static Person killer;
    private static String weapon = "";
    private static boolean headshot;
    private static final Line KILLED = new Line();
    private static final Line KILLER = new Line();
    private static final Line WEAPON = new Line();
    private static final Line HEADSHOT = new Line("爆头");

    private static Player watched;
    private static ItemStack held = ItemStack.EMPTY;
    private static int heldNames = -1;
    private static String heldId = "";
    private static int armor;
    private static boolean helmet;
    private static final Line HELD = new Line();
    private static final Line GIVEN = new Line();
    private static final Line TAKEN = new Line();
    /** Whether the two lines above are known. */
    private static boolean blows;
    private static final Line WATCHING = new Line();
    private static final Line NAME = new Line();
    private static final Line HEALTH = new Line();
    private static final Line ARMOR = new Line();
    private static final Line AMMO = new Line();
    private static final Line RESERVE = new Line();
    private static final Line MONEY = new Line();
    /** What the server tells of who is watched, or null. */
    private static CsgoMates.Mate told;
    private static int rounds;
    private static int reserve;
    /** The same as magazines, or -1 for a gun that has none. */
    private static int magazines;
    private static final Line FREE = new Line();
    /** Instead of {@link #WATCHING} where that has no room. */
    private static final Line WATCHING_SHORT = new Line("正在观战");
    private static Component nextKey;
    private static Component previousKey;
    private static Component viewKey;
    private static boolean keysOfCs2;
    private static String next = "";
    private static String others = "";
    private static String view = "";

    private CsgoWatchHud() {}

    /** @param by null for the bomb, a fall and the like */
    static void killed(Person by, String weaponId, String weaponName, boolean head) {
        killedSince = System.currentTimeMillis();
        killer = by;
        weapon = weaponId;
        headshot = head;
        KILLED.set(by == null ? "你阵亡了" : "击杀你的人");
        KILLER.set(by != null ? by.name() : "c4".equals(weaponId) ? "被 C4 炸死"
                : !weaponId.isEmpty() ? "死于自己的" + CsgoBuyClientState.nameOf(weaponId, weaponName)
                : !weaponName.isEmpty() ? "死于" + weaponName : "没有人击杀你");
        blows = false;
        WEAPON.set(by == null ? "" : CsgoBuyClientState.nameOf(weaponId, weaponName));
    }

    /** What the two have done to each other; it comes right after the kill. */
    public static void blows(CsgoDamageReport.Entry entry) {
        if (killer == null || !killer.id().equals(entry.enemy())) return;
        blows = true;
        GIVEN.set("你打出 " + entry.dealt() + (entry.hits() > 0 ? " ×" + entry.hits() : ""));
        TAKEN.set("你受到 " + entry.taken() + (entry.hitsTaken() > 0 ? " ×" + entry.hitsTaken() : ""));
    }

    static void clear() {
        killedSince = 0L;
        killer = null;
        watched = null;
        held = ItemStack.EMPTY;
    }

    /** Who has killed the player in the last {@code millis}, or null. */
    static UUID killerFor(long millis) {
        return killer == null || killedSince == 0L || System.currentTimeMillis() - killedSince >= millis ? null : killer.id();
    }

    /** A deathmatch goes on at once; there the card also shows to somebody who is back already. */
    static boolean showsKiller(LocalPlayer self) {
        return killedSince != 0L && System.currentTimeMillis() - killedSince < KILLED_MS
                && (self.isSpectator() || self.isDeadOrDying() || CsgoMatchHudState.tdm());
    }

    /** Once per tick: what only changes with an item. */
    static void collect(LocalPlayer self) {
        watched = self.isSpectator() && Minecraft.getInstance().getCameraEntity() instanceof Player player && player != self ? player : null;
        if (!self.isSpectator()) return;
        nameKeys();
        int side = CsgoMatchHudState.sideOf(self.getUUID());
        int living = living(side, self.getUUID());
        if (watched == null) {
            FREE.set(side == 2 ? living > 0 ? "自由视角 · 按 " + next + " 观战选手" : "自由视角"
                    : living > 0 ? "" : side == 0 && CsgoMatchHudState.bombPlanted() ? "队友全部阵亡 · 正在看 C4" : "队友全部阵亡 · 等待下一回合");
            return;
        }
        WATCHING.set("正在观战" + (living > 1 ? others : "") + (viewKey == null ? "" : " · " + view + " 换视角"));
        armor = CsgoHealthHudOverlay.armorPoints(watched);
        helmet = armor > 0 && CsgoHealthHudOverlay.hasHelmet(watched);
        told = CsgoMates.of(watched.getUUID());
        ItemStack now = watched.getMainHandItem();
        // A knife can be a gun of a pack, too; the server does not count it.
        CsgoMates.Thing thing = told == null ? null : told.thing(idOf(now));
        reserve = thing == null ? -1 : thing.reserve();
        magazines = reserve < 0 ? -1 : CsgoWeaponHud.magazines(Cs2WeaponRegistry.get().resolveGun(thing.id()), reserve);
        rounds = reserve >= 0 && now.getItem() instanceof IGun gun ? gun.getCurrentAmmoCount(now) + (gun.hasBulletInBarrel(now) ? 1 : 0) : -1;
        if (now == held && heldNames == CsgoBuyClientState.namesVersion()) return;
        held = now;
        heldNames = CsgoBuyClientState.namesVersion();
        heldId = idOf(now);
        HELD.set(nameOf(now, heldId));
    }

    /** The words change only with the bindings and the server. */
    private static void nameKeys() {
        var options = Minecraft.getInstance().options;
        boolean cs2 = CsgoWatchKeys.available();
        Component forward = (cs2 ? options.keyAttack : options.keyShift).getTranslatedKeyMessage();
        Component back = options.keyUse.getTranslatedKeyMessage();
        Component jump = options.keyJump.getTranslatedKeyMessage();
        if (forward == nextKey && back == previousKey && jump == viewKey && cs2 == keysOfCs2) return;
        viewKey = jump;
        view = keyName(options.keyJump);
        nextKey = forward;
        previousKey = back;
        keysOfCs2 = cs2;
        next = keyName(cs2 ? options.keyAttack : options.keyShift);
        others = cs2 ? " · " + next + " / " + keyName(options.keyUse) + " 换人" : " · 按 " + next + " 换人";
    }

    /** Short, whatever the language of the game is. */
    private static String keyName(KeyMapping key) {
        return switch (key.saveString()) {
            case "key.mouse.left" -> "左键";
            case "key.mouse.right" -> "右键";
            case "key.mouse.middle" -> "中键";
            case "key.keyboard.space" -> "空格";
            default -> key.getTranslatedKeyMessage().getString();
        };
    }

    /** What the pack calls a gun or a grenade, or nothing. */
    static String idOf(ItemStack stack) {
        return stack.getItem() instanceof IGun gun ? gun.getGunId(stack).toString()
                : stack.getItem() instanceof ThrowableCompatItem item && item.getThrowableId(stack) != null ? item.getThrowableId(stack).toString() : "";
    }

    /** As in the shop, so that a thing has one name everywhere. */
    static String nameOf(ItemStack stack, String id) {
        return stack.isEmpty() ? "" : CsgoBuyClientState.nameOf(id, stack.getHoverName().getString().replaceAll("§.", "").trim());
    }

    /** How many living players somebody of this side can watch. */
    private static int living(int side, UUID self) {
        int count = 0;
        for (int i = 0; i < 2; i++) {
            if (side != 2 && side != i) continue;
            for (CsgoMatchHudState.Face face : i == 0 ? CsgoMatchHudState.terrorists() : CsgoMatchHudState.counterTerrorists()) {
                if (face.alive() && !face.id().equals(self)) count++;
            }
        }
        return count;
    }

    /** The face of a player over a line in the colour of the side. */
    static void head(Canvas c, MatchHudLayout at, UUID id, String name, int side, Rect r) {
        c.face(CsgoMatchHudOverlay.skinOf(id, name), r.x(), r.y(), r.w(), HudStyle.WHITE);
        c.fill(r.x(), r.bottom() - at.faceLine, r.w(), at.faceLine, HudStyle.SIDE[side]);
    }

    static void renderKiller(Canvas c, MatchHudLayout at) {
        long left = KILLED_MS - (System.currentTimeMillis() - killedSince);
        int alpha = (int) Math.clamp(255L * left / FADE_MS, 0L, 255L);
        if (alpha < 8) return;
        int small = at.scale.text(15);
        int large = at.scale.text(24);
        int pad = at.scale.px(9, 3);
        int gap = at.scale.px(14, 5);
        int height = at.death.h();
        int face = killer == null ? 0 : height - 2 * pad;
        int skull = at.scale.px(30, 14);
        Shape shape = weapon.isEmpty() || killer == null ? null : Icons.of(weapon);
        int gun = shape == null ? 0 : shape instanceof Shape.Icon ? face * 3 / 4 : at.scale.px(130, 50);
        int most = at.death.w() - 2 * gap - (killer == null ? 0 : face + gap);
        int headWidth = headshot ? skull + pad + HEADSHOT.full(small) + gap : 0;
        int gunWidth = killer == null ? 0 : Math.max(gun, Math.min(WEAPON.full(small), at.scale.px(150, 70))) + gap;
        int blowsWidth = blows && killer != null ? Math.max(GIVEN.full(small), TAKEN.full(small)) + gap : 0;
        // The names come first; then the head shot and the damage, and the gun has its line in the kill feed, too.
        int names = Math.max(KILLED.full(small), KILLER.full(large));
        int least = Math.min(names, 5 * large);
        if (least + headWidth + blowsWidth + gunWidth > most) gunWidth = 0;
        if (least + headWidth + blowsWidth > most) blowsWidth = 0;
        int room = most - headWidth - blowsWidth - gunWidth;
        int width = Math.min(names, room) + headWidth + blowsWidth + gunWidth + 2 * gap + (killer == null ? 0 : face + gap);
        Rect r = new Rect((at.input.width() - width) / 2, at.death.y(), width, height);
        c.opacity(alpha);
        c.round(r, at.scale.px(6, 2), BACK);
        int color = killer == null ? HudStyle.TEXT : HudStyle.SIDE[killer.side()];
        int x = r.x() + gap;
        int middle = r.y() + height / 2;
        if (killer != null) {
            head(c, at, killer.id(), killer.name(), killer.side(), new Rect(x, r.y() + pad, face, face));
            x += face + gap;
        }
        c.text(KILLED, x, middle - Scale.line(large) / 2, small, room, HudStyle.MUTED, false);
        c.text(KILLER, x, middle + Scale.line(small) / 2, large, room, color, false);
        x += Math.min(names, room) + gap;
        if (blowsWidth > 0) {
            int half = Scale.line(small) * 6 / 10;
            c.text(GIVEN, x, middle - half, small, blowsWidth, HudStyle.TEXT, false);
            c.text(TAKEN, x, middle + half, small, blowsWidth, HudStyle.LOST, false);
            x += blowsWidth;
        }
        if (gunWidth > 0) {
            gun(c, at, shape, WEAPON, new Rect(x, r.y() + pad, gunWidth - gap, height - 2 * pad), small);
            x += gunWidth;
        }
        if (headshot) {
            c.icon(Icons.HEADSHOT, x, middle - skull / 2, skull, 0, HudStyle.WARN);
            c.text(HEADSHOT, x + skull + pad, middle, small, headWidth, HudStyle.TEXT, false);
        }
        c.opacity(255);
    }

    /** The picture of a gun over its name, or the name alone. */
    private static void gun(Canvas c, MatchHudLayout at, Shape shape, Line name, Rect r, int size) {
        int text = Scale.line(size);
        int center = r.x() + r.w() / 2;
        if (shape == null) c.centered(name, center, r.y() + r.h() / 2, size, r.w(), HudStyle.TEXT, false);
        else {
            c.shape(shape, new Rect(r.x(), r.y(), r.w(), r.h() - text), 0, HudStyle.WHITE);
            c.centered(name, center, r.bottom() - text / 2, size, r.w(), HudStyle.MUTED, false);
        }
    }

    /** Whom a dead player looks at. */
    static void render(Canvas c, MatchHudLayout at) {
        // Without a word from the server the upper part stays away.
        boolean top = watched != null && told != null && (told.money() >= 0 || told.things().stream().anyMatch(thing -> thing.reserve() < 0));
        Rect whole = at.watching;
        Rect most = new Rect(whole.x(), whole.y() + at.watchingTop, whole.w(), whole.h() - at.watchingTop);
        int small = at.scale.text(17);
        int large = at.scale.text(26);
        if (watched == null) {
            if (!FREE.empty()) c.centered(FREE, at.input.width() / 2, most.bottom() - Scale.line(small) / 2, small, most.w(), HudStyle.DIM, true);
            return;
        }
        int side = CsgoMatchHudState.sideOf(watched.getUUID());
        String name = watched.getGameProfile().name();
        int pad = at.scale.px(10, 3);
        int gap = at.scale.px(18, 6);
        int face = most.h() - 2 * pad;
        int health = Math.max(0, Mth.ceil(watched.getHealth()));
        int healthWidth = at.scale.px(78, 34);
        int number = at.scale.text(27);
        int icon = at.scale.px(25, 12);
        int armorWidth = icon + at.scale.px(6, 2) + ARMOR.set("", armor).full(number);
        Shape shape = heldId.isEmpty() ? null : Icons.of(heldId);
        int gunWidth = held.isEmpty() ? 0 : shape == null ? Math.min(HELD.full(at.scale.text(15)), at.scale.px(150, 70)) : at.scale.px(140, 56);
        int fixed = 2 * pad + face + gap;
        // Health, armour and the gun are worth more than the names of the keys.
        int rest = gap + healthWidth + gap + armorWidth + (gunWidth > 0 ? gap + gunWidth : 0);
        Line watching = fixed + WATCHING.full(small) + rest <= most.w() ? WATCHING : WATCHING_SHORT;
        int names = Math.max(watching.full(small), NAME.set(name).full(large));
        int numbers = 0;
        // What does not fit is left out, the most important last.
        int least = Math.min(names, 5 * large);
        boolean showsHealth = fixed + least + gap + healthWidth <= most.w();
        if (showsHealth) numbers += gap + healthWidth;
        boolean showsArmor = showsHealth && fixed + least + numbers + gap + armorWidth <= most.w();
        if (showsArmor) numbers += gap + armorWidth;
        boolean showsGun = gunWidth > 0 && showsArmor && fixed + least + numbers + gap + gunWidth <= most.w();
        if (showsGun) numbers += gap + gunWidth;
        AMMO.set("", Math.max(0, rounds));
        RESERVE.set("/ ", magazines >= 0 ? magazines : Math.max(0, reserve));
        int magazine = magazines >= 0 ? small + at.scale.px(2, 1) : 0;
        int ammoWidth = AMMO.full(number) + at.scale.px(5, 2) + RESERVE.full(small) + magazine;
        boolean showsAmmo = rounds >= 0 && showsGun && fixed + least + numbers + gap + ammoWidth <= most.w();
        if (showsAmmo) numbers += gap + ammoWidth;
        int room = Math.min(names, most.w() - fixed - numbers);
        int width = fixed + room + numbers + (numbers > 0 ? gap - pad : 0);
        Rect r = new Rect((at.input.width() - width) / 2, most.y(), width, most.h());
        c.round(top ? new Rect(r.x(), whole.y(), r.w(), whole.h()) : r, at.scale.px(6, 2), BACK);
        if (top) things(c, at, new Rect(r.x() + pad, whole.y(), r.w() - 2 * pad, at.watchingTop + pad / 2), small);
        int x = r.x() + pad;
        head(c, at, watched.getUUID(), name, side, new Rect(x, r.y() + pad, face, face));
        x += face + gap;
        c.text(watching, x, r.y() + pad + Scale.line(small) / 2, small, room, HudStyle.MUTED, false);
        c.text(NAME, x, r.bottom() - pad - Scale.line(large) / 2, large, room, HudStyle.SIDE[side], false);
        x += room + gap;
        int middle = r.y() + r.h() / 2;
        if (showsHealth) {
            int color = health <= 20 ? HudStyle.WARN : HudStyle.SIDE[side];
            int thick = at.scale.px(4, 2);
            c.centered(HEALTH.set("", health), x + healthWidth / 2, middle - thick, at.scale.text(34), healthWidth, color, false);
            c.fill(x, r.bottom() - pad - thick, healthWidth, thick, 0x59000000);
            c.fill(x, r.bottom() - pad - thick, Math.round(healthWidth * Mth.clamp(health / Math.max(1.0f, watched.getMaxHealth()), 0.0f, 1.0f)), thick, color);
            x += healthWidth + gap;
        }
        if (showsArmor) {
            int color = armor > 0 ? HudStyle.SIDE[side] : HudStyle.OFF;
            c.icon(helmet ? Icons.SHIELD_HELMET : Icons.SHIELD, x, middle - icon / 2, icon, 0, color);
            c.text(ARMOR, x + armorWidth - ARMOR.full(number), middle, number, armorWidth, color, false);
            x += armorWidth + gap;
        }
        if (showsGun) gun(c, at, shape, HELD, new Rect(x, r.y() + pad, gunWidth, r.h() - 2 * pad), at.scale.text(15));
        if (showsAmmo) {
            x += gunWidth + gap;
            c.text(AMMO, x, middle, number, ammoWidth, HudStyle.WHITE, false);
            c.text(RESERVE, x + ammoWidth - magazine - RESERVE.full(small), middle, small, ammoWidth, HudStyle.MUTED, false);
            if (magazine > 0) c.icon(Icons.MAGAZINE, x + ammoWidth - small, middle - small / 2, small, 0, HudStyle.MUTED);
        }
    }

    /** Money on the left, grenades on the right. */
    private static void things(Canvas c, MatchHudLayout at, Rect r, int size) {
        int middle = r.y() + r.h() / 2;
        int left = r.x();
        if (told.money() >= 0) left += c.text(MONEY.set("$", told.money()), left, middle, size, r.w(), HudStyle.TEXT, false) + at.scale.px(12, 4);
        int icon = Math.min(r.h(), at.scale.px(22, 9));
        int x = r.right() - icon;
        for (int i = told.things().size() - 1; i >= 0 && x >= left; i--) {
            CsgoMates.Thing thing = told.things().get(i);
            Shape shape = thing.reserve() >= 0 ? null : Icons.of(thing.id());
            if (shape == null) continue;
            c.shape(shape, new Rect(x, middle - icon / 2, icon, icon), 0, HudStyle.WHITE);
            x -= icon + at.scale.px(6, 2);
        }
    }
}
