package cn.yaoguang.taczbridge.resource;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Wire protocol for gunpack sync payloads larger than the 32767-byte plugin
 * message limit. The payload is split into numbered chunks; the client
 * reassembles them, validating session, ordering, duplicates and the total
 * length, and drops incomplete sessions after a timeout.
 *
 * <p>Chunk packet layout (matches FriendlyByteBuf VarInt/byte-array codecs):
 * <pre>VarInt sessionId | VarInt index | VarInt count | VarInt totalLength | VarInt dataLen | bytes</pre>
 *
 * <p>Pure JDK so the split/reassemble round trip is unit-testable.
 */
public final class GunPackChunkProtocol {
    /** Payload bytes per chunk; leaves generous header room under 32767. */
    public static final int MAX_CHUNK_BYTES = 30000;
    /** Incomplete sessions are dropped after this long. */
    public static final long REASSEMBLY_TIMEOUT_MS = 30_000L;

    public record Chunk(int sessionId, int index, int count, int totalLength, byte[] data) {}

    private GunPackChunkProtocol() {}

    /** Splits a payload into chunk packets ready for sendPluginMessage. */
    public static List<byte[]> encode(int sessionId, byte[] payload) {
        int count = Math.max(1, (payload.length + MAX_CHUNK_BYTES - 1) / MAX_CHUNK_BYTES);
        List<byte[]> packets = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            int offset = index * MAX_CHUNK_BYTES;
            int length = Math.min(MAX_CHUNK_BYTES, payload.length - offset);
            ByteWriter out = new ByteWriter(length + 24);
            out.writeVarInt(sessionId);
            out.writeVarInt(index);
            out.writeVarInt(count);
            out.writeVarInt(payload.length);
            out.writeVarInt(length);
            out.writeBytes(payload, offset, length);
            packets.add(out.toArray());
        }
        return packets;
    }

    /** Parses one chunk packet; throws {@link IllegalArgumentException} on malformed input. */
    public static Chunk decode(byte[] packet) {
        ByteReader in = new ByteReader(packet);
        int sessionId = in.readVarInt();
        int index = in.readVarInt();
        int count = in.readVarInt();
        int totalLength = in.readVarInt();
        int dataLen = in.readVarInt();
        if (index < 0 || count <= 0 || index >= count) throw new IllegalArgumentException("bad chunk index");
        if (totalLength < 0 || dataLen < 0 || dataLen > MAX_CHUNK_BYTES) throw new IllegalArgumentException("bad chunk length");
        byte[] data = in.readBytes(dataLen);
        if (in.remaining() != 0) throw new IllegalArgumentException("trailing bytes in chunk");
        return new Chunk(sessionId, index, count, totalLength, data);
    }

    /** Single-session reassembler: a newer session replaces an unfinished older one. */
    public static final class Reassembler {
        private int sessionId = -1;
        private int count;
        private int totalLength;
        private byte[][] parts;
        private int received;
        private long startedAtMs;

        /**
         * Accepts a chunk and returns the full payload when it completes the
         * session. Inconsistent chunks reset the session (defensive: a fresh
         * sync can always start over).
         */
        public synchronized Optional<byte[]> accept(Chunk chunk, long nowMs) {
            if (sessionId != chunk.sessionId() || expired(nowMs)) {
                begin(chunk, nowMs);
            } else if (count != chunk.count() || totalLength != chunk.totalLength()) {
                begin(chunk, nowMs); // header mismatch: treat as a new session
            }
            if (chunk.index() >= count) { reset(); return Optional.empty(); }
            if (parts[chunk.index()] == null) received++;
            parts[chunk.index()] = chunk.data();
            if (received < count) return Optional.empty();

            int actual = 0;
            for (byte[] part : parts) actual += part.length;
            if (actual != totalLength) { reset(); return Optional.empty(); }
            byte[] payload = new byte[totalLength];
            int offset = 0;
            for (byte[] part : parts) {
                System.arraycopy(part, 0, payload, offset, part.length);
                offset += part.length;
            }
            reset();
            return Optional.of(payload);
        }

        public synchronized boolean expired(long nowMs) {
            return sessionId != -1 && nowMs - startedAtMs > REASSEMBLY_TIMEOUT_MS;
        }

        private void begin(Chunk chunk, long nowMs) {
            sessionId = chunk.sessionId();
            count = chunk.count();
            totalLength = chunk.totalLength();
            parts = new byte[count][];
            received = 0;
            startedAtMs = nowMs;
        }

        private void reset() {
            sessionId = -1;
            parts = null;
            received = 0;
        }
    }

    // ── Minimal VarInt codec (matches Minecraft's FriendlyByteBuf) ─────────────

    private static final class ByteWriter {
        private byte[] buffer;
        private int size;

        ByteWriter(int capacity) { buffer = new byte[Math.max(16, capacity)]; }

        void writeVarInt(int value) {
            while ((value & ~0x7F) != 0) {
                writeByte((byte) ((value & 0x7F) | 0x80));
                value >>>= 7;
            }
            writeByte((byte) value);
        }

        void writeBytes(byte[] source, int offset, int length) {
            ensure(length);
            System.arraycopy(source, offset, buffer, size, length);
            size += length;
        }

        private void writeByte(byte value) {
            ensure(1);
            buffer[size++] = value;
        }

        private void ensure(int extra) {
            if (size + extra > buffer.length) {
                buffer = java.util.Arrays.copyOf(buffer, Math.max(buffer.length * 2, size + extra));
            }
        }

        byte[] toArray() { return java.util.Arrays.copyOf(buffer, size); }
    }

    private static final class ByteReader {
        private final byte[] buffer;
        private int position;

        ByteReader(byte[] buffer) { this.buffer = buffer; }

        int readVarInt() {
            int value = 0;
            int shift = 0;
            for (int i = 0; i < 5; i++) {
                if (position >= buffer.length) throw new IllegalArgumentException("truncated VarInt");
                byte b = buffer[position++];
                value |= (b & 0x7F) << shift;
                if ((b & 0x80) == 0) return value;
                shift += 7;
            }
            throw new IllegalArgumentException("VarInt too long");
        }

        byte[] readBytes(int length) {
            if (position + length > buffer.length) throw new IllegalArgumentException("truncated bytes");
            byte[] out = java.util.Arrays.copyOfRange(buffer, position, position + length);
            position += length;
            return out;
        }

        int remaining() { return buffer.length - position; }
    }
}
