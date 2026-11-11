package cn.yaoguang.csgoarena.shop;

import cn.yaoguang.csgoarena.port.WeaponGiverPort;

/**
 * Pure rules for Arena-issued kit items. Workbench TACZ items stay untagged
 * and must not be stripped outside a match.
 */
public final class ArenaKitItemPolicy {
    public static final String PDC_NAMESPACE = WeaponGiverPort.ARENA_KIT_NAMESPACE;
    public static final String PDC_KEY = WeaponGiverPort.ARENA_KIT_KEY;

    private ArenaKitItemPolicy() {}

    public static boolean isArenaKitMarker(String namespace, String key) {
        return PDC_NAMESPACE.equals(namespace) && PDC_KEY.equals(key);
    }

    /** Login must strip tagged kit items unless this join is a legal reconnect. */
    public static boolean mustStripOnJoin(boolean tagged, boolean legalReconnect) {
        return tagged && !legalReconnect;
    }

    /** Outside LIVE/ROUND_END, tagged use/click/drop/pickup must be cancelled and destroyed. */
    public static boolean mustDestroyOutsideMatch(boolean tagged, boolean inLiveOrRoundEndMatch) {
        return tagged && !inLiveOrRoundEndMatch;
    }
}
