package com.tacz.guns.compat.lrtactical;

/** Throw speeds: left button 3.5, right button 1, both together halfway. */
public final class ThrowForce {
    public static final float LEFT = 3.5f;
    public static final float RIGHT = 1.0f;
    public static final float BOTH = (LEFT + RIGHT) / 2.0f;

    private ThrowForce() {}

    public static float speed(boolean rightClick) {
        return rightClick ? RIGHT : LEFT;
    }

    public static float speed(boolean left, boolean right) {
        return left && right ? BOTH : speed(right);
    }
}
