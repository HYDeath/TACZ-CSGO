package cn.yaoguang.csgoarena.shop;

import java.util.Collection;
import java.util.Locale;
import java.util.Set;

/**
 * Pure CSGO-match catalog rules. Shop items must come from the CS2 gun / knife
 * packs (plus the CS2 throwable namespace). Of the vanilla {@code tacz:} guns only the M249 comes in.
 */
public final class ShopCatalogPolicy {

    public static final int CATALOG_VERSION = 13;

    public static final Set<String> DEFAULT_NAMESPACES = Set.of(
            "cs2guns", "cs2knife", "cs2_wt", "lrtactical", "x27", "lradd", "zyadd");

    /** CS2 guns only the default pack has a model for. */
    private static final Set<String> FROM_OTHER_PACKS = Set.of("tacz:m249");

    public static final Set<String> GEAR_TOKENS = Set.of(
            "KEVLAR", "KEVLAR_HELMET", "DEFUSE_KIT");

    private ShopCatalogPolicy() {}

    public static boolean isGearToken(String id) {
        return id != null && GEAR_TOKENS.contains(id);
    }

    public static boolean isAllowed(String id, Collection<String> namespaces) {
        if (id == null || id.isBlank()) return false;
        // C4 is never for sale: one terrorist is handed it at the start of each round.
        if (BuyReplaceDropPolicy.isBomb(id)) return false;
        if (isGearToken(id) || FROM_OTHER_PACKS.contains(id.toLowerCase(Locale.ROOT))) return true;
        int colon = id.indexOf(':');
        if (colon <= 0) return false;
        Collection<String> allowed = (namespaces == null || namespaces.isEmpty())
                ? DEFAULT_NAMESPACES : namespaces;
        return allowed.contains(id.substring(0, colon).toLowerCase(Locale.ROOT));
    }

    public static boolean isZeus(String id) {
        if (id == null || id.isBlank()) return false;
        String lower = id.toLowerCase(Locale.ROOT);
        return lower.startsWith("x27:") || lower.contains("zeus") || lower.contains("taser");
    }

    public static boolean isKnifePack(String id) {
        return id != null && id.regionMatches(true, 0, "cs2knife:", 0, "cs2knife:".length());
    }

    public static ShopDelivery deliveryFor(WeaponCategory category, String id) {
        if (isZeus(id)) return ShopDelivery.GUN;
        if (category == WeaponCategory.GEAR || isGearToken(id)) return ShopDelivery.GEAR;
        if (category == WeaponCategory.GRENADE) return ShopDelivery.THROWABLE;
        if (category == WeaponCategory.KNIFE) {
            return isKnifePack(id) ? ShopDelivery.GUN : ShopDelivery.MELEE;
        }
        return ShopDelivery.GUN;
    }

    public static LoadoutSlot slotFor(WeaponCategory category, String id) {
        if ("DEFUSE_KIT".equals(id) || isZeus(id)) return LoadoutSlot.UTILITY;
        if (category == null) return LoadoutSlot.PRIMARY;
        return switch (category) {
            case PISTOL -> LoadoutSlot.SECONDARY;
            case RIFLE, SMG, SHOTGUN, SNIPER -> LoadoutSlot.PRIMARY;
            case KNIFE -> LoadoutSlot.MELEE;
            case GRENADE -> LoadoutSlot.GRENADE;
            case GEAR -> LoadoutSlot.ARMOR;
        };
    }

    public static int effectivePrice(WeaponCategory category, int configured) {
        if (category == WeaponCategory.KNIFE) return 0;
        return Math.max(0, configured);
    }

    public static WeaponCategory guessCategory(String gunId) {
        if (gunId == null) return WeaponCategory.RIFLE;
        String id = gunId.toLowerCase(Locale.ROOT);
        if (isGearToken(gunId) || id.contains("kevlar") || id.contains("defuse")) return WeaponCategory.GEAR;
        if (id.contains("zeus") || id.contains("taser") || id.startsWith("x27:")) return WeaponCategory.GEAR;
        if (id.contains("knife") || id.contains("karambit") || id.contains("bayonet")
                || id.contains("melee") || isKnifePack(gunId)) return WeaponCategory.KNIFE;
        if (id.contains("awp") || id.contains("ssg") || id.contains("scar") || id.contains("g3sg")
                || id.contains("sniper")) return WeaponCategory.SNIPER;
        if (id.contains("ump") || id.contains("mp5") || id.contains("mp9") || id.contains("p90")
                || id.contains("mac10") || id.contains("mac-10") || id.contains("mp7")
                || id.contains("bizon") || id.contains("pp19") || id.contains("m249")) return WeaponCategory.SMG;
        if (id.contains("nova") || id.contains("xm1014") || id.contains("mag7")
                || id.contains("sawed") || id.contains("shotgun")) return WeaponCategory.SHOTGUN;
        if (id.contains("glock") || id.contains("usp") || id.contains("deagle")
                || id.contains("p250") || id.contains("cz75") || id.contains("pistol")
                || id.contains("tec9") || id.contains("five")) return WeaponCategory.PISTOL;
        if (id.contains("grenade") || id.contains("flash") || id.contains("smoke")
                || id.contains("molotov") || id.contains("incendiary") || id.contains("incgrenade") || id.contains("decoy") || id.contains("m67")
                || id.contains("rgn")) return WeaponCategory.GRENADE;
        return WeaponCategory.RIFLE;
    }
}
