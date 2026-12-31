package com.tacz.guns.client.renderer.item;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class IconShrinkTest {
    private static int channel(int argb, int shift) { return argb >> shift & 0xFF; }

    @Test
    void aFineCheckerboardBecomesGreyInsteadOfNoise() {
        for (int size : new int[]{64, 100, 3780 / 20}) {
            for (int pixel : IconShrink.mean((x, y) -> (x + y) % 2 == 0 ? 0xFFFFFFFF : 0xFF000000, size, size, 32, 32)) {
                assertEquals(255, channel(pixel, 24));
                assertTrue(Math.abs(channel(pixel, 8) - 128) <= 52, size + " " + Integer.toHexString(pixel));
            }
        }
    }

    @Test
    void aSinglePixelIsNotLost() {
        int[] small = IconShrink.mean((x, y) -> x == 37 && y == 5 ? 0xFFFF0000 : 0, 128, 128, 32, 32);
        int dot = small[32 + 9];
        assertEquals(16, channel(dot, 24), 1);
        // The clear pixels around it do not make it darker.
        assertEquals(255, channel(dot, 16));
        assertEquals(0, small[0]);
    }

    @Test
    void withoutBlendingAPixelIsThereOrNot() {
        assertEquals(0xFF102030, IconShrink.solid(0x80102030));
        assertEquals(0, IconShrink.solid(0x7F102030));
    }

    @Test
    void theWholePictureStaysInItsPlace() {
        // Left half red, right half blue, not a multiple of the new size; the second is the quick way for large ones.
        for (int[] size : new int[][]{{100, 40}, {1002, 1001}}) {
            int[] small = IconShrink.mean((x, y) -> x < size[0] / 2 ? 0xFFFF0000 : 0xFF0000FF, size[0], size[1], 32, 32);
            for (int y = 0; y < 32; y++) {
                assertEquals(0xFFFF0000, small[y * 32]);
                assertEquals(0xFFFF0000, small[y * 32 + 15]);
                assertEquals(0xFF0000FF, small[y * 32 + 16]);
                assertEquals(0xFF0000FF, small[y * 32 + 31]);
            }
        }
    }

    @Test
    void bothWaysAgree() {
        IconShrink.Pixels circle = (x, y) -> Math.hypot(x - 64, y - 64) < 50 ? 0xFF000000 | x << 16 | y << 8 : 0;
        int[] quick = IconShrink.mean(circle, 128, 128, 32, 32), exact = IconShrink.mean(circle, 128, 128, 33, 32);
        assertEquals(0, quick[0]);
        assertEquals(channel(exact[16 * 33 + 16], 8), channel(quick[16 * 32 + 16], 8), 2);
        assertEquals(255, channel(quick[16 * 32 + 16], 24));
    }
}
