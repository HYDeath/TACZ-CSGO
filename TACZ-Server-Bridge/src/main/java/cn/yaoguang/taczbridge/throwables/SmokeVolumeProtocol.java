package cn.yaoguang.taczbridge.throwables;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.UUID;

/** Stable, versioned wire format for Bridge-authoritative smoke visuals. */
public final class SmokeVolumeProtocol {
    public static final int VERSION = 1;
    public static final int START = 1;
    public static final int SNAPSHOT = 2;
    public static final int REMOVE = 3;
    public static final int VOLUME_BYTES = 16 + 8 * 4 + 4 + 4;

    private SmokeVolumeProtocol() { }

    public static byte[] encode(int operation, UUID id, double x, double y, double z,
                                double radius, int ageTicks, int durationTicks) {
        if (operation < START || operation > REMOVE || id == null) {
            throw new IllegalArgumentException("invalid smoke volume message");
        }
        ByteBuffer buffer = ByteBuffer.allocate(2 + VOLUME_BYTES).order(ByteOrder.BIG_ENDIAN);
        buffer.put((byte) VERSION).put((byte) operation);
        buffer.putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits());
        buffer.putDouble(x).putDouble(y).putDouble(z).putDouble(radius);
        buffer.putInt(Math.max(0, ageTicks)).putInt(Math.max(0, durationTicks));
        return buffer.array();
    }

    public static Decoded decode(byte[] payload) {
        if (payload == null || payload.length != 2 + VOLUME_BYTES) {
            throw new IllegalArgumentException("invalid smoke payload length");
        }
        ByteBuffer buffer = ByteBuffer.wrap(payload).order(ByteOrder.BIG_ENDIAN);
        int version = Byte.toUnsignedInt(buffer.get());
        int operation = Byte.toUnsignedInt(buffer.get());
        UUID id = new UUID(buffer.getLong(), buffer.getLong());
        double x = buffer.getDouble(), y = buffer.getDouble(), z = buffer.getDouble();
        double radius = buffer.getDouble();
        int ageTicks = buffer.getInt(), durationTicks = buffer.getInt();
        if (version != VERSION || operation < START || operation > REMOVE
                || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || !Double.isFinite(radius) || radius < 0.0 || ageTicks < 0 || durationTicks < 0) {
            throw new IllegalArgumentException("invalid smoke payload values");
        }
        return new Decoded(version, operation, id, x, y, z, radius, ageTicks, durationTicks);
    }

    public record Decoded(int version, int operation, UUID id, double x, double y, double z,
                          double radius, int ageTicks, int durationTicks) { }
}
