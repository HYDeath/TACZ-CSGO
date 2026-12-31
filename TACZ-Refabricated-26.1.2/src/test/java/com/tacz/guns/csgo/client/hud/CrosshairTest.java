package com.tacz.guns.csgo.client.hud;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrosshairTest {
    private static List<List<Integer>> drawn(Crosshair look, double unit, double wider) {
        List<List<Integer>> all = new ArrayList<>();
        look.draw((left, top, right, bottom, argb) -> all.add(List.of(left, top, right, bottom, argb)), 960, 540, unit, wider);
        return all;
    }

    @Test
    void theDefaultIsTheOneThatWasThereBefore() {
        int white = 0xE6FFFFFF;
        // Arms of 4, a gap of 2 and 1 thick at a GUI scale of 4, now around the very middle of the window
        assertEquals(List.of(List.of(958, 538, 962, 542, white), List.of(934, 538, 950, 542, white), List.of(970, 538, 986, 542, white),
                List.of(958, 514, 962, 530, white), List.of(958, 550, 962, 566, white)), drawn(Crosshair.DEFAULT, 4, 0));
    }

    @Test
    void itOpensOnlyWhenItMay() {
        assertEquals(0.0, Crosshair.opened(0.0, false));
        assertEquals(2.0, Crosshair.opened(0.0, true));
        assertEquals(6.0, Crosshair.opened(5.0, true));
        assertEquals(934 - 8, drawn(Crosshair.DEFAULT, 4, 2).get(1).get(0));
        Crosshair fixed = new Crosshair(4, 1, 2, 0, 0xFFFFFF, 90, true, true, false);
        assertEquals(drawn(fixed, 4, 0), drawn(fixed, 4, 2));
    }

    @Test
    void theOutlineIsBelowAndTheUpperArmCanGo() {
        List<List<Integer>> all = drawn(new Crosshair(4, 1, 2, 0.5, 0x00FF00, 100, false, false, true), 2, 0);
        assertEquals(6, all.size());
        for (int i = 0; i < 6; i++) assertEquals(i < 3 ? 0xFF000000 : 0xFF00FF00, all.get(i).get(4));
        assertTrue(all.stream().allMatch(piece -> piece.get(3) > 536));
    }

    @Test
    void aCodeForAFriend() {
        Crosshair own = new Crosshair(5.5, 0.75, 0, 0.5, 0x2EFA40, 100, false, true, false);
        assertEquals("ZX-5.5-0.75-0-0.5-2EFA40-100-010", own.code());
        assertEquals(own, Crosshair.read(" " + own.code() + "\n"));
        assertEquals(Crosshair.DEFAULT, Crosshair.read(Crosshair.DEFAULT.code()));
        for (String wrong : new String[]{"", "ZX-1.2.3-1-1-0-FFFFFF-90-111", "CSGO-abcde-abcde-abcde-abcde-abcde", "ZX-1-1-1-0-FFFFFF-90-112"}) assertNull(Crosshair.read(wrong));
        assertNull(Crosshair.read(null));
        assertEquals(Crosshair.MOST_ARM, Crosshair.read("ZX-99999-1-1-0-FFFFFF-90-111").arm());
    }
}
