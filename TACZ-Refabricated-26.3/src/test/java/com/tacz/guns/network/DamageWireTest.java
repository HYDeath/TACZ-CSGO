package com.tacz.guns.network;

import com.tacz.guns.csgo.client.CsgoDamageReport;
import com.tacz.guns.network.message.ServerMessageCsgoDamage;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** The bytes are the ones that the Bridge's ArenaClientPacketsTest writes. */
class DamageWireTest {
    private static final byte[] ONE = {1, 1, 0, 0, 0, 0, 0, 0, 0, 3, 0, 0, 0, 0, 0, 0, 0, 4, 97, 3, (byte) 200, 1, 2};

    private static ServerMessageCsgoDamage read(byte... bytes) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes));
        ServerMessageCsgoDamage packet = new ServerMessageCsgoDamage(buf);
        assertEquals(0, buf.readableBytes());
        return packet;
    }

    @Test
    void oneEnemy() {
        ServerMessageCsgoDamage packet = read(ONE);
        assertEquals(List.of(new CsgoDamageReport.Entry(new UUID(3L, 4L), 97, 3, 200, 2)), packet.entries());
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        packet.write(buf);
        byte[] written = new byte[buf.readableBytes()];
        buf.readBytes(written);
        assertArrayEquals(ONE, written);
    }

    @Test
    void nothingAndNewer() {
        assertEquals(List.of(), read((byte) 1, (byte) 0).entries());
        assertEquals(List.of(), read((byte) 2, (byte) 0).entries());
        assertEquals(List.of(), read((byte) 3, (byte) 9, (byte) 9).entries());
    }
}
