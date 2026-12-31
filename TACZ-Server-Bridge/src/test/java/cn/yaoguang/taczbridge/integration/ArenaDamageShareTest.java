package cn.yaoguang.taczbridge.integration;

import cn.yaoguang.csgoarena.domain.MatchRules;
import cn.yaoguang.csgoarena.domain.RoomRule;
import cn.yaoguang.taczbridge.integration.CombatGate.DamageKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ArenaDamageShareTest {
    @Test
    void anUntouchedRoomUsesTheSharesOfTheCompetitiveConfig() {
        MatchRules cs2 = MatchRules.competitive(13);
        assertEquals(0.33, ArenaCombatGate.share(cs2, DamageKind.GUN, false));
        assertEquals(0.85, ArenaCombatGate.share(cs2, DamageKind.GRENADE, false));
        assertEquals(0.4, ArenaCombatGate.share(cs2, DamageKind.MELEE, false));
        assertEquals(1.0, ArenaCombatGate.share(cs2, DamageKind.GRENADE, true));
    }

    @Test
    void aRoomCanSetEveryShareOnItsOwn() {
        MatchRules cs2 = MatchRules.competitive(13);
        MatchRules own = cs2.withRoom(cs2.room().with(RoomRule.FRIENDLY_FIRE_GUNS, 100).with(RoomRule.SELF_DAMAGE, 0));
        assertEquals(1.0, ArenaCombatGate.share(own, DamageKind.GUN, false));
        assertEquals(0.85, ArenaCombatGate.share(own, DamageKind.GRENADE, false));
        assertEquals(0.0, ArenaCombatGate.share(own, DamageKind.GRENADE, true));
        assertEquals(1.0, ArenaCombatGate.share(own, DamageKind.EXPLOSION, true));
    }
}
