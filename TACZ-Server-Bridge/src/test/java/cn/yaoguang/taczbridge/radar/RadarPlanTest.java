package cn.yaoguang.taczbridge.radar;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class RadarPlanTest {
    private static final int WALL = RadarGround.SOLID | RadarGround.DARK;

    /** A closed room of 20 x 20 blocks on a floor at y = 0, open at the top. */
    private static RadarGround room(int high) {
        RadarGround g = new RadarGround(100, 0, 200, 20, high, 20);
        for (int x = 0; x < 20; x++) {
            for (int z = 0; z < 20; z++) {
                g.set(100 + x, 0, 200 + z, WALL);
                if (x == 0 || z == 0 || x == 19 || z == 19) for (int y = 1; y < high; y++) g.set(100 + x, y, 200 + z, WALL);
            }
        }
        return g;
    }

    private static void box(RadarGround g, int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) g.set(100 + x, y, 200 + z, WALL);
    }

    private static RadarPlan plan(RadarGround g) { return RadarPlan.of(g, List.of(new double[]{102.5, 1.0, 202.5}), List.of()); }

    private static int cell(RadarPlan plan, int layer, int x, int z) { return plan.layers.get(layer).cells()[z * plan.wide + x] & 255; }

    @Test
    void theFloorIsThereAndTheWallsAreNot() {
        RadarPlan plan = plan(room(12));
        assertEquals(1, plan.layers.size());
        assertEquals(1, plan.layers.getFirst().base());
        for (int x = 0; x < 20; x++) {
            for (int z = 0; z < 20; z++) {
                boolean wall = x == 0 || z == 0 || x == 19 || z == 19;
                assertEquals(wall ? RadarPlan.NOTHING : RadarPlan.FLOOR, cell(plan, 0, x, z));
            }
        }
    }

    @Test
    void aBoxOneCanJumpOnIsFloorAndAHigherOneIsCover() {
        RadarGround g = room(12);
        box(g, 5, 1, 5, 5, 1, 5);
        box(g, 10, 1, 10, 11, 3, 11);
        RadarPlan plan = plan(g);
        assertEquals(RadarPlan.FLOOR + 1, cell(plan, 0, 5, 5));
        assertEquals(RadarPlan.COVER, cell(plan, 0, 10, 10));
        assertEquals(RadarPlan.COVER, cell(plan, 0, 11, 11));
        assertEquals(RadarPlan.FLOOR, cell(plan, 0, 12, 11));
    }

    @Test
    void whatNobodyReachesIsNotOnThePlan() {
        RadarGround g = room(12);
        // A wall through the middle: the other half has a floor, but no way leads there.
        box(g, 1, 1, 10, 18, 11, 10);
        RadarPlan plan = plan(g);
        assertEquals(RadarPlan.FLOOR, cell(plan, 0, 5, 9));
        assertEquals(RadarPlan.NOTHING, cell(plan, 0, 5, 12));
        // A door makes it a part of the map.
        for (int y = 1; y < 3; y++) g.set(110, y, 210, 0);
        assertEquals(RadarPlan.FLOOR, cell(plan(g), 0, 5, 12));
    }

    @Test
    void oneJumpsOverAGapOfTwoBlocksButNotOfThree() {
        for (int gap = 2; gap <= 3; gap++) {
            // Two platforms six blocks up with a hole between them that is as deep as the area.
            RadarGround g = new RadarGround(100, 0, 200, 20, 12, 5);
            box(g, 0, 5, 0, 5, 5, 4);
            box(g, 6 + gap, 5, 0, 19, 5, 4);
            RadarPlan plan = RadarPlan.of(g, List.of(new double[]{102.5, 6.0, 202.5}), List.of());
            assertEquals(gap == 2 ? RadarPlan.FLOOR : RadarPlan.NOTHING, cell(plan, 0, 15, 2), "gap " + gap);
        }
    }

    @Test
    void aSecondFloorGetsAPlanOfItsOwn() {
        RadarGround g = room(16);
        // Upstairs over half of the room, with stairs that lead there.
        box(g, 10, 5, 1, 18, 5, 18);
        for (int i = 0; i < 5; i++) box(g, 5 + i, 1 + i, 1, 5 + i, 1 + i, 1);
        RadarPlan plan = plan(g);
        assertEquals(2, plan.layers.size());
        RadarPlan.Layer below = plan.layers.get(0);
        RadarPlan.Layer above = plan.layers.get(1);
        assertEquals(below.high(), above.low());
        // Whoever stands on a floor sees the plan of that floor.
        assertEquals(true, 1 < below.high() && 6 >= above.low());
        assertEquals(RadarPlan.FLOOR, cell(plan, 0, 15, 10));
        assertEquals(6, above.base() + cell(plan, 1, 15, 10) - RadarPlan.FLOOR);
        assertEquals(RadarPlan.FLOOR, cell(plan, 0, 3, 15));
        assertEquals(RadarPlan.NOTHING, cell(plan, 1, 3, 15));
    }

    @Test
    void aBridgeDoesNotMakeAFloor() {
        RadarGround g = room(16);
        box(g, 1, 5, 9, 18, 5, 9);
        for (int i = 0; i < 5; i++) box(g, 5 + i, 1 + i, 8, 5 + i, 1 + i, 8);
        assertEquals(1, plan(g).layers.size());
    }

    @Test
    void aLadderAndWaterAreWays() {
        RadarGround g = room(16);
        box(g, 10, 1, 1, 18, 5, 18);
        for (int y = 1; y <= 6; y++) g.set(109, y, 205, RadarGround.CLIMB);
        assertEquals(6, planHeight(plan(g), 15, 10));
        RadarGround pool = room(16);
        box(pool, 10, 1, 1, 18, 5, 18);
        for (int y = 1; y <= 5; y++) for (int z = 1; z < 19; z++) pool.set(109, y, 200 + z, RadarGround.CLIMB);
        assertEquals(6, planHeight(plan(pool), 15, 10));
    }

    private static int planHeight(RadarPlan plan, int x, int z) {
        int best = -1;
        for (int i = 0; i < plan.layers.size(); i++) {
            int code = cell(plan, i, x, z);
            if (code >= RadarPlan.FLOOR) best = plan.layers.get(i).base() + code - RadarPlan.FLOOR;
        }
        return best;
    }

    @Test
    void theWireKeepsEverything() {
        RadarGround g = room(16);
        box(g, 10, 5, 1, 18, 5, 18);
        for (int i = 0; i < 5; i++) box(g, 5 + i, 1 + i, 1, 5 + i, 1 + i, 1);
        RadarPlan plan = RadarPlan.of(g, List.of(new double[]{102.5, 1.0, 202.5}), List.of(new RadarPlan.Site("A", 105.5f, 1, 210.5f, 12)));
        byte[] encoded = plan.encode();
        RadarPlan again = RadarPlan.decode(encoded);
        assertEquals(plan.sites, again.sites);
        assertEquals(plan.layers.size(), again.layers.size());
        for (int i = 0; i < plan.layers.size(); i++) {
            assertArrayEquals(plan.layers.get(i).cells(), again.layers.get(i).cells());
            assertEquals(plan.layers.get(i).low(), again.layers.get(i).low());
            assertEquals(plan.layers.get(i).high(), again.layers.get(i).high());
        }
        assertArrayEquals(encoded, again.encode());
        byte[] other = RadarPlan.of(room(16), List.of(new double[]{102.5, 1.0, 202.5}), List.of()).encode();
        assertNotEquals(RadarPlan.version(encoded), RadarPlan.version(other));
        assertNotEquals(0, RadarPlan.version(encoded));
    }

    @Test
    void anAreaFromTheBottomOfTheWorldToItsTopCostsOnlyItsBlocks() throws java.io.IOException {
        // As room(12), but at y = 200 in an area of the whole height.
        RadarGround g = new RadarGround(100, -64, 200, 20, 384, 20);
        for (int x = 0; x < 20; x++) for (int z = 0; z < 20; z++) for (int y = 200; y < 212; y++) {
            if (y == 200 || x == 0 || z == 0 || x == 19 || z == 19) g.set(100 + x, y, 200 + z, WALL);
        }
        assertEquals(12, g.used());
        assertEquals(200, g.lowest());
        RadarPlan plan = RadarPlan.of(g, List.of(new double[]{102.5, 201.0, 202.5}), List.of());
        assertArrayEquals(plan(room(12)).layers.getFirst().cells(), plan.layers.getFirst().cells());
        assertEquals(201, plan.layers.getFirst().base());
        // Above the blocks there is air and no wall, beyond the area there is one.
        assertEquals(false, g.dark(105, 300, 205) || g.solid(105, 300, 205) || g.dark(105, -64, 205));
        assertEquals(true, g.dark(105, 320, 205) && g.solid(99, 205, 205));

        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        g.write(new java.io.DataOutputStream(bytes));
        RadarGround again = RadarGround.read(new java.io.DataInputStream(new java.io.ByteArrayInputStream(bytes.toByteArray())));
        assertEquals(200, again.lowest());
        assertEquals(211, again.highest());
        for (int y = 199; y < 213; y++) for (int x = 99; x < 121; x++) assertEquals(g.solid(x, y, 210), again.solid(x, y, 210));
    }

    @Test
    void onlyWhatLiesBetweenTheLowestAndTheHighestBlockCounts() {
        RadarGround g = new RadarGround(0, -64, 0, 1000, 384, 1000);
        assertEquals(false, RadarScan.tooMany(g));
        g.set(5, 60, 5, WALL);
        g.set(900, 159, 900, WALL);
        assertEquals(false, RadarScan.tooMany(g), "100 layers of a million");
        g.set(900, 160, 900, WALL);
        assertEquals(true, RadarScan.tooMany(g));
        assertEquals(false, RadarGround.fits(4_001, 10));
        assertEquals(false, RadarGround.fits(2_001, 2_000));
        assertEquals(true, RadarGround.fits(4_000, 1_000));
    }

    @Test
    void nobodyGoesThroughABarrierButEverybodyLooksThroughIt() {
        assertEquals(RadarGround.SOLID, RadarScan.kind("BARRIER", true, true));
    }

    @Test
    void doorsAndSignsAreNoWalls() {
        assertEquals(RadarGround.DARK, RadarScan.kind("OAK_DOOR", true, false), "one walks through it, but does not see through it");
        assertEquals(WALL, RadarScan.kind("OAK_STAIRS", true, false));
        assertEquals(WALL, RadarScan.kind("STONE_BRICK_SLAB", true, false));
        assertEquals(RadarGround.SOLID, RadarScan.kind("OAK_FENCE", true, false));
        assertEquals(0, RadarScan.kind("OAK_WALL_SIGN", true, false));
        assertEquals(RadarGround.SOLID, RadarScan.kind("GLASS", true, false));
        assertEquals(RadarGround.SOLID, RadarScan.kind("OAK_LEAVES", true, true));
        assertEquals(WALL, RadarScan.kind("STONE", true, true));
        assertEquals(RadarGround.CLIMB, RadarScan.kind("WATER", false, false));
    }
}
