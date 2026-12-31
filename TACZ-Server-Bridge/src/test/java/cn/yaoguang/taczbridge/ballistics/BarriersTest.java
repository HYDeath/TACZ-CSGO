package cn.yaoguang.taczbridge.ballistics;

import cn.yaoguang.csgoarena.domain.MatchRules;
import cn.yaoguang.csgoarena.domain.RoomRule;
import cn.yaoguang.taczbridge.integration.ArenaCombatGate;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BarriersTest {
    @Test
    void inAMatchTheyStopPlayersOnly() {
        assertEquals(Barriers.AIR, ArenaCombatGate.barriers(MatchRules.competitive(13)));
        assertTrue(Barriers.AIR.skips(Material.BARRIER));
        assertFalse(Barriers.AIR.skips(Material.GLASS));
        assertFalse(Barriers.BLOCK.skips(Material.BARRIER), "the workbench outside of a match");
    }

    @Test
    void aMapThatUsesThemAsWallsLetsOnlyLightThrough() {
        MatchRules cs2 = MatchRules.competitive(13);
        Barriers walls = ArenaCombatGate.barriers(cs2.withRoom(cs2.room().with(RoomRule.BARRIERS, 1)));
        assertEquals(Barriers.WINDOW, walls);
        assertFalse(walls.skips(Material.BARRIER));
        assertTrue(walls.forSight().skips(Material.BARRIER));
        assertFalse(Barriers.BLOCK.forSight().skips(Material.BARRIER));
    }
}
