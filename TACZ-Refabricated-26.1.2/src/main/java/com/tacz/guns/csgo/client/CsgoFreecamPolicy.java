package com.tacz.guns.csgo.client;

/**
 * First-person camera must stay on the local entity during a CSGO match.
 * Client Freecam mods only move the camera; death spectate and third-person are skipped.
 */
public final class CsgoFreecamPolicy {
    public static final double DETACH_DISTANCE_SQUARED = 1.21;

    private CsgoFreecamPolicy() {}

    public static boolean shouldBlackout(boolean matchActive, boolean spectator, boolean firstPerson,
                                         double cameraToEyeDistanceSquared) {
        if (!matchActive || spectator || !firstPerson) return false;
        return cameraToEyeDistanceSquared > DETACH_DISTANCE_SQUARED;
    }
}
