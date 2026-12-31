package com.tacz.guns.client.bridge;

import java.util.List;

/**
 * What a burning floor looks like, as quads and without the game: a scorched patch and a glow on the floor, low flames
 * all over what burns, one or two higher ones in every place, the highest in the middle of the fire and only at its
 * beginning, embers and thin dark smoke above.
 * <p>
 * Whoever stands within {@link #REACH} of a place is hurt (Cs2Inferno on the server), so the flames are that wide and
 * no wider. How high they are, how long the scorched patch stays, the embers and the smoke are our own numbers.
 */
final class FirePicture {
    /** inferno_flame_spacing / 2, as Cs2Inferno.REACH. */
    static final float REACH = 42 * 0.0254f / 2;
    /** inferno_flame_lifetime and _incendiary. */
    static final float LASTS = 7.0f;
    static final float LASTS_INCENDIARY = 5.5f;
    /** Seconds a flame takes to rise and to go out. */
    static final float RISE = 0.25f;
    static final float FADE = 0.6f;
    /** Seconds the scorched patch stays as it is and then takes to fade. */
    static final float SCORCHED = 8.0f;
    static final float SCORCH_FADES = 6.0f;
    /** Seconds of a puff of steam where a smoke has put a flame out. */
    static final float STEAM = 0.9f;
    /** How far the glow and the patch reach on open floor. */
    static final float WIDE = 0.8f;
    /** The dark smoke is never denser than this in one puff, and at most three lie one behind the other. */
    static final float SMOKE = 0.13f;
    static final float SMOKE_INCENDIARY = 0.07f;
    private static final float FAR = 96.0f;
    private static final float NEAR_ONLY = 28.0f;

    private static final int FRAMES = 16;
    private static final float U = 1.0f / 1024;
    private static final float V = 1.0f / 704;
    private static final int KIND = 288;
    private static final int SHAPES = 576;

    interface Quads {
        /** @param color as 0xAARRGGBB */
        void vertex(float x, float y, float z, float u, float v, int color);
    }

    /** One fire. Times are seconds on the clock of whoever asks. */
    static final class Fire {
        final boolean incendiary;
        final int seed;
        final int most;
        final float[] x;
        final float[] y;
        final float[] z;
        /** NaN for a flame that is not there. */
        final double[] born;
        /** Infinite while nothing has put it out. */
        final double[] outAt;
        /**
         * How far around each place, to -x, +x, -z and +z: first the same floor goes on, for what lies on it, then how
         * far flames go on, over a step but not into a wall. At most {@link #WIDE}.
         */
        final float[][] open;
        final double begins;
        double endsAt;

        Fire(boolean incendiary, int seed, int most, double now, double seconds) {
            this.incendiary = incendiary;
            this.seed = seed;
            this.most = most;
            x = new float[most];
            y = new float[most];
            z = new float[most];
            born = new double[most];
            outAt = new double[most];
            open = new float[most][];
            java.util.Arrays.fill(born, Double.NaN);
            java.util.Arrays.fill(outAt, Double.POSITIVE_INFINITY);
            endsAt = now + seconds;
            begins = endsAt - (incendiary ? LASTS_INCENDIARY : LASTS);
        }

        void add(int number, float atX, float atY, float atZ, float[] floor, double now) {
            x[number] = atX;
            y[number] = atY;
            z[number] = atZ;
            open[number] = floor;
            born[number] = now;
        }

        boolean is(int number) { return !Double.isNaN(born[number]); }

        double end(int number) { return Math.min(endsAt, outAt[number]); }

        /** Nothing burns any more; the patch may still be there. */
        boolean out(double now) { return now >= endsAt; }

        boolean gone(double now) { return now >= endsAt + SCORCHED + SCORCH_FADES; }
    }

    /** Places of all fires, the farthest first: how far as float bits, then which. */
    private long[] order = new long[256];
    private float rightX;
    private float rightZ;
    private Quads out;

