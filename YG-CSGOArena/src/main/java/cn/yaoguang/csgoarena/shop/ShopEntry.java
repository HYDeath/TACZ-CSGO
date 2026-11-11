package cn.yaoguang.csgoarena.shop;

import cn.yaoguang.csgoarena.domain.Team;

/**
 * One purchasable entry in the CS:GO-style buy menu.
 *
 * @param gunId         TACZ resource ID or gear token
 * @param displayName   Human-readable name shown in the menu
 * @param price         Cost in local match currency (knives are forced to 0)
 * @param category      Shop category for tab grouping
 * @param teamOnly      Restricts purchase to one side; {@code null} means any team
 * @param delivery      How the item is given through the TACZ bridge
 * @param limitPerRound Per-player per-round cap; {@code 0} means unlimited (replace instead)
 */
public record ShopEntry(
        String gunId,
        String displayName,
        int price,
        WeaponCategory category,
        Team teamOnly,
        ShopDelivery delivery,
        int limitPerRound
) {
    public ShopEntry {
        delivery = delivery == null ? ShopCatalogPolicy.deliveryFor(category, gunId) : delivery;
        limitPerRound = Math.max(0, limitPerRound);
        price = ShopCatalogPolicy.effectivePrice(category, price);
    }

    public ShopEntry(String gunId, String displayName, int price, WeaponCategory category, Team teamOnly) {
        this(gunId, displayName, price, category, teamOnly,
                ShopCatalogPolicy.deliveryFor(category, gunId),
                category == WeaponCategory.GRENADE ? 1 : 0);
    }

    public boolean availableFor(Team team) {
        return teamOnly == null || teamOnly == team;
    }

    public boolean isGear() {
        return delivery == ShopDelivery.GEAR || ShopCatalogPolicy.isGearToken(gunId);
    }

    public LoadoutSlot slot() {
        return ShopCatalogPolicy.slotFor(category, gunId);
    }
}
