package com.tacz.guns.client.bridge;

/**
 * The room that one smoke fills: blocks, in the order in which it reaches them. The server has found them and reckons
 * with the same ones who is hidden. No Minecraft types.
 */
public final class SmokeCells {
    private final int[] cells;
    private final int[] low = new int[3];
    private final int[] size = new int[3];
    /** For each block of the box around it which cell it is, from 1 on. */
    private final short[] numbers;

    /** @param cells x, y and z of each cell, one after the other; at least one */
    public SmokeCells(int[] cells) {
        this.cells = cells;
        for (int axis = 0; axis < 3; axis++) {
            int least = Integer.MAX_VALUE;
            int most = Integer.MIN_VALUE;
            for (int i = axis; i < cells.length; i += 3) {
                least = Math.min(least, cells[i]);
                most = Math.max(most, cells[i]);
            }
            low[axis] = least;
            size[axis] = most - least + 1;
        }
        numbers = new short[size[0] * size[1] * size[2]];
        for (int i = 0; i < count(); i++) numbers[((y(i) - low[1]) * size[2] + z(i) - low[2]) * size[0] + x(i) - low[0]] = (short) (i + 1);
    }

    /** The blocks inside a ball that are no walls, the inner ones first. */
    static int[] ball(double x, double y, double z, double radius, SmokeCloud.World world) {
        java.util.List<double[]> all = new java.util.ArrayList<>();
        for (int cx = (int) Math.floor(x - radius); cx <= x + radius; cx++) {
            for (int cy = (int) Math.floor(y - radius); cy <= y + radius; cy++) {
                for (int cz = (int) Math.floor(z - radius); cz <= z + radius; cz++) {
                    double far = Math.sqrt((cx + 0.5 - x) * (cx + 0.5 - x) + (cy + 0.5 - y) * (cy + 0.5 - y) + (cz + 0.5 - z) * (cz + 0.5 - z));
                    if (far <= radius && !world.wall(cx, cy, cz)) all.add(new double[]{far, cx, cy, cz});
                }
            }
        }
        all.sort((a, b) -> Double.compare(a[0], b[0]));
        int[] cells = new int[3 * all.size()];
        for (int i = 0; i < cells.length; i++) cells[i] = (int) all.get(i / 3)[1 + i % 3];
        return cells;
    }

    public int count() { return cells.length / 3; }

    int x(int i) { return cells[3 * i]; }

    int y(int i) { return cells[3 * i + 1]; }

    int z(int i) { return cells[3 * i + 2]; }

    int lowest() { return low[1]; }

    int highest() { return low[1] + size[1]; }

    /** @return how far ahead of the eye the foremost corner of the box around it lies; less than 0 when all of it is behind */
    double ahead(double eyeX, double eyeY, double eyeZ, float[] ahead) {
        double depth = -eyeX * ahead[0] - eyeY * ahead[1] - eyeZ * ahead[2];
        for (int axis = 0; axis < 3; axis++) depth += ahead[axis] * (ahead[axis] > 0.0f ? low[axis] + size[axis] : low[axis]);
        return depth;
    }

    /** @return which cell this block is, -1 when the smoke never gets there */
    int number(int bx, int by, int bz) {
        int ax = bx - low[0];
        int ay = by - low[1];
        int az = bz - low[2];
        return ax < 0 || ay < 0 || az < 0 || ax >= size[0] || ay >= size[1] || az >= size[2] ? -1 : numbers[(ay * size[2] + az) * size[0] + ax] - 1;
    }

    /**
     * @param there how much of each cell is there, 1 for all of it
     * @param enough no need to go on when the way through smoke is that long
     * @return how many blocks of the way from a to b go through cells that are all there
     */
    double through(double ax, double ay, double az, double bx, double by, double bz, float[] there, double enough) {
        double dx = bx - ax;
        double dy = by - ay;
        double dz = bz - az;
        double from = 0.0;
        double to = 1.0;
        for (int axis = 0; axis < 3; axis++) {
            double start = axis == 0 ? ax : axis == 1 ? ay : az;
            double way = axis == 0 ? dx : axis == 1 ? dy : dz;
            if (Math.abs(way) < 1.0e-12) {
                if (start < low[axis] || start > low[axis] + size[axis]) return 0.0;
                continue;
            }
            double one = (low[axis] - start) / way;
            double other = (low[axis] + size[axis] - start) / way;
            from = Math.max(from, Math.min(one, other));
            to = Math.min(to, Math.max(one, other));
        }
        if (from >= to) return 0.0;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double at = from;
        double in = 0.0;
        int x = Math.clamp((int) Math.floor(ax + dx * at) - low[0], 0, size[0] - 1);
        int y = Math.clamp((int) Math.floor(ay + dy * at) - low[1], 0, size[1] - 1);
        int z = Math.clamp((int) Math.floor(az + dz * at) - low[2], 0, size[2] - 1);
        double nextX = border(ax - low[0], x, dx);
        double nextY = border(ay - low[1], y, dy);
        double nextZ = border(az - low[2], z, dz);
        double stepX = Math.abs(1.0 / dx);
        double stepY = Math.abs(1.0 / dy);
        double stepZ = Math.abs(1.0 / dz);
        while (at < to && x >= 0 && y >= 0 && z >= 0 && x < size[0] && y < size[1] && z < size[2]) {
            double next = Math.min(to, Math.min(nextX, Math.min(nextY, nextZ)));
            int number = numbers[(y * size[2] + z) * size[0] + x];
            if (number != 0 && next > at && there[number - 1] >= 0.98f) {
                in += (next - at) * length;
                if (in >= enough) return in;
            }
            at = Math.max(at, next);
            if (nextX <= nextY && nextX <= nextZ) {
                x += dx > 0.0 ? 1 : -1;
                nextX += stepX;
            } else if (nextY <= nextZ) {
                y += dy > 0.0 ? 1 : -1;
                nextY += stepY;
            } else {
                z += dz > 0.0 ? 1 : -1;
                nextZ += stepZ;
            }
        }
        return in;
    }

    private static double border(double from, int cell, double way) {
        return way == 0.0 ? Double.POSITIVE_INFINITY : ((way > 0.0 ? cell + 1 : cell) - from) / way;
    }
}
