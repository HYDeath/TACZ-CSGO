package cn.yaoguang.taczbridge.listener;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CsgoFootstepSoundsTest {
    @Test
    void mapsCommonCsMapBlocks() {
        assertEquals(CsgoFootstepSounds.STONE, CsgoFootstepSounds.soundKey("GRAY_CONCRETE"));
        assertEquals(CsgoFootstepSounds.STONE, CsgoFootstepSounds.soundKey("STONE_BRICKS"));
        assertEquals(CsgoFootstepSounds.WOOD, CsgoFootstepSounds.soundKey("OAK_PLANKS"));
        assertEquals(CsgoFootstepSounds.WOOD, CsgoFootstepSounds.soundKey("SPRUCE_LOG"));
        assertEquals(CsgoFootstepSounds.METAL, CsgoFootstepSounds.soundKey("IRON_BLOCK"));
        assertEquals(CsgoFootstepSounds.METAL, CsgoFootstepSounds.soundKey("IRON_BARS"));
        assertEquals(CsgoFootstepSounds.GRAVEL, CsgoFootstepSounds.soundKey("GRAVEL"));
        assertEquals(CsgoFootstepSounds.GRAVEL, CsgoFootstepSounds.soundKey("DIRT"));
        assertEquals(CsgoFootstepSounds.SAND, CsgoFootstepSounds.soundKey("SAND"));
        assertEquals(CsgoFootstepSounds.SAND, CsgoFootstepSounds.soundKey("RED_SAND"));
        assertEquals(CsgoFootstepSounds.GRASS, CsgoFootstepSounds.soundKey("GRASS_BLOCK"));
        assertEquals(CsgoFootstepSounds.STONE, CsgoFootstepSounds.soundKey("SANDSTONE"));
    }
}
