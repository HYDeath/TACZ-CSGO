package com.tacz.guns.cs2data;

import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Cs2MatchTest {
    @BeforeAll
    static void load() {
        assertTrue(Cs2WeaponRegistry.load().size() > 30);
    }

    @AfterEach
    void leave() {
        Cs2Match.active = false;
    }

    private static Cs2WeaponDefinition gun(String id) {
        return Cs2Match.weapon(Identifier.parse(id));
    }

    @Test
    void onlyInAMatchAndOnlyForCs2Guns() {
        assertNull(gun("cs2_wt:ak47"));
        assertEquals(20, Cs2Match.magazine(Identifier.parse("cs2_wt:awp"), 20));
        Cs2Match.active = true;
        assertEquals("ak_47", gun("cs2_wt:ak47").id);
        assertEquals(5, Cs2Match.magazine(Identifier.parse("cs2_wt:awp"), 20));
        assertNull(gun("tacz:ak47"));
        assertNull(Cs2Match.weapon(null));
    }

    @Test
    void theRoundInTheChamberIsPartOfAFullMagazineInAMatch() {
        Identifier ak = Identifier.parse("cs2_wt:ak47");
        assertFalse(Cs2Match.full(ak, 29, true, 30));
        assertTrue(Cs2Match.full(ak, 30, true, 30));
        Cs2Match.active = true;
        assertTrue(Cs2Match.full(ak, 29, true, 30));
        assertTrue(Cs2Match.full(ak, 30, false, 30));
        assertFalse(Cs2Match.full(ak, 28, true, 30));
        assertFalse(Cs2Match.full(ak, 29, false, 30));
        assertTrue(Cs2Match.full(Identifier.parse("cs2_wt:awp"), 4, true, 20));
        assertFalse(Cs2Match.full(Identifier.parse("tacz:ak47"), 29, true, 30));
    }

    @Test
    void deployAndReloadTimesAreTheOnesTheServerUses() {
        Cs2Match.active = true;
        assertEquals(1.0, gun("cs2_wt:ak47").deploySeconds, 1.0e-6);
        assertEquals(Math.round(gun("cs2_wt:ak47").reloadSeconds * 1000.0), gun("cs2_wt:ak47").reloadMillis(3));
        for (Cs2WeaponDefinition weapon : new Cs2WeaponDefinition[]{gun("cs2_wt:ak47"), gun("cs2_wt:awp"), gun("cs2_wt:nova")}) {
            assertTrue(weapon.cycleTimeMillis() >= 60L, weapon.id);
            assertTrue(weapon.reloadMillis(0) >= 1000L, weapon.id);
        }
    }

    @Test
    void scopesBringThingsAsCloseAsInCs2() {
        Identifier aug = Identifier.parse("lradd:aug");
        assertEquals(0.0f, Cs2Match.zoom(aug, 0));
        assertEquals(0.3f, Cs2Match.aimSeconds(aug, true, 0.3f));
        Cs2Match.active = true;
        // 45 degrees instead of 90
        assertEquals(2.414f, Cs2Match.zoom(aug, 0), 0.001f);
        assertEquals(2.414f, Cs2Match.zoom(aug, 3), 0.001f);
        assertFalse(gun("lradd:aug").hidesGunWhenZoomed);
        assertEquals(0.1f, Cs2Match.aimSeconds(aug, true, 0.3f));
        assertEquals(0.06f, Cs2Match.aimSeconds(aug, false, 0.3f));
        Identifier scout = Identifier.parse("cs2_wt:ssg08");
        assertEquals(2.747f, Cs2Match.zoom(scout, 0), 0.001f);
        assertEquals(7.596f, Cs2Match.zoom(scout, 1), 0.001f);
        assertTrue(gun("cs2_wt:ssg08").hidesGunWhenZoomed);
        // The packs of the AWP bring their own steps.
        assertEquals(0.0f, Cs2Match.zoom(Identifier.parse("cs2_wt:awp"), 0));
        assertEquals(0.0f, Cs2Match.zoom(Identifier.parse("cs2_wt:ak47"), 0));
    }

    @Test
    void shotgunsLoadShellByShell() {
        Cs2Match.active = true;
        Cs2WeaponDefinition sawedOff = gun("cs2_wt:sawedoff");
        assertTrue(sawedOff.singleShell);
        assertFalse(gun("cs2_wt:mag7").singleShell);
        long one = sawedOff.reloadMillis(sawedOff.magazine - 1);
        assertEquals(670L, one);
        assertEquals(one, sawedOff.reloadMillis(sawedOff.magazine));
        assertEquals(670L + Math.round(6 * 466.667), sawedOff.reloadMillis(0), 1L);
    }

    @Test
    void reloadAnimationsEndWithTheReload() {
        Cs2WeaponDefinition ak = Cs2WeaponRegistry.get().get("ak_47");
        assertEquals(2.45, ak.reloadAnimationSeconds("reload_empty_xmag_1", 2.45));
        assertEquals(0.0, ak.reloadAnimationSeconds("shoot", 2.45));
        assertEquals(0.0, ak.reloadAnimationSeconds("draw", 2.45));
        Cs2WeaponDefinition nova = Cs2WeaponRegistry.get().get("nova");
        assertEquals(nova.firstShellSeconds, nova.reloadAnimationSeconds("reload_intro_empty", 4.0));
        assertEquals(nova.reloadSeconds, nova.reloadAnimationSeconds("reload_loop_2", 4.0));
        assertEquals(0.0, nova.reloadAnimationSeconds("reload_end", 4.0));
        assertEquals(4.0, nova.reloadAnimationSeconds("reload_tactical", 4.0));
    }

    @Test
    void glockAndFamasFireBursts() {
        Cs2WeaponDefinition glock = Cs2WeaponRegistry.get().get("glock_18");
        assertEquals(3, glock.burstShots);
        assertEquals(500L, glock.cycleTimeMillis(true));
        assertEquals(150L, glock.cycleTimeMillis(false));
        assertFalse(glock.automatic);
        Cs2WeaponDefinition famas = Cs2WeaponRegistry.get().get("famas");
        assertEquals(550L, famas.cycleTimeMillis(true));
        assertTrue(famas.automatic);
        Cs2WeaponDefinition ak = Cs2WeaponRegistry.get().get("ak_47");
        assertEquals(0, ak.burstShots);
        assertEquals(ak.cycleTimeMillis(), ak.cycleTimeMillis(true));
    }

    @Test
    void onlyBoltActionSnipersLeaveTheScope() {
        for (String gun : List.of("awp", "ssg_08")) assertTrue(Cs2WeaponRegistry.get().get(gun).unzoomAfterShot, gun);
        for (String gun : List.of("aug", "sg_553", "scar_20", "g3sg1")) assertFalse(Cs2WeaponRegistry.get().get(gun).unzoomAfterShot, gun);
    }
}