    /**
     * @param high with embers and dark smoke
     * @param calm for whoever has turned flashes off: slow flames, nothing flickers
     * @param light how bright the world is where the eye is, 0 to 1, for the steam
     * @return how many places burn in the picture
     */
    int build(List<Fire> fires, double now, double eyeX, double eyeY, double eyeZ, float yaw, boolean high, boolean calm, float light, Quads out) {
        this.out = out;
        double turn = Math.toRadians(yaw);
        rightX = (float) -Math.cos(turn);
        rightZ = (float) -Math.sin(turn);
        float aheadX = (float) -Math.sin(turn);
        float aheadZ = (float) Math.cos(turn);
        int count = 0;
        // The patches first: no light of the floor lies under the soot of the next place.
        for (int f = 0; f < fires.size(); f++) {
            Fire fire = fires.get(f);
            if (fire.most * (f + 1) > order.length) order = java.util.Arrays.copyOf(order, 2 * fire.most * (f + 1));
            for (int i = 0; i < fire.most; i++) {
                if (!fire.is(i)) continue;
                float x = (float) (fire.x[i] - eyeX);
                float y = (float) (fire.y[i] - eyeY);
                float z = (float) (fire.z[i] - eyeZ);
                float ahead = x * aheadX + z * aheadZ;
                if (ahead < -2.0f && Math.abs(y) < 8.0f || x * x + z * z > FAR * FAR) continue;
                scorch(fire, i, now, x, y, z);
                if (now < Math.max(fire.end(i), fire.outAt[i] + STEAM)) order[count++] = (long) (0x7FFFFFFF - Float.floatToIntBits(Math.max(0.0f, ahead + 8.0f))) << 32 | f << 8 | i;
            }
        }
        java.util.Arrays.sort(order, 0, count);
        for (int k = 0; k < count; k++) {
            Fire fire = fires.get((int) order[k] >> 8);
            int i = (int) order[k] & 0xFF;
            glow(fire, i, now, (float) (fire.x[i] - eyeX), (float) (fire.y[i] - eyeY), (float) (fire.z[i] - eyeZ), calm);
        }
        for (int k = 0; k < count; k++) {
            Fire fire = fires.get((int) order[k] >> 8);
            int i = (int) order[k] & 0xFF;
            place(fire, i, now, (float) (fire.x[i] - eyeX), (float) (fire.y[i] - eyeY), (float) (fire.z[i] - eyeZ), aheadX, aheadZ, high, calm, light);
        }
        return count;
    }

    // ── On the floor ──

    private void scorch(Fire fire, int i, double now, float x, float y, float z) {
        int seed = fire.seed + i * 7;
        float age = (float) (now - fire.born[i]);
        float over = (float) (now - fire.end(i));
        float scorched = Math.min(1.0f, age / 4.0f) * (over <= SCORCHED ? 1.0f : 1.0f - (over - SCORCHED) / SCORCH_FADES);
        if (scorched > 0.0f) flat(x, y + 0.008f + 0.0005f * i, z, fire.open[i], 1.0f, 128 + 128 * (seed & 1), color(0x120D0A, 0.62f * scorched));
    }

    private void glow(Fire fire, int i, double now, float x, float y, float z, boolean calm) {
        int seed = fire.seed + i * 7;
        float burning = strength((float) (now - fire.born[i]), (float) (fire.end(i) - now));
        if (burning <= 0.0f) return;
        float flicker = calm ? 1.0f : 0.88f + 0.12f * (float) Math.sin(now * 11.0 + seed);
        flat(x, y + 0.018f + 0.0005f * i, z, fire.open[i], 1.0f, 0, color(fire.incendiary ? 0xFFC878 : 0xFF7A24, 0.9f * burning * flicker));
    }

    /** From 0 to 1: it rises, burns and goes out. */
    static float strength(float age, float left) {
        return left <= 0.0f || age < 0.0f ? 0.0f : Math.min(1.0f, age / RISE) * Math.min(1.0f, left / FADE);
    }

    private void flat(float x, float y, float z, float[] open, float size, int u, int color) {
        float x0 = -open[0] * size, x1 = open[1] * size, z0 = -open[2] * size, z1 = open[3] * size;
        vertex(x + x0, y, z + z0, u + 64 + 64 * x0 / WIDE, SHAPES + 64 + 64 * z0 / WIDE, color);
        vertex(x + x0, y, z + z1, u + 64 + 64 * x0 / WIDE, SHAPES + 64 + 64 * z1 / WIDE, color);
        vertex(x + x1, y, z + z1, u + 64 + 64 * x1 / WIDE, SHAPES + 64 + 64 * z1 / WIDE, color);
        vertex(x + x1, y, z + z0, u + 64 + 64 * x1 / WIDE, SHAPES + 64 + 64 * z0 / WIDE, color);
    }

    // ── Above it ──

