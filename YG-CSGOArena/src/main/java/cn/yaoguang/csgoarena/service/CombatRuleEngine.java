package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.MatchRules;
import cn.yaoguang.csgoarena.service.CombatContextService.CombatContext;

/**
 * Single pure decision point for every arena damage interaction. Both the
 * Arena backstop listener and Bridge's authoritative damage paths consult it,
 * so gun, fire, grenade, melee, self and collision rules can never diverge.
 */
public final class CombatRuleEngine {
    public enum DamageKind { GUN, MELEE, GRENADE, EXPLOSION, FIRE, COLLISION, OTHER }
    public enum Decision { NOT_MANAGED, ALLOW, DENY }

    private CombatRuleEngine() {}

    /**
     * @param attacker attacker context, or null when the attacker is not in a match
     * @param victim   victim context, or null when the victim is not in a match
     * @param self     true when attacker and victim are the same player
     */
    public static Decision decide(CombatContext attacker, CombatContext victim,
                                  boolean self, DamageKind kind) {
        if (self) {
            if (attacker == null) return Decision.NOT_MANAGED;
            if (!attacker.live() || !attacker.combatantAlive()) return Decision.DENY;
            return attacker.rules().selfDamage() ? Decision.ALLOW : Decision.DENY;
        }
        if (attacker == null && victim == null) return Decision.NOT_MANAGED;
        // A managed player must never trade damage with an outsider.
        if (attacker == null || victim == null) return Decision.DENY;
        if (!attacker.roomId().equals(victim.roomId())) return Decision.DENY;
        if (!attacker.matchId().equals(victim.matchId())) return Decision.DENY;
        if (!attacker.roundId().equals(victim.roundId())) return Decision.DENY;
        if (!attacker.live() || !victim.live()) return Decision.DENY;
        if (!attacker.combatantAlive()) return Decision.DENY;
        if (attacker.team() == victim.team()) {
            return friendlyFireAllowed(attacker.rules(), kind) ? Decision.ALLOW : Decision.DENY;
        }
        return Decision.ALLOW;
    }

    /** Which friendly-fire flag governs the given damage kind. */
    static boolean friendlyFireAllowed(MatchRules rules, DamageKind kind) {
        return switch (kind) {
            case FIRE -> rules.fireFriendlyFire();
            case GRENADE, EXPLOSION -> rules.grenadeFriendlyFire();
            case COLLISION -> rules.collision();
            case GUN, MELEE, OTHER -> rules.friendlyFire();
        };
    }
}
