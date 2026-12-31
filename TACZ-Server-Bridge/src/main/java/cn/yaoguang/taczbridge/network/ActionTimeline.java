package cn.yaoguang.taczbridge.network;

import java.io.ByteArrayOutputStream;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Wire format of {@code tacz:s2c_action_timeline} (protocol v1), the authoritative third-person action
 * timeline for observers. See {@code docs/PROTOCOL_ACTION_TIMELINE.md}.
 *
 * <pre>
 * u8      version        = 1
 * VarInt  entityId       shooter entity id
 * VarLong sequence       server-wide monotonic; START and END of one action share it
 * u8      phase          0 START, 1 END
 * u8      action         0 FIRE, 1 RELOAD, 2 MELEE, 3 MELEE_LEFT, 4 MELEE_RIGHT, 5 AIM, 6 DRAW, 7 PIN
 * VarInt  elapsedMs      server time between the action start and this packet (clock-independent)
 * VarInt  durationMs     nominal action length for START (0 = open-ended, AIM); 0 for END
 * u8      flags          bit0 interruptible, bit1 empty reload, bit2 shell (per-round) reload
 * u8      endReason      END only: 1 COMPLETED, 2 CANCELLED, 3 INTERRUPTED, 4 ABORTED; 0 for START
 * </pre>
 *
 * <p>AIM and DRAW are states, not body actions: AIM runs from START until its END (or the observer sees a gun
 * switch), DRAW runs for its duration. PIN is a grenade held with the pin out, from START to END; START comes again
 * every half second with the same sequence, for whoever has come into view. Older clients ignore what they do not know.
 *
 * <p>Readers must ignore unknown versions and unknown actions, and skip trailing bytes so later versions can
 * append fields.
 * The packet is only sent to observers; the acting player's client already owns its local timeline.
 */
public final class ActionTimeline {
    public static final int VERSION = 1;

    public static final int FLAG_INTERRUPTIBLE = 1;
    public static final int FLAG_EMPTY_RELOAD = 1 << 1;
    public static final int FLAG_SHELL_RELOAD = 1 << 2;

    private static final AtomicLong SEQUENCE = new AtomicLong();

    public enum Phase { START, END }

    public enum Action { FIRE, RELOAD, MELEE, MELEE_LEFT, MELEE_RIGHT, AIM, DRAW, PIN }

    public enum EndReason { NONE, COMPLETED, CANCELLED, INTERRUPTED, ABORTED }

    public record Packet(int version, int entityId, long sequence, Phase phase, Action action,
                         int elapsedMs, int durationMs, int flags, EndReason endReason) {}

    private ActionTimeline() {}

    public static long nextSequence() {
        return SEQUENCE.incrementAndGet();
    }

    public static byte[] start(int entityId, long sequence, Action action, long elapsedMs, long durationMs, int flags) {
        return encode(entityId, sequence, Phase.START, action, elapsedMs, durationMs, flags, EndReason.NONE);
    }

    public static byte[] end(int entityId, long sequence, Action action, long elapsedMs, EndReason reason) {
        if (reason == null || reason == EndReason.NONE) throw new IllegalArgumentException("END needs a reason");
        return encode(entityId, sequence, Phase.END, action, elapsedMs, 0L, 0, reason);
    }

    static byte[] encode(int entityId, long sequence, Phase phase, Action action, long elapsedMs,
                         long durationMs, int flags, EndReason reason) {
        if (sequence <= 0) throw new IllegalArgumentException("sequence must be positive");
        ByteArrayOutputStream out = new ByteArrayOutputStream(24);
        out.write(VERSION);
        writeVarInt(out, entityId);
        writeVarLong(out, sequence);
        out.write(phase.ordinal());
        out.write(action.ordinal());
        writeVarInt(out, clampMillis(elapsedMs));
        writeVarInt(out, clampMillis(durationMs));
        out.write(flags & 0xFF);
        out.write(reason.ordinal());
        return out.toByteArray();
    }

    /** Decoder used by tests and diagnostics; mirrors the client reader. */
    public static Packet decode(byte[] data) {
        int[] index = {0};
        int version = readUnsignedByte(data, index);
        if (version != VERSION) throw new IllegalArgumentException("unsupported timeline version " + version);
        int entityId = readVarInt(data, index);
        long sequence = readVarLong(data, index);
        Phase phase = Phase.values()[readUnsignedByte(data, index)];
        Action action = Action.values()[readUnsignedByte(data, index)];
        int elapsed = readVarInt(data, index);
        int duration = readVarInt(data, index);
        int flags = readUnsignedByte(data, index);
        EndReason reason = EndReason.values()[readUnsignedByte(data, index)];
        return new Packet(version, entityId, sequence, phase, action, elapsed, duration, flags, reason);
    }

    private static int clampMillis(long value) {
        return (int) Math.max(0L, Math.min(Integer.MAX_VALUE, value));
    }

    private static void writeVarInt(ByteArrayOutputStream out, int value) {
        while ((value & ~0x7F) != 0) {
            out.write((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        out.write(value);
    }

    private static void writeVarLong(ByteArrayOutputStream out, long value) {
        while ((value & ~0x7FL) != 0L) {
            out.write((int) ((value & 0x7F) | 0x80));
            value >>>= 7;
        }
        out.write((int) value);
    }

    private static int readUnsignedByte(byte[] data, int[] index) {
        if (index[0] >= data.length) throw new IllegalArgumentException("truncated timeline packet");
        return data[index[0]++] & 0xFF;
    }

    private static int readVarInt(byte[] data, int[] index) {
        int value = 0;
        for (int shift = 0; shift < 35; shift += 7) {
            int b = readUnsignedByte(data, index);
            value |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) return value;
        }
        throw new IllegalArgumentException("VarInt too long");
    }

    private static long readVarLong(byte[] data, int[] index) {
        long value = 0L;
        for (int shift = 0; shift < 70; shift += 7) {
            int b = readUnsignedByte(data, index);
            value |= (long) (b & 0x7F) << shift;
            if ((b & 0x80) == 0) return value;
        }
        throw new IllegalArgumentException("VarLong too long");
    }
}
