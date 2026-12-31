package cn.yaoguang.csgoarena.service;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** What the Bridge knows about the hit it is dealing right now, for the kill feed. */
public final class HitNote {
    /**
     * @param gunId  the gun that fired; null for a knife and a grenade
     * @param itemId whatever did the damage, for its picture
     * @param flags  see {@link cn.yaoguang.csgoarena.domain.KillFeedEntry}
     */
    public record Hit(UUID attacker, String gunId, String itemId, String weapon, int flags, long atMs) {
        public boolean headshot() { return (flags & cn.yaoguang.csgoarena.domain.KillFeedEntry.HEADSHOT) != 0; }
    }

    /** The death comes within the same call; a server that stalls right then still knows the weapon. */
    private static final long TTL_MS = 1_000L;
    private static final Map<UUID, Hit> LAST = new ConcurrentHashMap<>();

    private HitNote() {}

    public static void note(UUID victim, UUID attacker, String gunId, String itemId, String weapon, int flags) {
        if (victim == null || attacker == null) return;
        LAST.put(victim, new Hit(attacker, gunId, itemId, weapon, flags, System.currentTimeMillis()));
    }

    /** Like {@link #take}, but leaves the note for the death that may follow. */
    public static Hit peek(UUID victim, UUID attacker) {
        Hit hit = victim == null ? null : LAST.get(victim);
        return hit == null || !hit.attacker().equals(attacker)
                || System.currentTimeMillis() - hit.atMs() > TTL_MS ? null : hit;
    }

    /** The hit of this attacker a moment ago, or null. */
    public static Hit take(UUID victim, UUID attacker) {
        Hit hit = victim == null ? null : LAST.remove(victim);
        return hit == null || !hit.attacker().equals(attacker)
                || System.currentTimeMillis() - hit.atMs() > TTL_MS ? null : hit;
    }
}
