package cn.yaoguang.taczbridge.radar;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.zip.CRC32;

/**
 * The floor plan of an arena for the radar: for every column of blocks how high the floor is that somebody can
 * walk on. Where floors lie over each other there is one plan for each of them.
 */
public final class RadarPlan {
    /** @param radius how far from its middle the C4 can be planted */
    public record Site(String name, float x, float y, float z, float radius) {}

    /**
     * Whoever stands from {@code low} on and below {@code high} sees this plan.
     *
     * @param base  the height that the code {@link #FLOOR} stands for
     * @param cells row by row along x: {@link #NOTHING}, {@link #COVER}, or how much higher than the base the floor is
     */
    public record Layer(int low, int high, int base, byte[] cells) {}

    public static final int NOTHING = 0;
    /** Something that stands on the floor and that nobody gets onto. */
    public static final int COVER = 1;
    public static final int FLOOR = 2;

    private static final int PROTOCOL = 1;
    /** How far one jumps over a gap, in blocks from edge to edge. */
    private static final int GAP = 2;
    /** Larger ones are walls or buildings and stay dark. */
    private static final int MOST_COVER = 12;
    private static final int MOST_LAYERS = 4;
    /** So far above the highest block somebody may stand. */
    private static final int ABOVE = 2;
    /** Fewer columns with a floor over a floor than this are a bridge and get no plan of their own. */
    private static final int LEAST_OVER = 24;
    private static final float LEAST_SHARE = 0.015f;

    public final int x;
    public final int z;
    public final int wide;
    public final int deep;
    public final List<Layer> layers;
    public final List<Site> sites;

    public RadarPlan(int x, int z, int wide, int deep, List<Layer> layers, List<Site> sites) {
        this.x = x;
        this.z = z;
        this.wide = wide;
        this.deep = deep;
        this.layers = List.copyOf(layers);
        this.sites = List.copyOf(sites);
    }

    // ── Where somebody can walk ──

    /** @param spawns x, y and z of where the players start; from there everything is reached on foot */
    public static RadarPlan of(RadarGround ground, List<double[]> spawns, List<Site> sites) {
        BitSet floors = walk(ground, spawns);
        int columns = ground.wide * ground.deep;
        int bottom = ground.lowest();
        int layersHigh = ground.used() == 0 ? 0 : ground.used() + ABOVE;
        int[][] heights = new int[columns][];
        int[] found = new int[64];
        int used = 0;
        for (int column = 0; column < columns; column++) {
            int count = 0;
            for (int h = 0; h < layersHigh && count < found.length; h++) if (floors.get(h * columns + column)) found[count++] = bottom + h;
            if (count == 0) continue;
            heights[column] = Arrays.copyOf(found, count);
            used++;
        }
        int[] cuts = cuts(heights, Math.max(LEAST_OVER, Math.round(LEAST_SHARE * used)));
        List<Layer> layers = new ArrayList<>();
        for (int i = 0; i <= cuts.length; i++) {
            Layer layer = layer(ground, heights, i == 0 ? Short.MIN_VALUE : cuts[i - 1], i == cuts.length ? Short.MAX_VALUE : cuts[i]);
            if (layer != null) layers.add(layer);
        }
        return new RadarPlan(ground.x, ground.z, ground.wide, ground.deep, layers, sites);
    }

    /** The feet are always on or in a block, so everything between the lowest and just above the highest one is enough. */
    private static int index(RadarGround g, int x, int y, int z) { return ((y - g.lowest()) * g.deep + z - g.z) * g.wide + x - g.x; }

    private static boolean room(RadarGround g, int x, int y, int z) { return !g.solid(x, y, z) && !g.solid(x, y + 1, z); }

