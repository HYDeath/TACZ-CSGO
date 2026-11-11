package cn.yaoguang.taczbridge.resource;

import cn.yaoguang.taczbridge.resource.GunPackChunkProtocol.Chunk;
import cn.yaoguang.taczbridge.resource.GunPackChunkProtocol.Reassembler;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class GunPackChunkProtocolTest {

    private static byte[] payload(int size) {
        byte[] bytes = new byte[size];
        new Random(42).nextBytes(bytes);
        return bytes;
    }

    @Test
    void splitAndReassembleRoundTripsLargePayload() {
        byte[] original = payload(200_000); // far above the 32767 plugin message limit
        List<byte[]> packets = GunPackChunkProtocol.encode(7, original);
        assertTrue(packets.size() > 1);
        packets.forEach(p -> {
            assertTrue(p.length < 32767, "every chunk fits a plugin message");
            assertTrue(cn.yaoguang.taczbridge.network.TaczMux.framedLength(
                    cn.yaoguang.taczbridge.network.TaczChannels.S2C_SYNC_GUNPACK_CHUNK, p.length) < 32767,
                    "framed chunk still fits after the mux header");
        });

        Reassembler reassembler = new Reassembler();
        byte[] result = null;
        for (byte[] packet : packets) {
            var done = reassembler.accept(GunPackChunkProtocol.decode(packet), 1000L);
            if (done.isPresent()) result = done.get();
        }
        assertArrayEquals(original, result, "payload must survive the chunk round trip byte-exact");
    }

    @Test
    void smallPayloadUsesSingleChunk() {
        byte[] original = payload(100);
        List<byte[]> packets = GunPackChunkProtocol.encode(1, original);
        assertEquals(1, packets.size());
        Reassembler reassembler = new Reassembler();
        assertArrayEquals(original,
                reassembler.accept(GunPackChunkProtocol.decode(packets.get(0)), 0L).orElseThrow());
    }

    @Test
    void outOfOrderChunksStillReassemble() {
        byte[] original = payload(90_000);
        List<byte[]> packets = GunPackChunkProtocol.encode(3, original);
        Reassembler reassembler = new Reassembler();
        byte[] result = null;
        for (int i = packets.size() - 1; i >= 0; i--) {
            var done = reassembler.accept(GunPackChunkProtocol.decode(packets.get(i)), 0L);
            if (done.isPresent()) result = done.get();
        }
        assertArrayEquals(original, result);
    }

    @Test
    void duplicateChunksDoNotCompleteEarly() {
        byte[] original = payload(90_000);
        List<byte[]> packets = GunPackChunkProtocol.encode(9, original);
        Reassembler reassembler = new Reassembler();
        Chunk first = GunPackChunkProtocol.decode(packets.get(0));
        assertTrue(reassembler.accept(first, 0L).isEmpty());
        assertTrue(reassembler.accept(first, 0L).isEmpty(), "duplicates never count twice");
        for (int i = 1; i < packets.size() - 1; i++) {
            assertTrue(reassembler.accept(GunPackChunkProtocol.decode(packets.get(i)), 0L).isEmpty());
        }
        assertTrue(reassembler.accept(GunPackChunkProtocol.decode(packets.get(packets.size() - 1)), 0L).isPresent());
    }

    @Test
    void staleSessionExpiresAndNewSessionReplacesIt() {
        byte[] first = payload(90_000);
        byte[] second = payload(60_000);
        List<byte[]> oldPackets = GunPackChunkProtocol.encode(1, first);
        List<byte[]> newPackets = GunPackChunkProtocol.encode(2, second);

        Reassembler reassembler = new Reassembler();
        reassembler.accept(GunPackChunkProtocol.decode(oldPackets.get(0)), 0L);
        long afterTimeout = GunPackChunkProtocol.REASSEMBLY_TIMEOUT_MS + 1;
        assertTrue(reassembler.expired(afterTimeout));

        byte[] result = null;
        for (byte[] packet : newPackets) {
            var done = reassembler.accept(GunPackChunkProtocol.decode(packet), afterTimeout);
            if (done.isPresent()) result = done.get();
        }
        assertArrayEquals(second, result, "new session replaces the expired one");
    }

    @Test
    void mixedSessionsNeverInterleave() {
        byte[] a = payload(90_000);
        byte[] b = payload(90_000);
        List<byte[]> packetsA = GunPackChunkProtocol.encode(10, a);
        List<byte[]> packetsB = GunPackChunkProtocol.encode(11, b);
        Reassembler reassembler = new Reassembler();
        reassembler.accept(GunPackChunkProtocol.decode(packetsA.get(0)), 0L);
        // Session B starts before A completes: A is abandoned, B completes cleanly.
        byte[] result = null;
        for (byte[] packet : packetsB) {
            var done = reassembler.accept(GunPackChunkProtocol.decode(packet), 0L);
            if (done.isPresent()) result = done.get();
        }
        assertArrayEquals(b, result);
    }

    @Test
    void malformedChunksAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> GunPackChunkProtocol.decode(new byte[0]));
        assertThrows(IllegalArgumentException.class,
                () -> GunPackChunkProtocol.decode(new byte[]{0x01, 0x05, 0x03, 0x00}));
        byte[] valid = GunPackChunkProtocol.encode(1, payload(10)).get(0);
        byte[] truncated = java.util.Arrays.copyOf(valid, valid.length - 3);
        assertThrows(IllegalArgumentException.class, () -> GunPackChunkProtocol.decode(truncated));
    }

    @Test
    void totalLengthMismatchDropsSession() {
        byte[] original = payload(70_000);
        List<byte[]> packets = GunPackChunkProtocol.encode(5, original);
        Reassembler reassembler = new Reassembler();
        // Tamper: replace last chunk's data with a shorter chunk claiming the same header.
        Chunk last = GunPackChunkProtocol.decode(packets.get(packets.size() - 1));
        Chunk tampered = new Chunk(last.sessionId(), last.index(), last.count(),
                last.totalLength(), new byte[last.data().length - 1]);
        for (int i = 0; i < packets.size() - 1; i++) {
            reassembler.accept(GunPackChunkProtocol.decode(packets.get(i)), 0L);
        }
        assertTrue(reassembler.accept(tampered, 0L).isEmpty(), "length check must reject corrupt sessions");
    }
}
