package com.tacz.guns.csgo.client.hud;

import java.util.List;

/**
 * How far from the middle of the window a marker can go in every direction without touching another part.
 *
 * <p>The way around is smooth: each value is the least of its neighbourhood, averaged over the same
 * neighbourhood. That is never more than the free way itself, and a marker that runs along the edge
 * while a player turns does not jump at the corner of a panel.
 */
public final class FreeEdge {
    private static final int STEPS = 180;
    private static final int SPREAD = 5;

    private final float[] reach = new float[STEPS];

    /**
     * @param left what the marker covers around the point that is moved, to each side
     */
    public FreeEdge(int width, int height, List<Rect> taken, int left, int up, int right, int down) {
        float cx = width / 2.0f;
        float cy = height / 2.0f;
        float[] free = new float[STEPS];
        for (int i = 0; i < STEPS; i++) {
            double angle = 2.0 * Math.PI * i / STEPS;
            float dx = (float) Math.cos(angle);
            float dy = (float) Math.sin(angle);
            free[i] = Math.max(0.0f, Math.min(dx > 0 ? (width - right - cx) / dx : dx < 0 ? (left - cx) / dx : Float.MAX_VALUE,
                    dy > 0 ? (height - down - cy) / dy : dy < 0 ? (up - cy) / dy : Float.MAX_VALUE));
        }
        for (Rect r : taken) {
            if (r.empty()) continue;
            float x1 = r.x() - right - cx;
            float x2 = r.right() + left - cx;
            float y1 = r.y() - down - cy;
            float y2 = r.bottom() + up - cy;
            for (int i = 0; i < STEPS; i++) {
                double angle = 2.0 * Math.PI * i / STEPS;
                free[i] = Math.min(free[i], enter(x1, y1, x2, y2, (float) Math.cos(angle), (float) Math.sin(angle)));
            }
            // A corner between two of the directions counts for both of them.
            corner(free, x1, y1);
            corner(free, x2, y1);
            corner(free, x1, y2);
            corner(free, x2, y2);
        }
        float[] least = new float[STEPS];
        for (int i = 0; i < STEPS; i++) {
            least[i] = Float.MAX_VALUE;
            for (int k = -SPREAD; k <= SPREAD; k++) least[i] = Math.min(least[i], free[Math.floorMod(i + k, STEPS)]);
        }
        for (int i = 0; i < STEPS; i++) {
            float sum = 0.0f;
            for (int k = -SPREAD; k <= SPREAD; k++) sum += least[Math.floorMod(i + k, STEPS)];
            reach[i] = sum / (2 * SPREAD + 1);
        }
    }

    /** Where a ray from the origin enters the box; 0 when it begins inside, never when it passes by. */
    private static float enter(float x1, float y1, float x2, float y2, float dx, float dy) {
        float from = 0.0f;
        float to = Float.MAX_VALUE;
        if (Math.abs(dx) < 1.0e-6f) {
            if (x1 >= 0 || x2 <= 0) return Float.MAX_VALUE;
        } else {
            from = Math.max(from, Math.min(x1 / dx, x2 / dx));
            to = Math.min(to, Math.max(x1 / dx, x2 / dx));
        }
        if (Math.abs(dy) < 1.0e-6f) {
            if (y1 >= 0 || y2 <= 0) return Float.MAX_VALUE;
        } else {
            from = Math.max(from, Math.min(y1 / dy, y2 / dy));
            to = Math.min(to, Math.max(y1 / dy, y2 / dy));
        }
        return from < to ? from : Float.MAX_VALUE;
    }

    private static void corner(float[] free, float x, float y) {
        float at = position(x, y);
        float far = (float) Math.hypot(x, y);
        int before = (int) at % STEPS;
        int after = (before + 1) % STEPS;
        free[before] = Math.min(free[before], far);
        free[after] = Math.min(free[after], far);
    }

    private static float position(float dx, float dy) {
        double turn = Math.atan2(dy, dx) / (2.0 * Math.PI);
        return (float) ((turn < 0 ? turn + 1 : turn) * STEPS);
    }

    /** The free way in pixels in the direction {@code (dx, dy)}, y counts downwards. */
    public float in(float dx, float dy) {
        float at = position(dx, dy);
        int before = (int) at;
        float part = at - before;
        return reach[before % STEPS] * (1.0f - part) + reach[(before + 1) % STEPS] * part;
    }
}
