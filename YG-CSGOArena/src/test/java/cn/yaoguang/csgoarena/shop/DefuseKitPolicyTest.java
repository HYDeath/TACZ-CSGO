package cn.yaoguang.csgoarena.shop;

import cn.yaoguang.csgoarena.domain.Team;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefuseKitPolicyTest {

    @Test
    void onlyCtHoldsAndKeepsAKit() {
        assertTrue(DefuseKitPolicy.canHold(Team.CT));
        assertTrue(DefuseKitPolicy.shouldKeep(Team.CT));
        assertFalse(DefuseKitPolicy.canHold(Team.T));
        assertFalse(DefuseKitPolicy.shouldKeep(Team.T));
        assertFalse(DefuseKitPolicy.canHold(Team.SPECTATOR));
        assertFalse(DefuseKitPolicy.shouldKeep(null));
    }

    @Test
    void deathDropsTheKitItem() {
        assertTrue(DefuseKitPolicy.shouldDropOnDeath("defuse"));
        assertFalse(DefuseKitPolicy.shouldDropOnDeath("gun"));
    }
}
