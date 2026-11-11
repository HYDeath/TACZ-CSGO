package cn.yaoguang.csgoarena.shop;

/**
 * CSGO hotbar: 1 primary, 2 pistol, 3 knife, 4 HE, 5 flash, 6 smoke.
 * C4 uses 7, defuse kit 8, shop opener 9.
 */
public final class HotbarSlots {
    public static final int PRIMARY = 0;
    public static final int SECONDARY = 1;
    public static final int MELEE = 2;
    public static final int HE = 3;
    public static final int FLASH = 4;
    public static final int SMOKE = 5;
    public static final int C4 = 6;
    public static final int DEFUSE = 7;
    public static final int SHOP = 8;

    private HotbarSlots() {
    }

    public static int forId(String id) {
        if (id == null || id.isBlank()) return PRIMARY;
        return switch (GrenadeKind.of(id)) {
            case C4 -> C4;
            case FLASH -> FLASH;
            case SMOKE -> SMOKE;
            case HE -> HE;
            case NONE -> switch (ShopCatalogPolicy.guessCategory(id)) {
                case PISTOL -> SECONDARY;
                case KNIFE -> MELEE;
                case GRENADE -> HE;
                case GEAR -> DEFUSE;
                default -> ShopCatalogPolicy.isZeus(id) ? DEFUSE : PRIMARY;
            };
        };
    }
}
