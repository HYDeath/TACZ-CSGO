package cn.yaoguang.csgoarena.shop;

/**
 * CS:GO-style equipment slots. Buying into an occupied replaceable slot
 * removes the previous item instead of stacking a second copy.
 */
public enum LoadoutSlot {
    PRIMARY,
    SECONDARY,
    MELEE,
    GRENADE,
    ARMOR,
    UTILITY;

    public boolean replacesOnBuy() {
        return this == PRIMARY || this == SECONDARY || this == MELEE;
    }
}
