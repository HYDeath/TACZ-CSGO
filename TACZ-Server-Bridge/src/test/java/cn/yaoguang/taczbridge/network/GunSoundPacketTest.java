package cn.yaoguang.taczbridge.network;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

/** The client's SoundWireTest reads the same bytes. */
class GunSoundPacketTest {
    private static final byte[] PLAIN = {7, 3, 'a', ':', 'b', 3, 'a', ':', 'c', 8, 's', 'h', 'o', 'o', 't', '_', '3', 'p', 63, -128, 0, 0, 63, -128, 0, 0, 0, 0, 0, 64};

    @Test
    void whoMadeItAndWhere() {
        byte[] packet = TaczShootHandler.buildGunSoundPacket(7, "a:b", "a:c", "shoot_3p", 1.0f, 1.0f, 64);
        assertArrayEquals(PLAIN, packet);
        byte[] placed = java.util.Arrays.copyOf(PLAIN, PLAIN.length + 12);
        System.arraycopy(new byte[]{0, 0, 0, 24, 0, 0, 4, 0, -1, -1, -1, -8}, 0, placed, PLAIN.length, 12);
        assertArrayEquals(placed, TaczShootHandler.withPlace(packet, 1.5, 64.0, -0.5));
    }
}
