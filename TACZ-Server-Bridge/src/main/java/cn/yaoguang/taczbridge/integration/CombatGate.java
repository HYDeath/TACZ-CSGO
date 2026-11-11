package cn.yaoguang.taczbridge.integration;

import org.bukkit.entity.Player;

public interface CombatGate {
    /** Bridge-owned damage kinds; no Arena classes so permissive servers stay Arena-free. */
    enum DamageKind { GUN, MELEE, GRENADE, EXPLOSION, FIRE }

    boolean allows(Player player, TaczCombatAction action, String logicalItemId);

    default boolean isManaged(Player player) {
        return false;
    }

    /**
     * C4 plant scope. Default is free placement (no Arena, or player not in a
     * live defusal round). Arena matches still force A/B sites.
     */
    enum PlantMode { FREE, ARENA_SITES, DENY }

    default PlantMode plantMode(Player player) {
        return PlantMode.FREE;
    }

    /**
     * Pair-wise damage authorization consulted before Bridge deals any
     * player-vs-player damage (gun, knife, grenade, rocket, fire). The
     * permissive gate allows everything.
     */
    default boolean allowsDamage(Player attacker, Player victim, DamageKind kind) {
        return true;
    }

    /**
     * Optional per-pair damage scaling. It is used for arena grenade
     * friendly-fire, where self and teammate damage is allowed but reduced.
     */
    default double damageMultiplier(Player attacker, Player victim, DamageKind kind) {
        return 1.0;
    }
}
