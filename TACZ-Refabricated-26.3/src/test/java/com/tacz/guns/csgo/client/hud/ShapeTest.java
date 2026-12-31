package com.tacz.guns.csgo.client.hud;

import com.tacz.guns.csgo.client.hud.Atlas.Sprite;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class ShapeTest {
    /** Counts what is made and laid into the texture. */
    private static final class Counted extends Shape {
        private int made;
        private int laid;

        @Override
        Mask make(int w, int h) {
            made++;
            return Mask.empty(w, h);
        }

        @Override
        Sprite put(Mask mask) {
            laid++;
            return new Sprite(0, 0, mask.w(), mask.h(), 1024);
        }
    }

    /** The C4 stands on the radar, at names, at faces, at the clock and in the world: more than ten sizes in one frame. */
    @Test
    void howeverManySizesOneFrameNeedsEachIsMadeOnce() {
        Counted shape = new Counted();
        for (int frame = 0; frame < 100; frame++) {
            for (int size = 10; size < 30; size++) {
                assertEquals(size, shape.at(size, size, 0).w);
                assertEquals(size + 4, shape.at(size, size, 2).w);
            }
        }
        assertEquals(40, shape.made);
        assertEquals(40, shape.laid);
    }

    @Test
    void theSameSizeIsTheSameSprite() {
        Counted shape = new Counted();
        assertSame(shape.at(12, 7, 0), shape.at(12, 7, 0));
        assertEquals(7, shape.at(12, 7, 0).h);
        assertEquals(12, shape.at(7, 12, 0).h);
        assertEquals(2, shape.made);
    }
}
