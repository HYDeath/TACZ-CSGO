package com.tacz.guns.csgo.client;

import com.tacz.guns.network.message.ServerMessageCsgoHurtFrom;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HurtFromTest {
    private static ServerMessageCsgoHurtFrom read(int... bytes) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        for (int b : bytes) buf.writeByte(b);
        return ServerMessageCsgoHurtFrom.TYPE.read(buf);
    }

    /** The bytes of the server's HitNewsTest. */
    @Test
    void theSide() {
        assertEquals(new ServerMessageCsgoHurtFrom((short) 0, 27), read(0, 0, 27));
        assertEquals(90.0f, read(0x40, 0, 27).yaw());
        assertEquals(-90.0f, read(0xC0, 0, 255).yaw());
        assertEquals(255, read(0xC0, 0, 255).damage());
    }

    @Test
    void itFadesAfterAMoment() {
        assertEquals(1.0f, CsgoHurtFrom.left(0));
        assertEquals(1.0f, CsgoHurtFrom.left(400));
        assertEquals(0.5f, CsgoHurtFrom.left(800), 1.0e-6f);
        assertEquals(0.0f, CsgoHurtFrom.left(1_200));
        assertTrue(CsgoHurtFrom.strength(3) >= 0.55f && CsgoHurtFrom.strength(100) == 1.0f);
    }
}
