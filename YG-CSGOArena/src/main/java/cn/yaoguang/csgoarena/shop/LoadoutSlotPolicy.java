package cn.yaoguang.csgoarena.shop;

import java.util.Collection;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/**
 * World-pickup occupancy: each living player may hold at most one item in
 * each of PRIMARY / SECONDARY / MELEE / HE / FLASH / SMOKE / FIRE / DECOY / C4 / DEFUSE_KIT.
 *
 * <p>The grenades are independent of each other. C4 does not occupy a grenade slot.
 * Shop replace-on-buy stays on {@link LoadoutReplacePolicy}.
 */
public final class LoadoutSlotPolicy {

    public enum OccupancySlot {
        PRIMARY,
        SECONDARY,
        MELEE,
        HE,
        FLASH,
        SMOKE,
        FIRE,
        DECOY,
        C4,
        DEFUSE_KIT,
        ZEUS
    }

    private LoadoutSlotPolicy() {}

    public static OccupancySlot classify(String kitIdentity) {
        return classify(kitIdentity, null, false);
    }

    /**
     * @param kitIdentity     TACZ id from {@code WeaponGiverPort.readKitIdentity}, or {@code DEFUSE_KIT}
     * @param proxyType       Bridge {@code readProxyType} ({@code gun}/{@code melee}/{@code throwable}), or null
     * @param defuseKitItem   true when the stack is the Arena shears defuse kit
     */
    public static OccupancySlot classify(String kitIdentity, String proxyType, boolean defuseKitItem) {
        if (defuseKitItem || isDefuseIdentity(kitIdentity)) return OccupancySlot.DEFUSE_KIT;
        if (ShopCatalogPolicy.isZeus(kitIdentity)) return OccupancySlot.ZEUS;
        OccupancySlot grenade = occupancyOf(GrenadeKind.of(kitIdentity));
        if (grenade != null) return grenade;
        if ("throwable".equals(proxyType)) return OccupancySlot.HE;
        if (kitIdentity != null && !kitIdentity.isBlank()) {
            WeaponCategory category = ShopCatalogPolicy.guessCategory(kitIdentity);
            LoadoutSlot slot = ShopCatalogPolicy.slotFor(category, kitIdentity);
            OccupancySlot mapped = fromLoadoutSlot(slot);
            if (mapped != null) return mapped;
        }
        if ("melee".equals(proxyType)) return OccupancySlot.MELEE;
        if ("gun".equals(proxyType)) return OccupancySlot.PRIMARY;
        return null;
    }

    public static OccupancySlot occupancyOf(GrenadeKind kind) {
        if (kind == null) return null;
        return switch (kind) {
            case HE -> OccupancySlot.HE;
            case FLASH -> OccupancySlot.FLASH;
            case SMOKE -> OccupancySlot.SMOKE;
            case FIRE -> OccupancySlot.FIRE;
            case DECOY -> OccupancySlot.DECOY;
            case C4 -> OccupancySlot.C4;
            case NONE -> null;
        };
    }

    public static OccupancySlot fromLoadoutSlot(LoadoutSlot slot) {
        if (slot == null) return null;
        return switch (slot) {
            case PRIMARY -> OccupancySlot.PRIMARY;
            case SECONDARY -> OccupancySlot.SECONDARY;
            case MELEE -> OccupancySlot.MELEE;
            case GRENADE -> OccupancySlot.HE;
            case UTILITY -> OccupancySlot.DEFUSE_KIT;
            case ARMOR -> null;
        };
    }

    /** Grenades are gated by count: two flashbangs, one of each other kind, four in total. */
    public static boolean canPickGrenade(GrenadeKind kind, int carriedOfKind, int carriedTotal, int incomingAmount) {
        if (kind == null || !kind.isNade()) return true;
        int incoming = Math.max(1, incomingAmount);
        return carriedOfKind + incoming <= kind.maxCarry()
                && carriedTotal + incoming <= GrenadeKind.MAX_CARRIED_TOTAL;
    }

    /** How many more grenades of this kind the player can take. */
    public static int grenadeRoom(GrenadeKind kind, int carriedOfKind, int carriedTotal) {
        if (kind == null || !kind.isNade()) return Integer.MAX_VALUE;
        return Math.max(0, Math.min(kind.maxCarry() - carriedOfKind, GrenadeKind.MAX_CARRIED_TOTAL - carriedTotal));
    }

    /** Unknown / non-kit incoming items are not gated. */
    public static boolean canPick(Set<OccupancySlot> occupied, OccupancySlot incoming) {
        if (incoming == null) return true;
        return occupied == null || !occupied.contains(incoming);
    }

    /**
     * Whether a player holding {@code heldKitIds} may pick up {@code incomingKitId}.
     * Empty incoming is treated as ungated.
     */
    public static boolean canPick(Collection<String> heldKitIds, String incomingKitId) {
        return canPick(occupiedOf(heldKitIds), classify(incomingKitId));
    }

    public static EnumSet<OccupancySlot> occupiedOf(Collection<String> heldKitIds) {
        EnumSet<OccupancySlot> occupied = EnumSet.noneOf(OccupancySlot.class);
        if (heldKitIds == null) return occupied;
        for (String id : heldKitIds) {
            OccupancySlot slot = classify(id);
            if (slot != null) occupied.add(slot);
        }
        return occupied;
    }

    public static boolean isDefuseIdentity(String id) {
        if (id == null || id.isBlank()) return false;
        if ("DEFUSE_KIT".equalsIgnoreCase(id)) return true;
        String lower = id.toLowerCase(Locale.ROOT);
        return lower.contains("defuse");
    }
}
