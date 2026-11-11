package cn.yaoguang.taczbridge.throwables;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Bridge → Fabric flash. Payload: version u8, hold/fade/alpha/deafen f32. */
public final class Cs2FlashProtocol {
    public static final int VERSION = 3;
    public static final int BYTES = 1 + 4 * 4;

    private Cs2FlashProtocol() {}

    public static byte[] encode(Cs2Flashbang.Result result) {
        if (result == null || !result.active()) {
            throw new IllegalArgumentException("invalid flash result");
        }
        ByteBuffer buffer = ByteBuffer.allocate(BYTES).order(ByteOrder.BIG_ENDIAN);
        buffer.put((byte) VERSION)
                .putFloat(result.holdSeconds())
                .putFloat(result.fadeSeconds())
                .putFloat(result.maxAlpha())
                .putFloat(result.deafenSeconds());
        return buffer.array();
    }

    public static Cs2Flashbang.Result decode(byte[] payload) {
        if (payload == null || payload.length != BYTES) {
            throw new IllegalArgumentException("invalid flash payload length");
        }
        ByteBuffer buffer = ByteBuffer.wrap(payload).order(ByteOrder.BIG_ENDIAN);
        int version = Byte.toUnsignedInt(buffer.get());
        float hold = buffer.getFloat();
        float fade = buffer.getFloat();
        float alpha = buffer.getFloat();
        float deafen = buffer.getFloat();
        Cs2Flashbang.Result result = new Cs2Flashbang.Result(hold, fade, alpha, deafen);
        if (version != VERSION || !Float.isFinite(hold) || !Float.isFinite(fade) || !Float.isFinite(alpha)
                || !Float.isFinite(deafen)
                || hold < 0.0f || fade < 0.0f || alpha < 0.0f || alpha > 1.0f + 1.0e-3f
                || deafen < 0.0f || deafen > Cs2Flashbang.DEAF_MAX_SECONDS + 0.05f
                || hold > Cs2Flashbang.HOLD_MAX_SECONDS + 0.05f
                || fade > Cs2Flashbang.FADE_MAX_SECONDS + 0.05f
                || !result.active()) {
            throw new IllegalArgumentException("invalid flash payload values");
        }
        return result;
    }
}
