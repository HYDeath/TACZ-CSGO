package cn.yaoguang.taczbridge.network;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class HitNewsTest {
    @Test
    void aHelmetAndAVestSoundDifferent() {
        assertEquals("hit_helmet", HitNews.sound(true, true, true));
        assertEquals("hit_head", HitNews.sound(true, false, true));
        assertEquals("hit_vest", HitNews.sound(false, true, true));
        assertEquals("hit_body", HitNews.sound(false, true, false));
    }

    /** The client's HurtFromTest reads the same bytes. South is 0, west a quarter of a turn. */
    @Test
    void theSideOnly() {
        assertArrayEquals(new byte[]{0, 0, 27}, HitNews.from(0.0, 5.0, 27.4));
        assertArrayEquals(new byte[]{0x40, 0, 27}, HitNews.from(-40.0, 0.0, 27.0));
        assertArrayEquals(new byte[]{(byte) 0xC0, 0, (byte) 255}, HitNews.from(3.0, 0.0, 400.0));
    }
}
