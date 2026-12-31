package com.tacz.guns.client.bridge;

import java.util.Arrays;
import java.util.List;

/**
 * The puffs of all smokes in one frame: one for every cell that can be seen, the farthest first. A puff is solid in its
 * middle, so what lies behind {@link #ENOUGH} blocks of smoke is not drawn at all: neither the inside nor the far side.
 * No Minecraft types.
 */
final class SmokePuffs {
    static final float RADIUS = 1.35f;
    /** Inside this share of its radius a puff lets nothing through (CORE in the script that draws the picture). */
    static final float SOLID = 0.70f;
    static final float ASIDE = 0.20f;
    static final float HIGHER = 0.40f;
    private static final float ASTRAY = 0.12f;
    private static final float DRIFT = 0.05f;
    /** A cell behind so much smoke begins to be left out, and is left out behind {@link #NOTHING}. */
    static final double ENOUGH = 1.7;
    static final double NOTHING = 2.4;
    /** A blast throws no puff further out of its cells than this, its own size included. */
    private static final float FLUNG = 5.0f;
    /** Closer to the eye than this a puff would be cut by the edge of the picture; there the veil takes over. */
    private static final float NEAR = 0.25f;
    private static final float NEAR_FULL = 0.70f;
    /** The colour of the smoke, and of the smoke of each side: a tint and no paint. cl_smoke colours of CS2, a fifth of them. */
    private static final float[] GREY = {0.86f, 0.87f, 0.89f};
    private static final float[][] TINT = {{1.0f, 1.0f, 1.0f}, {1.0f, 0.943f, 0.856f}, {0.897f, 0.964f, 1.0f}};
    /** x, y, z from the eye, the radius, how it is turned, how much of it is there, how high it lies in its smoke (0 to 1), how much the sun is on it. */
    static final int WIDE = 8;

    private float[] puffs = new float[WIDE * 256];
    /** Which of the 8 pictures, +8 when mirrored; then the light, and the side. */
    private int[] kinds = new int[3 * 256];
    private int count;
    private int[] order = {};

    int count() { return count; }

    float get(int puff, int what) { return puffs[WIDE * order[puff] + what]; }

    int picture(int puff) { return kinds[3 * order[puff]]; }

    int light(int puff) { return kinds[3 * order[puff] + 1]; }

