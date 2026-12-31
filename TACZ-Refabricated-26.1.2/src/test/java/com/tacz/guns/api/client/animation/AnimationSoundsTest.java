package com.tacz.guns.api.client.animation;

import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AnimationSoundsTest {
    @Test
    void aFasterReloadSoundsFaster() {
        AnimationSoundChannelContent content = new AnimationSoundChannelContent();
        content.keyframeTimeS = new double[]{0.5, 2.0};
        content.keyframeSoundName = new Identifier[]{Identifier.parse("a:out"), Identifier.parse("a:in")};
        ObjectAnimation reload = new ObjectAnimation("reload_tactical");
        reload.setSoundChannel(new ObjectAnimationSoundChannel(content));
        AnimationController controller = new AnimationController(List.of(reload), (node, type) -> null);
        assertEquals(List.of(0.5, 2.0), controller.sounds("reload_tactical", 0.0).stream().map(AnimationController.TimedSound::seconds).toList());
        assertEquals(List.of(0.25, 1.0), controller.sounds("reload_tactical", 1.0).stream().map(AnimationController.TimedSound::seconds).toList());
        assertTrue(controller.sounds("draw", 0.0).isEmpty());
    }
}
