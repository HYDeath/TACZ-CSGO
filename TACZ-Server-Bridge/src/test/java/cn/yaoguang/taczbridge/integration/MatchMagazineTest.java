package cn.yaoguang.taczbridge.integration;

import cn.yaoguang.taczbridge.integration.MatchMagazine.Load;
import cn.yaoguang.taczbridge.integration.MatchMagazine.Reload;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MatchMagazineTest {
    @Test
    void theChamberedRoundIsPartOfTheMagazine() {
        assertEquals(new Load(29, true), MatchMagazine.load(30, false));
        assertEquals(new Load(30, false), MatchMagazine.load(30, true));
        assertEquals(new Load(0, false), MatchMagazine.load(0, false));
        assertEquals(30, MatchMagazine.load(30, false).total());
    }

    @Test
    void aReloadThrowsTheOldMagazineAway() {
        assertEquals(new Reload(30, 30), MatchMagazine.reload(12, 30, 90, true));
        assertEquals(new Reload(0, 30), MatchMagazine.reload(30, 30, 90, true));
        assertEquals(new Reload(0, 12), MatchMagazine.reload(12, 30, 0, true));
    }

    @Test
    void shellsAndShortReservesOnlyFillUp() {
        assertEquals(new Reload(1, 5), MatchMagazine.reload(4, 5, 32, false));
        assertEquals(new Reload(10, 22), MatchMagazine.reload(12, 30, 10, true));
    }
}
