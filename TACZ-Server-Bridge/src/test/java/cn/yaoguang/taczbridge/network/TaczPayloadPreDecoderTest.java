package cn.yaoguang.taczbridge.network;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class TaczPayloadPreDecoderTest {

    private static final int CUSTOM_PAYLOAD = 0x15;
    private static final int CHAT = 0x08;

    private static ByteBuf packet(int packetId, String firstString, byte... rest) {
        ByteBuf buf = Unpooled.buffer();
        writeVarInt(buf, packetId);
        byte[] text = firstString.getBytes(StandardCharsets.UTF_8);
        writeVarInt(buf, text.length);
        buf.writeBytes(text);
        buf.writeBytes(rest);
        return buf;
    }

    private static void writeVarInt(ByteBuf buf, int value) {
        while ((value & ~0x7F) != 0) {
            buf.writeByte((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        buf.writeByte(value);
    }

    @Test
    void readsTaczChannelFromCustomPayloadPacket() {
        ByteBuf buf = packet(CUSTOM_PAYLOAD, TaczChannels.C2S_SHOOT, (byte) 1, (byte) 2);
        assertEquals(TaczChannels.C2S_SHOOT, TaczPayloadPreDecoder.tryReadTaczChannel(buf, CUSTOM_PAYLOAD));
        assertEquals(2, buf.readableBytes(), "reader index must sit on the payload");
    }

    @Test
    void chatMessageEqualToTaczChannelIsNotIntercepted() {
        ByteBuf chat = packet(CHAT, TaczChannels.C2S_SHOOT, new byte[16]);
        assertNull(TaczPayloadPreDecoder.tryReadTaczChannel(chat, CUSTOM_PAYLOAD));
    }

    @Test
    void unknownPacketIdKeepsChannelOnlyMatching() {
        // Detection failed: today's behaviour, any packet id is accepted.
        ByteBuf chat = packet(CHAT, TaczChannels.C2S_RELOAD);
        assertEquals(TaczChannels.C2S_RELOAD,
                TaczPayloadPreDecoder.tryReadTaczChannel(chat, CustomPayloadPacketId.UNKNOWN));
    }

    @Test
    void multiBytePacketIdIsCompared() {
        ByteBuf buf = packet(300, TaczChannels.C2S_AIM, (byte) 1);
        assertEquals(TaczChannels.C2S_AIM, TaczPayloadPreDecoder.tryReadTaczChannel(buf, 300));
        assertNull(TaczPayloadPreDecoder.tryReadTaczChannel(packet(300, TaczChannels.C2S_AIM), 44));
    }

    @Test
    void nonTaczAndMalformedPacketsAreRejected() {
        assertNull(TaczPayloadPreDecoder.tryReadTaczChannel(
                packet(CUSTOM_PAYLOAD, "minecraft:brand"), CUSTOM_PAYLOAD));
        assertNull(TaczPayloadPreDecoder.tryReadTaczChannel(
                packet(CUSTOM_PAYLOAD, "tacz:not_a_channel"), CUSTOM_PAYLOAD));
        assertNull(TaczPayloadPreDecoder.tryReadTaczChannel(Unpooled.buffer(), CUSTOM_PAYLOAD));
        // Packet id only.
        ByteBuf idOnly = Unpooled.buffer();
        writeVarInt(idOnly, CUSTOM_PAYLOAD);
        assertNull(TaczPayloadPreDecoder.tryReadTaczChannel(idOnly, CUSTOM_PAYLOAD));
        // Truncated packet-id VarInt.
        assertNull(TaczPayloadPreDecoder.tryReadTaczChannel(Unpooled.wrappedBuffer(new byte[]{(byte) 0x80}), -1));
        // Over-long packet-id VarInt.
        assertNull(TaczPayloadPreDecoder.tryReadTaczChannel(Unpooled.wrappedBuffer(
                new byte[]{(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0}), -1));
        // String length longer than the buffer.
        ByteBuf truncated = Unpooled.buffer();
        writeVarInt(truncated, CUSTOM_PAYLOAD);
        writeVarInt(truncated, 40);
        truncated.writeBytes("tacz:".getBytes(StandardCharsets.UTF_8));
        assertNull(TaczPayloadPreDecoder.tryReadTaczChannel(truncated, CUSTOM_PAYLOAD));
        // String length over the channel limit.
        ByteBuf huge = Unpooled.buffer();
        writeVarInt(huge, CUSTOM_PAYLOAD);
        writeVarInt(huge, 1 << 20);
        assertNull(TaczPayloadPreDecoder.tryReadTaczChannel(huge, CUSTOM_PAYLOAD));
    }
}
