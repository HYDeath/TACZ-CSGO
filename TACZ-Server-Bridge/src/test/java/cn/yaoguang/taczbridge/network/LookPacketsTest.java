package cn.yaoguang.taczbridge.network;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class LookPacketsTest {
    /** Named and built like the packets of the game. */
    public abstract static class ServerboundMovePlayerPacket {
        public float getYRot(float otherwise) { return 12.5f; }
        public float getXRot(float otherwise) { return -7.0f; }

        public static class Rot extends ServerboundMovePlayerPacket {}
        public static class PosRot extends ServerboundMovePlayerPacket {}
        public static class Pos extends ServerboundMovePlayerPacket {}
    }

    public static class ServerboundClientTickEndPacket {}

    @Test
    void onlyPacketsWithALookAreLooks() {
        assertEquals(LookPackets.Kind.LOOK, LookPackets.kindOf(new ServerboundMovePlayerPacket.Rot()));
        assertEquals(LookPackets.Kind.LOOK, LookPackets.kindOf(new ServerboundMovePlayerPacket.PosRot()));
        assertEquals(LookPackets.Kind.OTHER, LookPackets.kindOf(new ServerboundMovePlayerPacket.Pos()));
        assertEquals(LookPackets.Kind.TICK_END, LookPackets.kindOf(new ServerboundClientTickEndPacket()));
        assertEquals(LookPackets.Kind.OTHER, LookPackets.kindOf("text"));
        assertEquals(new ShotAim(12.5f, -7.0f), LookPackets.look(new ServerboundMovePlayerPacket.Rot()));
        assertNull(LookPackets.look(new ServerboundClientTickEndPacket()));
    }
}
