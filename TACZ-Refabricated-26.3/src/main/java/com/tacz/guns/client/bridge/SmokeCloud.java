package com.tacz.guns.client.bridge;

/** One smoke: how much of each of its cells is there at which age. All times in ticks. No Minecraft types. */
final class SmokeCloud {
    /** How fast it fills its room and how fast it thins: as in SmokeCourse of the server, which reckons by it who is hidden. */
    static final int GROWS = 20;
    static final int THINS = 30;
    /** So long before the server counts on a cell its puff begins to come, and so long after that it is still going. */
    static final float COMES = 4.0f;
    static final float GOES = 8.0f;
    /** So long after a blast it is still seen flying apart. */
    static final float FLIES = 6.0f;

    /** What the world is like at a block. */
    interface World {
        boolean wall(int x, int y, int z);

        /** How bright it is, packed as the game has it. */
        int light(int x, int y, int z);
    }

    final SmokeCells cells;
    final double x;
    final double y;
    final double z;
    /** 0 for nobody's, 1 for T, 2 for CT. */
    final int side;
    final int duration;
    final int seed;
    int age;
    /** From which age on it is driven apart, -1 if never; when it begins to flow back, and where the blast was. */
    int apart = -1;
    int back;
    double[] blast = new double[3];
    /** Away from the walls, or a puff would come out on their other side. */
    final float[] aside;
    /** The uppermost puffs stand a little higher, each in its own way, or the smoke would be flat on top. */
    final float[] higher;
    final int[] light;
    /** How much of each cell is there in this frame, then how far it still is on its way or already gone. */
    final float[] there;
    final float[] coming;
    final float[] going;

    SmokeCloud(SmokeCells cells, double x, double y, double z, int side, int age, int duration, int seed, World world) {
        this.cells = cells;
        this.x = x;
        this.y = y;
        this.z = z;
        this.side = side;
        this.age = age;
        this.duration = duration;
        this.seed = seed;
        int count = cells.count();
        aside = new float[2 * count];
        higher = new float[count];
        light = new int[count];
        there = new float[count];
        coming = new float[count];
        going = new float[count];
        for (int i = 0; i < count; i++) {
            boolean top = cells.number(cells.x(i), cells.y(i) + 1, cells.z(i)) < 0 && !world.wall(cells.x(i), cells.y(i) + 1, cells.z(i));
            if (top) higher[i] = SmokePuffs.HIGHER * (0.5f + 0.5f * SmokePuffs.part(SmokePuffs.mix(seed + 31 * i) >> 6));
            for (int axis = 0; axis < 2; axis++) {
                int dx = axis == 0 ? 1 : 0;
                int dz = 1 - dx;
                boolean one = world.wall(cells.x(i) + dx, cells.y(i), cells.z(i) + dz);
                boolean other = world.wall(cells.x(i) - dx, cells.y(i), cells.z(i) - dz);
                aside[2 * i + axis] = one == other ? 0.0f : one ? -SmokePuffs.ASIDE : SmokePuffs.ASIDE;
            }
        }
        look(world);
    }

    /** The light changes with the day and with what is lit around it. */
    void look(World world) {
        for (int i = 0; i < light.length; i++) light[i] = world.light(cells.x(i), cells.y(i), cells.z(i));
    }

    boolean over() { return age >= duration + GOES; }

    /** The server tells its age from time to time: only a real difference counts, or the smoke would twitch. */
    private static final int NEARLY = 3;

    /** What the server says about it: its age, and whether a blast has driven it apart. */
    void blast(int now, int from, int until, double[] where) {
        if (from != apart || until != back || Math.abs(now - age) > NEARLY) age = now;
        apart = from;
        back = until;
        blast = where;
    }

    // ── Shots ──

    /** Ticks a shot can be seen in the smoke. */
    static final float STIRS = 12.0f;
    /** How far from its way the smoke is stirred. */
    static final float NEAR_SHOT = 1.15f;
    private static final int SHOTS = 8;

    /** A shot through this smoke. {@code in} and {@code out} are how far along its way it goes in and comes out, -1 if it does not. */
    record Shot(double x, double y, double z, float dx, float dy, float dz, float length, int age, float in, float out, int cell) {}

    final java.util.ArrayDeque<Shot> shots = new java.util.ArrayDeque<>();

    /** A bullet has gone this way. */
    void shot(double x, double y, double z, double toX, double toY, double toZ) {
        double length = Math.sqrt((toX - x) * (toX - x) + (toY - y) * (toY - y) + (toZ - z) * (toZ - z));
        if (!(length > 0.1) || length > 1_000.0) return;
        double dx = (toX - x) / length;
        double dy = (toY - y) / length;
        double dz = (toZ - z) / length;
        // Only near the smoke is it worth looking.
        double middle = Math.clamp((this.x - x) * dx + (this.y - y) * dy + (this.z - z) * dz, 0.0, length);
        double from = Math.max(0.0, middle - 24.0);
        double until = Math.min(length, middle + 24.0);
        float in = -1.0f;
        float out = -1.0f;
        int cell = -1;
        for (double at = from; at <= until; at += 0.25) {
            int number = cells.number((int) Math.floor(x + at * dx), (int) Math.floor(y + at * dy), (int) Math.floor(z + at * dz));
            if (number < 0 || there[number] < 0.5f) continue;
            if (cell < 0 && at > 0.0) in = (float) at;
            cell = number;
            out = (float) at;
        }
        if (cell < 0) return;
        // It ends in there: it does not come out.
        if (out > length - 0.5) out = -1.0f;
        if (shots.size() >= SHOTS) shots.removeFirst();
        shots.addLast(new Shot(x, y, z, (float) dx, (float) dy, (float) dz, (float) length, age, in, out, cell));
    }

    /** How strongly a shot is still felt: at once, then less and less. */
    static float felt(Shot shot, float now) {
        float past = now - shot.age;
        return past < 0.0f || past >= STIRS ? 0.0f : smooth(past + 0.3f) * (1.0f - smooth(past / STIRS));
    }

    /** Reckons {@link #there} and the others for this moment. */
    void at(float time) {
        int count = cells.count();
        boolean away = apart >= 0 && time >= apart;
        float base = away ? back : 0.0f;
        float flying = away ? (time - apart) / FLIES : 0.0f;
        for (int i = 0; i < count; i++) {
            float filled = base + born(i, count);
            float come = smooth((time - filled + COMES) / COMES);
            float go = smooth((time - (duration - (float) THINS * i / count)) / GOES);
            if (away && flying < 1.0f && time < filled - COMES) {
                come = age(i, count, apart);
                go = Math.max(go, smooth(flying));
            }
            coming[i] = come;
            going[i] = go;
            there[i] = come * (1.0f - go);
        }
    }

    /** How much of a cell was there when the blast came. */
    private static float age(int i, int count, float time) { return smooth((time - born(i, count) + COMES) / COMES); }

    /** After how many ticks the server counts on this cell. */
    static float born(int i, int count) { return GROWS * (1.0f - (float) Math.sqrt(1.0 - i / (double) count)); }

    /** Whether the blast is still driving it apart. */
    boolean flying(float time) { return apart >= 0 && time >= apart && time < apart + FLIES; }

    static float smooth(float t) {
        float in = Math.clamp(t, 0.0f, 1.0f);
        return in * in * (3.0f - 2.0f * in);
    }
}
