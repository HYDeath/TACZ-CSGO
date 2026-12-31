package cn.yaoguang.csgoarena.service;

import cn.yaoguang.csgoarena.domain.Team;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArenaSpectatorPolicyTest {

    @Test
    void onlyLivingTeammatesAreLegal() {
        assertTrue(ArenaSpectatorPolicy.canAttach(Team.T, Team.T, true, false));
        assertFalse(ArenaSpectatorPolicy.canAttach(Team.T, Team.CT, true, false));
        assertFalse(ArenaSpectatorPolicy.canAttach(Team.T, Team.T, false, false));
        assertFalse(ArenaSpectatorPolicy.canAttach(Team.T, Team.SPECTATOR, true, false));
        assertTrue(ArenaSpectatorPolicy.canAttach(Team.SPECTATOR, Team.T, true, false), "a watcher sees through any player");
        assertFalse(ArenaSpectatorPolicy.canAttach(Team.SPECTATOR, Team.T, false, false));
    }

    @Test
    void theKeysGoAroundTheLivingInBothDirections() {
        var a = java.util.UUID.randomUUID();
        var b = java.util.UUID.randomUUID();
        var c = java.util.UUID.randomUUID();
        var living = java.util.List.of(a, b, c);
        assertEquals(1, ArenaSpectatorPolicy.beside(living, a, 1));
        assertEquals(0, ArenaSpectatorPolicy.beside(living, c, 1));
        assertEquals(2, ArenaSpectatorPolicy.beside(living, a, -1));
        assertEquals(0, ArenaSpectatorPolicy.beside(living, null, 1), "nobody yet: the first one");
        assertEquals(2, ArenaSpectatorPolicy.beside(living, java.util.UUID.randomUUID(), -1), "he has died: the last one");
        assertEquals(-1, ArenaSpectatorPolicy.beside(java.util.List.of(), a, 1));
    }
}
