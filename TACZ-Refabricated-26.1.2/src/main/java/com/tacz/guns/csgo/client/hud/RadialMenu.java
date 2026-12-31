package com.tacz.guns.csgo.client.hud;

/** What the mouse does while a round menu with eight fields is held open. Lengths are the ones of a window of 1920 x 1080. */
public final class RadialMenu {
    public static final int FIELDS = 8;
    public static final float RADIUS = 268.0f;
    /** cl_radialmenu_deadzone_size: so far from the middle nothing is chosen. */
    private static final float NOTHING = 0.4f * RADIUS;
    /** cl_radial_coyote_time: a field that was just left still counts. */
    private static final long LENIENT_NANOS = 150_000_000L;
    /** cl_radial_menu_tap_duration. */
    private static final long TAP_NANOS = 200_000_000L;
    /** Nobody sees the menu flash up when they tap. */
    private static final long SHOWN_NANOS = 100_000_000L;

    /** What letting go of the key means: a field from 0 on, or one of these. */
    public static final int TAPPED = -1;
    public static final int NONE = -2;

    private boolean open;
    private long since;
    private float x;
    private float y;
    private int last = NONE;
    private long lastAt;

    public void open(long now) {
        open = true;
        since = now;
        x = 0.0f;
        y = 0.0f;
        last = NONE;
    }

    public void close() { open = false; }

    public boolean isOpen() { return open; }

    public boolean shows(long now) { return open && (now - since >= SHOWN_NANOS || chosen() >= 0); }

    /** The mouse was moved; y goes down. */
    public void move(double dx, double dy, long now) {
        x += (float) dx;
        y += (float) dy;
        float out = (float) Math.hypot(x, y);
        if (out > RADIUS) {
            x *= RADIUS / out;
            y *= RADIUS / out;
        }
        int field = chosen();
        if (field < 0) return;
        last = field;
        lastAt = now;
    }

    /** The field under the mouse, counted from the top to the right, or {@link #NONE}. */
    public int chosen() {
        if (Math.hypot(x, y) <= NOTHING) return NONE;
        return Math.floorMod((int) Math.round(Math.atan2(x, -y) / (2.0 * Math.PI) * FIELDS), FIELDS);
    }

    /** The key was let go. */
    public int release(long now) {
        open = false;
        int field = chosen();
        if (field >= 0) return field;
        if (last >= 0) return now - lastAt <= LENIENT_NANOS ? last : NONE;
        return now - since <= TAP_NANOS ? TAPPED : NONE;
    }
}
