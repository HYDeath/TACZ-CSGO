package cn.yaoguang.csgoarena.shop;

import java.util.Locale;

/**
 * Shop replace-on-buy: primary / secondary series drop the occupied item at
 * the buyer's feet. Grenades no longer share a slot, so they never displace
 * each other. C4 is never displaced by a shop buy.
 */
public final class BuyReplaceDropPolicy {
    private BuyReplaceDropPolicy() {
    }

    public static boolean dropsAtFeet(LoadoutSlot slot) {
        return slot == LoadoutSlot.PRIMARY
                || slot == LoadoutSlot.SECONDARY;
    }

    public static boolean isBomb(String id) {
        if (id == null || id.isBlank()) return false;
        String lower = id.toLowerCase(Locale.ROOT);
        return lower.contains("c4") || lower.endsWith(":bomb") || lower.contains("bomb");
    }

    public static boolean matchesDisplaced(LoadoutSlot buyingSlot, String heldId) {
        if (buyingSlot == null || heldId == null || heldId.isBlank() || isBomb(heldId)) return false;
        WeaponCategory category = ShopCatalogPolicy.guessCategory(heldId);
        return ShopCatalogPolicy.slotFor(category, heldId) == buyingSlot;
    }
}
