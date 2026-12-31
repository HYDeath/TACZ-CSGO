package cn.yaoguang.csgoarena.economy;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What kind of weapon the Bridge is about to hurt a player with.
 *
 * <p>Bukkit's damage event only says "player A hurt player B". A grenade thrown
 * before switching back to a rifle would otherwise be paid as a rifle kill, so
 * the Bridge leaves the real kind here right before it applies the damage and
 * the economy listener picks it up inside the same damage call.
 */
public final class DamageKindHint {
    public enum Kind { GUN, KNIFE, GRENADE, FIRE }

    private record Hint(UUID attackerId, Kind kind, long atMs) {}

    private static final long TTL_MS = 250L;
    private static final Map<UUID, Hint> HINTS = new ConcurrentHashMap<>();

    private DamageKindHint() {}

    public static void mark(UUID victimId, UUID attackerId, Kind kind) {
        if (victimId == null || attackerId == null || kind == null) return;
        HINTS.put(victimId, new Hint(attackerId, kind, System.currentTimeMillis()));
    }

    /** Like {@link #take}, but leaves the hint for the economy listener that runs later. */
    public static Kind peek(UUID victimId, UUID attackerId) {
        if (victimId == null || attackerId == null) return null;
        Hint hint = HINTS.get(victimId);
        if (hint == null || !hint.attackerId().equals(attackerId)
                || System.currentTimeMillis() - hint.atMs() > TTL_MS) return null;
        return hint.kind();
    }

    /** The kind marked for this attacker and victim a moment ago, or null. */
    public static Kind take(UUID victimId, UUID attackerId) {
        return take(victimId, attackerId, System.currentTimeMillis());
    }

    static Kind take(UUID victimId, UUID attackerId, long nowMs) {
        if (victimId == null || attackerId == null) return null;
        Hint hint = HINTS.remove(victimId);
        if (hint == null || !hint.attackerId().equals(attackerId) || nowMs - hint.atMs() > TTL_MS) return null;
        return hint.kind();
    }
}
