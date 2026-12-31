package cn.yaoguang.taczbridge.throwables;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import java.util.UUID;

/** The cells of a smoke on the wire: the whole of it once for everybody, then only what happens to it. */
final class SmokeCellsProtocol {
    private static final int PROTOCOL = 1;
    static final int WHOLE = 0;
    static final int APART = 1;
    static final int GONE = 2;

    private SmokeCellsProtocol() {}

    /**
     * @param side  0 for nobody's, 1 for T, 2 for CT
     * @param blast where it was driven apart, null if never
     */
    static byte[] whole(UUID id, int side, int age, int duration, SmokeCells cells, int apart, int back, double[] blast) {
        ByteBuf out = message(WHOLE, id);
        out.writeByte(side);
        out.writeInt(age);
        out.writeInt(duration);
        for (double value : new double[]{cells.x, cells.y, cells.z}) out.writeDouble(value);
        apart(out, blast == null ? -1 : apart, back, blast == null ? new double[3] : blast);
        int[] low = {cells.cellX(0), cells.cellY(0), cells.cellZ(0)};
        for (int i = 0; i < cells.count(); i++) {
            low[0] = Math.min(low[0], cells.cellX(i));
            low[1] = Math.min(low[1], cells.cellY(i));
            low[2] = Math.min(low[2], cells.cellZ(i));
        }
        for (int value : low) out.writeInt(value);
        out.writeShort(cells.count());
        for (int i = 0; i < cells.count(); i++) {
            out.writeByte(cells.cellX(i) - low[0]);
            out.writeByte(cells.cellY(i) - low[1]);
            out.writeByte(cells.cellZ(i) - low[2]);
        }
        return bytes(out);
    }

    /** What becomes of it, and how old it is now. {@code blast} as in {@link #whole}. */
    static byte[] apart(UUID id, int age, int apart, int back, double[] blast) {
        ByteBuf out = message(APART, id);
        out.writeInt(age);
        apart(out, blast == null ? -1 : apart, back, blast == null ? new double[3] : blast);
        return bytes(out);
    }

    static byte[] gone(UUID id) { return bytes(message(GONE, id)); }

    private static void apart(ByteBuf out, int apart, int back, double[] blast) {
        out.writeInt(apart);
        out.writeInt(back);
        for (double value : blast) out.writeDouble(value);
    }

    private static ByteBuf message(int kind, UUID id) {
        ByteBuf out = Unpooled.buffer();
        out.writeByte(PROTOCOL);
        out.writeByte(kind);
        out.writeLong(id.getMostSignificantBits());
        out.writeLong(id.getLeastSignificantBits());
        return out;
    }

    private static byte[] bytes(ByteBuf out) {
        byte[] bytes = new byte[out.readableBytes()];
        out.readBytes(bytes);
        return bytes;
    }
}
