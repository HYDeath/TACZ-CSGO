package cn.yaoguang.taczbridge.throwables;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * The room that one smoke fills: cells of one block, in the order in which it reaches them. It goes through whatever
 * is open, around corners and up the stairs, and not through walls. It always fills the same number of cells, so
 * that it reaches farther in a corridor than on a square. Nothing in here changes, any thread may ask.
 *
 * <p>In the open it has the size of CS2: a ring of 61 units that is 88 units thick, 68 units above the floor
 * (convars.txt: cl_smoke_torus_ring_radius, cl_smoke_torus_subradius, cl_smoke_origin_height). How the three
 * belong together is our reading of their names.
 */
public final class SmokeCells {
    private static final double UNIT = 0.0254;
    static final double RING = 61 * UNIT;
    static final double TUBE = 88 * UNIT;
    static final double LIFT = 68 * UNIT;
    /** So much farther than in the open it reaches at most, in thicknesses of the ring. Ours, no source. */
    private static final double FARTHEST = 3.0;
    /** Where the four lines run on which the smoke gets from one block to the next. */
    private static final double ASIDE = 0.3;
    private static final double[][] NOTHING = {};
    private static final Map<Double, Integer> IN_THE_OPEN = new java.util.concurrent.ConcurrentHashMap<>();

    /** The blocks as far as the smoke needs them. */
    public interface Blocks {
        /** @return the boxes of its shape inside the block (from x, y, z to x, y, z), empty when nothing is in the way, null when nothing gets in */
        double[][] shape(int x, int y, int z);
    }

    /** The place the smoke comes from. */
    public final double x;
    public final double y;
    public final double z;
    private final int[] cells;
    private final int lowX;
    private final int lowY;
    private final int lowZ;
    private final int wide;
    private final int high;
    private final int deep;
    /** For each block of the box around it which cell it is, from 1 on. */
    private final short[] numbers;

