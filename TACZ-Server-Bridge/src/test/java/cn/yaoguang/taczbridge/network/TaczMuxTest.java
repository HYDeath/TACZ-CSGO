package cn.yaoguang.taczbridge.network;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaczMuxTest {

    @Test
    void frameRoundTripsChannelAndBody() {
        byte[] body = new byte[] {0, 1, 2, (byte) 0xFF};
        byte[] framed = TaczMux.frame("tacz:s2c_gun_shoot", body);

        TaczMux.Frame opened = TaczMux.open(framed);
        assertEquals("tacz:s2c_gun_shoot", opened.channel());
        assertArrayEquals(body, opened.payload());
        assertEquals(framed.length, TaczMux.framedLength("tacz:s2c_gun_shoot", body.length));
    }

    @Test
    void emptyBodyStillCarriesTheChannel() {
        byte[] framed = TaczMux.frame("tacz:s2c_sync_base_timestamp", new byte[0]);
        TaczMux.Frame opened = TaczMux.open(framed);
        assertEquals("tacz:s2c_sync_base_timestamp", opened.channel());
        assertEquals(0, opened.payload().length);
        assertTrue(framed.length < 64);
    }

    @Test
    void channelLengthIsAMinecraftVarInt() {
        byte[] name = "tacz:s2c_gun_shoot".getBytes(StandardCharsets.UTF_8);
        byte[] framed = TaczMux.frame("tacz:s2c_gun_shoot", new byte[] {9});
        assertEquals(name.length, framed[0] & 0xFF);
        assertEquals(9, framed[framed.length - 1]);
    }
}
