package cn.yaoguang.taczbridge.crafting;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Why nothing was made, for the screen of the table. Body of {@code tacz:s2c_craft_refused}: VarInt session id,
 * VarInt length in bytes, then that many bytes of UTF-8.
 */
public final class CraftRefusal {
    public static final int MAX_TEXT_BYTES = 256;
    private static final String CUT = "…";

    private CraftRefusal() {}

    public static byte[] encode(int sessionId, String text) {
        byte[] bytes = cut(text).getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream(bytes.length + 7);
        writeVarInt(out, sessionId);
        writeVarInt(out, bytes.length);
        out.writeBytes(bytes);
        return out.toByteArray();
    }

    /** At most {@link #MAX_TEXT_BYTES}, never in the middle of a character. */
    static String cut(String text) {
        if (text.getBytes(StandardCharsets.UTF_8).length <= MAX_TEXT_BYTES) return text;
        int left = MAX_TEXT_BYTES - CUT.getBytes(StandardCharsets.UTF_8).length;
        int end = 0;
        while (end < text.length()) {
            int point = text.codePointAt(end);
            left -= point < 0x80 ? 1 : point < 0x800 ? 2 : point < 0x10000 ? 3 : 4;
            if (left < 0) break;
            end += Character.charCount(point);
        }
        return text.substring(0, end) + CUT;
    }

    private static void writeVarInt(ByteArrayOutputStream out, int value) {
        while ((value & ~0x7F) != 0) {
            out.write((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        out.write(value);
    }
}
