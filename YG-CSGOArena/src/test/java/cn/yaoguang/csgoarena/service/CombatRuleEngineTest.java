package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.MatchRules;
import cn.yaoguang.csgoarena.domain.OvertimeFormat;
import cn.yaoguang.csgoarena.domain.RewardDistribution;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.service.CombatContextService.CombatContext;
import cn.yaoguang.csgoarena.service.CombatRuleEngine.DamageKind;
import cn.yaoguang.csgoarena.service.CombatRuleEngine.Decision;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CombatRuleEngineTest {

    private final UUID room = UUID.randomUUID();

    private static MatchRules rules(boolean ff, boolean fireFf, boolean grenadeFf,
                                    boolean self, boolean collision) {
        return new MatchRules(8, OvertimeFormat.MR3, 15 * 20, 115 * 20, 40 * 20,
                ff, fireFf, grenadeFf, self, collision, true, true,
                RewardDistribution.EQUAL, MatchRules.defaultActions());
    }

    private CombatContext ctx(Team team, boolean live, MatchRules rules) {
        return new CombatContext(room, "match-1", "round-1", live, true, team, rules);
    }

    @Test
    void unmanagedPairIsNotManaged() {
        assertEquals(Decision.NOT_MANAGED, CombatRuleEngine.decide(null, null, false, DamageKind.GUN));
    }

    @Test
    void managedVersusOutsiderIsDenied() {
        var ctx = ctx(Team.T, true, rules(false, false, false, true, true));
        assertEquals(Decision.DENY, CombatRuleEngine.decide(ctx, null, false, DamageKind.GUN));
        assertEquals(Decision.DENY, CombatRuleEngine.decide(null, ctx, false, DamageKind.GUN));
    }

    @Test
    void crossRoomMatchOrRoundIsDenied() {
        var r = rules(true, true, true, true, true);
        var attacker = ctx(Team.T, true, r);
        var otherRoom = new CombatContext(UUID.randomUUID(), "match-1", "round-1", true, true, Team.CT, r);
        var otherMatch = new CombatContext(room, "match-2", "round-1", true, true, Team.CT, r);
        var otherRound = new CombatContext(room, "match-1", "round-2", true, true, Team.CT, r);
        assertEquals(Decision.DENY, CombatRuleEngine.decide(attacker, otherRoom, false, DamageKind.GUN));
        assertEquals(Decision.DENY, CombatRuleEngine.decide(attacker, otherMatch, false, DamageKind.GUN));
        assertEquals(Decision.DENY, CombatRuleEngine.decide(attacker, otherRound, false, DamageKind.GUN));
    }

    @Test
    void freezeAndEndedPhasesDenyAllDamage() {
        var r = rules(true, true, true, true, true);
        assertEquals(Decision.DENY, CombatRuleEngine.decide(
                ctx(Team.T, false, r), ctx(Team.CT, false, r), false, DamageKind.GUN));
    }

    @Test
    void enemyDamageIsAllowedWhenLive() {
        var r = rules(false, false, false, false, false);
        assertEquals(Decision.ALLOW, CombatRuleEngine.decide(
                ctx(Team.T, true, r), ctx(Team.CT, true, r), false, DamageKind.GUN));
    }

    @Test
    void eachFriendlyFireKindUsesItsOwnFlag() {
        var gunOnly = rules(true, false, false, true, true);
        var fireOnly = rules(false, true, false, true, true);
        var grenadeOnly = rules(false, false, true, true, true);

        assertEquals(Decision.ALLOW, sameTeam(gunOnly, DamageKind.GUN));
        assertEquals(Decision.ALLOW, sameTeam(gunOnly, DamageKind.MELEE));
        assertEquals(Decision.DENY, sameTeam(gunOnly, DamageKind.FIRE));
        assertEquals(Decision.DENY, sameTeam(gunOnly, DamageKind.GRENADE));

        assertEquals(Decision.ALLOW, sameTeam(fireOnly, DamageKind.FIRE));
        assertEquals(Decision.DENY, sameTeam(fireOnly, DamageKind.GUN));

        assertEquals(Decision.ALLOW, sameTeam(grenadeOnly, DamageKind.GRENADE));
        assertEquals(Decision.ALLOW, sameTeam(grenadeOnly, DamageKind.EXPLOSION));
        assertEquals(Decision.DENY, sameTeam(grenadeOnly, DamageKind.GUN));
    }

    private Decision sameTeam(MatchRules r, DamageKind kind) {
        return CombatRuleEngine.decide(ctx(Team.T, true, r), ctx(Team.T, true, r), false, kind);
    }

    @Test
    void selfDamageFollowsSelfDamageRule() {
        var selfOn = ctx(Team.T, true, rules(false, false, false, true, true));
        var selfOff = ctx(Team.T, true, rules(true, true, true, false, true));
        assertEquals(Decision.ALLOW, CombatRuleEngine.decide(selfOn, selfOn, true, DamageKind.GRENADE));
        assertEquals(Decision.DENY, CombatRuleEngine.decide(selfOff, selfOff, true, DamageKind.GRENADE));
        assertEquals(Decision.NOT_MANAGED, CombatRuleEngine.decide(null, null, true, DamageKind.GRENADE));
    }

    @Test
    void selfDamageOutsideLiveRoundIsDenied() {
        var frozenSelf = ctx(Team.T, false, rules(true, true, true, true, true));
        assertEquals(Decision.DENY, CombatRuleEngine.decide(frozenSelf, frozenSelf, true, DamageKind.GRENADE));
    }

    @Test
    void deadAttackerCannotDealDamage() {
        var r = rules(true, true, true, true, true);
        var dead = new CombatContext(room, "match-1", "round-1", true, false, Team.T, r);
        var live = ctx(Team.CT, true, r);
        assertEquals(Decision.DENY, CombatRuleEngine.decide(dead, live, false, DamageKind.MELEE));
        assertEquals(Decision.DENY, CombatRuleEngine.decide(dead, dead, true, DamageKind.GRENADE));
    }

    @Test
    void collisionKindUsesCollisionFlag() {
        assertEquals(Decision.ALLOW, sameTeam(rules(false, false, false, false, true), DamageKind.COLLISION));
        assertEquals(Decision.DENY, sameTeam(rules(true, true, true, true, false), DamageKind.COLLISION));
    }
}
