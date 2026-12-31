package cn.yaoguang.taczbridge.objective;

import java.util.Arrays;

/**
 * How far the shockwave of a C4 has to travel to each block: along open paths only, never
 * through a wall. Built once off the main threads, then only read.
 *
 * <p>The spread runs over whole blocks. {@link #distanceTo} then pulls the path it found
 * tight like a string, so that a player in plain sight is as far away as he really is.
 */
public final class BlastField {
    /** Which faces of a block the wave cannot cross; {@link #CLOSED} for a full block. */
    @FunctionalInterface
    public interface Blocks {
        int blockedFaces(int x, int y, int z);
    }

    public static final int WEST = 1;
    public static final int EAST = 2;
    public static final int DOWN = 4;
    public static final int UP = 8;
    public static final int NORTH = 16;
    public static final int SOUTH = 32;
    public static final int CLOSED = 63;

    /** A step along one, two or three axes, in tenths of a block. */
    private static final int[] STEP = {0, 10, 14, 17};
    /** Steps over whole blocks make a path at most this much longer than it is. */
    private static final double DETOUR = 1.13;
    private static final int UNREACHED = Integer.MAX_VALUE;

    private final int minX;
    private final int minY;
    private final int minZ;
    private final int sizeX;
    private final int sizeY;
    private final int sizeZ;
    private final double originX;
    private final double originY;
    private final double originZ;
    private final double reach;
    private final byte[] faces;
    private final int[] distance;
    private final int[] parent;
    private int visited;

    private BlastField(double originX, double originY, double originZ, double reach, int halfHeight) {
        int side = (int) Math.ceil(reach);
        this.originX = originX;
        this.originY = originY;
        this.originZ = originZ;
        this.reach = reach;
        this.minX = floor(originX) - side;
        this.minY = floor(originY) - Math.min(side, halfHeight);
        this.minZ = floor(originZ) - side;
        this.sizeX = 2 * side + 1;
        this.sizeY = 2 * Math.min(side, halfHeight) + 1;
        this.sizeZ = 2 * side + 1;
        int cells = Math.multiplyExact(Math.multiplyExact(sizeX, sizeY), sizeZ);
        this.faces = new byte[cells];
        this.distance = new int[cells];
        this.parent = new int[cells];
        Arrays.fill(faces, (byte) -1);
        Arrays.fill(distance, UNREACHED);
    }

    /**
     * @param reach      longest path that still hurts, in blocks
     * @param halfHeight how far up and down the wave is followed at most
     * @param maxVisited hard limit on the blocks that are looked at; what lies beyond stays unhurt
     */
    public static BlastField spread(double originX, double originY, double originZ, double reach, int halfHeight,
                                    int maxVisited, Blocks blocks) {
        double[] start = beside((x, y, z) -> (blocks.blockedFaces(x, y, z) & CLOSED) == CLOSED, originX, originY, originZ);
        BlastField field = new BlastField(start[0], start[1], start[2], reach, halfHeight);
        field.run(blocks, maxVisited);
        return field;
    }

    @FunctionalInterface
    private interface Closed {
        boolean at(int x, int y, int z);
    }

    /**
     * Panes and walls close their whole block here but are thin in the game: whoever leans against
     * one has his middle inside that block. He counts as standing next to it, on the side he is on.
     */
    private static double[] beside(Closed closed, double x, double y, double z) {
        double[] point = {x, y, z};
        if (!closed.at(floor(x), floor(y), floor(z))) return point;
        double toX = x - floor(x) - 0.5;
        double toZ = z - floor(z) - 0.5;
        boolean xFirst = Math.abs(toX) >= Math.abs(toZ);
        for (int i = 0; i < 2; i++) {
            boolean alongX = (i == 0) == xFirst;
            double to = alongX ? toX : toZ;
            double moved = to < 0 ? floor(alongX ? x : z) - 0.01 : floor(alongX ? x : z) + 1.01;
            double nextX = alongX ? moved : x;
            double nextZ = alongX ? z : moved;
            if (!closed.at(floor(nextX), floor(y), floor(nextZ))) return new double[]{nextX, y, nextZ};
        }
        return point;
    }

