package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.MatchRules;
import cn.yaoguang.csgoarena.domain.Team;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public interface CombatContextService {
    Optional<CombatContext> contextFor(UUID playerId);

    /**
     * Who threw something may have left the match before it burns or goes off.
     *
     * @return what is known of the attacker, for a thrown thing also what they were in the round of the victim
     */
    default Optional<CombatContext> attackerFor(UUID attacker, UUID victim, CombatRuleEngine.DamageKind kind) {
        return contextFor(attacker);
    }

    /** Somebody without a match has thrown something: what they throw from now on is not of the match they left. */
    default void threwOutside(UUID player) { }

    /**
     * Arena never applies PlayerGuild same-guild deny. Kept so older Bridge
     * jars still resolve the method; always returns false.
     */
    default boolean denySameGuildDamage(UUID attacker, UUID victim) {
        return false;
    }

    /**
     * Full per-player combat snapshot: room/match/round tokens, live flag
     * (room LIVE and round phase LIVE), team, and the match rules so damage
     * kinds (gun/fire/grenade/self/collision) resolve against one source.
     */
    record CombatContext(UUID roomId, String matchId, String roundId, boolean live,
                         boolean combatantAlive, Team team, MatchRules rules) {
        public CombatContext {
            Objects.requireNonNull(roomId, "roomId");
            Objects.requireNonNull(matchId, "matchId");
            Objects.requireNonNull(roundId, "roundId");
            Objects.requireNonNull(team, "team");
            Objects.requireNonNull(rules, "rules");
            if (matchId.isBlank()) throw new IllegalArgumentException("matchId must not be blank");
            if (roundId.isBlank()) throw new IllegalArgumentException("roundId must not be blank");
            if (team == Team.SPECTATOR) throw new IllegalArgumentException("spectators cannot have combat context");
        }
    }
}
