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
    }

    /** Minecraft walks 4.317 blocks per second at its normal speed, 30 % of that when sneaking. */
    @Test
    void playersMoveAtTheSpeedOfCs2() {
        assertEquals(215 * 0.0254, 4.317 * (1.0 + WeaponMoveSpeed.multiplier(215, 1.0)), 1.0e-9);
        assertEquals(250 * 0.0254, 4.317 * (1.0 + WeaponMoveSpeed.multiplier(250, 1.0)), 1.0e-9);
        assertEquals(0.52 * 215 * 0.0254, 4.317 * (1.0 + WeaponMoveSpeed.walkMultiplier(215, 1.0)), 1.0e-9);
        assertEquals(0.34 * 215 * 0.0254, 4.317 * 0.3 * (1.0 + WeaponMoveSpeed.crouchMultiplier(215, 1.0)), 1.0e-9);
    }

    @Test
    void outsideMatchesTheAccuracyKeepsItsOldMeasure() {
        assertEquals(4.317 / 20.0 * 215 / 250.0 * 1.80, WeaponMoveSpeed.survivalRunBlocksPerTick(215, true), 1.0e-9);
        assertEquals(4.317 / 20.0 * 240 / 250.0 * 1.75, WeaponMoveSpeed.survivalRunBlocksPerTick(240, false), 1.0e-9);
    }

    /** The accuracy of a running player is measured against the speed the server gives him. */
    @Test
    void theRoomsShareCountsForMovingAndForAccuracy() {
        assertEquals(1.5 * 215 * 0.0254 / 20.0, WeaponMoveSpeed.runBlocksPerTick(215, 1.5), 1.0e-9);
        assertEquals(WeaponMoveSpeed.runBlocksPerTick(215, 1.5),
                4.317 / 20.0 * (1.0 + WeaponMoveSpeed.multiplier(215, 1.5)), 1.0e-9);
    }

    private static cn.yaoguang.taczbridge.cs2data.Cs2WeaponRegistry registryOrNull() {
        try {
            return cn.yaoguang.taczbridge.cs2data.Cs2WeaponRegistry.loadFromClasspath();
        } catch (Exception ignored) {
            return null;
        }
    }
}
