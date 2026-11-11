package cn.yaoguang.taczbridge.cs2data;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Cs2WeaponRegistryTest {
    @Test
    void classpathLoadsMappedCs2GunsAndSkipsVvip() throws Exception {
        Cs2WeaponRegistry registry = Cs2WeaponRegistry.loadFromClasspath();
        assertTrue(registry.size() >= 34);
        Cs2WeaponDefinition ak = registry.resolveGun("cs2_wt:ak47");
        assertNotNull(ak);
        assertEquals(36.0, ak.baseDamage, 0.001);
        assertEquals(4.0, ak.headMultiplier, 0.001);
        assertEquals(100L, ak.cycleTimeMillis());
        Cs2WeaponDefinition awp = registry.resolveGun("cs2_wt:awp");
        assertNotNull(awp);
        assertEquals(200.0, awp.maxSpeedCs(false), 0.001);
        assertEquals(100.0, awp.maxSpeedCs(true), 0.001);
        assertNull(registry.resolveGun("vvip:ak47"));
        assertEquals(50.0, registry.resolveGun("cs2_wt:nova").stand(false), 0.001);
        assertEquals(45.0, registry.resolveGun("cs2_wt:xm1014").stand(false), 0.001);
        assertEquals(30.0, registry.resolveGun("cs2_wt:mag7").stand(false), 0.001);
        assertEquals(65.0, registry.resolveGun("cs2_wt:sawedoff").stand(false), 0.001);
    }
}
