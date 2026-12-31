package cn.yaoguang.taczbridge.listener;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsgoFootstepSoundsTest {
    private static void sounds(String ours, String... blocks) {
        for (String block : blocks) assertEquals(ours, CsgoFootstepSounds.soundKey("block." + block + ".step"), block);
    }

    @Test
    void everyGroundHasTheNearestRecording() {
        sounds(CsgoFootstepSounds.STONE, "stone", "deepslate_bricks", "glass", "mud_bricks", "nether_ore", "something_new");
        sounds(CsgoFootstepSounds.WOOD, "wood", "bamboo_wood", "cherry_wood", "nether_wood", "ladder", "cherry_wood_hanging_sign");
        sounds(CsgoFootstepSounds.METAL, "metal", "iron", "copper", "copper_grate", "chain");
        sounds(CsgoFootstepSounds.GRAVEL, "gravel", "rooted_dirt", "packed_mud");
        sounds(CsgoFootstepSounds.SAND, "sand", "snow");
        sounds(CsgoFootstepSounds.GRASS, "grass", "wool", "moss", "cherry_leaves");
        assertEquals(CsgoFootstepSounds.WOOD, CsgoFootstepSounds.soundKey("minecraft:block.wood.step"));
        assertEquals(CsgoFootstepSounds.STONE, CsgoFootstepSounds.soundKey(null));
    }

    @Test
    void aJumpIsHeardWhereverItEndsAndAStairIsNot() {
        assertTrue(FootstepBroadcaster.lands(64.0, 65.25, 65.0), "up onto a box");
        assertTrue(FootstepBroadcaster.lands(64.0, 65.25, 64.0));
        assertTrue(FootstepBroadcaster.lands(66.0, 66.0, 65.0), "stepping off a box");
        assertFalse(FootstepBroadcaster.lands(64.5, 64.5, 64.0), "down a stair");
    }
}
