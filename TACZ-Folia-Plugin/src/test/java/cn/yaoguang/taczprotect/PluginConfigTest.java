package cn.yaoguang.taczprotect;

import cn.yaoguang.taczprotect.config.PluginConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PluginConfigTest {
    @Test
    void defaultsAreValid() {
        var config = PluginConfig.parse(30, 100.0, "Vault", 30, 24);
        assertEquals("vault", config.paymentProvider());
    }

    @Test
    void renewalWindowMustBeShorterThanTerm() {
        assertThrows(IllegalArgumentException.class, () -> PluginConfig.parse(1, 100.0, "vault", 30, 24));
        assertThrows(IllegalArgumentException.class, () -> PluginConfig.parse(1, 100.0, "vault", 30, 48));
        assertDoesNotThrow(() -> PluginConfig.parse(2, 100.0, "vault", 30, 24));
    }

    @Test
    void playerPointsPriceMustBeWhole() {
        assertThrows(IllegalArgumentException.class, () -> PluginConfig.parse(30, 99.5, "playerpoints", 30, 24));
        assertDoesNotThrow(() -> PluginConfig.parse(30, 99.5, "vault", 30, 24));
        assertDoesNotThrow(() -> PluginConfig.parse(30, 100, "playerpoints", 30, 24));
    }
}
