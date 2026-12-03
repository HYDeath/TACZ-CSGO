package com.tacz.guns.network;

import com.tacz.guns.network.message.ServerMessageSyncGunPackChunk;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GunPackSyncDecoderTest {
    @Test
    void chunkRejectsLengthBeyondBuffer() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeVarInt(1).writeVarInt(0).writeVarInt(1).writeVarInt(4);
        buf.writeVarInt(Integer.MAX_VALUE);
        buf.writeBytes(new byte[4]);
        assertThrows(DecoderException.class, () -> new ServerMessageSyncGunPackChunk(buf));
    }

    @Test
    void chunkRejectsNegativeLength() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeVarInt(1).writeVarInt(0).writeVarInt(1).writeVarInt(4);
        buf.writeVarInt(-1);
        assertThrows(DecoderException.class, () -> new ServerMessageSyncGunPackChunk(buf));
    }

    @Test
    void chunkRoundTrips() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeVarInt(7).writeVarInt(0).writeVarInt(1).writeVarInt(3);
        buf.writeVarInt(3);
        buf.writeBytes(new byte[]{1, 2, 3});
        new ServerMessageSyncGunPackChunk(buf);
        assertEquals(0, buf.readableBytes());
    }

    @Test
    void forgedMapCountDoesNotPresize() {
        assertEquals(4, ByteBufMaps.initialCapacity(new FriendlyByteBuf(Unpooled.buffer()), Integer.MAX_VALUE));
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        buf.writeVarInt(Integer.MAX_VALUE);
        // The map read then fails on the missing entries instead of allocating a 2^30 table first.
        assertThrows(RuntimeException.class,
                () -> ByteBufMaps.readMap(buf, FriendlyByteBuf::readVarInt, FriendlyByteBuf::readVarInt));
    }

    @Test
    void mapRoundTrips() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ByteBufMaps.writeMap(buf, Map.of(1, 2, 3, 4), FriendlyByteBuf::writeVarInt, FriendlyByteBuf::writeVarInt);
        Map<Integer, Integer> map = ByteBufMaps.readMap(buf, FriendlyByteBuf::readVarInt, FriendlyByteBuf::readVarInt);
        assertEquals(Map.of(1, 2, 3, 4), map);
        assertTrue(buf.readableBytes() == 0);
    }
}
