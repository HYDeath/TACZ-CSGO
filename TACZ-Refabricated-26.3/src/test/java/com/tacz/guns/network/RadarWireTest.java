package com.tacz.guns.network;

import com.tacz.guns.csgo.client.CsgoRadar;
import com.tacz.guns.network.message.ServerMessageCsgoRadar;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The bytes are the ones that the Bridge's RadarServiceTest writes. */
class RadarWireTest {
    private static final byte[] BYTES = HexFormat.of().parseHex("0103010203040102010000000000000000000000000000000100000018" + "00000410ffffffdc40"
            + "020300000000a000000400ffffff60" + "0405000000100000002000000030" + "02000000400000005000000060");

    private static CsgoRadar.State read(byte[] bytes) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes));
        ServerMessageCsgoRadar packet = new ServerMessageCsgoRadar(buf);
        assertEquals(0, buf.readableBytes());
        return packet.state();
    }

    @Test
    void everythingArrives() {
        CsgoRadar.State state = read(BYTES);
        assertTrue(state.radar() && state.names() && state.planted());
        assertEquals(0x01020304, state.plan());
        assertEquals(List.of(new CsgoRadar.Friend(new UUID(0, 1), 0, 1, true, new CsgoRadar.Place(1.5, 65, -2.25), 90)), state.friends());
        assertEquals(List.of(new CsgoRadar.Enemy(3, 0, new CsgoRadar.Place(10, 64, -10)), new CsgoRadar.Enemy(4, 5, new CsgoRadar.Place(1, 2, 3))), state.enemies());
        assertEquals(new CsgoRadar.Place(4, 5, 6), state.bomb());
    }

    @Test
    void writesWhatItReads() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        new ServerMessageCsgoRadar(new FriendlyByteBuf(Unpooled.wrappedBuffer(BYTES))).write(buf);
        byte[] written = new byte[buf.readableBytes()];
        buf.readBytes(written);
        assertArrayEquals(BYTES, written);
    }

    @Test
    void aNewerServerIsNotGuessedAt() { assertNull(read(new byte[]{2, 1, 2, 3})); }
}
