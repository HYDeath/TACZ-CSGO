package cn.yaoguang.taczbridge.network;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ActionTimelineTest {
    @Test
    void startRoundTripsEveryField() {
        int flags = ActionTimeline.FLAG_INTERRUPTIBLE | ActionTimeline.FLAG_EMPTY_RELOAD;
        byte[] data = ActionTimeline.start(4242, 9_000_000_000L, ActionTimeline.Action.RELOAD, 35L, 2470L, flags);
        ActionTimeline.Packet packet = ActionTimeline.decode(data);

        assertEquals(ActionTimeline.VERSION, packet.version());
        assertEquals(4242, packet.entityId());
        assertEquals(9_000_000_000L, packet.sequence());
        assertEquals(ActionTimeline.Phase.START, packet.phase());
        assertEquals(ActionTimeline.Action.RELOAD, packet.action());
        assertEquals(35, packet.elapsedMs());
        assertEquals(2470, packet.durationMs());
        assertEquals(flags, packet.flags());
        assertEquals(ActionTimeline.EndReason.NONE, packet.endReason());
    }

    @Test
    void endCarriesReasonAndZeroDuration() {
        byte[] data = ActionTimeline.end(7, 12L, ActionTimeline.Action.RELOAD, 1800L, ActionTimeline.EndReason.CANCELLED);
        ActionTimeline.Packet packet = ActionTimeline.decode(data);

        assertEquals(ActionTimeline.Phase.END, packet.phase());
        assertEquals(12L, packet.sequence());
        assertEquals(1800, packet.elapsedMs());
        assertEquals(0, packet.durationMs());
        assertEquals(ActionTimeline.EndReason.CANCELLED, packet.endReason());
    }

    @Test
    void exactWireBytesForSmallStart() {
        // Pins the v1 layout the Fabric client reads: version, VarInt id, VarLong seq, phase, action,
        // VarInt elapsed, VarInt duration, flags, endReason.
        byte[] data = ActionTimeline.start(1, 1L, ActionTimeline.Action.FIRE, 0L, 250L, 0);
        assertArrayEquals(new byte[]{1, 1, 1, 0, 0, 0, (byte) 0xFA, 0x01, 0, 0}, data);
    }

    @Test
    void negativeAndHugeMillisAreClamped() {
        ActionTimeline.Packet packet = ActionTimeline.decode(
                ActionTimeline.start(1, 1L, ActionTimeline.Action.FIRE, -5L, Long.MAX_VALUE, 0));
        assertEquals(0, packet.elapsedMs());
        assertEquals(Integer.MAX_VALUE, packet.durationMs());
    }

    @Test
    void sequencesAreStrictlyIncreasing() {
        long first = ActionTimeline.nextSequence();
        long second = ActionTimeline.nextSequence();
        assertTrue(first > 0);
        assertTrue(second > first);
    }

    @Test
    void rejectsInvalidInput() {
        assertThrows(IllegalArgumentException.class,
                () -> ActionTimeline.start(1, 0L, ActionTimeline.Action.FIRE, 0L, 1L, 0));
        assertThrows(IllegalArgumentException.class,
                () -> ActionTimeline.end(1, 1L, ActionTimeline.Action.RELOAD, 0L, ActionTimeline.EndReason.NONE));
        assertThrows(IllegalArgumentException.class, () -> ActionTimeline.decode(new byte[]{2, 1}));
        assertThrows(IllegalArgumentException.class, () -> ActionTimeline.decode(new byte[]{1, 1}));
    }
}
