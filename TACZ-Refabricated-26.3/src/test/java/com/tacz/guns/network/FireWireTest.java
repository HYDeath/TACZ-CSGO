package com.tacz.guns.network;

import com.tacz.guns.network.message.ServerMessageFire;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The same bytes as in the test of the Bridge with this name. */
class FireWireTest {
    private static final String ID = "00000000000000010000000000000002";
    private static final String PLACES = "02" + "03" + "3fc00000" + "42800000" + "c0000000" + "04" + "00000000" + "42820000" + "3f800000";

    private static String again(String bytes) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        new ServerMessageFire(new FriendlyByteBuf(Unpooled.wrappedBuffer(HexFormat.of().parseHex(bytes)))).write(buf);
        byte[] written = new byte[buf.readableBytes()];
        buf.readBytes(written);
        return HexFormat.of().formatHex(written);
    }

    @Test
    void readsWhatTheServerWrites() {
        for (String bytes : new String[]{"0100" + ID + "40e00000" + "01" + PLACES, "0101" + ID + PLACES, "0102" + ID + "020304", "0103" + ID}) assertEquals(bytes, again(bytes));
    }

    @Test
    void aNewerServerIsNotGuessedAt() { assertEquals("02", again("02010203")); }
}
