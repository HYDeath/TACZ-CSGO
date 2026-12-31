package cn.yaoguang.taczbridge.radar;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.BitSet;

/**
 * The blocks of an arena as far as the radar needs them: what somebody stands on or bumps into, what nobody
 * sees through, and where one climbs or swims. It is read once, after that no thread has to ask the world.
 * An area may go from the bottom of the world to its top: only where there are blocks something is kept.
 */
public final class RadarGround {
    /** More than this between the lowest and the highest block is no arena; the radar works without a picture then. */
    public static final long MOST_BLOCKS = 100_000_000L;
    /** A client takes no larger plan, and no graphics card a longer picture. */
    public static final int MOST_COLUMNS = 4_000_000;
    public static final int MOST_SIDE = 4_000;
    public static final int SOLID = 1;
    public static final int DARK = 2;
    public static final int CLIMB = 4;
    private static final int SLICE = 16;

    /** The lowest block of the area, and how many there are in each direction. */
    public final int x;
    public final int y;
    public final int z;
    public final int wide;
    public final int high;
    public final int deep;
    /** For each kind one set for every 16 layers, null while they are empty. */
    private final BitSet[][] kinds;
    private int lowest = Integer.MAX_VALUE;
    private int highest = Integer.MIN_VALUE;

    public RadarGround(int x, int y, int z, int wide, int high, int deep) {
        if (wide <= 0 || high <= 0 || deep <= 0 || !fits(wide, deep)) throw new IllegalArgumentException("no arena");
        this.x = x;
        this.y = y;
        this.z = z;
        this.wide = wide;
        this.high = high;
        this.deep = deep;
        kinds = new BitSet[3][(high + SLICE - 1) / SLICE];
    }

    public static boolean fits(int wide, int deep) { return wide <= MOST_SIDE && deep <= MOST_SIDE && (long) wide * deep <= MOST_COLUMNS; }

    public boolean inside(int bx, int by, int bz) {
        return bx >= x && by >= y && bz >= z && bx < x + wide && by < y + high && bz < z + deep;
    }

    private int at(int bx, int by, int bz) { return (((by - y) % SLICE) * deep + bz - z) * wide + bx - x; }

    private boolean is(int kind, int bx, int by, int bz) {
        BitSet slice = kinds[kind][(by - y) / SLICE];
        return slice != null && slice.get(at(bx, by, bz));
    }

    /** Not for two threads at once. */
    public void set(int bx, int by, int bz, int kind) {
        if (!inside(bx, by, bz)) return;
        int slice = (by - y) / SLICE;
        for (int i = 0; i < kinds.length; i++) {
            boolean on = (kind >> i & 1) != 0;
            if (kinds[i][slice] == null) {
                if (!on) continue;
                kinds[i][slice] = new BitSet();
            }
            kinds[i][slice].set(at(bx, by, bz), on);
        }
        if (kind == 0) return;
        lowest = Math.min(lowest, by);
        highest = Math.max(highest, by);
    }

    /** The layers from the lowest block to the highest one, 0 while there is none. */
    public int used() { return highest < lowest ? 0 : highest - lowest + 1; }

    /** The height of the lowest block; only when there is one. */
    public int lowest() { return lowest; }

    public int highest() { return highest; }

    /** Beyond the area there is a wall: nobody gets there. */
    public boolean solid(int bx, int by, int bz) { return !inside(bx, by, bz) || is(0, bx, by, bz); }

    public boolean climb(int bx, int by, int bz) { return inside(bx, by, bz) && is(2, bx, by, bz); }

    /** Whether nobody sees through this block; beyond the area nothing is known, so nothing is seen. */
    public boolean dark(int bx, int by, int bz) { return !inside(bx, by, bz) || is(1, bx, by, bz); }

    void write(DataOutputStream out) throws IOException {
        for (int value : new int[]{x, y, z, wide, high, deep, lowest, highest}) out.writeInt(value);
        for (BitSet[] slices : kinds) {
            for (BitSet slice : slices) {
                byte[] bytes = slice == null ? new byte[0] : slice.toByteArray();
                out.writeInt(bytes.length);
                out.write(bytes);
            }
        }
    }

    static RadarGround read(DataInputStream in) throws IOException {
        RadarGround ground = new RadarGround(in.readInt(), in.readInt(), in.readInt(), in.readInt(), in.readInt(), in.readInt());
        ground.lowest = in.readInt();
        ground.highest = in.readInt();
        for (BitSet[] slices : ground.kinds) {
            for (int i = 0; i < slices.length; i++) {
                int length = in.readInt();
                if (length > 0) slices[i] = BitSet.valueOf(in.readNBytes(length));
            }
        }
        return ground;
    }
}
