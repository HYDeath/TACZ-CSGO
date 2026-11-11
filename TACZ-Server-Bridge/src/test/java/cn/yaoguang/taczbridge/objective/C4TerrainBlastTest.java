package cn.yaoguang.taczbridge.objective;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class C4TerrainBlastTest {
    private static final int SIZE = 49;
    private static final int C = 24;
    /** Centre of cell (C, C, C), used as both the crater axis and the ground plane. */
    private static final double O = C + 0.5;

    private static C4TerrainBlast.Grid solid() {
        C4TerrainBlast.Grid grid = new C4TerrainBlast.Grid(SIZE, SIZE, SIZE);
        for (int y = 0; y < SIZE; y++) {
            for (int z = 0; z < SIZE; z++) {
                for (int x = 0; x < SIZE; x++) grid.set(x, y, z, true);
            }
        }
        return grid;
    }

    private static C4TerrainBlast.Result blast(C4TerrainBlast.Grid grid, double radius, double depth) {
        return C4TerrainBlast.compute(grid, O, O, O, radius, depth);
    }

    private static boolean destroyed(C4TerrainBlast.Result result, C4TerrainBlast.Grid grid, int x, int y, int z) {
        int wanted = grid.index(x, y, z);
        for (int cell : result.cells()) {
            if (cell == wanted) return true;
        }
        return false;
    }

    /** Height of a cell centre above the ground plane when the plane sits on a cell centre. */
    private static int heightOf(int y) {
        return y - C;
    }

    @Test
    void craterRadiusAndDepthFollowTheC4Radius() {
        assertEquals(C4ExplosionDamage.RADIUS, C4TerrainBlast.destructionRadius(C4ExplosionDamage.RADIUS, 128), 0.0);
        assertEquals(80.0, C4TerrainBlast.destructionRadius(80.0, 128), 0.0);
        assertEquals(40.0, C4TerrainBlast.destructionRadius(40.0, 128), 0.0);
        assertEquals(128.0, C4TerrainBlast.destructionRadius(500.0, 128), 0.0);
        assertEquals(0.0, C4TerrainBlast.destructionRadius(0.0, 128), 0.0);
        assertEquals(0.0, C4TerrainBlast.destructionRadius(Double.NaN, 128), 0.0);

        assertEquals(20.0, C4TerrainBlast.craterDepth(60.0, C4TerrainBlast.DEFAULT_DEPTH_RATIO), 1e-9);
        assertEquals(10.0, C4TerrainBlast.craterDepth(10.0, 5.0), 1e-9);
        assertEquals(0.0, C4TerrainBlast.craterDepth(10.0, 0.0), 0.0);
        assertEquals(0.0, C4TerrainBlast.craterDepth(10.0, Double.NaN), 0.0);
        assertEquals(0.0, C4TerrainBlast.craterDepth(Double.NaN, C4TerrainBlast.DEFAULT_DEPTH_RATIO), 0.0);
        double radius = C4TerrainBlast.destructionRadius(C4ExplosionDamage.RADIUS, 128);
        assertEquals(radius / 3.0, C4TerrainBlast.craterDepth(radius, C4TerrainBlast.DEFAULT_DEPTH_RATIO), 1e-9);
    }

    @Test
    void centreIsDeepestAndTheRimIsFlushWithTheGround() {
        C4TerrainBlast.Grid grid = solid();
        C4TerrainBlast.Result result = blast(grid, 12.0, 4.0);
        assertTrue(destroyed(result, grid, C, C, C));
        assertTrue(destroyed(result, grid, C, C - 4, C), "h = -D is still inside the bowl");
        assertFalse(destroyed(result, grid, C, C - 5, C), "one block under the floor stays");
        assertTrue(destroyed(result, grid, C + 12, C, C), "the rim itself is the mouth");
        assertFalse(destroyed(result, grid, C + 12, C - 1, C), "rim depth is zero");
        assertFalse(destroyed(result, grid, C + 13, C, C));
    }

    @Test
    void depthShallowsTowardTheRim() {
        double radius = 12.0;
        double depth = 6.0;
        C4TerrainBlast.Grid grid = solid();
        C4TerrainBlast.Result result = blast(grid, radius, depth);
        int previous = Integer.MIN_VALUE;
        for (int r = 0; r <= (int) radius; r += 3) {
            double minHeight = -depth * (1.0 - (r * (double) r) / (radius * radius));
            int lowest = Integer.MAX_VALUE;
            for (int y = 0; y < SIZE; y++) {
                if (heightOf(y) > 0) continue;
                if (destroyed(result, grid, C + r, y, C)) lowest = Math.min(lowest, heightOf(y));
            }
            assertEquals((int) Math.ceil(minHeight - 1e-9), lowest, "r=" + r);
            assertTrue(lowest >= previous, "r=" + r + " is deeper than a point closer in");
            previous = lowest;
        }
    }

    @Test
    void capShrinksWithHeightAndLeavesBuildingsOutsideTheRim() {
        C4TerrainBlast.Grid grid = solid();
        C4TerrainBlast.Result result = blast(grid, 10.0, 2.0);
        assertTrue(destroyed(result, grid, C, C + 10, C));
        assertFalse(destroyed(result, grid, C, C + 11, C));
        assertTrue(destroyed(result, grid, C + 8, C + 6, C));
        assertFalse(destroyed(result, grid, C + 9, C + 6, C));
        assertFalse(destroyed(result, grid, C + 8, C + 8, C));
        assertFalse(destroyed(result, grid, C, C - 3, C), "the bowl is much shallower than a sphere");
        assertFalse(destroyed(result, grid, C + 13, C, C));
        assertFalse(destroyed(result, grid, C + 13, C + 10, C));
    }

    @Test
    void aLargerRadiusDigsAWiderDeeperPitAndATallerCap() {
        C4TerrainBlast.Grid grid = solid();
        C4TerrainBlast.Result small = blast(grid, 9.0, 3.0);
        C4TerrainBlast.Result large = blast(grid, 15.0, 5.0);
        assertTrue(large.size() > small.size());
        assertTrue(destroyed(large, grid, C + 14, C, C));
        assertFalse(destroyed(small, grid, C + 14, C, C));
        assertTrue(destroyed(large, grid, C, C + 14, C));
        assertFalse(destroyed(small, grid, C, C + 10, C));
        assertTrue(destroyed(large, grid, C, C - 5, C));
        assertFalse(destroyed(small, grid, C, C - 4, C));
    }

    @Test
    void mouthReachesExactlyTheCurrentC4Radius() {
        int radius = (int) C4ExplosionDamage.RADIUS;
        int size = radius * 2 + 9;
        int centre = size / 2;
        C4TerrainBlast.Grid line = new C4TerrainBlast.Grid(size, 1, 1);
        for (int x = 0; x < size; x++) line.set(x, 0, 0, true);
        double reach = C4TerrainBlast.destructionRadius(C4ExplosionDamage.RADIUS, 128);
        C4TerrainBlast.Result result = C4TerrainBlast.compute(line, centre + 0.5, 0.5, 0.5,
                reach, C4TerrainBlast.craterDepth(reach, C4TerrainBlast.DEFAULT_DEPTH_RATIO));
        assertEquals(radius * 2 + 1, result.size());
        assertTrue(destroyed(result, line, centre + radius, 0, 0));
        assertFalse(destroyed(result, line, centre + radius + 1, 0, 0));
        assertTrue(destroyed(result, line, centre - radius, 0, 0));
    }

    @Test
    void indestructibleCellsAreSkippedAndDoNotShieldWhatIsBehindThem() {
        C4TerrainBlast.Grid grid = solid();
        grid.set(C + 3, C, C, false);
        C4TerrainBlast.Result result = blast(grid, 12.0, 4.0);
        assertFalse(destroyed(result, grid, C + 3, C, C));
        assertTrue(destroyed(result, grid, C + 2, C, C));
        assertTrue(destroyed(result, grid, C + 6, C, C));
    }

    @Test
    void resultIsOrderedFromTheCentreOutwards() {
        C4TerrainBlast.Grid grid = solid();
        int[] cells = blast(grid, 8.0, 3.0).cells();
        assertTrue(cells.length > 0);
        assertEquals(grid.index(C, C, C), cells[0]);
        double previous = -1.0;
        for (int cell : cells) {
            double dx = grid.xOf(cell) - C;
            double dy = grid.yOf(cell) - C;
            double dz = grid.zOf(cell) - C;
            double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
            assertTrue(distance + 1e-4 >= previous, "out of order at " + cell);
            previous = distance;
        }
    }

    @Test
    void destroyedCellsMatchTheBowlAndDome() {
        double radius = 5.0;
        double depth = 2.0;
        int n = 16;
        int c = 7;
        double origin = c + 0.5;
        C4TerrainBlast.Grid grid = new C4TerrainBlast.Grid(n, n, n);
        for (int y = 0; y < n; y++) {
            for (int z = 0; z < n; z++) {
                for (int x = 0; x < n; x++) grid.set(x, y, z, true);
            }
        }
        C4TerrainBlast.Result result = C4TerrainBlast.compute(grid, origin, origin, origin, radius, depth);
        boolean[] seen = new boolean[grid.size()];
        for (int cell : result.cells()) seen[cell] = true;
        int expected = 0;
        double radiusSq = radius * radius;
        for (int y = 0; y < n; y++) {
            for (int z = 0; z < n; z++) {
                for (int x = 0; x < n; x++) {
                    double dx = x + 0.5 - origin;
                    double dz = z + 0.5 - origin;
                    double h = y + 0.5 - origin;
                    double horizontal = dx * dx + dz * dz;
                    boolean inside;
                    if (h > 0.0) {
                        inside = horizontal + h * h <= radiusSq;
                    } else if (horizontal > radiusSq) {
                        inside = false;
                    } else {
                        inside = h >= -depth * (1.0 - horizontal / radiusSq);
                    }
                    assertEquals(inside, seen[grid.index(x, y, z)], x + "," + y + "," + z);
                    if (inside) expected++;
                }
            }
        }
        assertEquals(expected, result.size());
    }

    @Test
    void unknownCellsAreNeverTouched() {
        C4TerrainBlast.Grid grid = new C4TerrainBlast.Grid(SIZE, SIZE, SIZE);
        grid.fillImpassable();
        assertEquals(0, blast(grid, 12.0, 4.0).size());
    }

    @Test
    void zeroOrInvalidRadiusDestroysNothing() {
        C4TerrainBlast.Grid grid = solid();
        assertEquals(0, blast(grid, 0.0, 4.0).size());
        assertEquals(0, blast(grid, Double.NaN, 4.0).size());
        assertEquals(0, C4TerrainBlast.compute(null, O, O, O, 10.0, 3.0).size());
        assertEquals(0, C4TerrainBlast.compute(grid, Double.NaN, O, O, 10.0, 3.0).size());
    }
}
