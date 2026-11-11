package cn.yaoguang.taczprotect;

import cn.yaoguang.taczprotect.combat.GunDamageClassifier;
import cn.yaoguang.taczprotect.combat.TaczDamageTypeRules;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TaczDamageTypeRulesTest {
    @Test
    void recognizesEveryDefaultTaczBulletDamageTypeWhenConfigurationIsMissing() {
        var rules = new TaczDamageTypeRules(null);

        assertTrue(rules.usedFallback());
        assertEquals(GunDamageClassifier.Verdict.GUN, rules.classify("tacz:bullet"));
        assertEquals(GunDamageClassifier.Verdict.GUN, rules.classify("tacz:bullet_ignore_armor"));
        assertEquals(GunDamageClassifier.Verdict.GUN, rules.classify("tacz:bullet_void"));
        assertEquals(GunDamageClassifier.Verdict.GUN, rules.classify("tacz:bullet_void_ignore_armor"));
    }

    @Test
    void usesAnExplicitValidatedAllowlist() {
        var rules = new TaczDamageTypeRules(List.of("custom:rifle", " custom:sniper ", "custom:rifle"));

        assertFalse(rules.usedFallback());
        assertEquals(2, rules.allowedTypes().size());
        assertEquals(GunDamageClassifier.Verdict.GUN, rules.classify("custom:rifle"));
        assertEquals(GunDamageClassifier.Verdict.GUN, rules.classify("custom:sniper"));
        assertEquals(GunDamageClassifier.Verdict.NOT_GUN, rules.classify("tacz:bullet"));
    }

    @Test
    void invalidOrEmptyConfigurationFallsBackAtomically() {
        for (var configured : List.of(
                List.of(),
                List.of("custom:rifle", "BAD KEY"),
                List.of("custom:rifle", 42))) {
            var rules = new TaczDamageTypeRules(configured);
            assertTrue(rules.usedFallback());
            assertEquals(GunDamageClassifier.Verdict.GUN, rules.classify("tacz:bullet"));
            assertEquals(GunDamageClassifier.Verdict.NOT_GUN, rules.classify("custom:rifle"));
        }
    }

    @Test
    void doesNotExpandProtectionToSimilarOrUnknownDamageTypes() {
        var rules = new TaczDamageTypeRules(null);
        assertEquals(GunDamageClassifier.Verdict.NOT_GUN, rules.classify("tacz:bullet_explosion"));
        assertEquals(GunDamageClassifier.Verdict.NOT_GUN, rules.classify("TACZ:bullet"));
        assertEquals(GunDamageClassifier.Verdict.NOT_GUN, rules.classify("minecraft:arrow"));
    }

    @Test
    void treatsMissingDamageTypeMetadataAsUnknown() {
        var rules = new TaczDamageTypeRules(null);
        assertEquals(GunDamageClassifier.Verdict.UNKNOWN, rules.classify(null));
        assertEquals(GunDamageClassifier.Verdict.UNKNOWN, rules.classify(""));
        assertEquals(GunDamageClassifier.Verdict.UNKNOWN, rules.classify("  "));
    }
}
