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
}
