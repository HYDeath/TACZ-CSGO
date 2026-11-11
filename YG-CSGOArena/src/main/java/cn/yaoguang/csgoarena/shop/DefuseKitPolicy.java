package cn.yaoguang.csgoarena.shop;

import cn.yaoguang.csgoarena.domain.Team;

/**
 * Competitive defuse kit: T never holds one. CT keeps a bought kit into the
 * next round only if they survived; death drops it like a primary.
 */
public final class DefuseKitPolicy {
    private DefuseKitPolicy() {
    }

    public static boolean canHold(Team team) {
        return team == Team.CT;
    }

    public static boolean shouldKeep(Team team) {
        return team == Team.CT;
    }

    public static boolean shouldDropOnDeath(String shopType) {
        return "defuse".equals(shopType);
    }
}
