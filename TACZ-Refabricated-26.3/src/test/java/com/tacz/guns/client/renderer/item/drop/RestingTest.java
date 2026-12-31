package com.tacz.guns.client.renderer.item.drop;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RestingTest {
    private static final double HALF = 0.45;
    private static final double SIDE = 0.12;

    private static Resting lie(Resting.Floor floor, double yaw) {
        Resting place = new Resting();
        place.lie(floor, 0.0, 0.0, yaw, HALF, SIDE);
        return place;
    }

    @Test
    void levelOnTheFloor() {
        Resting place = Resting.find((x, z) -> 0.0, 0.7, HALF, SIDE);
        assertEquals(0.0, place.height, 1.0e-9);
        assertEquals(0.0, place.slope, 1.0e-9);
        assertEquals(0.7, place.yaw, 1.0e-9);
        assertEquals(0, place.faults);
    }

    @Test
    void levelOverAnEdge() {
        // The middle still has ground below it, a third of the length has not.
        Resting place = lie((x, z) -> x < 0.1 ? 0.0 : -1.5, 0.0);
        assertEquals(0.0, place.height, 1.0e-9);
        assertEquals(0.0, place.slope, 1.0e-9);
    }

    @Test
    void leansOnTheEdgesOfStairs() {
        Resting.Floor stairs = (x, z) -> 0.25 * Math.floor((x + 0.25) / 0.5);
        Resting place = lie(stairs, 0.0);
        assertTrue(place.slope > 0.2 && place.slope <= 1.0, "slope " + place.slope);
        // Nothing of the stairs is over it, and it touches them.
        double closest = Double.POSITIVE_INFINITY;
        for (int i = 0; i < 7; i++) {
            double s = HALF * (i / 3.0 - 1.0);
            closest = Math.min(closest, place.height + place.slope * s - stairs.at(s, 0.0));
        }
        assertEquals(0.0, closest, 1.0e-9);
        // Along a step it lies level.
        Resting along = lie((x, z) -> 0.5 * Math.floor((x + 0.25) / 0.5), Math.PI / 2);
        assertEquals(0.0, along.slope, 1.0e-9);
        assertEquals(0, along.faults);
    }

    @Test
    void turnsAwayFromAWall() {
        Resting.Floor wall = (x, z) -> x > 0.13 ? Resting.WALL : 0.0;
        assertTrue(lie(wall, 0.0).faults > 0);
        Resting place = Resting.find(wall, 0.0, HALF, SIDE);
        assertEquals(0, place.faults);
        assertEquals(0.0, place.height, 1.0e-9);
        assertTrue(Math.abs(Math.cos(place.yaw)) * HALF + place.x <= 0.13, "ends at the wall");
    }

    @Test
    void aBlockThatHangsOnTheEdgeMovesOntoIt() {
        // The entity stands with the edge of its box only, its middle is over the drop.
        Resting place = Resting.find((x, z) -> x < -0.1 ? 0.0 : -1.5, 0.0, HALF, SIDE);
        assertEquals(0, place.faults);
        assertEquals(0.0, place.height, 1.0e-9);
    }
}
