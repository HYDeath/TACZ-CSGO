package cn.yaoguang.taczbridge.network;

import org.bukkit.Location;

import java.nio.ByteBuffer;

/** Where a player looked when a shot or a grenade left, in the game's own angles. */
record ShotAim(float yaw, float pitch) {
    /** @return null when the message is not a direction */
    static ShotAim read(byte[] message) {
        if (message == null || message.length != 8) return null;
        ByteBuffer buf = ByteBuffer.wrap(message);
        float yaw = buf.getFloat();
        float pitch = buf.getFloat();
        return Float.isFinite(yaw) && Float.isFinite(pitch) ? new ShotAim(yaw, pitch) : null;
    }

    void turn(Location eye) {
        eye.setYaw(yaw % 360.0f);
        eye.setPitch(Math.clamp(pitch, -90.0f, 90.0f));
    }
}
