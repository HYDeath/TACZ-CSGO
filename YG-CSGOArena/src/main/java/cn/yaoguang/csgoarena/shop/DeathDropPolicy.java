package cn.yaoguang.csgoarena.shop;

/**
 * Competitive death drops: primary + grenades + C4 + defuse kit.
 * The pistol drops only when the player carried no primary (CS2 drops the
 * best weapon). Knife and armor stay on the corpse inventory.
 */
public final class DeathDropPolicy {
    private DeathDropPolicy() {}

    public static boolean shouldDrop(String shopType, LoadoutSlot slot) {
        return shouldDrop(shopType, slot, true);
    }

    /** @param inHand whether the dead player held it */
    public record Grenade(int slot, int price, boolean inHand) {}

    /** @param rule {@link cn.yaoguang.csgoarena.domain.RoomRule#DEATH_GRENADES} */
    public static java.util.List<Grenade> grenades(int rule, java.util.List<Grenade> carried) {
        if (rule == 0) return carried;
        Grenade one = rule == 1 ? grenade(carried) : null;
        return one == null ? java.util.List.of() : java.util.List.of(one);
    }

    /**
     * {@code mp_death_drop_grenade 2}, what the game does when no mode says otherwise: the one in the hand, else
     * the most valuable. Which of two with the same price it is, no source says; here it is the first in the hotbar.
     *
     * @return null without grenades
     */
    static Grenade grenade(java.util.List<Grenade> carried) {
        Grenade best = null;
        for (Grenade one : carried) {
            if (one.inHand()) return one;
            if (best == null || one.price() > best.price()) best = one;
        }
        return best;
    }

    /** @param carriesPrimary whether the dead player had a primary weapon */
    public static boolean shouldDrop(String shopType, LoadoutSlot slot, boolean carriesPrimary) {
        if (shopType == null) return false;
        if (DefuseKitPolicy.shouldDropOnDeath(shopType)) return true;
        if (!"gun".equals(shopType)) return false;
        return slot == LoadoutSlot.PRIMARY || slot == LoadoutSlot.UTILITY || (slot == LoadoutSlot.SECONDARY && !carriesPrimary);
    }
}
