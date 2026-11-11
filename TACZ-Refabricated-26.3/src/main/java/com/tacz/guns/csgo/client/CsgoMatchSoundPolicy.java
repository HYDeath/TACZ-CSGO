package com.tacz.guns.csgo.client;

import java.util.Locale;
import java.util.Set;

/**
 * During a CSGO match only TACZ/arena audio may play for locomotion and
 * third-party footstep/physics packs. Survival is untouched by the caller.
 */
public final class CsgoMatchSoundPolicy {
    private static final Set<String> OWNED = Set.of(
            "tacz", "lrtactical", "cs2knife", "cs2_wt", "cs2guns", "mcs2");
    private static final Set<String> THIRD_PARTY = Set.of(
            "presencefootsteps", "presencefootstepsmono", "sound_physics_remastered",
            "soundphysics", "sound_physics", "parcool", "physicsmod", "firstperson");

    private CsgoMatchSoundPolicy() {}

    public static boolean isOwned(String namespace, String path) {
        if (namespace == null) return false;
        String ns = namespace.toLowerCase(Locale.ROOT);
        String p = path == null ? "" : path.toLowerCase(Locale.ROOT);
        return OWNED.contains(ns) || p.startsWith("csgo.") || p.contains("csgo_footstep");
    }

    public static boolean shouldMute(String namespace, String path) {
        if (namespace == null || path == null) return false;
        String ns = namespace.toLowerCase(Locale.ROOT);
        String p = path.toLowerCase(Locale.ROOT);
        if (isOwned(ns, p)) return false;
        if (THIRD_PARTY.contains(ns)) return true;
        return isLocomotion(p);
    }

    static boolean isLocomotion(String path) {
        return path.endsWith(".step")
                || path.endsWith("_step")
                || path.contains(".step.")
                || path.contains("footstep")
                || path.contains("foot_step")
                || path.endsWith(".land")
                || path.contains(".small_fall")
                || path.contains(".big_fall")
                || path.endsWith(".swim")
                || path.endsWith(".splash")
                || path.contains("action.slide")
                || path.contains("action.vault")
                || path.contains("action.wall_jump");
    }
}
