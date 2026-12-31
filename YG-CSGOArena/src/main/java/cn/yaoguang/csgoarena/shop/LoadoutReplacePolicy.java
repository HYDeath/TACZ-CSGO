package cn.yaoguang.csgoarena.shop;

import java.util.Collection;

/**
 * Decides whether a freeze-time buy should give, replace, stack, or reject.
 * Inventory is the source of truth; the purchase ledger only records history.
 */
public final class LoadoutReplacePolicy {

    public enum Outcome { GIVE, REPLACE, ALREADY_OWNED, STACK_OK, STACK_LIMIT }

    private LoadoutReplacePolicy() {}

    public static Outcome decide(LoadoutSlot slot, Collection<String> ownedInSlot, String buyingId,
                                 int alreadyBoughtThisId, int limitPerRound) {
        if (buyingId == null || buyingId.isBlank()) return Outcome.GIVE;
        if (slot == LoadoutSlot.GRENADE) {
            if (limitPerRound > 0 && alreadyBoughtThisId >= limitPerRound) return Outcome.STACK_LIMIT;
            GrenadeKind buying = GrenadeKind.of(buyingId);
            if (buying.isNade()) {
                // ownedInSlot lists one id per grenade carried, not per stack.
                if (countKind(ownedInSlot, buying) >= buying.maxCarry()) return Outcome.ALREADY_OWNED;
                if (countNades(ownedInSlot) >= GrenadeKind.MAX_CARRIED_TOTAL) return Outcome.STACK_LIMIT;
            }
            return Outcome.STACK_OK;
        }
        if (slot == LoadoutSlot.ARMOR) return decideArmor(ownedInSlot, buyingId);
        if (slot == LoadoutSlot.UTILITY) {
            if (contains(ownedInSlot, buyingId)) return Outcome.ALREADY_OWNED;
            return limitPerRound > 0 && alreadyBoughtThisId >= limitPerRound ? Outcome.STACK_LIMIT : Outcome.GIVE;
        }
        // CS2 does not sell a second copy of the gun in your hands.
        if (slot != null && slot.replacesOnBuy() && contains(ownedInSlot, buyingId)) return Outcome.ALREADY_OWNED;
        if (ownedInSlot != null && !ownedInSlot.isEmpty()) return Outcome.REPLACE;
        return Outcome.GIVE;
    }

    static Outcome decideArmor(Collection<String> owned, String buyingId) {
        boolean hasChest = contains(owned, "KEVLAR");
        boolean hasHelmet = contains(owned, "KEVLAR_HELMET");
        if ("KEVLAR_HELMET".equals(buyingId)) return (hasChest && hasHelmet) ? Outcome.ALREADY_OWNED : Outcome.GIVE;
        if ("KEVLAR".equals(buyingId)) return hasChest ? Outcome.ALREADY_OWNED : Outcome.GIVE;
        return contains(owned, buyingId) ? Outcome.ALREADY_OWNED : Outcome.GIVE;
    }

    private static int countKind(Collection<String> owned, GrenadeKind kind) {
        if (owned == null || kind == null || !kind.isNade()) return 0;
        int count = 0;
        for (String value : owned) {
            if (GrenadeKind.of(value) == kind) count++;
        }
        return count;
    }

    private static int countNades(Collection<String> owned) {
        if (owned == null) return 0;
        int count = 0;
        for (String value : owned) {
            if (GrenadeKind.of(value).isNade()) count++;
        }
        return count;
    }

    /**
     * What a "kevlar + helmet" buy costs: only the missing half when the other
     * is already there. {@code hasVest} means a vest with full armor points.
     */
    public static int armorPrice(String buyingId, int listPrice, int vestPrice, boolean hasVest, boolean hasHelmet) {
        if ("KEVLAR_HELMET".equals(buyingId) && hasVest && !hasHelmet) {
            return Math.max(0, listPrice - Math.max(0, vestPrice));
        }
        // Helmet kept, vest worn or gone: only the vest is replaced.
        if ("KEVLAR_HELMET".equals(buyingId) && !hasVest && hasHelmet) {
            return Math.max(0, Math.min(listPrice, vestPrice));
        }
        return Math.max(0, listPrice);
    }

    private static boolean contains(Collection<String> owned, String id) {
        if (owned == null || id == null) return false;
        for (String value : owned) {
            if (id.equals(value)) return true;
        }
        return false;
    }
}
