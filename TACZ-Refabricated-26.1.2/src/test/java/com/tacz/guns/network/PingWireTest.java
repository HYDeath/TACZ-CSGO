package com.tacz.guns.network;

import com.tacz.guns.network.message.ServerMessageCsgoPing;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The bytes are the ones that the Bridge's PingServiceTest writes. */
class PingWireTest {
    private static final byte[] ENEMY = {1, 3, 4, 0, 0, 0, 0, 0, 0, 0, 3, 0, 0, 0, 0, 0, 0, 0, 4, 0, 0, 0, 24, 0, 0, 4, 0, -1, -1, -1, -8, 4, 'A', 'l', 'e', 'x'};

    private static ServerMessageCsgoPing read(byte... bytes) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes));
        ServerMessageCsgoPing packet = new ServerMessageCsgoPing(buf);
        assertEquals(0, buf.readableBytes());
        return packet;
    }

    @Test
    void anEnemy() {
        ServerMessageCsgoPing packet = read(ENEMY);
        assertEquals(new ServerMessageCsgoPing.Ping(1, true, 4, new UUID(3L, 4L), 1.5, 64.0, -0.5, "Alex"), packet.ping());
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        packet.write(buf);
        byte[] written = new byte[buf.readableBytes()];
        buf.readBytes(written);
        assertArrayEquals(ENEMY, written);
    }

    @Test
    void aNewerServerIsNotGuessedAt() { assertNull(read((byte) 2, (byte) 1).ping()); }
}
