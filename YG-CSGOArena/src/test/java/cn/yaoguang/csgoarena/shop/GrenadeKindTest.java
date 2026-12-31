package cn.yaoguang.csgoarena.shop;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GrenadeKindTest {

    @Test
    void classifiesShopNadesAndC4() {
        assertEquals(GrenadeKind.HE, GrenadeKind.of("lrtactical:m67"));
        assertEquals(GrenadeKind.FLASH, GrenadeKind.of("lrtactical:flash_grenade"));
        assertEquals(GrenadeKind.SMOKE, GrenadeKind.of("lrtactical:smoke_grenade"));
        assertEquals(GrenadeKind.FIRE, GrenadeKind.of("lrtactical:molotov"));
        assertEquals(GrenadeKind.FIRE, GrenadeKind.of("lrtactical:incendiary_grenade"));
        assertEquals(GrenadeKind.DECOY, GrenadeKind.of("lrtactical:decoy_grenade"));
        assertEquals(GrenadeKind.C4, GrenadeKind.of("lrtactical:c4"));
        assertEquals(GrenadeKind.NONE, GrenadeKind.of("cs2guns:ak47_red"));
        assertEquals(GrenadeKind.NONE, GrenadeKind.of(null));
    }

    @Test
    void nadeKindsAreIndependentOfC4() {
        assertTrue(GrenadeKind.HE.isNade());
        assertTrue(GrenadeKind.FLASH.isNade());
        assertTrue(GrenadeKind.SMOKE.isNade());
        assertTrue(GrenadeKind.FIRE.isNade());
        assertTrue(GrenadeKind.DECOY.isNade());
        assertEquals(1, GrenadeKind.FIRE.maxCarry());
        assertFalse(GrenadeKind.C4.isNade());
        assertFalse(GrenadeKind.NONE.isNade());
    }
}
