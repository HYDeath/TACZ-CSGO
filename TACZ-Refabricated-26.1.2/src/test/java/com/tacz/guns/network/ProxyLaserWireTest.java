package com.tacz.guns.network;

import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.network.message.ClientMessageProxyLaserColor;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.HexFormat;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProxyLaserWireTest {
    @Test
    void theBytesTheServerReads() {
        Map<AttachmentType, Integer> colors = new EnumMap<>(AttachmentType.class);
        colors.put(AttachmentType.LASER, 0x32FF10);
        FriendlyByteBuf out = new FriendlyByteBuf(Unpooled.buffer());
        new ClientMessageProxyLaserColor(colors).write(out);
        byte[] bytes = new byte[out.readableBytes()];
        out.getBytes(0, bytes);
        // The same as in the server's LaserColorTest
        assertEquals("01040032ff10", HexFormat.of().formatHex(bytes));
        assertEquals(colors, new ClientMessageProxyLaserColor(out).colors());
    }
}
