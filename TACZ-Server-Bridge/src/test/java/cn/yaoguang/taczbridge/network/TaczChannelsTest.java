package cn.yaoguang.taczbridge.network;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaczChannelsTest {
    @Test
    void aKeyThatIsNotHeldIsNoSignOfAPlayer() {
        for (String channel : new String[]{TaczChannels.C2S_CSGO_WALK, TaczChannels.C2S_AIM, TaczChannels.C2S_CSGO_PIN}) {
            assertFalse(TaczChannels.isKeyPress(channel, new byte[]{0}), channel);
            assertTrue(TaczChannels.isKeyPress(channel, new byte[]{1}), channel);
            assertFalse(TaczChannels.isKeyPress(channel, new byte[0]), channel);
        }
    }

    @Test
    void whatAClientDoesByItselfIsNone() {
        assertFalse(TaczChannels.isKeyPress(TaczChannels.C2S_RELOAD, new byte[0]));
        assertFalse(TaczChannels.isKeyPress(TaczChannels.C2S_CSGO_ACTION, new byte[]{1}));
        assertTrue(TaczChannels.isKeyPress(TaczChannels.C2S_SHOOT, new byte[0]));
        assertFalse(TaczChannels.isKeyPress(null, null));
    }

    /** By this channel a client sees that the server has the mod itself, and then sends its guns as they are. We could not read them. */
    @Test
    void theColourOfALaserIsNeverOurs() throws ReflectiveOperationException {
        for (var field : TaczChannels.class.getFields()) {
            if (field.getType() == String.class) assertFalse("tacz:c2s_laser_color".equals(field.get(null)), field.getName());
        }
        assertFalse(TaczChannels.isKnownC2S("tacz:c2s_laser_color"));
    }
}
