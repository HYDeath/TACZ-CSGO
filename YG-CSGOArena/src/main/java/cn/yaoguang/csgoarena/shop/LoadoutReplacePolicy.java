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
            if (buying.isNade() && containsKind(ownedInSlot, buying)) return Outcome.ALREADY_OWNED;
            return Outcome.STACK_OK;
        }
        if (slot == LoadoutSlot.ARMOR) return decideArmor(ownedInSlot, buyingId);
        if (slot == LoadoutSlot.UTILITY) {
            return contains(ownedInSlot, buyingId) ? Outcome.ALREADY_OWNED : Outcome.GIVE;
        }
        if (slot == LoadoutSlot.MELEE && contains(ownedInSlot, buyingId)) return Outcome.ALREADY_OWNED;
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

    private static boolean containsKind(Collection<String> owned, GrenadeKind kind) {
        if (owned == null || kind == null || !kind.isNade()) return false;
        for (String value : owned) {
            if (GrenadeKind.of(value) == kind) return true;
        }
        return false;
    }

    private static boolean contains(Collection<String> owned, String id) {
        if (owned == null || id == null) return false;
        for (String value : owned) {
            if (id.equals(value)) return true;
        }
        return false;
    }
}
