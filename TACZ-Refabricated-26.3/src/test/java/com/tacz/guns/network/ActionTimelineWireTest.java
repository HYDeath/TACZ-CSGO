package com.tacz.guns.network;

import com.tacz.guns.network.message.event.ServerMessageActionTimeline;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Client half of the tacz:s2c_action_timeline v1 contract. The byte arrays are the ones pinned by the
 * Bridge's ActionTimelineTest, so a layout change on either side fails one of the two tests.
 */
class ActionTimelineWireTest {
    private static final byte[] BRIDGE_FIRE_START = {1, 1, 1, 0, 0, 0, (byte) 0xFA, 0x01, 0, 0};

    @Test
    void decodesBridgeEncodedFireStart() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(BRIDGE_FIRE_START));
        ServerMessageActionTimeline packet = new ServerMessageActionTimeline(buf);
        assertEquals(1L, packet.getSequence());
        assertEquals(0, packet.getFlags());
        assertEquals(0, buf.readableBytes());
    }

    @Test
    void roundTripsThroughClientWriter() {
        ServerMessageActionTimeline original = new ServerMessageActionTimeline(4242, 9_000_000_000L,
                ServerMessageActionTimeline.PHASE_START, 1, 35, 2470, 0b011, 0);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        original.write(buf);
        ServerMessageActionTimeline decoded = new ServerMessageActionTimeline(buf);
        assertEquals(9_000_000_000L, decoded.getSequence());
        assertEquals(0b011, decoded.getFlags());
        assertEquals(0, buf.readableBytes());
    }

    @Test
    void skipsTrailingBytesFromNewerVersions() {
        byte[] withTrailer = new byte[BRIDGE_FIRE_START.length + 3];
        System.arraycopy(BRIDGE_FIRE_START, 0, withTrailer, 0, BRIDGE_FIRE_START.length);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(withTrailer));
        new ServerMessageActionTimeline(buf);
        assertEquals(0, buf.readableBytes());
    }

    @Test
    void ignoresUnknownVersionWithoutThrowing() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(new byte[]{2, 9, 9, 9}));
        ServerMessageActionTimeline packet = new ServerMessageActionTimeline(buf);
        assertEquals(0L, packet.getSequence());
        assertEquals(0, buf.readableBytes());
    }

    @Test
    void decodesBridgeEncodedAimAndDrawStarts() {
        // Same bytes as the Bridge's ActionTimelineTest.aimAndDrawUseActionCodesFiveAndSix.
        FriendlyByteBuf aim = new FriendlyByteBuf(Unpooled.wrappedBuffer(new byte[]{1, 1, 2, 0, 5, 0, 0, 0, 0}));
        assertEquals(2L, new ServerMessageActionTimeline(aim).getSequence());
        assertEquals(0, aim.readableBytes());
        FriendlyByteBuf draw = new FriendlyByteBuf(Unpooled.wrappedBuffer(
                new byte[]{1, 1, 3, 0, 6, 0, (byte) 0x90, 0x03, 0, 0}));
        assertEquals(3L, new ServerMessageActionTimeline(draw).getSequence());
        assertEquals(0, draw.readableBytes());
        assertEquals(5, ServerMessageActionTimeline.ACTION_AIM);
        assertEquals(6, ServerMessageActionTimeline.ACTION_DRAW);
    }

    @Test
    void decodesBridgeEncodedPin() {
        // Same bytes as the Bridge's ActionTimelineTest.aPulledPinUsesActionCodeSeven.
        FriendlyByteBuf pin = new FriendlyByteBuf(Unpooled.wrappedBuffer(new byte[]{1, 1, 4, 0, 7, 0, 0, 0, 0}));
        assertEquals(4L, new ServerMessageActionTimeline(pin).getSequence());
        assertEquals(0, pin.readableBytes());
        assertEquals(7, ServerMessageActionTimeline.ACTION_PIN);
    }
}
