package cn.yaoguang.taczbridge.integration;

import cn.yaoguang.taczbridge.cs2data.Cs2WeaponRegistry;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
        assertEquals(10, ArenaReserveAmmo.reserve(registry.resolveGun("cs2_wt:awp"), 5));
        assertEquals(60, ArenaReserveAmmo.reserve(registry.resolveGun("cs2_wt:m4a1"), 20));
        assertEquals(24, ArenaReserveAmmo.reserve(registry.resolveGun("cs2_wt:usp"), 12));
        assertEquals(60, ArenaReserveAmmo.reserve(registry.resolveGun("cs2_wt:glock_18"), 20));
        assertEquals(32, ArenaReserveAmmo.reserve(registry.resolveGun("cs2_wt:nova"), 8));
        // unmapped gun: two magazines
        assertEquals(60, ArenaReserveAmmo.reserve(null, 30));
    }
}
