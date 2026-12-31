package cn.yaoguang.taczbridge.throwables;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerLosTest {
    @Test
    void aWallHidesAndAnOpenLineDoesNot() {
        assertFalse(PlayerLos.clear((cx, cz) -> true, (x, y, z) -> x == 5, 0.5, 1.6, 0.5, 20.5, 1.6, 0.5));
        assertTrue(PlayerLos.clear((cx, cz) -> true, (x, y, z) -> false, 0.5, 1.6, 0.5, 20.5, 1.6, 0.5));
    }

    /** Folia: the blocks of another region must not be read, and what nobody can tell hides nobody. */
    @Test
    void theBlocksOfAnotherRegionAreNeverRead() {
        List<Integer> read = new ArrayList<>();
        assertTrue(PlayerLos.clear((cx, cz) -> cx < 1, (x, y, z) -> {
            read.add(x);
            assertTrue(x < 16, "read " + x);
            return false;
        }, 10.5, 1.6, 0.5, 40.5, 1.6, 0.5));
        assertEquals(List.of(11, 12, 13, 14, 15), read);
        // The wall on this side of the border still counts.
        assertFalse(PlayerLos.clear((cx, cz) -> cx < 1, (x, y, z) -> x == 12, 10.5, 1.6, 0.5, 40.5, 1.6, 0.5));
    }

    @Test
    void eachChunkIsAskedForOnce() {
        List<Integer> asked = new ArrayList<>();
        PlayerLos.clear((cx, cz) -> asked.add(cx), (x, y, z) -> false, 0.5, 1.6, 0.5, 47.5, 1.6, 0.5);
        assertEquals(List.of(0, 1, 2), asked);
    }

    /** The lines of one look, asked twice over: each block and each chunk once, with the answers of a check without memory. */
    @Test
    void oneLookAsksForEachBlockOnce() {
        java.util.Random random = new java.util.Random(7);
        java.util.Set<List<Integer>> stones = new java.util.HashSet<>();
        for (int i = 0; i < 4000; i++) stones.add(List.of(random.nextInt(48) - 20, random.nextInt(8) - 61, random.nextInt(24) - 12));
        List<List<Integer>> read = new ArrayList<>();
        List<Integer> asked = new ArrayList<>();
        FlashLineOfSight.VoxelBlocker wall = (x, y, z) -> stones.contains(List.of(x, y, z));
        PlayerLos.Chunks chunks = (x, z) -> x < 1;
        PlayerLos.Once look = new PlayerLos.Once((x, z) -> {
            asked.add(x * 100 + z);
            return chunks.readable(x, z);
        }, (x, y, z) -> {
            read.add(List.of(x, y, z));
            return wall.blocks(x, y, z);
        });
        int walls = 0;
        for (int i = 0; i < 400; i++) {
            double ax = -19.5 + i % 3 * 0.35, az = -8.5, bx = 25.5 + i % 7 * 0.3, by = -60 + i % 5 * 0.4, bz = 9.5 - i % 11 * 0.2;
            boolean clear = PlayerLos.clear(chunks, wall, ax, -58.4, az, bx, by, bz);
            assertEquals(clear, PlayerLos.clear(look, look, ax, -58.4, az, bx, by, bz), "line " + i);
            if (!clear) walls++;
        }
        assertTrue(walls > 50, "walls " + walls);
        assertEquals(new java.util.HashSet<>(read).size(), read.size());
        assertEquals(new java.util.HashSet<>(asked).size(), asked.size());
    }
}
