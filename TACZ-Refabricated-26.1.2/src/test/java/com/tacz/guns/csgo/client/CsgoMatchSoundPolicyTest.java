package com.tacz.guns.csgo.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsgoMatchSoundPolicyTest {

    @Test
    void keepsCsgoAndGunAudio() {
        assertFalse(CsgoMatchSoundPolicy.shouldMute("tacz", "csgo.flash_ringing"));
        assertFalse(CsgoMatchSoundPolicy.shouldMute("tacz", "csgo.footstep_stone"));
        assertFalse(CsgoMatchSoundPolicy.shouldMute("tacz", "guns/ak47/shoot"));
        assertFalse(CsgoMatchSoundPolicy.shouldMute("lrtactical", "throwable.explode"));
        assertFalse(CsgoMatchSoundPolicy.shouldMute("minecraft", "entity.player.hurt"));
        assertTrue(CsgoMatchSoundPolicy.isOwned("tacz", "csgo.footstep_stone"));
        assertFalse(CsgoMatchSoundPolicy.isOwned("presencefootsteps", "stone"));
    }

    @Test
    void mutesThirdPartyAndVanillaSteps() {
        assertTrue(CsgoMatchSoundPolicy.shouldMute("minecraft", "block.stone.step"));
        assertTrue(CsgoMatchSoundPolicy.shouldMute("minecraft", "entity.player.small_fall"));
        assertTrue(CsgoMatchSoundPolicy.shouldMute("presencefootsteps", "stone"));
        assertTrue(CsgoMatchSoundPolicy.shouldMute("sound_physics_remastered", "reverb"));
        assertTrue(CsgoMatchSoundPolicy.shouldMute("parcool", "action.slide"));
    }
}
