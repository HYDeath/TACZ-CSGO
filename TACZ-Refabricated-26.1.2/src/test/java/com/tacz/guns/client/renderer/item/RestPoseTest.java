package com.tacz.guns.client.renderer.item;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RestPoseTest {
    private final RestPose pose = new RestPose();

    @Test
    void theFramesBeforeTheDrawAnimationAreLeftOut() {
        for (long now = 1_000L; now < 1_600L; now += 16L) assertTrue(pose.hides(now));
    }

    @Test
    void aGunWithoutAnyAnimationIsDrawnInTheEnd() {
        long now = 1_000L;
        while (now < 1_700L) { pose.hides(now); now += 16L; }
        assertFalse(pose.hides(now));
    }

    @Test
    void whatWasLeftOutLongAgoDoesNotCount() {
        assertTrue(pose.hides(1_000L));
        assertTrue(pose.hides(60_000L));
    }

    @Test
    void oneSlowFrameDoesNotUseUpTheTime() {
        assertTrue(pose.hides(1_000L));
        assertTrue(pose.hides(1_900L));
    }

    @Test
    void anAnimationInBetweenBeginsAnew() {
        for (long now = 1_000L; now < 3_000L; now += 16L) pose.hides(now);
        pose.animated();
        assertTrue(pose.hides(3_000L));
    }
}
