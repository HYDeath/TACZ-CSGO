package cn.yaoguang.taczbridge.objective;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure planning helpers for the C4-破坏 crater: spreads the destroyed cells over ticks (so the
 * crater grows outward like a shockwave instead of freezing the server) and groups them per
 * chunk, because on Folia every chunk has to be touched from the thread that owns it.
 */
final class C4BlastSchedule {
    private C4BlastSchedule() {
    }

    /** All the cells of one chunk that are handled on one tick. */
    record Batch(int delayTicks, int chunkX, int chunkZ, int[] cells) {
    }

    static long chunkKey(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
    }

    /**
     * @param orderedCells destroyed cells, nearest first
     * @param minX         world X of grid column 0
     * @param perTick      cells handled per tick in total (all chunks together)
     * @param firstDelay   delay of the first wave, in ticks
     */
    static List<Batch> waves(C4TerrainBlast.Grid grid, int[] orderedCells, int minX, int minZ,
                             int perTick, int firstDelay) {
        List<Batch> batches = new ArrayList<>();
        int per = Math.max(1, perTick);
        for (int start = 0; start < orderedCells.length; start += per) {
            int end = Math.min(orderedCells.length, start + per);
            int delay = firstDelay + start / per;
            Map<Long, IntList> groups = new LinkedHashMap<>();
            for (int i = start; i < end; i++) {
                int cell = orderedCells[i];
                int worldX = minX + grid.xOf(cell);
                int worldZ = minZ + grid.zOf(cell);
                groups.computeIfAbsent(chunkKey(worldX >> 4, worldZ >> 4), key -> new IntList()).add(cell);
            }
            for (Map.Entry<Long, IntList> group : groups.entrySet()) {
                long key = group.getKey();
                batches.add(new Batch(delay, (int) (key >> 32), (int) key, group.getValue().toArray()));
            }
        }
        return batches;
    }

    /**
     * Surviving cells directly beside the crater that still need the physics engine
     * (flowing fluid, falling sand, unsupported torches...).
     *
     * @param settleCandidate per cell: the block there is the kind that needs a physics update
     */
    static int[] settleCells(C4TerrainBlast.Grid grid, int[] destroyedCells, boolean[] settleCandidate) {
        BitSet destroyed = new BitSet(grid.size());
        for (int cell : destroyedCells) destroyed.set(cell);
        BitSet result = new BitSet();
        for (int cell : destroyedCells) {
            int x = grid.xOf(cell);
            int y = grid.yOf(cell);
            int z = grid.zOf(cell);
            mark(grid, destroyed, settleCandidate, result, x + 1, y, z);
            mark(grid, destroyed, settleCandidate, result, x - 1, y, z);
            mark(grid, destroyed, settleCandidate, result, x, y + 1, z);
            mark(grid, destroyed, settleCandidate, result, x, y - 1, z);
            mark(grid, destroyed, settleCandidate, result, x, y, z + 1);
            mark(grid, destroyed, settleCandidate, result, x, y, z - 1);
        }
        int[] out = new int[result.cardinality()];
        int n = 0;
        for (int i = result.nextSetBit(0); i >= 0; i = result.nextSetBit(i + 1)) out[n++] = i;
        return out;
    }

    private static void mark(C4TerrainBlast.Grid grid, BitSet destroyed, boolean[] candidate,
                             BitSet result, int x, int y, int z) {
        if (x < 0 || y < 0 || z < 0 || x >= grid.sizeX || y >= grid.sizeY || z >= grid.sizeZ) return;
        int index = grid.index(x, y, z);
        if (candidate[index] && !destroyed.get(index)) result.set(index);
    }

    private static final class IntList {
        private int[] values = new int[64];
        private int size;

        void add(int value) {
            if (size == values.length) values = Arrays.copyOf(values, size * 2);
            values[size++] = value;
        }

        int[] toArray() {
            return Arrays.copyOf(values, size);
        }
    }
}
