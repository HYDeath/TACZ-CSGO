package cn.yaoguang.taczbridge.objective;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StandaloneBombAudiencePolicyTest {

    @Test
    void planterAlwaysReceivesInTheSameWorld() {
        assertTrue(StandaloneBombAudiencePolicy.include(true, 10_000.0, true, false));
        assertFalse(StandaloneBombAudiencePolicy.include(false, 1.0, true, true));
    }

    @Test
    void nearbyListenerReceives() {
        assertTrue(StandaloneBombAudiencePolicy.include(true, 96.0 * 96.0, false, true));
        assertFalse(StandaloneBombAudiencePolicy.include(true, 96.0 * 96.0 + 1.0, false, true));
    }

    @Test
    void oldOrVanillaClientsAreSkipped() {
        assertFalse(StandaloneBombAudiencePolicy.include(true, 1.0, false, false));
        assertFalse(StandaloneBombAudiencePolicy.listensToBombState(Set.of()));
        assertFalse(StandaloneBombAudiencePolicy.listensToBombState(Set.of("tacz:c2s_shoot")));
        assertTrue(StandaloneBombAudiencePolicy.listensToBombState(
                Set.of(StandaloneBombAudiencePolicy.BOMB_STATE_CHANNEL)));
        assertTrue(StandaloneBombAudiencePolicy.listensToBombState(
                Set.of(cn.yaoguang.taczbridge.network.TaczMux.CHANNEL)));
    }

    @Test
    void standaloneUsesOldestCompatibleProtocol() {
        assertEquals(1, StandaloneBombAudiencePolicy.protocol(false));
        assertEquals(3, StandaloneBombAudiencePolicy.protocol(true));
    }

    @Test
    void theNextC4OfAPlayerIsAnotherRound() {
        java.util.UUID planter = java.util.UUID.randomUUID();
        String first = StandaloneBombAudiencePolicy.round(planter, 1_000L);
        assertTrue(first.startsWith("standalone-"));
        assertFalse(first.equals(StandaloneBombAudiencePolicy.round(planter, 4_000L)));
        assertTrue(first.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 64, first);
    }
}
