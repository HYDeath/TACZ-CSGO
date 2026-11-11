package cn.yaoguang.taczbridge.objective;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class C4BlastScheduleTest {
    private static C4TerrainBlast.Grid grid() {
        return new C4TerrainBlast.Grid(40, 8, 40);
    }

    @Test
    void wavesNeverExceedTheTickBudgetAndKeepNearestFirst() {
        C4TerrainBlast.Grid grid = grid();
        int[] cells = new int[250];
        for (int i = 0; i < cells.length; i++) cells[i] = grid.index(i % 40, i / 80, (i / 40) % 40);

        List<C4BlastSchedule.Batch> batches = C4BlastSchedule.waves(grid, cells, 0, 0, 100, 1);

        int[] perDelay = new int[10];
        int previousDelay = 0;
        for (C4BlastSchedule.Batch batch : batches) {
            perDelay[batch.delayTicks()] += batch.cells().length;
            assertTrue(batch.delayTicks() >= previousDelay, "waves are issued in order");
            previousDelay = batch.delayTicks();
        }
        assertEquals(100, perDelay[1]);
        assertEquals(100, perDelay[2]);
        assertEquals(50, perDelay[3]);
        assertEquals(1, batches.get(0).delayTicks());
    }

    @Test
    void everyBatchStaysInsideOneChunk() {
        C4TerrainBlast.Grid grid = grid();
        // Grid column 0 sits at world x = -10, so chunk borders fall at grid columns 10 and 26.
        int minX = -10;
        int minZ = 3;
        int[] cells = new int[grid.sizeX];
        for (int x = 0; x < grid.sizeX; x++) cells[x] = grid.index(x, 2, 5);

        List<C4BlastSchedule.Batch> batches = C4BlastSchedule.waves(grid, cells, minX, minZ, 1000, 1);

        Set<Integer> seen = new HashSet<>();
        for (C4BlastSchedule.Batch batch : batches) {
            for (int cell : batch.cells()) {
                assertEquals(Math.floorDiv(minX + grid.xOf(cell), 16), batch.chunkX());
                assertEquals(Math.floorDiv(minZ + grid.zOf(cell), 16), batch.chunkZ());
                seen.add(cell);
            }
        }
        assertEquals(cells.length, seen.size(), "no cell lost or duplicated");
        assertEquals(3, batches.size(), "world x -10..29 spans chunks -1, 0 and 1");
    }

    @Test
    void emptyInputSchedulesNothing() {
        assertTrue(C4BlastSchedule.waves(grid(), new int[0], 0, 0, 100, 1).isEmpty());
    }

    @Test
    void settleCellsAreSurvivingCandidatesBesideDestroyedCells() {
        C4TerrainBlast.Grid grid = grid();
        boolean[] candidate = new boolean[grid.size()];
        int destroyed = grid.index(10, 4, 10);
        int[] destroyedCells = {destroyed};
        candidate[grid.index(11, 4, 10)] = true;   // beside the hole: settles
        candidate[grid.index(10, 5, 10)] = true;   // above the hole: settles
        candidate[grid.index(12, 4, 10)] = true;   // two away: not adjacent
        candidate[grid.index(10, 3, 10)] = false;  // adjacent but not a settle block

        int[] settle = C4BlastSchedule.settleCells(grid, destroyedCells, candidate);

        int[] expected = {grid.index(11, 4, 10), grid.index(10, 5, 10)};
        java.util.Arrays.sort(expected);
        assertArrayEquals(expected, settle);
    }

    @Test
    void destroyedCellsAreNeverSettleCells() {
        C4TerrainBlast.Grid grid = grid();
        boolean[] candidate = new boolean[grid.size()];
        int a = grid.index(5, 2, 5);
        int b = grid.index(6, 2, 5);
        candidate[a] = true;
        candidate[b] = true;
        assertEquals(0, C4BlastSchedule.settleCells(grid, new int[]{a, b}, candidate).length);
    }

    @Test
    void gridBordersDoNotWrapAround() {
        C4TerrainBlast.Grid grid = grid();
        boolean[] candidate = new boolean[grid.size()];
        candidate[grid.index(0, 0, 1)] = true;
        // Destroyed cell on the far x edge must not "see" x=0 of the next row.
        int[] settle = C4BlastSchedule.settleCells(grid, new int[]{grid.index(39, 0, 0)}, candidate);
        assertEquals(0, settle.length);
    }
}
