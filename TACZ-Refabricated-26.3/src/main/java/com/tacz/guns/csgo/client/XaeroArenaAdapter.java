package com.tacz.guns.csgo.client;

import net.fabricmc.loader.api.FabricLoader;

/**
 * CSGO radar gate for Xaero. Player dots are stripped at RadarList collect/render.
 * 26.1.2 minimap 25.3.x–26.4.x share those class names; unknown jars skip mixins
 * and rely on server hidePlayer. Lobby settings and XaeroPlus stay intact.
 * This adapter only records the last snapshot flag for diagnostics.
 */
public final class XaeroArenaAdapter {
    private static volatile Boolean lastApplied;

    private XaeroArenaAdapter() {}

    public static boolean installed() {
        return FabricLoader.getInstance().isModLoaded("xaerominimap")
                || FabricLoader.getInstance().isModLoaded("xaeroworldmap");
    }

    public static boolean setCompetitiveRadar(boolean allowed) {
        lastApplied = allowed;
        return installed();
    }

    public static void reapply() {
        if (lastApplied != null) setCompetitiveRadar(lastApplied);
    }
}