    private void place(Fire fire, int i, double now, float x, float y, float z, float aheadX, float aheadZ, boolean high, boolean calm, float light) {
        int seed = fire.seed + i * 7;
        float age = (float) (now - fire.born[i]);
        float burning = strength(age, (float) (fire.end(i) - now));
        boolean near = x * x + z * z < NEAR_ONLY * NEAR_ONLY;
        if (burning > 0.0f) {
            float size = 0.25f + 0.75f * burning;
            float middle = middle(fire, i);
            int kind = fire.incendiary ? KIND : 0;
            // It gets small rather than thin.
            int white = color(0xFFFFFF, Math.min(1.0f, burning * 1.8f));
            float speed = calm ? 7.0f : 20.0f;
            // Behind, in the middle, in front: a strip as wide as it burns, the higher ones, a strip again.
            float[] open = fire.open[i];
            float back = Math.min(0.26f, reach(open, 0.0f, 0.0f, aheadX, aheadZ));
            float front = -Math.min(0.22f, reach(open, 0.0f, 0.0f, -aheadX, -aheadZ));
            float lowest = (0.40f + 0.16f * middle) * size;
            strip(open, x, y, z, aheadX * back, aheadZ * back, across(back), lowest * 1.12f, frame(age, speed, seed + 5), (seed & 2) == 0, kind, white);
            float tall = height(fire, i, now) * size;
            if (middle > 0.35f) {
                float beside = (seed % 5 - 2) * 0.07f;
                flame(open, x, y, z, rightX * beside + aheadX * back * 0.4f, rightZ * beside + aheadZ * back * 0.4f, REACH * 0.75f, tall * 0.72f, frame(age, speed, seed + 9), (seed & 1) != 0, kind + ((seed >> 1 & 1) == 0 ? 96 : 0), white);
            }
            flame(open, x, y, z, 0.0f, 0.0f, REACH, tall, frame(age, speed, seed), (seed & 1) == 0, kind + ((seed >> 1 & 1) == 0 ? 0 : 96), white);
            strip(open, x, y, z, aheadX * front, aheadZ * front, across(front), lowest * (0.85f + 0.06f * (seed % 5)), frame(age, speed, seed + 12), (seed & 4) == 0, kind, white);
            if (high && near) {
                if (i % (fire.incendiary ? 6 : 3) == 0) smoke(fire, seed, age, burning, x, y, z);
                ember(fire, seed, age, burning, x, y, z);
            }
        }
        float steam = (float) (now - fire.outAt[i] + FADE);
        if (steam > 0.0f && steam < STEAM + FADE) {
            float part = steam / (STEAM + FADE);
            float half = 0.35f + 0.55f * part;
            int grey = (int) (255 * (0.12f + 0.80f * light));
            puff(x, y + 0.3f + 1.3f * part, z, half, 384 + 128 * (seed & 1), color(grey << 16 | grey << 8 | grey, 0.34f * Math.min(1.0f, part * 6.0f) * (1.0f - part)));
        }
    }

    /** 1 in the middle of the fire, 0 at the rim of the widest one. */
    static float middle(Fire fire, int i) {
        if (!fire.is(0)) return 0.5f;
        float far = (float) Math.hypot(fire.x[i] - fire.x[0], fire.z[i] - fire.z[0]);
        return Math.max(0.0f, 1.0f - far / ((fire.incendiary ? 110 : 150) * 0.0254f));
    }

    /** A pillar where the bottle broke, that has sunk after three seconds; low at the rim. */
    static float height(Fire fire, int i, double now) {
        float middle = middle(fire, i);
        float past = Math.clamp((float) (now - fire.begins) / 3.0f, 0.0f, 1.0f);
        float pillar = Math.max(0.0f, middle - 0.55f) / 0.45f * (1.0f - past * past * (3.0f - 2.0f * past));
        return 0.72f + 0.55f * middle + 1.05f * pillar;
    }

    /** How far it burns this way from a point beside the place: as far as it hurts, but not into a wall or past an edge. */
    static float reach(float[] open, float fromX, float fromZ, float x, float z) {
        float far = REACH;
        if (x < -0.01f) far = Math.min(far, (open[4] + fromX) / -x);
        if (x > 0.01f) far = Math.min(far, (open[5] - fromX) / x);
        if (z < -0.01f) far = Math.min(far, (open[6] + fromZ) / -z);
        if (z > 0.01f) far = Math.min(far, (open[7] - fromZ) / z);
        return Math.max(0.0f, far);
    }

