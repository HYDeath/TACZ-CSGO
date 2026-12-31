package com.tacz.guns.network;

import com.tacz.guns.csgo.client.CsgoCalls;
import com.tacz.guns.network.message.ServerMessageCsgoCalls;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The bytes are the ones that the Bridge's ArenaClientPacketsTest writes. */
class CallsWireTest {
    private static final byte[] VOTE = {2, 3, 1, 24, 2, 0, 0, 11, 3, 5, 'S', 't', 'e', 'v', 'e', 4, 'A', 'l', 'e', 'x', 2, 3, 11, 1};
    private static final byte[] WARMUP = {2, 1, 2, 15, 0, 0, 2, 4, 0};

    private static CsgoCalls.State read(byte[] bytes) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes));
        ServerMessageCsgoCalls packet = new ServerMessageCsgoCalls(buf);
        assertEquals(0, buf.readableBytes());
        return packet.state();
    }

    @Test
    void aVoteDuringATimeout() {
        CsgoCalls.State state = read(VOTE);
        assertEquals(CsgoCalls.Break.TIMEOUT, state.now());
        assertEquals(1, state.side());
        assertEquals(24, state.secondsLeft());
        assertArrayEquals(new int[]{2, 0}, state.timeouts());
        assertEquals(0, state.next());
        assertTrue(state.mayCall() && state.maySurrender() && state.mayKick());
        assertFalse(state.mayBegin());
        assertEquals(new CsgoCalls.Vote(CsgoCalls.Issue.KICK, "Steve", "Alex", 2, 3, 11, 1), state.vote());
    }

    @Test
    void aWarmup() {
        CsgoCalls.State state = read(WARMUP);
        assertEquals(CsgoCalls.Break.WARMUP, state.now());
        assertEquals(15, state.secondsLeft());
        assertTrue(state.mayBegin());
        assertNull(state.vote());
    }

    @Test
    void aNewerServerIsNotGuessedAt() { assertNull(read(new byte[]{3, 1, 2, 3})); }

    @Test
    void writesWhatItReads() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        new ServerMessageCsgoCalls(new FriendlyByteBuf(Unpooled.wrappedBuffer(VOTE))).write(buf);
        byte[] written = new byte[buf.readableBytes()];
        buf.readBytes(written);
        assertArrayEquals(VOTE, written);
    }
}
