package cn.yaoguang.csgoarena.visual;

import cn.yaoguang.csgoarena.domain.Match;
import cn.yaoguang.csgoarena.domain.RoomDefinition;
import cn.yaoguang.csgoarena.domain.Team;
import cn.yaoguang.csgoarena.service.RoomSession;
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
        assertEquals("texture", appearance.textureId());
    }

    @Test
    void anOldConfigGetsTheTextureThatExists() {
        String old = "ysm-team-models:\n  enabled: true\n  t-model: misc/4_default_controllers\n  t-texture: default\n  ct-model: misc/3_default_boy\n  ct-texture: blue\n";
        String corrected = ArenaYsmTeamModelPolicy.withExistingTexture(old);
        assertEquals(old.replace("t-texture: default", "t-texture: texture"), corrected);
        assertEquals(corrected, ArenaYsmTeamModelPolicy.withExistingTexture(corrected));
        assertEquals(old.replace("t-texture: default", "t-texture: texture").replace("\n", "\r\n"),
                ArenaYsmTeamModelPolicy.withExistingTexture(old.replace("\n", "\r\n")));
        assertEquals("  t-model: 'misc/4_default_controllers' # T\n  # which\n  t-texture: \"texture\" # one\n",
                ArenaYsmTeamModelPolicy.withExistingTexture("  t-model: 'misc/4_default_controllers' # T\n  # which\n  t-texture: \"default\" # one\n"));
    }

    @Test
    void whatTheOwnerChoseStays() {
        for (String own : new String[]{"  t-model: misc/my_own\n  t-texture: default\n", "  t-model: misc/4_default_controllers\n  t-texture: default_red\n",
                "  t-model: misc/4_default_controllers\n  t-texture: red\n  ct-model: misc/3_default_boy\n  ct-texture: default\n"}) {
            assertEquals(own, ArenaYsmTeamModelPolicy.withExistingTexture(own));
        }
    }

    @Test
    void mapsCtToBoyModel() {
        ArenaYsmTeamModelPolicy.Appearance appearance = ArenaYsmTeamModelPolicy.appearanceOf(Team.CT, settings);
        assertEquals("misc/3_default_boy", appearance.modelId());
        assertEquals("blue", appearance.textureId());
    }

    @Test
    void theTeamModelStaysOnUntilTheMatchIsDecided() {
        RoomSession session = new RoomSession(UUID.randomUUID(), new RoomDefinition("de_test", "world", 2, 10, 5));
        session.setMatch(new Match("one", session.id(), session.def().rules()));
        assertEquals("misc/3_default_boy", ArenaYsmTeamModelPolicy.appearanceIn(session, Team.CT, settings).modelId());
        session.setDecided(true);
        assertNull(ArenaYsmTeamModelPolicy.appearanceIn(session, Team.CT, settings));
        assertNull(ArenaYsmTeamModelPolicy.appearanceIn(session, Team.T, settings));
        session.setMatch(new Match("two", session.id(), session.def().rules()));
        assertEquals("misc/4_default_controllers", ArenaYsmTeamModelPolicy.appearanceIn(session, Team.T, settings).modelId());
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
