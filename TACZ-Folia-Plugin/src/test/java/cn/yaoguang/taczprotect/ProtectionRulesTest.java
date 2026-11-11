package cn.yaoguang.taczprotect;

import cn.yaoguang.taczprotect.combat.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProtectionRulesTest {
    @Test void onlyPositiveClassifierCanProtect() {
        assertTrue(GunProtectionListener.shouldProtect(GunDamageClassifier.Verdict.GUN,true));
        assertFalse(GunProtectionListener.shouldProtect(GunDamageClassifier.Verdict.UNKNOWN,true));
        assertFalse(GunProtectionListener.shouldProtect(GunDamageClassifier.Verdict.NOT_GUN,true));
        assertFalse(GunProtectionListener.shouldProtect(GunDamageClassifier.Verdict.GUN,false));
    }
}
