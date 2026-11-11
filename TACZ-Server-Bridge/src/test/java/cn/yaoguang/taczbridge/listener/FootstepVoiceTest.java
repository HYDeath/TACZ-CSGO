package cn.yaoguang.taczbridge.listener;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FootstepVoiceTest {
    @Test
    void upstairsIsMuffledAndDownstairsIsCrisp() {
        FootstepVoice.Mix same = FootstepVoice.vertical(64.0, 64.5);
        assertEquals(1.0f, same.volumeMul(), 0.0001f);
        assertEquals(1.0f, same.pitch(), 0.0001f);
        FootstepVoice.Mix up = FootstepVoice.vertical(68.0, 64.0);
        assertEquals(0.8f, up.volumeMul(), 0.0001f);
        assertEquals(0.75f, up.pitch(), 0.0001f);
        FootstepVoice.Mix down = FootstepVoice.vertical(60.0, 64.0);
        assertEquals(1.0f, down.volumeMul(), 0.0001f);
        assertEquals(1.15f, down.pitch(), 0.0001f);
    }
}
