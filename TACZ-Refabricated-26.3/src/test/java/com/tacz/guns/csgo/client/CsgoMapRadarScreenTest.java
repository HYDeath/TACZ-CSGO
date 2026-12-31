package com.tacz.guns.csgo.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CsgoMapRadarScreenTest {
    @Test
    void saysHowLongAgoTheBlocksWereRead() {
        assertEquals("上次开服时", CsgoMapRadarScreen.ago(-1));
        assertEquals("刚才", CsgoMapRadarScreen.ago(59));
        assertEquals("59 分钟前", CsgoMapRadarScreen.ago(3599));
        assertEquals("23 小时前", CsgoMapRadarScreen.ago(86_399));
        assertEquals("2 天前", CsgoMapRadarScreen.ago(2 * 86_400));
    }
}