    /** @param cells x, y and z of each cell, one after the other */
    public SmokeCells(double x, double y, double z, int[] cells) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.cells = cells;
        int[] low = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
        int[] top = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (int i = 0; i < cells.length; i++) {
            low[i % 3] = Math.min(low[i % 3], cells[i]);
            top[i % 3] = Math.max(top[i % 3], cells[i]);
        }
        lowX = low[0];
        lowY = low[1];
        lowZ = low[2];
        wide = cells.length == 0 ? 0 : top[0] - low[0] + 1;
        high = cells.length == 0 ? 0 : top[1] - low[1] + 1;
        deep = cells.length == 0 ? 0 : top[2] - low[2] + 1;
        numbers = new short[wide * high * deep];
        for (int i = 0; i < count(); i++) numbers[((cellY(i) - lowY) * deep + cellZ(i) - lowZ) * wide + cellX(i) - lowX] = (short) (i + 1);
    }

    public int count() { return cells.length / 3; }

    public int cellX(int i) { return cells[3 * i]; }

    public int cellY(int i) { return cells[3 * i + 1]; }

    public int cellZ(int i) { return cells[3 * i + 2]; }

    /** @return which cell this block is, -1 when the smoke never gets there */
    public int number(int bx, int by, int bz) {
        int ax = bx - lowX;
        int ay = by - lowY;
        int az = bz - lowZ;
        return ax < 0 || ay < 0 || az < 0 || ax >= wide || ay >= high || az >= deep ? -1 : numbers[(ay * deep + az) * wide + ax] - 1;
    }

    /** @return how far this place is from the nearest cell, 0 inside of one */
    public double distance(double px, double py, double pz) {
        double nearest = Double.POSITIVE_INFINITY;
        for (int i = 0; i < count(); i++) {
            double dx = Math.max(0.0, Math.abs(px - cellX(i) - 0.5) - 0.5);
            double dy = Math.max(0.0, Math.abs(py - cellY(i) - 0.5) - 0.5);
            double dz = Math.max(0.0, Math.abs(pz - cellZ(i) - 0.5) - 0.5);
            nearest = Math.min(nearest, dx * dx + dy * dy + dz * dz);
        }
        return Math.sqrt(nearest);
    }

    // ── How it spreads ──

    /** One cell that was reached, and the last corner on the way to it. */
    private record Reached(int x, int y, int z, double cost, double cornerX, double cornerY, double cornerZ, double cornerCost, boolean first) {}

    /** @param scale 1 for the smoke of CS2 */
    public static SmokeCells fill(Blocks blocks, double x, double y, double z, double scale) {
        return fill(new Known(blocks), x, y, z, scale, IN_THE_OPEN.computeIfAbsent(scale, size -> fill(new Known((bx, by, bz) -> by < 0 ? null : NOTHING),
                0.5, 0.0, 0.5, size, Short.MAX_VALUE, 1.0).count()), FARTHEST);
    }

    private static SmokeCells fill(Known blocks, double x, double y, double z, double scale, int most, double farthest) {
        int startX = floor(x);
        int startY = floor(y + 0.1);
        int startZ = floor(z);
        if (blocks.shape(startX, startY, startZ) == null) startY++;
        // From the grenade it rises first, as far as there is room.
        double rise = y + LIFT * scale;
        int originY = startY;
        while (originY < floor(rise) && blocks.open(startX, originY, startZ, 0, 1, 0)) originY++;
        double fromY = Math.clamp(rise, originY + 0.1, originY + 0.9);
        double tube = TUBE * scale;
        double ring = RING * scale;

        PriorityQueue<Reached> open = new PriorityQueue<>(java.util.Comparator.comparingDouble(Reached::cost));
        Map<Long, Double> best = new HashMap<>();
        java.util.Set<Long> taken = new java.util.HashSet<>();
        int[] cells = new int[3 * Math.min(most, 4096)];
        int count = 0;
        open.add(new Reached(startX, originY, startZ, 0.0, x, fromY, z, 0.0, true));
        while (!open.isEmpty() && 3 * count < cells.length) {
            Reached at = open.poll();
            if (!taken.add(key(at.x, at.y, at.z))) continue;
            cells[3 * count] = at.x;
            cells[3 * count + 1] = at.y;
            cells[3 * count + 2] = at.z;
            count++;
            for (int side = 0; side < 6; side++) {
                int dx = side == 0 ? 1 : side == 1 ? -1 : 0;
                int dy = side == 2 ? 1 : side == 3 ? -1 : 0;
                int dz = side == 4 ? 1 : side == 5 ? -1 : 0;
                int nx = at.x + dx;
                int ny = at.y + dy;
                int nz = at.z + dz;
                long key = key(nx, ny, nz);
                if (taken.contains(key) || !blocks.open(at.x, at.y, at.z, dx, dy, dz)) continue;
                Reached next;
                if (blocks.straight(at.cornerX, at.cornerY, at.cornerZ, nx, ny, nz)) {
                    next = new Reached(nx, ny, nz, at.cornerCost + way(nx + 0.5 - at.cornerX, ny + 0.5 - at.cornerY, nz + 0.5 - at.cornerZ, at.first ? ring : 0.0) / tube,
                            at.cornerX, at.cornerY, at.cornerZ, at.cornerCost, at.first);
                } else {
                    // Around a corner: from here on it counts from the cell before.
                    next = new Reached(nx, ny, nz, at.cost + 1.0 / tube, at.x + 0.5, at.y + 0.5, at.z + 0.5, at.cost, false);
                }
                if (next.cost > farthest || next.cost >= best.getOrDefault(key, Double.POSITIVE_INFINITY)) continue;
                best.put(key, next.cost);
                open.add(next);
            }
        }
        return new SmokeCells(x, fromY, z, Arrays.copyOf(cells, 3 * count));
    }

    /** From the ring, which lies flat, to this place. */
    private static double way(double dx, double dy, double dz, double ring) {
        double flat = Math.max(0.0, Math.hypot(dx, dz) - ring);
        return Math.hypot(flat, dy);
    }

    private static long key(int x, int y, int z) { return (x & 0x3FFFFFFL) << 38 | (z & 0x3FFFFFFL) << 12 | y & 0xFFFL; }

    private static int floor(double value) { return (int) Math.floor(value); }

    /** Asks for every block only once. */
    private static final class Known {
        private final Blocks blocks;
        private final Map<Long, double[][]> shapes = new HashMap<>();
        private static final double[][] FULL = {{0, 0, 0, 1, 1, 1}};

        Known(Blocks blocks) { this.blocks = blocks; }

        double[][] shape(int x, int y, int z) {
            double[][] shape = shapes.computeIfAbsent(key(x, y, z), at -> {
                double[][] own = blocks.shape(x, y, z);
                return own == null ? FULL : own;
            });
            return shape == FULL ? null : shape;
        }

        /** Whether the smoke gets from the middle of this block to the middle of the one beside it. */
        boolean open(int x, int y, int z, int dx, int dy, int dz) {
            double[][] here = shape(x, y, z);
            double[][] there = shape(x + dx, y + dy, z + dz);
            if (here == null || there == null) return false;
            if (here.length == 0 && there.length == 0) return true;
            int axis = dx != 0 ? 0 : dy != 0 ? 1 : 2;
            boolean up = dx + dy + dz > 0;
            for (int line = 0; line < 4; line++) {
                double u = 0.5 + ((line & 1) == 0 ? ASIDE : -ASIDE);
                double v = 0.5 + ((line & 2) == 0 ? ASIDE : -ASIDE);
                if (!stops(here, axis, u, v, up ? 0.5 : 0.0, up ? 1.0 : 0.5) && !stops(there, axis, u, v, up ? 0.0 : 0.5, up ? 0.5 : 1.0)) return true;
            }
            return false;
        }

        private static boolean stops(double[][] boxes, int axis, double u, double v, double from, double to) {
            int a = axis == 0 ? 1 : 0;
            int b = axis == 2 ? 1 : 2;
            for (double[] box : boxes) {
                if (u > box[a] && u < box[a + 3] && v > box[b] && v < box[b + 3] && box[axis + 3] > from && box[axis] < to) return true;
            }
            return false;
        }

        /** Whether nothing stops the smoke on the straight way to the middle of this block. */
        boolean straight(double fromX, double fromY, double fromZ, int toX, int toY, int toZ) {
            int x = floor(fromX);
            int y = floor(fromY);
            int z = floor(fromZ);
            double wayX = toX + 0.5 - fromX;
            double wayY = toY + 0.5 - fromY;
            double wayZ = toZ + 0.5 - fromZ;
            int stepX = (int) Math.signum(wayX);
            int stepY = (int) Math.signum(wayY);
            int stepZ = (int) Math.signum(wayZ);
            double nextX = border(fromX, x, wayX);
            double nextY = border(fromY, y, wayY);
            double nextZ = border(fromZ, z, wayZ);
            for (int i = 0; i < 64 && (x != toX || y != toY || z != toZ); i++) {
                if (nextX <= nextY && nextX <= nextZ) {
                    if (!open(x, y, z, stepX, 0, 0)) return false;
                    x += stepX;
                    nextX += Math.abs(1.0 / wayX);
                } else if (nextY <= nextZ) {
                    if (!open(x, y, z, 0, stepY, 0)) return false;
                    y += stepY;
                    nextY += Math.abs(1.0 / wayY);
                } else {
                    if (!open(x, y, z, 0, 0, stepZ)) return false;
                    z += stepZ;
                    nextZ += Math.abs(1.0 / wayZ);
                }
            }
            return x == toX && y == toY && z == toZ;
        }

        private static double border(double from, int cell, double way) {
            return way == 0.0 ? Double.POSITIVE_INFINITY : ((way > 0.0 ? cell + 1 : cell) - from) / way;
        }
    }

    // ── Who sees through it ──

    /** Whether a cell is filled now. */
    public interface Filled { boolean is(int number); }

    /** @return how many blocks of the way from a to b go through filled cells */
    public double through(double ax, double ay, double az, double bx, double by, double bz, Filled filled) {
        double dx = bx - ax;
        double dy = by - ay;
        double dz = bz - az;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        // Only the part of the way that lies in the box around the smoke.
        double[] part = {0.0, 1.0};
        if (count() == 0 || length < 1.0e-9 || !clip(part, ax, dx, lowX, lowX + wide) || !clip(part, ay, dy, lowY, lowY + high) || !clip(part, az, dz, lowZ, lowZ + deep)) return 0.0;
        double at = part[0];
        double in = 0.0;
        // A little inside, or a place on the border belongs to the block before.
        int x = Math.clamp(floor(ax + dx * at), lowX, lowX + wide - 1);
        int y = Math.clamp(floor(ay + dy * at), lowY, lowY + high - 1);
        int z = Math.clamp(floor(az + dz * at), lowZ, lowZ + deep - 1);
        for (int i = 0; i < 256 && at < part[1]; i++) {
            double toX = dx == 0.0 ? Double.POSITIVE_INFINITY : ((dx > 0.0 ? x + 1 : x) - ax) / dx;
            double toY = dy == 0.0 ? Double.POSITIVE_INFINITY : ((dy > 0.0 ? y + 1 : y) - ay) / dy;
            double toZ = dz == 0.0 ? Double.POSITIVE_INFINITY : ((dz > 0.0 ? z + 1 : z) - az) / dz;
            double next = Math.min(part[1], Math.min(toX, Math.min(toY, toZ)));
            int number = number(x, y, z);
            if (number >= 0 && next > at && filled.is(number)) in += next - at;
            at = Math.max(at, next);
            if (next == toX) x += dx > 0.0 ? 1 : -1;
            else if (next == toY) y += dy > 0.0 ? 1 : -1;
            else if (next == toZ) z += dz > 0.0 ? 1 : -1;
            else break;
        }
        return in * length;
    }

    private static boolean clip(double[] part, double start, double way, double low, double top) {
        if (Math.abs(way) < 1.0e-12) return start >= low && start <= top;
        double a = (low - start) / way;
        double b = (top - start) / way;
        part[0] = Math.max(part[0], Math.min(a, b));
        part[1] = Math.min(part[1], Math.max(a, b));
        return part[0] < part[1];
    }
}
