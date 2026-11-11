package cn.yaoguang.csgoarena.visual;

import cn.yaoguang.csgoarena.domain.Team;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArenaYsmTeamModelPolicyTest {

    private final ArenaYsmTeamModelPolicy.Settings settings = ArenaYsmTeamModelPolicy.Settings.defaults();

    @Test
    void mapsTerroristToControllerModel() {
        ArenaYsmTeamModelPolicy.Appearance appearance = ArenaYsmTeamModelPolicy.appearanceOf(Team.T, settings);
        assertEquals("misc/4_default_controllers", appearance.modelId());
        assertEquals("default", appearance.textureId());
    }

    @Test
    void mapsCtToBoyModel() {
        ArenaYsmTeamModelPolicy.Appearance appearance = ArenaYsmTeamModelPolicy.appearanceOf(Team.CT, settings);
        assertEquals("misc/3_default_boy", appearance.modelId());
        assertEquals("blue", appearance.textureId());
    }

    @Test
    void spectatorsAreUnchanged() {
        assertNull(ArenaYsmTeamModelPolicy.appearanceOf(Team.SPECTATOR, settings));
    }

    @Test
    void forcePacketStartsWithTypeSeven() {
        UUID id = UUID.fromString("00000000-0000-0000-0000-000000000001");
        byte[] packet = ArenaYsmTeamModelPolicy.forcePacket(id, "misc/4_default_controllers", "default");
        assertEquals(ArenaYsmTeamModelPolicy.M2P_FORCE_MODEL, packet[0] & 0xFF);
        assertTrue(packet.length > 17);
    }

    @Test
    void clearPacketIsTypePlusUuid() {
        UUID id = UUID.fromString("00000000-0000-0000-0000-000000000002");
        byte[] packet = ArenaYsmTeamModelPolicy.clearPacket(id);
        ByteArrayOutputStream expected = new ByteArrayOutputStream();
        expected.write(ArenaYsmTeamModelPolicy.M2P_CLEAR_FORCE);
        ArenaYsmTeamModelPolicy.writeUuid(expected, id);
        assertArrayEquals(expected.toByteArray(), packet);
        assertEquals(17, packet.length);
    }
}
