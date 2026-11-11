package cn.yaoguang.taczprotect;

import cn.yaoguang.taczprotect.combat.FinalDamagePolicy;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FinalDamagePolicyTest {
    @Test
    void appliesMultiplierThenCapToFinalIncomingAmount() {
        var policy = new FinalDamagePolicy(1.5, 10.0);

        assertEquals(6.0, policy.adjust(4.0));
        assertEquals(10.0, policy.adjust(8.0));
    }

    @Test
    void supportsDisabledDamageAndAnUnlimitedCap() {
        assertEquals(0.0, new FinalDamagePolicy(0.0, Double.POSITIVE_INFINITY).adjust(20.0));
        assertEquals(20.0, new FinalDamagePolicy(1.0, Double.POSITIVE_INFINITY).adjust(20.0));
    }

    @Test
    void rejectsInvalidPolicyAndSanitizesInvalidIncomingDamage() {
        assertThrows(IllegalArgumentException.class, () -> new FinalDamagePolicy(-1.0, 10.0));
        assertThrows(IllegalArgumentException.class, () -> new FinalDamagePolicy(Double.NaN, 10.0));
        assertThrows(IllegalArgumentException.class, () -> new FinalDamagePolicy(1.0, -1.0));
        assertThrows(IllegalArgumentException.class, () -> new FinalDamagePolicy(1.0, Double.NaN));

        var policy = new FinalDamagePolicy(1.0, 10.0);
        assertEquals(0.0, policy.adjust(-1.0));
        assertEquals(0.0, policy.adjust(Double.NaN));
        assertEquals(0.0, policy.adjust(Double.POSITIVE_INFINITY));
    }

    @Test
    void finiteCapContainsMultiplierOverflow() {
        assertEquals(10.0, new FinalDamagePolicy(Double.MAX_VALUE, 10.0).adjust(2.0));
    }
}