    /**
     * @param time   how much of the running tick has passed
     * @param ahead  where the eye looks
     * @param sun    where the sun stands, all 0 when there is none
     * @param drifts whether the puffs move a little
     */
    void build(List<SmokeCloud> clouds, float time, double eyeX, double eyeY, double eyeZ, float[] ahead, float[] sun, boolean drifts) {
        count = 0;
        for (SmokeCloud cloud : clouds) cloud.at(cloud.age + time);
        // What lies behind the eye altogether is not drawn, and hides nothing of what is.
        clouds = clouds.stream().filter(cloud -> cloud.cells.ahead(eyeX, eyeY, eyeZ, ahead) > -FLUNG).toList();
        for (SmokeCloud cloud : clouds) {
            SmokeCells cells = cloud.cells;
            float now = cloud.age + time;
            float low = (float) (cells.lowest() - eyeY);
            float high = Math.max(1.0f, cells.highest() - cells.lowest());
            for (int i = 0; i < cells.count(); i++) {
                float there = cloud.there[i];
                if (there < 0.02f) continue;
                int seed = mix(cloud.seed + 31 * i);
                float x = (float) (cells.x(i) + 0.5 - eyeX) + cloud.aside[2 * i] + ASTRAY * part(seed);
                float y = (float) (cells.y(i) + 0.5 - eyeY) + cloud.higher[i] + ASTRAY * part(seed >> 8);
                float z = (float) (cells.z(i) + 0.5 - eyeZ) + cloud.aside[2 * i + 1] + ASTRAY * part(seed >> 16);
                float outX = (float) (cells.x(i) + 0.5 - cloud.x);
                float outZ = (float) (cells.z(i) + 0.5 - cloud.z);
                float out = Math.max(0.5f, (float) Math.sqrt(outX * outX + outZ * outZ));
                outX /= out;
                outZ /= out;
                float radius = RADIUS;
                float late = 1.0f - cloud.coming[i];
                float gone = cloud.going[i];
                boolean flying = cloud.flying(now);
                if (cloud.apart >= 0 && now >= cloud.apart) {
                    // Away from the blast, and back from there.
                    float bx = (float) (cells.x(i) + 0.5 - cloud.blast[0]);
                    float by = (float) (cells.y(i) + 0.9 - cloud.blast[1]);
                    float bz = (float) (cells.z(i) + 0.5 - cloud.blast[2]);
                    float far = Math.max(0.5f, (float) Math.sqrt(bx * bx + by * by + bz * bz));
                    float push = (flying ? 2.6f * (1.0f - (float) Math.exp((cloud.apart - now) / 2.5f)) : 1.4f * late) / far;
                    x += push * bx;
                    y += push * by;
                    z += push * bz;
                    radius *= 1.0f + 0.3f * (flying ? gone : 0.0f);
                } else {
                    // Out of the grenade.
                    float reach = Math.min(1.3f, out) * late;
                    x -= reach * outX;
                    y -= 0.4f * reach;
                    z -= reach * outZ;
                }
                if (!flying) {
                    x += 0.4f * gone * outX;
                    y += 0.5f * gone;
                    z += 0.4f * gone * outZ;
                }
                radius *= 0.55f + 0.45f * (1.0f - late) + (flying ? 0.0f : 0.25f * gone);
                float turn = 0.40f * part(seed >> 4);
                if (drifts) {
                    float phase = 0.022f * now + 6.2832f * part(seed >> 12);
                    x += DRIFT * (float) Math.sin(phase);
                    y += DRIFT * (float) Math.sin(1.31f * phase + 1.0f);
                    z += DRIFT * (float) Math.cos(0.83f * phase);
                    turn += 0.12f * (float) Math.sin(0.7f * phase + 2.0f);
                }
                // A shot whirls up the puffs beside its way. They get larger and never apart: nobody can look along it.
                for (SmokeCloud.Shot shot : cloud.shots) {
                    float felt = SmokeCloud.felt(shot, now);
                    if (felt <= 0.0f) continue;
                    double px = x + eyeX - shot.x();
                    double py = y + eyeY - shot.y();
                    double pz = z + eyeZ - shot.z();
                    double along = Math.clamp(px * shot.dx() + py * shot.dy() + pz * shot.dz(), 0.0, shot.length());
                    px -= along * shot.dx();
                    py -= along * shot.dy();
                    pz -= along * shot.dz();
                    felt *= 1.0f - (float) Math.sqrt(px * px + py * py + pz * pz) / SmokeCloud.NEAR_SHOT;
                    if (felt <= 0.0f) continue;
                    x += 0.14f * felt * shot.dx();
                    y += 0.14f * felt * shot.dy();
                    z += 0.14f * felt * shot.dz();
                    radius *= 1.0f + 0.16f * felt;
                    turn += (seed & 1 << 24) == 0 ? 0.9f * felt : -0.9f * felt;
                }
                if (x * ahead[0] + y * ahead[1] + z * ahead[2] < -radius) continue;
                float distance = (float) Math.sqrt(x * x + y * y + z * z);
                float shown = there * Math.clamp((distance - NEAR) / (NEAR_FULL - NEAR), 0.0f, 1.0f);
                if (shown < 0.02f) continue;
                shown *= 1.0f - hidden(clouds, eyeX, eyeY, eyeZ, cells.x(i) + 0.5, cells.y(i) + 0.5, cells.z(i) + 0.5);
                if (shown < 0.02f) continue;
                float lit = outX * sun[0] + outZ * sun[2] + 0.5f * sun[1];
                add(x, y, z, radius, turn, shown, (y - low) / high, lit, seed >>> 20 & 15, cloud.light[i], cloud.side);
            }
            for (SmokeCloud.Shot shot : cloud.shots) {
                float part = (now - shot.age()) / SmokeCloud.STIRS;
                if (part < 0.0f || part >= 1.0f) continue;
                // A little smoke is torn along where it comes out, and less thrown back where it goes in.
                if (shot.out() >= 0.0f) torn(cloud, shot, shot.out(), 0.3f + 1.5f * part * (2.0f - part), 0.34f + 0.5f * part, 0.9f * (1.0f - part), eyeX, eyeY, eyeZ, low, high);
                if (shot.in() >= 0.0f) torn(cloud, shot, shot.in(), -0.15f - 0.5f * part, 0.26f + 0.3f * part, 0.7f * (1.0f - part), eyeX, eyeY, eyeZ, low, high);
            }
        }
        sort(ahead);
    }

    private void torn(SmokeCloud cloud, SmokeCloud.Shot shot, float at, float further, float radius, float shown, double eyeX, double eyeY, double eyeZ, float low, float high) {
        float way = at + further;
        float x = (float) (shot.x() + way * shot.dx() - eyeX);
        float y = (float) (shot.y() + way * shot.dy() - eyeY);
        float z = (float) (shot.z() + way * shot.dz() - eyeZ);
        if (x * x + y * y + z * z < 0.5f) return;
        int seed = mix(cloud.seed + shot.age() + Float.floatToRawIntBits(at));
        add(x, y, z, radius, 0.5f * part(seed), shown, (y - low) / high, 0.0f, seed >>> 20 & 15, cloud.light[shot.cell()], cloud.side);
    }

