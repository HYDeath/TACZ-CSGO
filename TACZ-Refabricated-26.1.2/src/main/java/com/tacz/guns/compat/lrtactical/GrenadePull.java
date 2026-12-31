package com.tacz.guns.compat.lrtactical;

/**
 * The CS2 way to throw: a mouse button pulls the pin, and the grenade leaves the hand when no button is
 * down any more. The buttons that were down last decide how hard: left full, right underhand, both halfway.
 */
final class GrenadePull {
    /** Nobody lets go of two buttons in the same tick. */
    private static final int TOGETHER_TICKS = 3;
    private static final float DRAW_BACK_PER_TICK = 0.25f;

    private boolean pulled;
    private Object id;
    private int slot = -1;
    private int tick;
    private int pulledAt;
    private int leftAt;
    private int rightAt;
    private float drawnBack;
    private float drawnBackBefore;

    /** A button went down with this grenade in the hand. */
    void press(Object grenade, int inSlot, boolean right) {
        if (!holds(grenade, inSlot)) {
            pulled = true;
            id = grenade;
            slot = inSlot;
            leftAt = rightAt = tick - TOGETHER_TICKS;
            pulledAt = tick;
        }
        if (right) rightAt = tick;
        else leftAt = tick;
    }

    /** For how many ticks the pin is out. */
    int held() {
        return pulled ? tick - pulledAt : 0;
    }

    boolean pulled() {
        return pulled;
    }

    boolean holds(Object grenade, int inSlot) {
        return pulled && slot == inSlot && grenade.equals(id);
    }

    /** @return the speed to throw with now, or 0 */
    float tick(boolean left, boolean right) {
        tick++;
        drawnBackBefore = drawnBack;
        drawnBack = Math.clamp(drawnBack + (pulled ? DRAW_BACK_PER_TICK : -DRAW_BACK_PER_TICK), 0.0f, 1.0f);
        if (!pulled) return 0.0f;
        if (left) leftAt = tick;
        if (right) rightAt = tick;
        if (left || right) return 0.0f;
        pulled = false;
        drawnBack = 0.0f;
        int last = Math.max(leftAt, rightAt);
        return ThrowForce.speed(last - leftAt < TOGETHER_TICKS, last - rightAt < TOGETHER_TICKS);
    }

    /** The pin goes back in and the grenade stays in the hand. */
    void cancel() {
        pulled = false;
    }

    /** How far the hand is drawn back, 0 to 1. */
    float drawnBack(float partialTick) {
        return drawnBackBefore + (drawnBack - drawnBackBefore) * partialTick;
    }
}
