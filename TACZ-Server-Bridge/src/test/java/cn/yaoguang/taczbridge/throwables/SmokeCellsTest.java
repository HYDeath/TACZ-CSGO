package cn.yaoguang.taczbridge.throwables;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SmokeCellsTest {
    private static final double[][] AIR = {};
    /** A closed door on the west side of its block. */
    private static final double[][] DOOR = {{0, 0, 0, 0.1875, 1, 1}};
    private static final double[][] SLAB = {{0, 0, 0, 1, 0.5, 1}};

    private static SmokeCells fill(SmokeCells.Blocks blocks) { return SmokeCells.fill(blocks, 0.5, 0.05, 0.5, 1.0); }

    private static SmokeCells open() { return fill((x, y, z) -> y < 0 ? null : AIR); }

    @Test
    void inTheOpenItIsAsLargeAsInCs2AndRound() {
        SmokeCells smoke = open();
        // 149 units to the rim, four blocks high.
        assertTrue(smoke.count() > 130 && smoke.count() < 170, "cells " + smoke.count());
        assertTrue(smoke.number(3, 1, 0) >= 0 && smoke.number(-3, 1, 0) >= 0 && smoke.number(0, 1, 3) >= 0);
        assertEquals(-1, smoke.number(5, 1, 0));
        assertEquals(-1, smoke.number(3, 1, 3));
        assertTrue(smoke.number(0, 3, 0) >= 0);
        assertEquals(-1, smoke.number(0, 5, 0));
        assertEquals(-1, smoke.number(0, -1, 0), "not into the floor");
        assertEquals(0, smoke.number(0, 1, 0), "it begins where it comes out");
    }

    @Test
    void itFillsFromTheMiddleOutwards() {
        SmokeCells smoke = open();
        double[] sum = new double[2];
        int half = smoke.count() / 2;
        for (int i = 0; i < smoke.count(); i++) sum[i < half ? 0 : 1] += Math.hypot(smoke.cellX(i), smoke.cellZ(i)) / half;
        assertTrue(sum[0] < 0.75 * sum[1]);
    }

    @Test
    void aWallHoldsItAndNothingIsBehindIt() {
        SmokeCells smoke = fill((x, y, z) -> y < 0 || x == 2 ? null : AIR);
        for (int i = 0; i < smoke.count(); i++) assertTrue(smoke.cellX(i) < 2);
        assertEquals(open().count(), smoke.count(), "what it cannot fill there it fills elsewhere");
    }

    @Test
    void itGoesThroughAnOpenDoorAndNotThroughAClosedOne() {
        SmokeCells.Blocks closed = (x, y, z) -> y < 0 ? null : x != 2 ? AIR : z == 0 && y < 2 ? DOOR : null;
        SmokeCells.Blocks opened = (x, y, z) -> y < 0 ? null : x != 2 ? AIR : z == 0 && y < 2 ? AIR : null;
        assertEquals(-1, fill(closed).number(3, 0, 0));
        assertEquals(-1, fill(closed).number(2, 0, 0), "the door hangs on this side");
        assertTrue(fill(opened).number(3, 0, 0) >= 0);
    }

    @Test
    void inACorridorItReachesFartherButNotForever() {
        SmokeCells smoke = fill((x, y, z) -> y < 0 || y > 2 || z < 0 || z > 1 ? null : AIR);
        int farthest = 0;
        for (int i = 0; i < smoke.count(); i++) farthest = Math.max(farthest, Math.abs(smoke.cellX(i)));
        assertTrue(farthest >= 6 && farthest <= 9, "reaches " + farthest);
        assertTrue(smoke.count() <= open().count());
    }

    @Test
    void itGoesOverSlabsAndDownTheStairs() {
        assertTrue(fill((x, y, z) -> y < 0 ? null : x == 2 && y == 0 ? SLAB : AIR).number(2, 0, 0) >= 0);
        SmokeCells stairs = fill((x, y, z) -> y < -Math.max(0, x) || y > 2 - Math.max(0, x) || z < 0 || z > 1 ? null : AIR);
        assertTrue(stairs.number(3, -3, 0) >= 0);
    }

    @Test
    void closedInItStaysThereAndInABlockItIsOneCell() {
        assertEquals(1, fill((x, y, z) -> x == 0 && y == 0 && z == 0 ? AIR : null).count());
        assertEquals(1, fill((x, y, z) -> null).count());
        assertEquals(27, fill((x, y, z) -> Math.abs(x) > 1 || y < 0 || y > 2 || Math.abs(z) > 1 ? null : AIR).count());
    }

    @Test
    void theWayThroughIsMeasuredInBlocks() {
        SmokeCells room = new SmokeCells(0.5, 0.5, 0.5, new int[]{0, 0, 0, 1, 0, 0, 2, 0, 0});
        assertEquals(3.0, room.through(-5, 0.5, 0.5, 10, 0.5, 0.5, i -> true), 1.0e-6);
        assertEquals(3.0, room.through(10, 0.5, 0.5, -5, 0.5, 0.5, i -> true), 1.0e-6);
        assertEquals(1.0, room.through(-5, 0.5, 0.5, 10, 0.5, 0.5, i -> i == 1), 1.0e-6);
        assertEquals(1.5, room.through(1.5, 0.5, 0.5, 10, 0.5, 0.5, i -> true), 1.0e-6, "from inside");
        assertEquals(1.0, room.through(0.5, -3, 0.5, 0.5, 4, 0.5, i -> true), 1.0e-6);
        assertEquals(0.0, room.through(-5, 1.5, 0.5, 10, 1.5, 0.5, i -> true), 1.0e-6);
        assertEquals(0.0, room.through(-5, 0.5, 0.5, -1, 0.5, 0.5, i -> true), 1.0e-6);
        assertEquals(Math.sqrt(2.0), room.through(-1, -1, 0.5, 5, 5, 0.5, i -> true), 1.0e-6);
        assertEquals(0.0, new SmokeCells(0, 0, 0, new int[0]).through(0, 0, 0, 1, 1, 1, i -> true));
    }
}
