package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.Team;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArenaSpectatorPolicyTest {

    @Test
    void onlyLivingTeammatesAreLegal() {
        assertTrue(ArenaSpectatorPolicy.canAttach(Team.T, Team.T, true));
        assertFalse(ArenaSpectatorPolicy.canAttach(Team.T, Team.CT, true));
        assertFalse(ArenaSpectatorPolicy.canAttach(Team.T, Team.T, false));
        assertFalse(ArenaSpectatorPolicy.canAttach(Team.T, Team.SPECTATOR, true));
        assertFalse(ArenaSpectatorPolicy.canAttach(Team.SPECTATOR, Team.T, true));
    }
}
