package cn.yaoguang.taczbridge.integration;

import cn.yaoguang.taczbridge.cs2data.Cs2WeaponRegistry;
import cn.yaoguang.taczbridge.throwables.SmokeGeometry;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArenaCs2AmmoTest {
    @Test
    void matchGunsUseTheCs2MagazineWhateverThePackSays() throws IOException {
        Cs2WeaponRegistry registry = Cs2WeaponRegistry.loadFromClasspath();
        // pack values: AWP 10, M4A1-S 30, USP-S 15, Glock 17
        assertEquals(5, ArenaReserveAmmo.magazine(registry.resolveGun("cs2_wt:awp"), 10));
        assertEquals(20, ArenaReserveAmmo.magazine(registry.resolveGun("cs2_wt:m4a1"), 30));
        assertEquals(12, ArenaReserveAmmo.magazine(registry.resolveGun("cs2_wt:usp"), 15));
        assertEquals(20, ArenaReserveAmmo.magazine(registry.resolveGun("cs2_wt:glock_18"), 17));
        assertEquals(30, ArenaReserveAmmo.magazine(registry.resolveGun("cs2_wt:ak47"), 30));
        // a gun with no CS2 counterpart keeps its pack magazine
        assertEquals(42, ArenaReserveAmmo.magazine(registry.resolveGun("tacz:ak47"), 42));
    }

    @Test
    void reserveAmmoIsTheCs2Number() throws IOException {
        Cs2WeaponRegistry registry = Cs2WeaponRegistry.loadFromClasspath();
        assertEquals(90, ArenaReserveAmmo.reserve(registry.resolveGun("cs2_wt:ak47"), 30));
        assertEquals(30, ArenaReserveAmmo.reserve(registry.resolveGun("cs2_wt:awp"), 5));
        assertEquals(80, ArenaReserveAmmo.reserve(registry.resolveGun("cs2_wt:m4a1"), 20));
        assertEquals(24, ArenaReserveAmmo.reserve(registry.resolveGun("cs2_wt:usp"), 12));
        assertEquals(120, ArenaReserveAmmo.reserve(registry.resolveGun("cs2_wt:glock_18"), 20));
        assertEquals(32, ArenaReserveAmmo.reserve(registry.resolveGun("cs2_wt:nova"), 8));
        // unmapped gun: two magazines
        assertEquals(60, ArenaReserveAmmo.reserve(null, 30));
    }

    @Test
    void reserveTargetsAddUpPerAmmoType() {
        Map<String, Integer> targets = ArenaReserveAmmo.reserveTargets(List.of(
                new ArenaReserveAmmo.GunNeed("cs2_wt:m4a1", "tacz:556x45", 20, 80),
                new ArenaReserveAmmo.GunNeed("cs2_wt:usp", "tacz:45acp", 12, 24),
                new ArenaReserveAmmo.GunNeed("tacz:hk416d", "tacz:556x45", 30)));
        assertEquals(80 + 60, targets.get("tacz:556x45"));
        assertEquals(24, targets.get("tacz:45acp"));
    }

    @Test
    void heGrenadeDispersesASmokeItExplodesInOrNextTo() {
        assertTrue(SmokeGeometry.blastDisperses(0, 0, 0, 0, 2, 0, 4.0));
        assertTrue(SmokeGeometry.blastDisperses(4.5, 2, 0, 0, 2, 0, 4.0));
        assertFalse(SmokeGeometry.blastDisperses(8, 2, 0, 0, 2, 0, 4.0));
        assertFalse(SmokeGeometry.blastDisperses(0, 0, 0, 0, 0, 0, 0.0));
    }
}
