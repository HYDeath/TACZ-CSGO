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

    /** The set of a joining player grows on another thread; whoever reads it then must not be thrown out. */
    @Test
    void channelsAreReadWhileTheyGrow() throws Exception {
        for (RuntimeException failure : new RuntimeException[]{new NullPointerException(),
                new ArrayIndexOutOfBoundsException(), new java.util.ConcurrentModificationException()}) {
            var calls = new java.util.concurrent.atomic.AtomicInteger();
            assertEquals(java.util.Set.of("tacz:a"), TaczMux.whileGrowing(() -> {
                if (calls.getAndIncrement() < 3) throw failure;
                return java.util.Set.of("tacz:a");
            }));
            assertEquals(java.util.Set.of(), TaczMux.whileGrowing(() -> { throw failure; }));
        }
        var growing = new java.util.concurrent.atomic.AtomicReference<>(new java.util.HashSet<String>());
        var stop = new java.util.concurrent.atomic.AtomicBoolean();
        Thread joining = new Thread(() -> {
            while (!stop.get()) {
                var channels = new java.util.HashSet<String>();
                growing.set(channels);
                for (int i = 0; i < 120; i++) channels.add("tacz:channel_" + i);
            }
        });
        joining.start();
        try {
            long end = System.nanoTime() + 300_000_000L;
            while (System.nanoTime() < end) {
                for (String channel : TaczMux.whileGrowing(() -> java.util.Set.copyOf(growing.get()))) {
                    assertTrue(channel.startsWith("tacz:channel_"));
                }
            }
        } finally {
            stop.set(true);
            joining.join();
        }
    }
}
