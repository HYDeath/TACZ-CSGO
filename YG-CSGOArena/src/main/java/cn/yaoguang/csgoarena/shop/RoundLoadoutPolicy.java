package cn.yaoguang.csgoarena.shop;

import cn.yaoguang.csgoarena.domain.MatchRules;

import java.util.Set;

/**
 * Next-round kit: survivors keep guns and armor; anyone who died
 * (or was not on the previous alive roster) gets default pistol + knife.
 */
public final class RoundLoadoutPolicy {
    private RoundLoadoutPolicy() {}

    public static boolean keepEquipment(boolean survivedPreviousRound) {
        return keepEquipment(survivedPreviousRound, false);
    }

    /** Side swap always strips guns; otherwise survivors keep their kit. */
    public static boolean keepEquipment(boolean survivedPreviousRound, boolean sideSwap) {
        return !sideSwap && survivedPreviousRound;
    }

    /** Who survived without a pistol starts the next round with the one of their side, as in CS. */
    static boolean needsPistol(MatchRules rules, Set<LoadoutSlotPolicy.OccupancySlot> carried) {
        return WeaponGroupPolicy.startsWithPistol(rules) && !carried.contains(LoadoutSlotPolicy.OccupancySlot.SECONDARY);
    }
}
