package cn.yaoguang.taczbridge.objective;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlastFieldTest {
    /** A closed floor at y = -1, everything else as the test builds it. The bomb lies at 0.5, 0, 0.5. */
    private final Map<List<Integer>, Integer> built = new HashMap<>();

    private void set(int x, int y, int z, int faces) { built.put(List.of(x, y, z), faces); }

    private void wall(int x, int fromZ, int toZ, int height) {
        for (int z = fromZ; z <= toZ; z++) for (int y = 0; y < height; y++) set(x, y, z, BlastField.CLOSED);
    }

    private BlastField spread(double reach, int maxVisited) {
        return BlastField.spread(0.5, 0.0, 0.5, reach, 20, maxVisited,
                (x, y, z) -> y < 0 ? BlastField.CLOSED : built.getOrDefault(List.of(x, y, z), 0));
    }

    private BlastField spread() { return spread(30.0, 1_000_000); }

    @Test
    void inTheOpenItIsTheStraightDistance() {
        BlastField field = spread();
        assertEquals(20.0, field.distanceTo(20.5, 0.0, 0.5), 1.0e-6);
        assertEquals(Math.hypot(17.0, 9.0), field.distanceTo(17.5, 0.0, 9.5), 1.0e-6);
        assertEquals(0.0, field.distanceTo(0.5, 0.0, 0.5), 1.0e-6);
    }

    @Test
    void aWallMakesTheWaveGoAround() {
        wall(5, -10, 3, 25);
        double around = spread().distanceTo(10.5, 0.0, 0.5);
        double shortest = Math.hypot(4.5, 3.5) + 1.0 + Math.hypot(4.5, 3.5);
        assertTrue(around > 10.5 && around < shortest + 1.5, "around: " + around + ", exact about " + shortest);
    }

    @Test
    void aClosedRoomIsSafe() {
        for (int x = 4; x <= 8; x++) for (int y = 0; y <= 4; y++) for (int z = -2; z <= 2; z++) {
            if (x == 4 || x == 8 || y == 4 || z == -2 || z == 2) set(x, y, z, BlastField.CLOSED);
        }
        assertEquals(Double.POSITIVE_INFINITY, spread().distanceTo(6.5, 0.0, 0.5));
        // One block taken out of the back wall lets it in, the long way round.
        built.remove(List.of(8, 0, 0));
        double way = spread().distanceTo(6.5, 0.0, 0.5);
        assertTrue(way > 11.0 && way < 18.0, "through the back: " + way);
    }

    /** Both positions of the switch of a map: the room is closed with invisible blocks. */
    @Test
    void invisibleWallsProtectOnlyWhereTheyStopShots() {
        for (var barriers : new cn.yaoguang.taczbridge.ballistics.Barriers[]{cn.yaoguang.taczbridge.ballistics.Barriers.AIR, cn.yaoguang.taczbridge.ballistics.Barriers.WINDOW}) {
            for (int x = 4; x <= 8; x++) for (int y = 0; y <= 4; y++) for (int z = -2; z <= 2; z++) {
                if (x == 4 || x == 8 || y == 4 || z == -2 || z == 2) set(x, y, z, BlastBlocks.barrier(barriers));
            }
            assertEquals(barriers == cn.yaoguang.taczbridge.ballistics.Barriers.AIR ? 6.0 : Double.POSITIVE_INFINITY, spread().distanceTo(6.5, 0.0, 0.5), 1.0e-6);
        }
    }

    @Test
    void itDoesNotSlipThroughTheEdgeOfTwoWalls() {
        // Two blocks that only touch at an edge, closed off everywhere else.
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) for (int y = 0; y <= 2; y++) {
            boolean border = Math.abs(x) == 3 || Math.abs(z) == 3 || y == 2;
            if (border || x == 1 && z <= 0 || z == 1 && x <= 0) set(x, y, z, BlastField.CLOSED);
        }
        assertEquals(Double.POSITIVE_INFINITY, spread().distanceTo(1.5, 0.0, 1.5));
    }

    @Test
    void aSlabFloorStopsWhatIsBelowButNotWhatRunsAlongIt() {
        for (int x = -30; x <= 30; x++) for (int z = -30; z <= 30; z++) set(x, 3, z, BlastField.DOWN);
        BlastField field = spread();
        assertEquals(Double.POSITIVE_INFINITY, field.distanceTo(3.5, 4.0, 0.5));
        assertEquals(6.0, field.distanceTo(6.5, 0.0, 0.5), 1.0e-6);
        built.clear();
        for (int x = 1; x <= 10; x++) set(x, 0, 0, BlastField.DOWN);
        assertTrue(spread().distanceTo(8.5, 0.5, 0.5) < 8.2);
    }

    @Test
    void aClosedDoorKeepsItOutOfAnOtherwiseClosedRoom() {
        for (int x = 4; x <= 8; x++) for (int y = 0; y <= 3; y++) for (int z = -2; z <= 2; z++) {
            if (x == 4 || x == 8 || y == 3 || z == -2 || z == 2) set(x, y, z, BlastField.CLOSED);
        }
        for (int y = 0; y <= 1; y++) set(4, y, 0, BlastField.WEST);
        assertEquals(Double.POSITIVE_INFINITY, spread().distanceTo(6.5, 0.0, 0.5));
        for (double x : new double[]{5.01, 5.4, 5.5, 5.9}) assertEquals(Double.POSITIVE_INFINITY, spread().distanceTo(x, 0.0, 0.5), "right behind the door, x " + x);
        for (int y = 0; y <= 1; y++) set(4, y, 0, BlastField.NORTH); // the same door, open
        assertEquals(6.0, spread().distanceTo(6.5, 0.0, 0.5), 1.0e-6);
    }

    /** One block of room between four doors, stairs or trapdoors: everything around it is closed on one side only. */
    @Test
    void aCellOfDoorsKeepsItOut() {
        for (int y = 0; y <= 1; y++) {
            set(4, y, 0, BlastField.EAST);
            set(6, y, 0, BlastField.WEST);
            set(5, y, -1, BlastField.SOUTH);
            set(5, y, 1, BlastField.NORTH);
        }
        set(5, 2, 0, BlastField.DOWN);
        BlastField field = spread();
        for (double x = 5.05; x < 6.0; x += 0.1) for (double z = 0.05; z < 1.0; z += 0.1) for (double y : new double[]{0.1, 1.08}) {
            assertEquals(Double.POSITIVE_INFINITY, field.distanceTo(x, y, z), "at " + x + " " + y + " " + z);
        }
    }

    @Test
    void nothingBeyondTheReachAndNeverMoreThanTheLimit() {
        assertEquals(Double.POSITIVE_INFINITY, spread(10.0, 1_000_000).distanceTo(25.5, 0.0, 0.5));
        assertTrue(spread(30.0, 5_000).visited() <= 5_000);
    }

    @Test
    void theLargestFieldIsDoneInTime() {
        long start = System.nanoTime();
        BlastField field = BlastField.spread(0.5, 0.0, 0.5, 80.0, 48, 2_600_000, (x, y, z) -> y < 0 ? BlastField.CLOSED : 0);
        double seconds = (System.nanoTime() - start) / 1.0e9;
        assertEquals(70.0, field.distanceTo(70.5, 0.0, 0.5), 1.0e-6);
        assertTrue(seconds < 3.0, "took " + seconds + " s for " + field.visited() + " blocks");
    }

    /** The default range: everybody dies up to 49 blocks of way, whatever the straight line says. */
    @Test
    void theRangeIsMeasuredAlongTheWay() {
        double radius = C4ExplosionDamage.radiusForLethal(49.0);
        assertEquals(100.0, C4ExplosionDamage.raw(49.0, radius), 1.0e-6);
        assertEquals(0.0, C4ExplosionDamage.raw(Double.POSITIVE_INFINITY, radius));
        assertTrue(C4ExplosionDamage.raw(55.0, radius) > 0.0 && C4ExplosionDamage.raw(55.0, radius) < 100.0);
        assertEquals(0.0, C4ExplosionDamage.raw(62.0, radius));
    }

    /** Panes close their block but are thin: leaning against one must not hide anybody from the blast. */
    @Test
    void leaningAgainstAPaneIsLikeStandingNextToIt() {
        wall(5, -30, 30, 25);
        BlastField field = spread();
        assertEquals(4.0, field.distanceTo(5.14, 0.0, 0.5), 0.6); // on the side of the bomb
        assertEquals(field.distanceTo(6.01, 0.0, 0.5), field.distanceTo(5.86, 0.0, 0.5), 1.0e-6); // behind it
        assertEquals(Double.POSITIVE_INFINITY, field.distanceTo(5.86, 0.0, 0.5));
    }

    @Test
    void aBombPlantedAgainstAPaneStillExplodes() {
        wall(0, -30, 30, 25);
        BlastField field = BlastField.spread(0.14, 0.0, 0.5, 30.0, 20, 1_000_000,
                (x, y, z) -> y < 0 ? BlastField.CLOSED : built.getOrDefault(List.of(x, y, z), 0));
        assertEquals(10.0, field.distanceTo(-10.0, 0.0, 0.5), 0.3);
        assertEquals(Double.POSITIVE_INFINITY, field.distanceTo(10.5, 0.0, 0.5));
    }
}
