package cn.yaoguang.taczbridge.network;

import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ShotAimTest {
    private static byte[] message(float yaw, float pitch) {
        return ByteBuffer.allocate(8).putFloat(yaw).putFloat(pitch).array();
    }

    @Test
    void theShotGoesWhereThePlayerLooked() {
        Location eye = new Location(null, 1, 2, 3, 10.0f, 20.0f);
        ShotAim.read(message(-450.0f, -12.5f)).turn(eye);
        assertEquals(-90.0f, eye.getYaw(), 1.0e-4f);
        assertEquals(-12.5f, eye.getPitch(), 1.0e-4f);
        assertEquals(1.0, eye.getDirection().getX() / Math.cos(Math.toRadians(12.5)), 1.0e-4);
    }

    @Test
    void nobodyLooksFurtherThanStraightUp() {
        Location eye = new Location(null, 0, 0, 0);
        ShotAim.read(message(0.0f, -400.0f)).turn(eye);
        assertEquals(-90.0f, eye.getPitch());
    }

    @Test
    void brokenMessagesAreIgnored() {
        assertNull(ShotAim.read(new byte[7]));
        assertNull(ShotAim.read(new byte[12]));
        assertNull(ShotAim.read(message(Float.NaN, 0.0f)));
        assertNull(ShotAim.read(message(0.0f, Float.POSITIVE_INFINITY)));
    }
}
