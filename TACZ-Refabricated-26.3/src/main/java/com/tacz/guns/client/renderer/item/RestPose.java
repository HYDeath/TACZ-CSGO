package com.tacz.guns.client.renderer.item;

/**
 * Whether a gun without any animation is drawn in the first person. As long as the draw animation has not taken over,
 * the model stands in its rest pose: two arms straight up in the middle of the screen. That is left out for a moment,
 * but not for ever, because a gun of a pack may have no animations at all.
 */
final class RestPose {
    private static final long GRACE_MS = 600L;
    /** One slow frame alone may take longer than the time above. */
    private static final int GRACE_FRAMES = 20;
    /** Seen again after such a pause it is another draw, not the same one. */
    private static final long PAUSE_MS = 1_000L;

    private long since;
    private long last;
    private int frames;

    /** @return true when this frame without an animation is left out */
    boolean hides(long now) {
        if (frames == 0 || now - last > PAUSE_MS) {
            since = now;
            frames = 0;
        }
        last = now;
        frames++;
        return now - since < GRACE_MS || frames <= GRACE_FRAMES;
    }

    /** This frame has an animation. */
    void animated() { frames = 0; }
}
