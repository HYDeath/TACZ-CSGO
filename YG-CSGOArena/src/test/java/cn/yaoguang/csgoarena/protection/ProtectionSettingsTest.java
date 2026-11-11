package cn.yaoguang.csgoarena.protection;

import cn.yaoguang.csgoarena.residence.ResidenceDecision;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ProtectionSettingsTest {
    private final ProtectionSettings settings = new ProtectionSettings(true, true, true, true);

    @Test
    void residencePvpMustBeExplicitlyEnabled() {
        assertTrue(settings.denyPvp(new ResidenceDecision(ResidenceDecision.Status.PROTECTED, false, false, false)));
        assertFalse(settings.denyPvp(new ResidenceDecision(ResidenceDecision.Status.PROTECTED, true, false, false)));
        assertFalse(settings.denyPvp(ResidenceDecision.outside()));
    }

    @Test
    void blockAndExplosionProtectionFailClosedOnQueryError() {
        assertTrue(settings.denyPvp(ResidenceDecision.error()));
        assertTrue(settings.denyBlockBreak(ResidenceDecision.error()));
        assertTrue(settings.denyExplosion(ResidenceDecision.error()));
        assertTrue(settings.denyBlockBreak(new ResidenceDecision(ResidenceDecision.Status.PROTECTED, true, false, true)));
        assertTrue(settings.denyExplosion(new ResidenceDecision(ResidenceDecision.Status.PROTECTED, true, true, false)));
    }

    @Test
    void disabledPoliciesAndFailOpenConfigurationAreHonored() {
        var disabled = new ProtectionSettings(false, false, false, false);
        assertFalse(disabled.denyPvp(ResidenceDecision.error()));
        assertFalse(disabled.denyBlockBreak(ResidenceDecision.error()));
        assertFalse(disabled.denyExplosion(ResidenceDecision.error()));
    }
}
