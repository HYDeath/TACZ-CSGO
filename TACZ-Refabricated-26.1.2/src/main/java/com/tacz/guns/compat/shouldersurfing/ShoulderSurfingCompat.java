package com.tacz.guns.compat.shouldersurfing;

/**
 * Shoulder Surfing 在 MC 26.1.2 无对应版本，isInstalled 恒 false。
 */
public class ShoulderSurfingCompat {
    public static void init() {
    }

    public static boolean isInstalled() {
        return false;
    }

    public static boolean showCrosshair() {
        return false;
    }
}
