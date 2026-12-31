package cn.yaoguang.taczbridge.item;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AmmoForGunTest {
    @Test
    void aGunTakesItsOwnReserveAndLooseRounds() {
        assertTrue(ProxyItemReader.fits("tacz:9mm", null, "tacz:9mm", "cs2_wt:glock_18"));
        assertTrue(ProxyItemReader.fits("tacz:9mm", "cs2_wt:glock_18", "tacz:9mm", "cs2_wt:glock_18"));
        assertFalse(ProxyItemReader.fits("tacz:9mm", "cs2_wt:p90", "tacz:9mm", "cs2_wt:glock_18"), "the reserve of the other gun");
        assertFalse(ProxyItemReader.fits("tacz:45acp", null, "tacz:9mm", "cs2_wt:glock_18"));
        assertFalse(ProxyItemReader.fits(null, null, "tacz:9mm", "cs2_wt:glock_18"));
    }
}