    /** Every place for the feet that can be reached from the spawns: walking, jumping, falling, climbing and swimming. */
    static BitSet walk(RadarGround g, List<double[]> spawns) {
        BitSet seen = new BitSet();
        BitSet floors = new BitSet();
        ArrayDeque<int[]> open = new ArrayDeque<>();
        for (double[] spawn : spawns) {
            int x = (int) Math.floor(spawn[0]);
            int z = (int) Math.floor(spawn[2]);
            // Somebody who stands on a slab stands inside its block.
            for (int up = 0; up <= 2; up++) {
                int y = (int) Math.floor(spawn[1] + 1.0e-3) + up;
                if (g.inside(x, y, z) && room(g, x, y, z)) {
                    fall(g, x, y, z, seen, open);
                    break;
                }
            }
        }
        int[][] ways = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!open.isEmpty()) {
            int[] at = open.poll();
            int x = at[0];
            int y = at[1];
            int z = at[2];
            // Of water only the surface counts, of a ladder only its end.
            if (g.climb(x, y, z) ? !g.climb(x, y + 1, z) : g.solid(x, y - 1, z)) floors.set(index(g, x, y, z));
            boolean above = !g.solid(x, y + 2, z);
            if (g.climb(x, y, z) && above) reach(g, x, y + 1, z, seen, open);
            for (int[] way : ways) {
                int nx = x + way[0];
                int nz = z + way[1];
                if (room(g, nx, y, nz)) {
                    boolean edge = !g.solid(nx, y - 1, nz);
                    fall(g, nx, y, nz, seen, open);
                    // Over a gap one jumps to the same height, or one block higher or lower.
                    for (int far = 2; edge && above && far <= GAP + 1; far++) {
                        int fx = x + far * way[0];
                        int fz = z + far * way[1];
                        if (!room(g, fx, y + 1, fz) || g.solid(nx, y + 2, nz)) break;
                        if (g.solid(fx, y, fz)) reach(g, fx, y + 1, fz, seen, open);
                        else if (g.solid(fx, y - 1, fz)) reach(g, fx, y, fz, seen, open);
                    }
                } else if (above && room(g, nx, y + 1, nz)) {
                    reach(g, nx, y + 1, nz, seen, open);
                }
            }
        }
        return floors;
    }

    private static void fall(RadarGround g, int x, int y, int z, BitSet seen, ArrayDeque<int[]> open) {
        while (g.inside(x, y, z) && !g.solid(x, y - 1, z) && !g.climb(x, y, z)) y--;
        // Out of the area: a hole nobody comes out of.
        if (g.inside(x, y, z) && g.inside(x, y - 1, z)) reach(g, x, y, z, seen, open);
    }

    private static void reach(RadarGround g, int x, int y, int z, BitSet seen, ArrayDeque<int[]> open) {
        if (!g.inside(x, y, z)) return;
        int at = index(g, x, y, z);
        if (seen.get(at)) return;
        seen.set(at);
        open.add(new int[]{x, y, z});
    }

    // ── One plan for each floor ──

    /** The heights that part the most columns with a floor over a floor, lowest first. */
    static int[] cuts(int[][] heights, int least) {
        List<int[]> pairs = new ArrayList<>();
        int low = Integer.MAX_VALUE;
        int high = Integer.MIN_VALUE;
        for (int[] column : heights) {
            if (column == null) continue;
            low = Math.min(low, column[0]);
            high = Math.max(high, column[column.length - 1]);
            for (int i = 1; i < column.length; i++) pairs.add(new int[]{column[i - 1], column[i]});
        }
        int[] cuts = new int[0];
        while (cuts.length < MOST_LAYERS - 1 && pairs.size() >= least) {
            // A cut at y puts a floor at y above it and one at y - 1 below.
            int[] votes = new int[high - low + 2];
            for (int[] pair : pairs) for (int cut = pair[0] + 1; cut <= pair[1]; cut++) votes[cut - low]++;
            int best = 0;
            for (int i = 1; i < votes.length; i++) if (votes[i] > votes[best]) best = i;
            if (votes[best] < least) break;
            // Of equal ones the highest: on the stairs one still sees the floor one comes from.
            int last = best;
            while (last + 1 < votes.length && votes[last + 1] == votes[best]) last++;
            int cut = low + last;
            cuts = Arrays.copyOf(cuts, cuts.length + 1);
            cuts[cuts.length - 1] = cut;
            pairs.removeIf(pair -> pair[0] < cut && pair[1] >= cut);
        }
        Arrays.sort(cuts);
        return cuts;
    }

    private static Layer layer(RadarGround g, int[][] heights, int low, int high) {
        int[] top = new int[heights.length];
        int least = Integer.MAX_VALUE;
        for (int i = 0; i < heights.length; i++) {
            top[i] = Integer.MIN_VALUE;
            if (heights[i] == null) continue;
            for (int y : heights[i]) if (y >= low && y < high) top[i] = y;
            if (top[i] != Integer.MIN_VALUE) least = Math.min(least, top[i]);
        }
        if (least == Integer.MAX_VALUE) return null;
        byte[] cells = new byte[heights.length];
        for (int i = 0; i < cells.length; i++) {
            if (top[i] != Integer.MIN_VALUE) cells[i] = (byte) Math.min(255, FLOOR + top[i] - least);
        }
        cover(cells, heights, g.wide, g.deep);
        return new Layer(low, high, least, cells);
    }

    /** Small spots without a floor in the middle of one are boxes and pillars. */
    private static void cover(byte[] cells, int[][] heights, int wide, int deep) {
        BitSet seen = new BitSet();
        int[] queue = new int[cells.length];
        for (int start = 0; start < cells.length; start++) {
            if (heights[start] != null || seen.get(start)) continue;
            int count = 0;
            boolean border = false;
            boolean beside = false;
            seen.set(start);
            queue[count++] = start;
            for (int i = 0; i < count; i++) {
                int x = queue[i] % wide;
                int z = queue[i] / wide;
                if (x == 0 || z == 0 || x == wide - 1 || z == deep - 1) {
                    border = true;
                    continue;
                }
                for (int next : new int[]{queue[i] - 1, queue[i] + 1, queue[i] - wide, queue[i] + wide}) {
                    if (heights[next] != null) {
                        beside |= (cells[next] & 255) >= FLOOR;
                    } else if (!seen.get(next)) {
                        seen.set(next);
                        queue[count++] = next;
                    }
                }
            }
            if (border || !beside || count > MOST_COVER) continue;
            for (int i = 0; i < count; i++) cells[queue[i]] = COVER;
        }
    }

    // ── On the wire and in the file ──

    public byte[] encode() {
        ByteBuf out = Unpooled.buffer(32 + layers.size() * wide * deep);
        out.writeByte(PROTOCOL);
        out.writeInt(x);
        out.writeInt(z);
        out.writeShort(wide);
        out.writeShort(deep);
        out.writeByte(layers.size());
        for (Layer layer : layers) {
            out.writeShort(layer.low());
            out.writeShort(layer.high());
            out.writeShort(layer.base());
            out.writeBytes(layer.cells());
        }
        out.writeByte(sites.size());
        for (Site site : sites) {
            byte[] name = site.name().getBytes(StandardCharsets.UTF_8);
            out.writeByte(name.length);
            out.writeBytes(name);
            for (float value : new float[]{site.x(), site.y(), site.z(), site.radius()}) out.writeFloat(value);
        }
        byte[] bytes = new byte[out.readableBytes()];
        out.readBytes(bytes);
        return bytes;
    }

    public static RadarPlan decode(byte[] bytes) {
        ByteBuf in = Unpooled.wrappedBuffer(bytes);
        if (in.readByte() != PROTOCOL) throw new IllegalArgumentException("another version");
        int x = in.readInt();
        int z = in.readInt();
        int wide = in.readUnsignedShort();
        int deep = in.readUnsignedShort();
        List<Layer> layers = new ArrayList<>();
        for (int left = in.readUnsignedByte(); left > 0; left--) {
            int low = in.readShort();
            int high = in.readShort();
            int base = in.readShort();
            byte[] cells = new byte[wide * deep];
            in.readBytes(cells);
            layers.add(new Layer(low, high, base, cells));
        }
        List<Site> sites = new ArrayList<>();
        for (int left = in.readUnsignedByte(); left > 0; left--) {
            byte[] name = new byte[in.readUnsignedByte()];
            in.readBytes(name);
            sites.add(new Site(new String(name, StandardCharsets.UTF_8), in.readFloat(), in.readFloat(), in.readFloat(), in.readFloat()));
        }
        return new RadarPlan(x, z, wide, deep, layers, sites);
    }

    /** Another one for every other content; never 0, which stands for no plan. */
    public static int version(byte[] encoded) {
        CRC32 crc = new CRC32();
        crc.update(encoded);
        int value = (int) crc.getValue();
        return value == 0 ? 1 : value;
    }
}
