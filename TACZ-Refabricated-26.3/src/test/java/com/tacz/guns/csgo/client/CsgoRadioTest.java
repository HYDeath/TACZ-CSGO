package com.tacz.guns.csgo.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class CsgoRadioTest {
    @Test
    void longLinesGetTwoRows() {
        assertArrayEquals(new String[]{"这回合省钱"}, CsgoRadio.split("这回合省钱"));
        assertArrayEquals(new String[]{"拿 C4", "的敌人在这"}, CsgoRadio.split("拿 C4 的敌人在这"));
        assertArrayEquals(new String[]{"这里有好", "几个敌人"}, CsgoRadio.split("这里有好几个敌人"));
        assertArrayEquals(new String[]{"Our plan", "is mid"}, CsgoRadio.split("Our plan is mid"));
        assertArrayEquals(new String[]{"Save", "money now"}, CsgoRadio.split("Save money now"));
    }
}
