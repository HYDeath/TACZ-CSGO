package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArenaCommandPolicyTest {

    @Test
    void allowsCsgoGuiAndLeave() {
        assertTrue(ArenaCommandPolicy.allowedDuringMatch("/csgo"));
        assertTrue(ArenaCommandPolicy.allowedDuringMatch("/csgo gui"));
        assertTrue(ArenaCommandPolicy.allowedDuringMatch("/yg:csgo leave"));
        assertTrue(ArenaCommandPolicy.isLeave("/csgo leave"));
        assertFalse(ArenaCommandPolicy.allowedDuringMatch("/csgo start"));
        assertFalse(ArenaCommandPolicy.allowedDuringMatch("/give"));
    }

    @Test
    void allowsTpsbarAndRegionbarForPlayersAndAutoHide() {
        assertTrue(ArenaCommandPolicy.allowedDuringMatch("/tpsbar"));
        assertTrue(ArenaCommandPolicy.allowedDuringMatch("/tpsbar off"));
        assertTrue(ArenaCommandPolicy.allowedDuringMatch("/regionbar"));
        assertTrue(ArenaCommandPolicy.allowedDuringMatch("arbor:regionbar hide"));
        assertFalse(ArenaCommandPolicy.allowedDuringMatch("/spawn"));
    }

    @Test
    void stakesAndAdminHelpWorkInsideARoom() {
        assertTrue(ArenaCommandPolicy.allowedDuringMatch("/csgo stake confirm"));
        assertTrue(ArenaCommandPolicy.allowedDuringMatch("/csgo admin pause", true));
        assertFalse(ArenaCommandPolicy.allowedDuringMatch("/csgo admin pause", false));
        assertFalse(ArenaCommandPolicy.allowedDuringMatch("/tpa somebody", true));
    }

    @Test
    void theCallsOfAMatchWorkInAMatch() {
        for (String call : new String[]{"timeout", "surrender", "vote yes", "vote no", "warmup"}) assertTrue(ArenaCommandPolicy.allowedDuringMatch("/csgo " + call), call);
        assertFalse(ArenaCommandPolicy.allowedDuringMatch("/vote yes"));
    }

    @Test
    void theShopOpensByCommandWhereItIsNeeded() {
        assertTrue(ArenaCommandPolicy.allowedDuringMatch("/csgo buy"));
        assertFalse(ArenaCommandPolicy.allowedDuringMatch("/csgo buy ak47"));
    }

    @Test
    void everybodyInARoomCanReadItsRules() {
        assertTrue(ArenaCommandPolicy.allowedDuringMatch("/csgo rules"));
        assertFalse(ArenaCommandPolicy.allowedDuringMatch("/csgo admin rules map"));
        assertTrue(ArenaCommandPolicy.allowedDuringMatch("/csgo admin rules map", true));
    }
}
