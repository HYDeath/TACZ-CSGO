package com.tacz.guns.client.gui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SmithLayoutTest {
    @Test
    void aWindowWithRoomIsLeftAlone() {
        assertEquals(1f, SmithLayout.fitScale(3, 640, 360));
    }

    @Test
    void aSmallWindowGetsALowerGuiScale() {
        // 320 x 240 at GUI scale 4 is 1280 x 960 pixels: scale 3 has room.
        assertEquals(0.75f, SmithLayout.fitScale(4, 320, 240));
        float fit = SmithLayout.fitScale(1, 320, 180);
        assertTrue(fit * SmithLayout.NEEDED_WIDTH <= 320.001f && fit * SmithLayout.NEEDED_HEIGHT <= 180.001f);
    }

    @Test
    void lettersLandOnWholePixels() {
        for (int scale = 1; scale <= 6; scale++) {
            float pixels = SmithLayout.textScale(0.5f, scale) * scale;
            assertEquals(Math.round(pixels), pixels, 0.001f);
            assertTrue(pixels >= 1f);
        }
    }

    @Test
    void chineseLettersKeepAllTheirDots() {
        for (int scale = 2; scale <= 8; scale++) {
            for (float wanted : new float[]{0.5f, 0.75f}) {
                float size = SmithLayout.fineTextScale(wanted, scale);
                assertEquals(0f, size * scale % 2, 0.001f, "GUI scale " + scale);
                assertTrue(size * scale >= 2f && size <= 1f);
            }
        }
        // Nothing larger than normal text at GUI scale 1.
        assertEquals(1f, SmithLayout.fineTextScale(0.5f, 1));
        assertTrue(SmithLayout.isFine("绿葡萄 附属包"));
        assertFalse(SmithLayout.isFine("TAC Zero v1.1.8"));
    }
}
