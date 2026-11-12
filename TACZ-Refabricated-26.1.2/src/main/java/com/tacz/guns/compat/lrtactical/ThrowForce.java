package com.tacz.guns.compat.lrtactical;

/** Instant throws: left-click 3.5, right-click 1. No hold-to-charge. */
public final class ThrowForce {
    public static final float LEFT = 3.5f;
    public static final float RIGHT = 1.0f;

    private ThrowForce() {}

    public static float speed(boolean rightClick) {
        return rightClick ? RIGHT : LEFT;
    }
}