    /** How much of a cell is hidden behind smoke: 0 for a cell in front, 1 for one deep inside. */
    private static float hidden(List<SmokeCloud> clouds, double eyeX, double eyeY, double eyeZ, double x, double y, double z) {
        double dx = x - eyeX;
        double dy = y - eyeY;
        double dz = z - eyeZ;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length <= NEAR_FULL + ENOUGH) return 0.0f;
        // What lies right before the eye is not drawn and hides nothing.
        double from = NEAR_FULL / length;
        double in = 0.0;
        for (SmokeCloud cloud : clouds) {
            in = Math.max(in, cloud.cells.through(eyeX + dx * from, eyeY + dy * from, eyeZ + dz * from, x, y, z, cloud.there, NOTHING + 0.5));
            if (in >= NOTHING + 0.5) return 1.0f;
        }
        // Half of the last block is the cell itself.
        return (float) Math.clamp((in - 0.5 - ENOUGH) / (NOTHING - ENOUGH), 0.0, 1.0);
    }

    private void add(float x, float y, float z, float radius, float turn, float shown, float height, float lit, int picture, int light, int side) {
        if (WIDE * count == puffs.length) {
            puffs = Arrays.copyOf(puffs, 2 * puffs.length);
            kinds = Arrays.copyOf(kinds, 2 * kinds.length);
        }
        float[] all = {x, y, z, radius, turn, shown, height, lit};
        System.arraycopy(all, 0, puffs, WIDE * count, WIDE);
        kinds[3 * count] = picture;
        kinds[3 * count + 1] = light;
        kinds[3 * count + 2] = side;
        count++;
    }

    /** The farthest first. All of them face the eye alike, so none cuts through another. */
    private void sort(float[] ahead) {
        long[] keys = new long[count];
        for (int i = 0; i < count; i++) {
            float depth = puffs[WIDE * i] * ahead[0] + puffs[WIDE * i + 1] * ahead[1] + puffs[WIDE * i + 2] * ahead[2];
            keys[i] = (long) (0x7FFFFFFF - Float.floatToRawIntBits(Math.max(0.0f, depth + 8.0f))) << 32 | i;
        }
        Arrays.sort(keys);
        order = new int[count];
        for (int i = 0; i < count; i++) order[i] = (int) keys[i];
    }

    interface Corner {
        /** @param u where in the picture of all puffs, {@code v} too */
        void at(float x, float y, float z, float u, float v, int color);
    }

    private static final float[] COS = new float[8];
    private static final float[] SIN = new float[8];
    /** Eight corners around the puff as three quads. */
    private static final int[] QUADS = {0, 1, 2, 3, 0, 3, 4, 7, 4, 5, 6, 7};

    static {
        for (int i = 0; i < 8; i++) {
            COS[i] = (float) (Math.cos(Math.PI * (2 * i + 1) / 8.0) / Math.cos(Math.PI / 8.0));
            SIN[i] = (float) (Math.sin(Math.PI * (2 * i + 1) / 8.0) / Math.cos(Math.PI / 8.0));
        }
    }

    /** @param right the direction to the right of the view, {@code up} the one up */
    void corners(int puff, float[] right, float[] up, Corner out) {
        int o = WIDE * order[puff];
        float radius = puffs[o + 3];
        float cos = (float) Math.cos(puffs[o + 4]);
        float sin = (float) Math.sin(puffs[o + 4]);
        int kind = kinds[3 * order[puff]];
        int picture = kind & 7;
        float flip = kind > 7 ? -1.0f : 1.0f;
        for (int corner : QUADS) {
            float r = radius * (COS[corner] * cos - SIN[corner] * sin);
            float u = radius * (COS[corner] * sin + SIN[corner] * cos);
            float dy = r * right[1] + u * up[1];
            // The upper side of a puff is a little brighter than the lower one, and so is the whole smoke.
            float shade = 0.72f + 0.20f * Math.clamp(puffs[o + 6], 0.0f, 1.0f) + 0.06f * dy / radius + 0.08f * puffs[o + 7];
            out.at(puffs[o] + r * right[0] + u * up[0], puffs[o + 1] + dy, puffs[o + 2] + r * right[2] + u * up[2],
                    ((picture & 3) + 0.5f + 0.5f * flip * COS[corner]) / 4.0f, ((picture >> 2) + 0.5f - 0.5f * SIN[corner]) / 2.0f,
                    color(kinds[3 * order[puff] + 2], shade, puffs[o + 5]));
        }
    }

    static int color(int side, float shade, float alpha) {
        float[] tint = TINT[Math.clamp(side, 0, 2)];
        int color = Math.round(255.0f * Math.clamp(alpha, 0.0f, 1.0f)) << 24;
        for (int i = 0; i < 3; i++) color |= Math.round(255.0f * Math.clamp(GREY[i] * tint[i] * shade, 0.0f, 1.0f)) << 16 - 8 * i;
        return color;
    }

    // ── From inside ──

    /** Whether smoke of any of them stands between the eye and a place; so much of it that it would be seen. */
    static boolean between(List<SmokeCloud> clouds, double eyeX, double eyeY, double eyeZ, double x, double y, double z) {
        for (SmokeCloud cloud : clouds) if (cloud.cells.through(eyeX, eyeY, eyeZ, x, y, z, cloud.there, 0.25) >= 0.25) return true;
        return false;
    }

    /**
     * How deep in smoke a place is: 0 outside, a half at the rim, 1 where there is smoke all around. After {@link #build}.
     * Walls count for nothing: whoever stands at one has no less smoke before the eyes.
     */
    static float inside(List<SmokeCloud> clouds, SmokeCloud.World world, double x, double y, double z) {
        int bx = (int) Math.floor(x - 0.5);
        int by = (int) Math.floor(y - 0.5);
        int bz = (int) Math.floor(z - 0.5);
        double all = 0.0;
        double smoke = 0.0;
        for (int corner = 0; corner < 8; corner++) {
            int cx = bx + (corner & 1);
            int cy = by + (corner >> 1 & 1);
            int cz = bz + (corner >> 2);
            double weight = (1.0 - Math.abs(x - 0.5 - cx)) * (1.0 - Math.abs(y - 0.5 - cy)) * (1.0 - Math.abs(z - 0.5 - cz));
            float there = -1.0f;
            for (SmokeCloud cloud : clouds) {
                int number = cloud.cells.number(cx, cy, cz);
                if (number >= 0) there = Math.max(there, cloud.there[number]);
            }
            if (there < 0.0f && world.wall(cx, cy, cz)) continue;
            all += weight;
            smoke += weight * Math.max(0.0f, there);
        }
        return all < 1.0e-6 ? 0.0f : (float) (smoke / all);
    }

    /** Whose smoke is around a place: that of which the most is there, or the first one where there is none. After {@link #build}. */
    static int side(List<SmokeCloud> clouds, double x, double y, double z) {
        int bx = (int) Math.floor(x - 0.5);
        int by = (int) Math.floor(y - 0.5);
        int bz = (int) Math.floor(z - 0.5);
        int side = clouds.getFirst().side;
        double most = 0.0;
        for (SmokeCloud cloud : clouds) {
            double smoke = 0.0;
            for (int corner = 0; corner < 8; corner++) {
                int cx = bx + (corner & 1);
                int cy = by + (corner >> 1 & 1);
                int cz = bz + (corner >> 2);
                int number = cloud.cells.number(cx, cy, cz);
                if (number >= 0) smoke += (1.0 - Math.abs(x - 0.5 - cx)) * (1.0 - Math.abs(y - 0.5 - cy)) * (1.0 - Math.abs(z - 0.5 - cz)) * cloud.there[number];
            }
            if (smoke <= most) continue;
            most = smoke;
            side = cloud.side;
        }
        return side;
    }

    /** One of the puffs that drift by right before the eye. */
    static void wisp(int number, float seconds, float[] right, float[] up, float[] ahead, Corner out) {
        float phase = 0.35f * seconds + 2.4f * number;
        float across = 0.7f * (float) Math.sin(phase);
        float above = 0.35f * (float) Math.cos(0.8f * phase + number);
        float turn = 0.3f * (float) Math.sin(0.5f * phase + 1.0f);
        float cos = (float) Math.cos(turn);
        float sin = (float) Math.sin(turn);
        for (int corner : QUADS) {
            float r = across + 1.9f * (COS[corner] * cos - SIN[corner] * sin);
            float u = above + 1.9f * (COS[corner] * sin + SIN[corner] * cos);
            float far = 0.78f - 0.02f * number;
            out.at(far * ahead[0] + r * right[0] + u * up[0], far * ahead[1] + r * right[1] + u * up[1], far * ahead[2] + r * right[2] + u * up[2],
                    (2 * number + 1.5f + 0.5f * COS[corner]) / 4.0f, (number + 0.5f - 0.5f * SIN[corner]) / 2.0f, 0);
        }
    }

    /** How much the smoke before the eyes hides of everything else. */
    static float veil(float inside) { return SmokeCloud.smooth((inside - 0.55f) / 0.33f); }

    static int mix(int value) {
        int h = value * 0x9E3779B9;
        h ^= h >>> 15;
        h *= 0x85EBCA6B;
        return h ^ h >>> 13;
    }

    /** From the lowest 8 bits, -1 to 1. */
    static float part(int bits) { return (bits & 255) / 127.5f - 1.0f; }
}
