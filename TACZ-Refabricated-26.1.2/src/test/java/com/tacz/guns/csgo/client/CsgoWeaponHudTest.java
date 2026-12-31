package com.tacz.guns.csgo.client;

import com.tacz.guns.cs2data.Cs2WeaponRegistry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CsgoWeaponHudTest {
    private static int left(String gun, int rounds) { return CsgoWeaponHud.magazines(Cs2WeaponRegistry.get().resolveGun(gun), rounds); }

    @Test
    void magazinesOrShells() {
        assertEquals(3, left("cs2_wt:ak47", 90));
        assertEquals(1, left("cs2_wt:ak47", 4));
        assertEquals(0, left("cs2_wt:ak47", 0));
        assertEquals(-1, CsgoWeaponHud.magazines(null, 90));
    }
}