    /** What is left of the width this far from the middle of a circle. */
    private static float across(float far) { return (float) Math.sqrt(1.0f - far * far / (REACH * REACH)); }

    private static int frame(float age, float speed, int seed) { return Math.floorMod((int) (age * speed) + seed, FRAMES); }

    private void flame(float[] open, float x, float y, float z, float fromX, float fromZ, float most, float height, int frame, boolean mirrored, int v, int color) {
        // Its own picture is empty at both sides.
        float half = Math.min(most, 0.1f + Math.min(reach(open, fromX, fromZ, -rightX, -rightZ), reach(open, fromX, fromZ, rightX, rightZ)));
        upright(x + fromX, y, z + fromZ, half, half, height, frame * 64 + 0.5f, frame * 64 + 63.5f, mirrored, v + 0.5f, v + 95.5f, color);
    }

    private void strip(float[] open, float x, float y, float z, float fromX, float fromZ, float across, float height, int frame, boolean mirrored, int kind, int color) {
        float left = Math.min(REACH * across, reach(open, fromX, fromZ, -rightX, -rightZ));
        float right = Math.min(REACH * across, reach(open, fromX, fromZ, rightX, rightZ));
        float u = frame % 8 * 128 + 64;
        float v = kind + 192 + frame / 8 * 48;
        // Cut off at a wall, not pressed together.
        float a = mirrored ? right : left, b = mirrored ? left : right;
        upright(x + fromX, y, z + fromZ, left, right, height, u - 63.5f * a / (REACH * across), u + 63.5f * b / (REACH * across), mirrored, v + 0.5f, v + 47.5f, color);
    }

    private void upright(float x, float y, float z, float left, float right, float height, float u0, float u1, boolean mirrored, float v0, float v1, int color) {
        float a = mirrored ? u1 : u0, b = mirrored ? u0 : u1;
        vertex(x - rightX * left, y, z - rightZ * left, a, v1, color);
        vertex(x + rightX * right, y, z + rightZ * right, b, v1, color);
        vertex(x + rightX * right, y + height, z + rightZ * right, b, v0, color);
        vertex(x - rightX * left, y + height, z - rightZ * left, a, v0, color);
    }

    private void smoke(Fire fire, int seed, float age, float burning, float x, float y, float z) {
        float round = 2.4f;
        float part = (age / round + (seed * 0.37f % 1.0f)) % 1.0f;
        if (age < part * round) return;
        float half = 0.32f + 0.55f * part;
        float seen = (fire.incendiary ? SMOKE_INCENDIARY : SMOKE) * Math.min(1.0f, part * 5.0f) * (1.0f - part) * 1.25f * burning;
        puff(x + 0.25f * part, y + 1.1f + 2.0f * part, z + 0.12f * part, half, 384 + 128 * (seed & 1), color(0x1C1917, Math.min(seen, SMOKE)));
    }

    private void ember(Fire fire, int seed, float age, float burning, float x, float y, float z) {
        float round = 0.9f + 0.13f * (seed % 5);
        float turns = age / round + seed * 0.61f;
        float part = turns % 1.0f;
        int which = (int) turns * 31 + seed;
        if (age < part * round || (which & 3) == 0) return;
        float side = ((which >> 2 & 7) - 3.5f) * 0.1f;
        float sway = side + 0.10f * (float) Math.sin(part * 7.0f + which);
        puff(x + rightX * sway, y + 0.35f + 1.5f * part, z + rightZ * sway, 0.022f + 0.012f * (which & 1), 640, 32, color(fire.incendiary ? 0xFFE6A0 : 0xFFA848, burning * Math.min(1.0f, 2.2f * (1.0f - part))));
    }

    private void puff(float x, float y, float z, float half, int u, int color) { puff(x, y, z, half, u, 128, color); }

    private void puff(float x, float y, float z, float half, int u, int size, int color) {
        if (color >>> 24 == 0) return;
        upright(x, y - half, z, half, half, 2.0f * half, u + 0.5f, u + size - 0.5f, false, SHAPES + 0.5f, SHAPES + size - 0.5f, color);
    }

    private static int color(int rgb, float alpha) { return (int) (255.0f * Math.clamp(alpha, 0.0f, 1.0f)) << 24 | rgb; }

    private void vertex(float x, float y, float z, float u, float v, int color) { out.vertex(x, y, z, u * U, v * V, color); }
}
