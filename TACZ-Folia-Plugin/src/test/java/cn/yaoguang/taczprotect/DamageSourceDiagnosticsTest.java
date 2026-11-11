package cn.yaoguang.taczprotect;

import cn.yaoguang.taczprotect.combat.DamageSourceDiagnostics;
import cn.yaoguang.taczprotect.combat.GunDamageClassifier;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DamageSourceDiagnosticsTest {
    @Test
    void disabledDiagnosticsDoNotEvaluateEvent() {
        var messages = new ArrayList<String>();
        var diagnostics = new DamageSourceDiagnostics(false, Duration.ofSeconds(5), messages::add, Clock.systemUTC());
        diagnostics.observe(null, null, GunDamageClassifier.Verdict.UNKNOWN);
        assertEquals(0, messages.size());
    }

    @Test
    void intervalMustBePositive() {
        assertThrows(IllegalArgumentException.class, () -> new DamageSourceDiagnostics(true, Duration.ZERO,
                ignored -> {}, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)));
    }
}
