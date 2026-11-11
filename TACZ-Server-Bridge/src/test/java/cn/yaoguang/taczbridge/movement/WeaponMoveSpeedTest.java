package cn.yaoguang.taczbridge.movement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WeaponMoveSpeedTest {

    @Test
    void knifeIsBaselineAndAwpIsSlower() {
        assertEquals(250, WeaponMoveSpeed.unitsPerSecond("cs2knife:karambit"));
        assertEquals(250, WeaponMoveSpeed.unitsPerSecond("lrtactical:c4"));
        assertEquals(200, WeaponMoveSpeed.unitsPerSecond("cs2_wt:awp"));
        assertEquals(215, WeaponMoveSpeed.unitsPerSecond("cs2_wt:ak47"));
        assertEquals(240, WeaponMoveSpeed.unitsPerSecond("cs2_wt:glock_18"));
        assertEquals(250, WeaponMoveSpeed.unitsPerSecond("cs2knife:butterfly_knife_slaughter"));
        assertEquals(250, WeaponMoveSpeed.unitsPerSecond("cs2knife:m9"));
        assertEquals(240, WeaponMoveSpeed.unitsPerSecond(null));
        assertEquals(240, WeaponMoveSpeed.unitsPerSecond(""));
        assertEquals(WeaponMoveSpeed.KNIFE_BOOST, WeaponMoveSpeed.runBoostFor("cs2knife:karambit", (cn.yaoguang.taczbridge.cs2data.Cs2WeaponDefinition) null));
        assertEquals(1.8, WeaponMoveSpeed.KNIFE_BOOST, 1.0e-9);
        assertEquals(WeaponMoveSpeed.PISTOL_BOOST, WeaponMoveSpeed.runBoostFor("cs2_wt:glock_18", (cn.yaoguang.taczbridge.cs2data.Cs2WeaponDefinition) null));
        assertEquals(WeaponMoveSpeed.RIFLE_BOOST, WeaponMoveSpeed.runBoostFor("cs2_wt:ak47", (cn.yaoguang.taczbridge.cs2data.Cs2WeaponDefinition) null));
        assertEquals(WeaponMoveSpeed.PRIMARY_BOOST, WeaponMoveSpeed.runBoostFor("cs2_wt:awp", (cn.yaoguang.taczbridge.cs2data.Cs2WeaponDefinition) null));
        assertEquals(WeaponMoveSpeed.PRIMARY_BOOST, WeaponMoveSpeed.runBoostFor("cs2_wt:mp7", (cn.yaoguang.taczbridge.cs2data.Cs2WeaponDefinition) null));
        assertEquals(WeaponMoveSpeed.PRIMARY_BOOST, WeaponMoveSpeed.runBoostFor("cs2_wt:nova", (cn.yaoguang.taczbridge.cs2data.Cs2WeaponDefinition) null));
        assertEquals(1.8, WeaponMoveSpeed.RUN_BOOST, 1.0e-9);
        assertEquals(1.8, WeaponMoveSpeed.KNIFE_BOOST, 1.0e-9);
        assertEquals(1.75, WeaponMoveSpeed.PISTOL_BOOST, 1.0e-9);
        assertEquals(1.75, WeaponMoveSpeed.PRIMARY_BOOST, 1.0e-9);
        assertEquals(1.80, WeaponMoveSpeed.RIFLE_BOOST, 1.0e-9);
        assertEquals(0.8, WeaponMoveSpeed.multiplier(250, WeaponMoveSpeed.RUN_BOOST), 1.0e-9);
        assertEquals(240 / 250.0 * WeaponMoveSpeed.PISTOL_BOOST - 1.0,
                WeaponMoveSpeed.multiplier(240, WeaponMoveSpeed.PISTOL_BOOST), 1.0e-9);
        assertEquals(200 / 250.0 * WeaponMoveSpeed.PRIMARY_BOOST - 1.0,
                WeaponMoveSpeed.multiplier(200, WeaponMoveSpeed.PRIMARY_BOOST), 1.0e-9);
        assertEquals(215 / 250.0 * WeaponMoveSpeed.RIFLE_BOOST - 1.0,
                WeaponMoveSpeed.multiplier(215, WeaponMoveSpeed.RIFLE_BOOST), 1.0e-9);
        assertEquals(215 / 250.0 - 1.0,
                WeaponMoveSpeed.walkMultiplier(215, WeaponMoveSpeed.PRIMARY_BOOST), 1.0e-9);
        assertEquals(0.0, WeaponMoveSpeed.walkMultiplier(250, WeaponMoveSpeed.RUN_BOOST), 1.0e-9);
        assertEquals(0.0, WeaponMoveSpeed.crouchMultiplier(250), 1.0e-9);
        assertEquals(215 / 250.0 - 1.0, WeaponMoveSpeed.crouchMultiplier(215), 1.0e-9);
        cn.yaoguang.taczbridge.cs2data.Cs2WeaponRegistry registry = registryOrNull();
        org.junit.jupiter.api.Assumptions.assumeTrue(registry != null && registry.resolveGun("cs2_wt:awp") != null);
        assertEquals(100, WeaponMoveSpeed.unitsPerSecond("cs2_wt:awp", true, registry));
        assertEquals(200, WeaponMoveSpeed.unitsPerSecond("cs2_wt:awp", false, registry));
        assertEquals(150, WeaponMoveSpeed.unitsPerSecond("cs2_wt:aug", true, registry));
        assertEquals(220, WeaponMoveSpeed.unitsPerSecond("cs2_wt:aug", false, registry));
        assertEquals(150, WeaponMoveSpeed.unitsPerSecond("cs2_wt:sg553", true, registry));
        assertEquals(120, WeaponMoveSpeed.unitsPerSecond("cs2_wt:g3sg1", true, registry));
        assertEquals(120, WeaponMoveSpeed.unitsPerSecond("cs2_wt:scar20", true, registry));
        assertEquals(230, WeaponMoveSpeed.unitsPerSecond("cs2_wt:ssg08", true, registry));
        assertEquals(WeaponMoveSpeed.PRIMARY_BOOST, WeaponMoveSpeed.runBoostFor("cs2_wt:awp", registry));
        assertEquals(WeaponMoveSpeed.RIFLE_BOOST, WeaponMoveSpeed.runBoostFor("cs2_wt:ak47", registry));
        assertEquals(WeaponMoveSpeed.PISTOL_BOOST, WeaponMoveSpeed.runBoostFor("cs2_wt:glock_18", registry));
    }

    private static cn.yaoguang.taczbridge.cs2data.Cs2WeaponRegistry registryOrNull() {
        try {
            return cn.yaoguang.taczbridge.cs2data.Cs2WeaponRegistry.loadFromClasspath();
        } catch (Exception ignored) {
            return null;
        }
    }
}
