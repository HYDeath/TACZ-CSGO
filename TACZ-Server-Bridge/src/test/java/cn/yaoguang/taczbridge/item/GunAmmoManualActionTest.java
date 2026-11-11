package cn.yaoguang.taczbridge.item;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GunAmmoManualActionTest {

    @Test
    void autoCapableGunsAreNeverBoltGated() {
        GunAmmoStore.Profile midori = new GunAmmoStore.Profile(
                "tacz:762x54", 20, "manual_action", 550, 1.87, 1.24, 1.58,
                20.0, 0.15, 0.03, 2.88, 1.9, List.of("AUTO", "SEMI"), "AUTO");
        assertFalse(midori.isManualAction());
        assertTrue(midori.supportsFireMode("SEMI"));
    }

    @Test
    void trueBoltSnipersStayManual() {
        GunAmmoStore.Profile awp = new GunAmmoStore.Profile(
                "tacz:338", 5, "manual_action", 125, 3.0, 2.5, 0.9,
                20.0, 0.15, 0.03, 3.0, 2.5, List.of("SEMI"), "SEMI");
        assertTrue(awp.isManualAction());
    }

    @Test
    void openBoltSemiSniperDoesNotNeedChamber() {
        GunAmmoStore.Profile midori = new GunAmmoStore.Profile(
                "tacz:762x54", 20, "open_bolt", 550, 1.87, 1.24, 1.58,
                20.0, 0.15, 0.03, 2.88, 1.9, List.of("AUTO", "SEMI"), "SEMI");
        assertFalse(midori.isManualAction());
        assertTrue(midori.isOpenBolt());
    }

    @Test
    void shellReloadIsOptInAndUsesFeedTimes() {
        GunAmmoStore.Profile rifle = new GunAmmoStore.Profile(
                "tacz:556x45", 30, "closed_bolt", 600, 2.5, 2.0, 0.0,
                18.0, 0.0, 0.01, 2.5, 2.0, List.of("AUTO", "SEMI"), "AUTO");
        assertFalse(rifle.shellReload());
        GunAmmoStore.Profile nova = new GunAmmoStore.Profile(
                "tacz:12g", 8, "manual_action", 68, 2.13, 0.67, 0.55,
                20.0, 0.15, 0.05, 2.13, 0.67, List.of("SEMI"), "SEMI", true);
        assertTrue(nova.shellReload());
        assertEquals(2130L, nova.reloadFeedMillis(true));
        assertEquals(670L, nova.reloadFeedMillis(false));
    }
}
