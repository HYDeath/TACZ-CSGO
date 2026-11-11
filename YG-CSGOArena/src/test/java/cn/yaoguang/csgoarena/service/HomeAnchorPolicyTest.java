package cn.yaoguang.csgoarena.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HomeAnchorPolicyTest {

    @Test
    void spectatorNeverPersistsAsHomeMode() {
        assertEquals("SURVIVAL", HomeAnchorPolicy.playableName("SPECTATOR"));
        assertEquals("SURVIVAL", HomeAnchorPolicy.playableName(null));
        assertEquals("CREATIVE", HomeAnchorPolicy.playableName("CREATIVE"));
        assertEquals("SURVIVAL", HomeAnchorPolicy.playableName("SURVIVAL"));
        assertEquals("ADVENTURE", HomeAnchorPolicy.playableName("ADVENTURE"));
    }
}
