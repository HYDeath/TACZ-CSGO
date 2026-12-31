package com.tacz.guns.client.sound;

import com.tacz.guns.api.client.animation.AnimationController.TimedSound;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HandSoundsTest {
    private static TimedSound sound(double seconds, String id) { return new TimedSound(seconds, Identifier.parse(id)); }

    /** cs2_wt has the bolt of the AWP in the animation of the shot, cs2guns only the shot itself. */
    @Test
    void theBoltAfterAShotButNotTheShot() {
        List<TimedSound> awp = List.of(sound(0.47, "cs2_wt:gun/awp/awp_boltback"), sound(0.77, "cs2_wt:gun/awp/awp_boltforward"));
        assertEquals(awp, HandSounds.bolt(awp));
        assertTrue(HandSounds.bolt(List.of(sound(0.0, "cs2guns:cs_awp_shoot_bolt"), sound(0.03, "tacz:fire_first"))).isEmpty());
        assertEquals(1, HandSounds.bolt(List.of(sound(0.15, "cs2_wt:gun/mag7/mag7_pump_back"), sound(0.6, "tacz:m870/12_gauge_shotgun_shell_drop"))).size());
    }

    /** The names are those of the server's HandSoundTest. */
    @Test
    void whichAnimation() {
        assertTrue(HandSounds.is("hands_reload_empty"));
        assertFalse(HandSounds.is("shoot_3p"));
        assertEquals(List.of("reload_empty", "reload_tactical"), HandSounds.animations("reload_empty", false));
        assertEquals(List.of("reload_intro"), HandSounds.animations("reload", true));
        assertEquals(List.of("reload_loop"), HandSounds.animations("shell", true));
        assertEquals(List.of("reload_end"), HandSounds.animations("reload_end", true));
        assertEquals(List.of("draw"), HandSounds.animations("draw", false));
        assertTrue(HandSounds.animations("stop", false).isEmpty());
        assertTrue(HandSounds.animations("something new", false).isEmpty());
    }
}