    /** Blocks the wave has reached. */
    public int visited() { return visited; }

    private void run(Blocks blocks, int maxVisited) {
        int start = index(floor(originX), floor(originY), floor(originZ));
        int limit = (int) Math.ceil(reach * DETOUR * 10.0);
        // Distances are small whole numbers: one bucket per distance instead of a heap.
        int[][] buckets = new int[limit + STEP[3] + 1][];
        int[] counts = new int[buckets.length];
        distance[start] = 0;
        parent[start] = start;
        push(buckets, counts, 0, start);
        for (int now = 0; now <= limit; now++) {
            for (int i = 0; i < counts[now]; i++) {
                int cell = buckets[now][i];
                if (distance[cell] != now) continue; // a shorter way was found meanwhile
                if (visited >= maxVisited) return;
                visited++;
                step(blocks, buckets, counts, cell, now);
            }
            buckets[now] = null;
        }
    }

    private void step(Blocks blocks, int[][] buckets, int[] counts, int cell, int now) {
        int x = minX + cell % sizeX;
        int z = minZ + cell / sizeX % sizeZ;
        int y = minY + cell / (sizeX * sizeZ);
        for (int dy = -1; dy <= 1; dy++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int axes = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
                    if (axes == 0 || !inside(x + dx, y + dy, z + dz)) continue;
                    int next = index(x + dx, y + dy, z + dz);
                    int way = now + STEP[axes];
                    if (way >= distance[next] || way >= buckets.length) continue;
                    if (axes == 1 ? !crosses(blocks, x, y, z, dx, dy, dz) : !allOpen(blocks, x, y, z, dx, dy, dz)) continue;
                    distance[next] = way;
                    parent[next] = cell;
                    push(buckets, counts, way, next);
                }
            }
        }
    }

    private static void push(int[][] buckets, int[] counts, int at, int cell) {
        if (buckets[at] == null) buckets[at] = new int[16];
        else if (counts[at] == buckets[at].length) buckets[at] = Arrays.copyOf(buckets[at], counts[at] * 2);
        buckets[at][counts[at]++] = cell;
    }

    /** From a block into the one next to it, through the face between them. */
    private boolean crosses(Blocks blocks, int x, int y, int z, int dx, int dy, int dz) {
        int out = dx < 0 ? WEST : dx > 0 ? EAST : dy < 0 ? DOWN : dy > 0 ? UP : dz < 0 ? NORTH : SOUTH;
        int in = dx < 0 ? EAST : dx > 0 ? WEST : dy < 0 ? UP : dy > 0 ? DOWN : dz < 0 ? SOUTH : NORTH;
        return (faces(blocks, x, y, z) & out) == 0 && (faces(blocks, x + dx, y + dy, z + dz) & in) == 0;
    }

    /** A slanted step must not slip through the edge between two walls. */
    private boolean allOpen(Blocks blocks, int x, int y, int z, int dx, int dy, int dz) {
        for (int iy = 0; iy <= Math.abs(dy); iy++) {
            for (int iz = 0; iz <= Math.abs(dz); iz++) {
                for (int ix = 0; ix <= Math.abs(dx); ix++) {
                    if (faces(blocks, x + ix * dx, y + iy * dy, z + iz * dz) != 0) return false;
                }
            }
        }
        return true;
    }

    private int faces(Blocks blocks, int x, int y, int z) {
        int cell = index(x, y, z);
        if (faces[cell] < 0) {
            if (blocks == null) return CLOSED; // finished: several threads may be reading now
            faces[cell] = (byte) (blocks.blockedFaces(x, y, z) & CLOSED);
        }
        return faces[cell];
    }

    /** Length of the shortest open path to this point; infinite when there is none within reach. */
    public double distanceTo(double x, double y, double z) {
        // A block that nobody has asked about lies behind something closed. It is no wall itself: whoever stands
        // there must not be moved out of it, through the door next to him.
        double[] point = beside((cx, cy, cz) -> !inside(cx, cy, cz) || faces[index(cx, cy, cz)] == CLOSED, x, y, z);
        return pathTo(point[0], point[1], point[2]);
    }

    private double pathTo(double x, double y, double z) {
        int bx = floor(x);
        int by = floor(y);
        int bz = floor(z);
        if (!inside(bx, by, bz) || distance[index(bx, by, bz)] == UNREACHED) return Double.POSITIVE_INFINITY;
        double length = 0.0;
        double fromX = x;
        double fromY = y;
        double fromZ = z;
        int at = index(bx, by, bz);
        // Back along the way it came, always to the farthest block that is in plain sight.
        while (true) {
            if (sees(fromX, fromY, fromZ, originX, originY, originZ)) {
                length += length(fromX - originX, fromY - originY, fromZ - originZ);
                return length;
            }
            int next = parent[at];
            int candidate = next;
            while (candidate != parent[candidate]) {
                candidate = parent[candidate];
                if (!sees(fromX, fromY, fromZ, midX(candidate), midY(candidate), midZ(candidate))) break;
                next = candidate;
            }
            length += length(fromX - midX(next), fromY - midY(next), fromZ - midZ(next));
            if (next == parent[next]) {
                return length + length(midX(next) - originX, midY(next) - originY, midZ(next) - originZ);
            }
            fromX = midX(next);
            fromY = midY(next);
            fromZ = midZ(next);
            at = next;
        }
    }

    /** Straight line through open blocks only. */
    private boolean sees(double fromX, double fromY, double fromZ, double toX, double toY, double toZ) {
        double dx = toX - fromX;
        double dy = toY - fromY;
        double dz = toZ - fromZ;
        int x = floor(fromX);
        int y = floor(fromY);
        int z = floor(fromZ);
        int endX = floor(toX);
        int endY = floor(toY);
        int endZ = floor(toZ);
        int stepX = (int) Math.signum(dx);
        int stepY = (int) Math.signum(dy);
        int stepZ = (int) Math.signum(dz);
        double nextX = stepX == 0 ? Double.POSITIVE_INFINITY : ((stepX > 0 ? x + 1 - fromX : x - fromX) / dx);
        double nextY = stepY == 0 ? Double.POSITIVE_INFINITY : ((stepY > 0 ? y + 1 - fromY : y - fromY) / dy);
        double nextZ = stepZ == 0 ? Double.POSITIVE_INFINITY : ((stepZ > 0 ? z + 1 - fromZ : z - fromZ) / dz);
        int guard = Math.abs(endX - x) + Math.abs(endY - y) + Math.abs(endZ - z);
        while (guard-- > 0) {
            int mx = 0;
            int my = 0;
            int mz = 0;
            if (nextX <= nextY && nextX <= nextZ) {
                mx = stepX;
                nextX += stepX / dx;
            } else if (nextY <= nextZ) {
                my = stepY;
                nextY += stepY / dy;
            } else {
                mz = stepZ;
                nextZ += stepZ / dz;
            }
            if (!inside(x + mx, y + my, z + mz) || !crosses(null, x, y, z, mx, my, mz)) return false;
            x += mx;
            y += my;
            z += mz;
        }
        return true;
    }

    private boolean inside(int x, int y, int z) {
        return x >= minX && y >= minY && z >= minZ && x < minX + sizeX && y < minY + sizeY && z < minZ + sizeZ;
    }

    private int index(int x, int y, int z) {
        return ((y - minY) * sizeZ + (z - minZ)) * sizeX + (x - minX);
    }

    private double midX(int cell) { return minX + cell % sizeX + 0.5; }

    private double midY(int cell) { return minY + cell / (sizeX * sizeZ) + 0.5; }

    private double midZ(int cell) { return minZ + cell / sizeX % sizeZ + 0.5; }

    private static double length(double x, double y, double z) { return Math.sqrt(x * x + y * y + z * z); }

    private static int floor(double value) { return (int) Math.floor(value); }
}
