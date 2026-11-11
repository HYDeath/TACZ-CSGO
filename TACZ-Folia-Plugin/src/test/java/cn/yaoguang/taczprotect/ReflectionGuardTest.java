package cn.yaoguang.taczprotect;

import cn.yaoguang.taczprotect.combat.ReflectionGuard;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ReflectionGuardTest {
    @Test
    void guardsOnlyWhileReflectionIsActive() {
        var guard = new ReflectionGuard();
        var victim = UUID.randomUUID();
        assertFalse(guard.isGuarded(victim));
        assertTrue(guard.enter(victim));
        assertTrue(guard.isGuarded(victim));
        assertFalse(guard.enter(victim));
        guard.exit(victim);
        assertFalse(guard.isGuarded(victim));
    }
}
