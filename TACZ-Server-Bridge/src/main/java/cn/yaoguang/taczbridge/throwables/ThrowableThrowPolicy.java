package cn.yaoguang.taczbridge.throwables;

/**
 * Folia throw accept rules. Switching to a different nade must not inherit
 * the previous throwable's cooldown, and the item may sit in any inventory
 * slot while the held-slot packet is still in flight.
 */
public final class ThrowableThrowPolicy {
    private ThrowableThrowPolicy() {
    }

    public static boolean cooldownBlocks(String requestedId, String lastThrownId, long nowMs, long untilMs) {
        if (requestedId == null || requestedId.isBlank()) return true;
        if (lastThrownId == null || lastThrownId.isBlank()) return false;
        return lastThrownId.equals(requestedId) && nowMs < untilMs;
    }

    public static boolean heldMatches(String requestedId, String heldId, int heldAmount) {
        return requestedId != null && requestedId.equals(heldId) && heldAmount > 0;
    }

    /**
     * The state packet names no world, so a flying grenade is only for a thrower who is still in its world:
     * elsewhere the client would draw it at the same coordinates. The end always goes out.
     */
    public static boolean showsThrower(boolean alive, boolean sameWorld) {
        return !alive || sameWorld;
    }
}
