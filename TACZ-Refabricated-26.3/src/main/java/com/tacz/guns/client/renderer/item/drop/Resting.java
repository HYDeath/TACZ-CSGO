package com.tacz.guns.client.renderer.item.drop;

/**
 * Where a long thing comes to rest: on the highest points below it, one on each side of its middle, as a plank
 * would. Over an edge it stays level, on stairs it leans on the edges of the steps, and it does not end in a wall.
 */
final class Resting {
    /** The ground, as a height over the item entity; {@link #WALL} where something stands higher than a step. */
    @FunctionalInterface
    interface Floor {
        double at(double x, double z);
    }

    static final double WALL = Double.POSITIVE_INFINITY;
    private static final int STATIONS = 7;
    /** Steeper than this it would slide down. */
    private static final double STEEP = 1.0;
    private static final double FALLEN = 0.3;
    private static final double[][] MOVES = moves(0.15, 0.3);
    private static final int[] TURNS = {0, 1, -1, 2, -2, 3, -3, 4};

    /** From the item entity to the middle of the thing, the direction its length lies in, and the slope of it. */
    double x;
    double z;
    double yaw;
    double height;
    double slope;
    int faults;

    private final double[] heights = new double[STATIONS];

    /** The best place near the entity for something of this length and width (both halved). */
    static Resting find(Floor floor, double yaw, double half, double side) {
        Resting best = null;
        for (double[] move : MOVES) {
            for (int turn : TURNS) {
                Resting place = new Resting();
                place.lie(floor, move[0], move[1], yaw + turn * Math.PI / 8.0, half, side);
                if (place.faults == 0) return place;
                if (best == null || place.faults < best.faults) best = place;
            }
        }
        return best;
    }

    void lie(Floor floor, double x, double z, double yaw, double half, double side) {
        this.x = x;
        this.z = z;
        this.yaw = yaw;
        faults = 0;
        double dx = Math.cos(yaw);
        double dz = Math.sin(yaw);
        for (int i = 0; i < STATIONS; i++) {
            double s = along(i, half);
            heights[i] = floor.at(x + dx * s, z + dz * s);
            if (heights[i] == WALL) {
                faults += 10;
                heights[i] = Double.NEGATIVE_INFINITY;
            }
        }
        height = Double.NEGATIVE_INFINITY;
        for (int i = 0; i <= STATIONS / 2; i++) {
            for (int j = STATIONS / 2; j < STATIONS; j++) {
                if (heights[i] == Double.NEGATIVE_INFINITY || heights[j] == Double.NEGATIVE_INFINITY) continue;
                double from = along(i, half);
                double to = along(j, half);
                double middle = i == j ? heights[i] : heights[i] - (heights[j] - heights[i]) * from / (to - from);
                height = Math.max(height, middle);
            }
        }
        if (height == Double.NEGATIVE_INFINITY) {
            height = 0.0;
            slope = 0.0;
            return;
        }
        double least = Double.NEGATIVE_INFINITY;
        double most = Double.POSITIVE_INFINITY;
        for (int i = 0; i < STATIONS; i++) {
            double s = along(i, half);
            if (s > 0.0) least = Math.max(least, (heights[i] - height) / s);
            else if (s < 0.0) most = Math.min(most, (heights[i] - height) / s);
        }
        slope = Math.max(least, Math.min(most, 0.0));
        if (Math.abs(slope) > STEEP) {
            faults += 5;
            slope = Math.copySign(STEEP, slope);
        }
        // The item itself lies on the edge: down there nobody would find it.
        if (height < -FALLEN) faults += 3;
        // Beside its middle line nothing may stand through it.
        for (int i = 0; i < STATIONS; i += 3) {
            double s = along(i, half);
            for (int j = -1; j <= 1; j += 2) {
                if (floor.at(x + dx * s - dz * side * j, z + dz * s + dx * side * j) > height + slope * s + 0.08) faults++;
            }
        }
    }

    private static double along(int station, double half) {
        return half * (2.0 * station / (STATIONS - 1) - 1.0);
    }

    private static double[][] moves(double... rings) {
        double[][] all = new double[1 + 8 * rings.length][2];
        int n = 1;
        for (double ring : rings) {
            for (int i = 0; i < 8; i++) all[n++] = new double[]{ring * Math.cos(i * Math.PI / 4.0), ring * Math.sin(i * Math.PI / 4.0)};
        }
        return all;
    }
}
