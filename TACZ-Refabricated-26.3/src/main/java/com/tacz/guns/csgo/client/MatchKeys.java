package com.tacz.guns.csgo.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.tacz.guns.api.item.builder.GunDurability;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.client.input.AimKey;
import com.tacz.guns.client.input.FireSelectKey;
import com.tacz.guns.client.input.InspectKey;
import com.tacz.guns.client.input.MeleeKey;
import com.tacz.guns.client.input.ReloadKey;
import com.tacz.guns.client.input.TaczKeys;
import com.tacz.guns.client.input.ZoomKey;
import com.tacz.guns.compat.lrtactical.MeleeCompatItem;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.input.InputWithModifiers;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * In a match our keys belong to us. The game deals one key out to every mapping on it, and by default B is also a page
 * of NekoVideo and a waypoint of Xaero, M the map of Xaero. While a match is on and no screen is open, a press of a key
 * that means something in it reaches our mapping and those of the game, no other mod. A release always reaches all.
 *
 * <p>Outside of a match we take no key from anybody. The match page opens with its key only on a server with matches,
 * when no other mod and nothing of the game has that one, and for somebody who waits in a room.
 *
 * <p>Together with Alt the keys of the buy menu and the match page belong to whoever has a combination, as YSM has.
 * Shift and Ctrl are no combination: somebody who sneaks or runs wants to buy as well.
 */
public final class MatchKeys {
    /** What the event that is being dealt out is: the system tells a key that stays down again and again. */
    private static boolean repeats;
    private static boolean combined;
    private static Set<KeyMapping> game;

    private MatchKeys() {}

    /** Before the game does anything with a key or a button. */
    public static void event(int action, InputWithModifiers input) {
        // A repeated one is 2 for GLFW and -1 for SDL.
        repeats = action != TaczKeys.RELEASE && action != TaczKeys.PRESS;
        combined = input.hasAltDown();
    }

    /** Whether the key that is told now has been down before. */
    static boolean repeated() { return repeats; }

    private static boolean page(KeyMapping mapping) { return mapping == CsgoBuyKey.BUY_KEY || mapping == CsgoLobbyKey.OPEN_KEY; }

    /** Keys of the game that mean something else in a match, and our own that only a match knows. */
    private static List<KeyMapping> claimed(Minecraft client) {
        List<KeyMapping> all = new java.util.ArrayList<>(List.of(client.options.keyHotbarSlots));
        all.add(client.options.keyInventory);
        all.add(client.options.keyDrop);
        all.add(client.options.keySwapOffhand);
        all.add(CsgoWeaponKeys.FIRE_KEY);
        if (!CsgoWeaponKeys.LAST_KEY.isUnbound()) all.add(CsgoWeaponKeys.LAST_KEY);
        if (CsgoPings.on()) all.add(CsgoPings.KEY);
        if (CsgoRadio.on()) all.add(CsgoRadio.KEY);
        return all;
    }

    /** Keys of ours that do something in a match and hear of it in their own way; only the others have to be kept off. */
    private static boolean useful(Minecraft client, InputConstants.Key key) {
        if (on(ReloadKey.RELOAD_KEY, key) || on(InspectKey.INSPECT_KEY, key) || on(FireSelectKey.FIRE_SELECT_KEY, key)
                || on(ZoomKey.ZOOM_KEY, key) || on(AimKey.AIM_KEY, key) || on(CsgoWalkKey.WALK_KEY, key)) return true;
        // With a gun it does nothing in CS2.
        return on(MeleeKey.MELEE_KEY, key) && client.player != null && (MeleeCompatItem.isCompatItem(client.player.getMainHandItem())
                || GunDurability.isMeleeGun(client.player.getMainHandItem()));
    }

    /** In a room whose match has not begun. */
    private static boolean waits() { return CsgoRoomState.room() != null && !CsgoRoomState.room().isMap(); }

    /** Whether somebody else has the key of the match page. The music of NekoVideo gives way to us there by itself. */
    private static boolean shared(Minecraft client, InputConstants.Key key) {
        for (KeyMapping mapping : client.options.keyMappings) {
            if (on(mapping, key) && !mapping.getName().startsWith("key.tacz.") && !mapping.getName().startsWith("key.nekovideo.")) return true;
        }
        return false;
    }

    /** Whether a key that goes down is down for this mapping. YSM calls it for its own keys: stays public, static and as it is. */
    public static boolean reaches(InputConstants.Key key, KeyMapping mapping) {
        // Alt itself is told with Alt held: whoever has a page on it presses no combination.
        return reaches(key, mapping, combined && !key.getName().endsWith(".alt"));
    }

    /** The same when the game looks again which keys are down, after a screen. */
    public static boolean reachesAfterScreen(KeyMapping mapping) { return reaches(KeyMappingHelper.getBoundKeyOf(mapping), mapping, false); }

    private static boolean reaches(InputConstants.Key key, KeyMapping mapping, boolean combined) {
        Minecraft client = Minecraft.getInstance();
        if (TaczClientAccess.screen(client) != null) return true;
        boolean match = MatchHud.active();
        if (!match && !waits()) return mapping != CsgoLobbyKey.OPEN_KEY || CsgoLobbyKey.available() && !shared(client, key);
        if (page(mapping)) return !combined;
        if (mapping.getName().startsWith("key.tacz.") || game(client).contains(mapping)) return true;
        if (!combined && (on(CsgoLobbyKey.OPEN_KEY, key) || match && on(CsgoBuyKey.BUY_KEY, key))) return false;
        return !match || !useful(client, key) && claimed(client).stream().noneMatch(ours -> on(ours, key));
    }

    private static boolean on(KeyMapping mapping, InputConstants.Key key) { return KeyMappingHelper.getBoundKeyOf(mapping).equals(key); }

    /** Whether this event is one more press for the mapping. For ours that is a finger that goes down, and nothing else. */
    public static boolean clicks(InputConstants.Key key, KeyMapping mapping) {
        if (!reaches(key, mapping)) return false;
        if (page(mapping)) return !repeats;
        Minecraft client = Minecraft.getInstance();
        // The game takes a block up with the key of the ping.
        if (mapping == client.options.keyPickItem && CsgoPings.on() && MatchHud.active() && TaczClientAccess.screen(client) == null && on(CsgoPings.KEY, key)) return false;
        if (!MatchHud.active() || TaczClientAccess.screen(client) != null || !claimed(client).contains(mapping)) return true;
        return !repeats && !CsgoWeaponKeys.pressed(client, mapping);
    }

    /** What the game itself has. The list in its options also has everything the mods have added. */
    private static Set<KeyMapping> game(Minecraft client) {
        if (game != null) return game;
        Set<KeyMapping> found = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Field field : Options.class.getDeclaredFields()) {
            try {
                if (field.getType() == KeyMapping.class) {
                    field.setAccessible(true);
                    found.add((KeyMapping) field.get(client.options));
                } else if (field.getType() == KeyMapping[].class && !field.getName().equals("keyMappings")) {
                    field.setAccessible(true);
                    found.addAll(List.of((KeyMapping[]) field.get(client.options)));
                }
            } catch (IllegalAccessException impossible) {
                throw new IllegalStateException(impossible);
            }
        }
        return game = found;
    }
}
