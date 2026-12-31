package com.tacz.guns.network;

import com.tacz.guns.network.message.ServerMessageSound;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The bytes are the ones that the Bridge's GunSoundPacketTest writes. */
class SoundWireTest {
    private static final byte[] PLAIN = {7, 3, 'a', ':', 'b', 3, 'a', ':', 'c', 8, 's', 'h', 'o', 'o', 't', '_', '3', 'p', 63, -128, 0, 0, 63, -128, 0, 0, 0, 0, 0, 64};
    private static final byte[] PLACED = java.util.Arrays.copyOf(PLAIN, PLAIN.length + 12);

    static {
        System.arraycopy(new byte[]{0, 0, 0, 24, 0, 0, 4, 0, -1, -1, -1, -8}, 0, PLACED, PLAIN.length, 12);
    }

    private static ServerMessageSound read(byte[] bytes) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes));
        ServerMessageSound packet = new ServerMessageSound(buf);
        assertEquals(0, buf.readableBytes());
        FriendlyByteBuf again = new FriendlyByteBuf(Unpooled.buffer());
        packet.write(again);
        byte[] written = new byte[again.readableBytes()];
        again.readBytes(written);
        assertArrayEquals(bytes, written);
        return packet;
    }

    @Test
    void anOldServerTellsOnlyWhoMadeIt() {
        ServerMessageSound packet = read(PLAIN);
        assertEquals(7, packet.getEntityId());
        assertEquals("shoot_3p", packet.getSoundName());
        assertEquals(64, packet.getDistance());
        assertNull(packet.getPlace());
    }

    @Test
    void thePlaceComesWithIt() { assertEquals(new Vec3(1.5, 64.0, -0.5), read(PLACED).getPlace()); }
}
