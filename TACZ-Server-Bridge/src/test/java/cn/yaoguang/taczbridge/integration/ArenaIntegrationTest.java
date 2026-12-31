package cn.yaoguang.taczbridge.integration;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArenaIntegrationTest {
    @Test
    void anOpenPageAloneMakesNobodyActive() {
        assertTrue(ArenaIntegration.asksByItself("lobby", ""));
        assertTrue(ArenaIntegration.asksByItself("admin", ""));
        assertTrue(ArenaIntegration.asksByItself("buy", "refresh"));
        assertFalse(ArenaIntegration.asksByItself("buy", "open"));
        assertFalse(ArenaIntegration.asksByItself("vote", "yes"));
    }
}
