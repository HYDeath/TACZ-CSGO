package cn.yaoguang.csgoarena.shop;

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
}
