package cn.yaoguang.taczbridge.network;

import java.nio.ByteBuffer;

/** What a hit in a match sounds like for the victim and those around, and for the victim the side it came from. */
final class HitNews {
    /** Ours, as in {@link HandSound}. */
    static final int CARRIES = 24;

    private HitNews() {}

    static String sound(boolean head, boolean helmet, boolean vest) {
        return head ? helmet ? "hit_helmet" : "hit_head" : vest ? "hit_vest" : "hit_body";
    }

    /** The direction as a part of a full turn, as the game counts it, and the damage: not the place of who shot. */
    static byte[] from(double dx, double dz, double damage) {
        double turn = Math.atan2(-dx, dz) / (2.0 * Math.PI);
        return ByteBuffer.allocate(3).putShort((short) Math.round(turn * 65_536.0)).put((byte) Math.clamp(Math.round(damage), 0, 255)).array();
    }
}
