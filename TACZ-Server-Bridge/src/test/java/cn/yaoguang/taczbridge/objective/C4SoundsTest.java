package cn.yaoguang.taczbridge.objective;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class C4SoundsTest {

    @Test
    void actorAlwaysHearsFullVolume() {
        assertEquals(1.0f, C4Sounds.localActionVolume(0.0, true), 0.0001f);
        assertEquals(1.0f, C4Sounds.localActionVolume(7.0, true), 0.0001f);
        assertEquals(1.0f, C4Sounds.localActionVolume(8.0, true), 0.0001f);
        assertEquals(1.0f, C4Sounds.localActionVolume(64.0, true), 0.0001f);
    }

    @Test
    void othersFadeLinearlyInsideFourteenBlocks() {
        assertEquals(1.0f, C4Sounds.localActionVolume(0.0, false), 0.0001f);
        assertEquals(0.5f, C4Sounds.localActionVolume(7.0, false), 0.0001f);
        assertEquals(1.0f - 12.0f / 14.0f, C4Sounds.localActionVolume(12.0, false), 0.0001f);
    }

    @Test
    void othersAreSilentAtFourteenAndBeyond() {
        assertEquals(0.0f, C4Sounds.localActionVolume(14.0, false), 0.0001f);
        assertEquals(0.0f, C4Sounds.localActionVolume(15.5, false), 0.0001f);
        assertEquals(0.0f, C4Sounds.localActionVolume(16.0, false), 0.0001f);
        assertEquals(0.0f, C4Sounds.localActionVolume(32.0, false), 0.0001f);
        assertEquals(0.0f, C4Sounds.localActionVolume(Double.NaN, false), 0.0001f);
    }

    @Test
    void fuseRangeIsTwentyBlocksShorterThanLegacyVolumeEight() {
        assertEquals(108.0, C4Sounds.FUSE_RANGE_BLOCKS, 0.0001);
        assertEquals(6.75f, C4Sounds.FUSE_VOLUME, 0.0001f);
        assertTrue(C4Sounds.hearFuse(0.0));
        assertTrue(C4Sounds.hearFuse(108.0));
        assertFalse(C4Sounds.hearFuse(108.01));
        assertFalse(C4Sounds.hearFuse(128.0));
        assertFalse(C4Sounds.hearFuse(Double.NaN));
        assertFalse(C4Sounds.hearFuse(Double.POSITIVE_INFINITY));
    }
}
