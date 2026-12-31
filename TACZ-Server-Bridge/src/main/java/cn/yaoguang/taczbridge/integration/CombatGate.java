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
     * The match decides what this player looks at (dead, or watching). Asked for a packet on the
     * network thread, so it may only read.
     */
    default boolean controlsCamera(Player player) {
        return false;
    }

    /** The player has done something with a TACZ key. May be called on any thread. */
    default void active(Player player) {
    }

    /** The player asks to look through this one; a match decides. May be called on any thread. */
    default void watch(Player player, java.util.UUID wanted) {
    }

    /** @return which match this player plays in and what its room is called, or null outside of matches */
    default MatchRef matchOf(Player player) {
        return null;
    }

    /** @param id of a {@link MatchRef} */
    default boolean isRunning(String id) {
        return false;
    }

    /** @return who is in this room of a match now: who plays, is dead or watches; nobody when it is gone. May be called on any thread. */
    default java.util.Set<java.util.UUID> membersOf(java.util.UUID room) {
        return java.util.Set.of();
    }

    /** @param id another one for every match */
    record MatchRef(String id, String room) {}

    /** The last grenade or the bomb has left this hand. On the thread of the player. */
    default void handEmptied(Player player) {
    }

    /** The use key on an item of the match that lies there. On the thread of the player. */
    default void useItem(Player player, int entity) {
    }

    /** Tells the match what is about to hit the victim, for its kill feed. */
    default void noteHit(Player attacker, Player victim, HitInfo hit) {
    }

    /** Tells the match who has blinded the victim with a flash, for the assist. On the thread of the flash. */
    default void noteFlash(java.util.UUID thrower, java.util.UUID victim, long untilNanos) {
    }

    /**
     * @param gunId  the gun that fired, null for a knife or a grenade
     * @param itemId whatever did the damage, for its picture in the kill feed
     */
    record HitInfo(String gunId, String itemId, String weapon, boolean headshot, boolean throughWall,
                   boolean throughSmoke, boolean noScope, boolean blind) {
        public static HitInfo of(String itemId, String weapon) {
            return new HitInfo(null, itemId, weapon, false, false, false, false, false);
        }
    }

    /** Whether this block is a part of a published map, which stays as it was built. On the thread of the block. */
    default boolean belongsToMap(org.bukkit.block.Block block) {
        return false;
    }

    /** 1 when this player plays for T, 2 for CT, 0 outside of a match. */
    default int side(Player player) {
        return 0;
    }

    /** What invisible blocks are for what this player shoots, throws and stabs at. */
    default cn.yaoguang.taczbridge.ballistics.Barriers barriers(Player player) {
        return cn.yaoguang.taczbridge.ballistics.Barriers.BLOCK;
    }

    /** Running speed in this player's match, 1 for the speed of CS2. */
    default double runSpeedShare(Player player) {
        return 1.0;
    }

    /**
     * The part of the damage that reaches the victim: a room sets it for teammates
     * and for the thrower himself.
     */
    default double damageMultiplier(Player attacker, Player victim, DamageKind kind) {
        return 1.0;
    }
}
