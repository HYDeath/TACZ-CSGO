package cn.yaoguang.taczbridge.objective;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class C4ExplosionRayTest {
    @Test
    void openAirIsFullTransmission() {
        assertEquals(1.0, C4ExplosionRay.fromMaterials("AIR", "AIR", "AIR"), 0.0001);
        assertEquals(1.0, C4ExplosionRay.fromCounts(0, 0, 0), 0.0001);
    }

    @Test
    void oneContiguousStoneWallCountsOnce() {
        assertEquals(0.70, C4ExplosionRay.fromMaterials(
                "AIR", "STONE", "STONE", "STONE_BRICKS", "AIR"), 0.0001);
    }

    @Test
    void twoOrdinaryWallsFloorAtOpenFloor() {
        assertEquals(C4ExplosionRay.OPEN_FLOOR, C4ExplosionRay.fromMaterials(
                "AIR", "STONE", "AIR", "STONE", "AIR"), 0.0001);
    }

    @Test
    void lightThenAirThenHeavyStayAboveTheFloor() {
        assertEquals(0.90 * 0.70, C4ExplosionRay.fromMaterials(
                "OAK_PLANKS", "AIR", "IRON_BLOCK"), 0.0001);
    }

    @Test
    void ordinaryWallsCapAtTwoThenOpenFloor() {
        assertEquals(C4ExplosionRay.OPEN_FLOOR, C4ExplosionRay.fromCounts(0, 8, 0), 0.0001);
        assertEquals(C4ExplosionRay.OPEN_FLOOR, C4ExplosionRay.fromCounts(0, 2, 0), 0.0001);
    }

    @Test
    void mushroomsAndPlantsAreAir() {
        assertEquals(1.0, C4ExplosionRay.fromMaterials(
                "AIR", "BROWN_MUSHROOM_BLOCK", "RED_MUSHROOM_BLOCK", "MUSHROOM_STEM", "SHORT_GRASS"), 0.0001);
        assertEquals(1.0, C4ExplosionDamage.blockTransmission("BROWN_MUSHROOM_BLOCK"), 0.0001);
        assertEquals(0.70, C4ExplosionDamage.blockTransmission("GRASS_BLOCK"), 0.0001);
    }

    @Test
    void tenBlocksWithOpenFloorStillKillsArenaHealth() {
        assertTrue(C4ExplosionDamage.afterWalls(C4ExplosionDamage.raw(10.0), C4ExplosionRay.OPEN_FLOOR) >= 100.0);
    }

    @Test
    void unownedChunkSamplesDoNotReadBlocks() {
        boolean[] read = {false};
        assertEquals("AIR", C4ExplosionRay.readOwnedBlockName(false, () -> {
            read[0] = true;
            return "STONE";
        }));
        assertTrue(!read[0]);
        assertEquals("STONE", C4ExplosionRay.readOwnedBlockName(true, () -> "STONE"));
        assertEquals(1.0, C4ExplosionRay.fromMaterials(
                C4ExplosionRay.readOwnedBlockName(false, () -> "OBSIDIAN"),
                C4ExplosionRay.readOwnedBlockName(false, () -> "STONE")), 0.0001);
    }

    @Test
    void floorAndLowWallSamplesAreSkipped() {
        assertTrue(C4ExplosionRay.skipSample(63.0, 64.0, 65.0));
        assertTrue(C4ExplosionRay.skipSample(64.0, 64.0, 66.0));
        assertTrue(!C4ExplosionRay.skipSample(64.0, 64.0, 65.0));
    }

    @Test
    void stopWallLeaksFifteenPercentAndSkipsFloor() {
        assertEquals(0.15, C4ExplosionRay.fromMaterials("AIR", "OBSIDIAN", "AIR"), 0.0001);
        assertTrue(C4ExplosionRay.fromCounts(0, 0, 1) < C4ExplosionRay.OPEN_FLOOR);
    }

    @Test
    void pointBlankRawStaysFullArenaDamage() {
        assertEquals(500.0, C4ExplosionDamage.afterWalls(C4ExplosionDamage.raw(0.0), 1.0), 0.0001);
        assertEquals(C4ExplosionDamage.raw(0.5),
                C4ExplosionDamage.afterWalls(C4ExplosionDamage.raw(0.5), 1.0), 0.0001);
    }
}
