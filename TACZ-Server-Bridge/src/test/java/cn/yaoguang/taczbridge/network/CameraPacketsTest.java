package cn.yaoguang.taczbridge.network;

import org.junit.jupiter.api.Test;

import java.util.OptionalInt;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CameraPacketsTest {
    private static final class ServerboundTeleportToEntityPacket {
        private static final UUID NONE = new UUID(0L, 0L);
        private final UUID uuid;

        private ServerboundTeleportToEntityPacket(UUID uuid) { this.uuid = uuid; }
    }

    private record ServerboundSpectatorActionPacket(OptionalInt entity) {}

    private record ServerboundSwingPacket() {}

    @Test
    void theMenuNamesThePlayer() {
        UUID player = UUID.randomUUID();
        Object packet = new ServerboundTeleportToEntityPacket(player);
        assertTrue(CameraPackets.isOne(packet));
        assertEquals(player, CameraPackets.wanted(packet));
    }

    @Test
    void aClickOnSomebodyNamesNobody() {
        Object packet = new ServerboundSpectatorActionPacket(OptionalInt.of(7));
        assertTrue(CameraPackets.isOne(packet));
        assertNull(CameraPackets.wanted(packet));
    }

    @Test
    void otherPacketsStayOut() {
        assertFalse(CameraPackets.isOne(new ServerboundSwingPacket()));
        assertNull(CameraPackets.wanted(new ServerboundSwingPacket()));
    }
}
