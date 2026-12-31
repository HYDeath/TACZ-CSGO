package com.tacz.guns.csgo.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.builder.GunDurability;
import com.tacz.guns.client.input.TaczKeys;
import com.tacz.guns.client.util.ProxyGunRebuilder;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import com.tacz.guns.cs2data.Cs2Match;
import com.tacz.guns.cs2data.Cs2WeaponDefinition;
import com.tacz.guns.csgo.client.WeaponKeys.Kind;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * The number keys of CS2, in a match only: 1 primary, 2 pistol, 3 knife and Zeus, 4 one grenade after the other, 5 C4,
 * 6 to 0 HE, flash, smoke, decoy and fire. They are the hotbar keys of the game, wherever the player has put them.
 * One more goes back to the weapon that was held before. CS2 has it on Q, where ours drops, so nobody has it by default.
 */
public final class CsgoWeaponKeys {
    public static final KeyMapping FIRE_KEY = TaczKeys.create("key.tacz.csgo_fire_grenade.desc", "key.keyboard.0");
    public static final KeyMapping LAST_KEY = TaczKeys.create("key.tacz.csgo_last_weapon.desc", "key.keyboard.unknown");
    private static final int PLACES = 9;
    /** The keys to drop and to go back, among the numbers. */
    private static final int DROP = 0;
    private static final int LAST = -1;

    /** What was pressed since the game looked last, in this order: two quick presses of 4 are two grenades further. */
    private static final java.util.Queue<Integer> PRESSED = new java.util.ArrayDeque<>();
    private static int seen = -1;
    private static int before = -1;

    private CsgoWeaponKeys() {}

    private static KeyMapping key(Minecraft client, int number) {
        return number <= PLACES ? client.options.keyHotbarSlots[number - 1] : FIRE_KEY;
    }

    private static boolean plays(LocalPlayer player) {
        return MatchHud.active() && player != null && !player.isSpectator() && !player.isDeadOrDying();
    }

    /** @return whether this press waits here for its turn, and the game does not hear of it now */
    static boolean pressed(Minecraft client, KeyMapping mapping) {
        if (!plays(client.player)) return false;
        if (mapping == client.options.keyDrop) return PRESSED.add(DROP);
        if (mapping == LAST_KEY) return PRESSED.add(LAST);
        for (int number = 1; number <= WeaponKeys.KEYS; number++) if (key(client, number) == mapping) return PRESSED.add(number);
        return false;
    }

    /** Before the game looks at its keys. */
    public static void takeKeys(Minecraft client) {
        if (PRESSED.isEmpty() || !plays(client.player)) return;
        Kind[] lying = lying(client.player);
        int held = client.player.getInventory().getSelectedSlot();
        int place = held;
        notice(held);
        while (!PRESSED.isEmpty()) {
            if (PRESSED.peek() != DROP) {
                int key = PRESSED.remove();
                place = key == LAST ? WeaponKeys.back(lying, place, before) : WeaponKeys.pick(lying, place, key);
                notice(place);
                continue;
            }
            // The server has to know first what is in the hand; 26.1.2 does not tell it when it drops something.
            if (place != held) break;
            PRESSED.remove();
            // Nobody drops the knife.
            if (CsgoUseKey.holdsKnife(client.player)) continue;
            ((CsgoUseKey.Clicks) client.options.keyDrop).tacz$click();
            // What comes up instead is known at the end of this tick.
            break;
        }
        if (place != held) client.player.getInventory().setSelectedSlot(place);
    }

    /** Which place is held now; the one until now is where the key goes back to. */
    private static void notice(int held) {
        if (held == seen) return;
        before = seen;
        seen = held;
    }

    /** At the end of a tick: whoever has a screen open or is dead does not get a weapon later. */
    public static void tick(Minecraft client) {
        if (plays(client.player)) notice(client.player.getInventory().getSelectedSlot());
        else seen = before = -1;
        if (com.tacz.guns.client.compat.TaczClientAccess.screen(client) != null || !plays(client.player)) PRESSED.clear();
    }

    /** @return the place the wheel goes to, or -1 when it is up to the game */
    public static int wheel(double turned) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (!plays(player) || turned == 0.0) return -1;
        return WeaponKeys.wheel(lying(player), player.getInventory().getSelectedSlot(), turned > 0.0 ? -1 : 1);
    }

    private static Kind[] lying(LocalPlayer player) {
        Kind[] lying = new Kind[PLACES];
        for (int i = 0; i < PLACES; i++) lying[i] = kindOf(player.getInventory().getItem(i), i);
        return lying;
    }

    /** @return null for nothing a key brings up, such as the defuse kit */
    static Kind kindOf(ItemStack stack, int place) {
        if (stack.isEmpty()) return null;
        // What the server has just sent is not a gun yet.
        ItemStack real = ProxyGunRebuilder.tryRebuild(stack);
        if (real.getItem() instanceof ThrowableCompatItem) return WeaponKeys.throwable(CsgoWatchHud.idOf(real));
        if (!(real.getItem() instanceof IGun gun)) return null;
        String id = CsgoWatchHud.idOf(real);
        if (id.contains("zeus") || id.startsWith("x27:")) return Kind.ZEUS;
        if (GunDurability.isMeleeGun(real)) return Kind.KNIFE;
        Cs2WeaponDefinition weapon = Cs2Match.weapon(gun.getGunId(real));
        return weapon == null ? place == 1 ? Kind.PISTOL : Kind.PRIMARY : weapon.category.equals("pistol") ? Kind.PISTOL : Kind.PRIMARY;
    }

    /** What is written on the key that brings this up; short, for a corner. */
    static String label(Kind kind) {
        KeyMapping key = key(Minecraft.getInstance(), kind.key);
        if (key.isUnbound()) return "";
        InputConstants.Key bound = KeyMappingHelper.getBoundKeyOf(key);
        if (bound.getType() == InputConstants.Type.MOUSE) return "M" + bound.getName().replaceAll("\\D", "");
        String text = key.getTranslatedKeyMessage().getString();
        return text.length() == 1 ? text.toUpperCase(java.util.Locale.ROOT) : text;
    }
}
