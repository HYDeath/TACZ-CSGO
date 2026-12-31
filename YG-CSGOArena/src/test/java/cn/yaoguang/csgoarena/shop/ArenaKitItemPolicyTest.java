package cn.yaoguang.csgoarena.shop;

import cn.yaoguang.csgoarena.port.WeaponGiverPort;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ArenaKitItemPolicyTest {

    @Test
    void recognizesArenaKitPdcMarker() {
        assertTrue(ArenaKitItemPolicy.isArenaKitMarker(
                WeaponGiverPort.ARENA_KIT_NAMESPACE, WeaponGiverPort.ARENA_KIT_KEY));
        assertTrue(ArenaKitItemPolicy.isArenaKitMarker("yg_arena", "kit"));
        assertFalse(ArenaKitItemPolicy.isArenaKitMarker("taczbridge", "proxy_gun"));
        assertFalse(ArenaKitItemPolicy.isArenaKitMarker("yg_arena", "drop"));
        assertFalse(ArenaKitItemPolicy.isArenaKitMarker(null, "kit"));
    }

    @Test
    void taggedItemsMustBeStrippedOutsideLegalReconnect() {
        assertTrue(ArenaKitItemPolicy.mustStripOnJoin(true, false));
        assertFalse(ArenaKitItemPolicy.mustStripOnJoin(true, true));
        assertFalse(ArenaKitItemPolicy.mustStripOnJoin(false, false));
        assertFalse(ArenaKitItemPolicy.mustStripOnJoin(false, true));
    }

    @Test
    void untaggedSurvivalGunsAreNotDestroyedOutsideMatch() {
        assertFalse(ArenaKitItemPolicy.mustDestroyOutsideMatch(false, false));
        assertFalse(ArenaKitItemPolicy.mustDestroyOutsideMatch(false, true));
        assertTrue(ArenaKitItemPolicy.mustDestroyOutsideMatch(true, false));
        assertFalse(ArenaKitItemPolicy.mustDestroyOutsideMatch(true, true));
    }

    @Test
    void nothingOfTheOwnInventoryMovesWhileItIsSaved() {
        assertTrue(ArenaKitItemPolicy.mustStayPut(true, false));
        assertFalse(ArenaKitItemPolicy.mustStayPut(true, true), "the kit is there to be dropped and taken up");
        assertFalse(ArenaKitItemPolicy.mustStayPut(false, false), "nothing is saved, so everything is his to throw away");
    }
}
