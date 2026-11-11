package cn.yaoguang.taczbridge.objective;

import cn.yaoguang.taczbridge.item.ProxyItemReader;

import java.util.Collection;

/**
 * The C4 item family. {@code lrtactical:c4_destroy} is the standard C4 plus terrain
 * destruction, so everything that is not terrain (fuse, plant/defuse timing, sounds,
 * visuals, player damage) deliberately goes through the shared C4 code paths.
 */
public final class C4Variant {
    public static final String STANDARD_ID = ProxyItemReader.C4_ID;
    public static final String DESTROY_ID = ProxyItemReader.C4_DESTROY_ID;
    public static final String DESTROY_DISPLAY_NAME = "C4-破坏";
    /** Permission required to acquire and plant the destroy variant. */
    public static final String DESTROY_PERMISSION = "taczbridge.c4.destroy";

    private C4Variant() {
    }

    public static boolean isDestroy(String logicalItemId) {
        return DESTROY_ID.equals(logicalItemId);
    }

    /** Any C4 that can be planted (standard or destroy). */
    public static boolean isPlantable(String logicalItemId) {
        return STANDARD_ID.equals(logicalItemId) || isDestroy(logicalItemId);
    }

    public static boolean destroysTerrain(String logicalItemId) {
        return isDestroy(logicalItemId);
    }

    /** Case-insensitive membership in {@code c4-destroy.blocked-worlds}. An empty list blocks nothing. */
    public static boolean worldBlocked(String worldName, Collection<String> blockedWorlds) {
        if (worldName == null || worldName.isBlank() || blockedWorlds == null || blockedWorlds.isEmpty()) {
            return false;
        }
        for (String blocked : blockedWorlds) {
            if (blocked != null && worldName.equalsIgnoreCase(blocked)) return true;
        }
        return false;
    }

    /**
     * Why a C4-破坏 plant is refused. {@code null} when this is not the destroy variant, or when
     * the plant is allowed. Standard C4 never reaches a denial here.
     *
     * @param inArena             player is in the CSGO arena (lobby, room or live match)
     * @param residenceRequired   config refuses planting while Residence cannot be queried
     * @param residenceReady      Residence is loaded and its claim lookup works
     */
    public static String plantDenial(boolean destroyVariant, boolean hasPermission, boolean inArena,
                                     boolean worldBlocked, boolean residenceRequired, boolean residenceReady) {
        if (!destroyVariant) return null;
        if (!hasPermission) return "你没有使用 " + DESTROY_DISPLAY_NAME + " 的权限";
        if (inArena) return "竞技场内不能使用 " + DESTROY_DISPLAY_NAME;
        if (worldBlocked) return "这个世界不能使用 " + DESTROY_DISPLAY_NAME;
        if (residenceRequired && !residenceReady) return DESTROY_DISPLAY_NAME + " 需要 Residence 领地插件才能放置";
        return null;
    }
}
