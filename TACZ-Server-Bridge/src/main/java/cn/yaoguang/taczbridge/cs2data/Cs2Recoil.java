package cn.yaoguang.taczbridge.cs2data;

/**
 * The recoil of one player as CS2 works it out: every gun has a fixed table of kicks made from its
 * seed, a shot pushes the aim along the next kick, and the aim swings back by itself.
 *
 * <p>Server and client run the same numbers on the same shot times, so they agree without telling
 * each other. The two copies of this class have to stay the same.
 *
 * <p>Written after the documentation of github.com/akiver/cs-spray-patterns, without its code. Compared on
 * 2026-12-26 for all 30 bullets of the AK-47, M4A4 and MP9: the same as the tables published there, and
 * 0.01 degrees on average, 0.06 at most, from the medians of 489 professional CS2 matches that
 * github.com/SamGu-NRX/cs2-stats took from demos. Only the way the place in the pattern falls back after
 * a pause is not documented and is set by feel. Angles are degrees, a negative pitch looks up.
 */
public final class Cs2Recoil {
    private static final int ENTRIES = 64;
    /** Bullets leave twice as far off as the punch. */
    private static final double BULLET_SCALE = 2.0;
    private static final double TICK = 1.0 / 64.0;
    private static final double SAMPLE = 1.0 / 128.0;
    private static final double SAMPLE_DECAY = Math.exp(-8.0 * SAMPLE);
    private static final double SAMPLE_LINEAR = 18.0 * SAMPLE;
    private static final double VELOCITY_DECAY = 4.5;
    private static final double SAMPLE_VELOCITY_DECAY = Math.exp(-VELOCITY_DECAY * SAMPLE);
    private static final double CUTOFF = 1.0 / 32.0;
    /** After this many seconds nothing is left of any gun's punch. */
    private static final double GONE_SECONDS = 2.0;

    /** The kicks of one firing mode: angle and size, one after the other. */
    public static double[] table(int seed, double angle, double angleVariance, double magnitude,
                                 double magnitudeVariance, boolean automatic) {
        SeededStream random = new SeededStream(seed);
        double[] kicks = new double[ENTRIES * 2];
        double turned = 0.0;
        double size = 0.0;
        for (int i = 0; i < ENTRIES; i++) {
            double nextTurned = angle + random.between(-angleVariance, angleVariance);
            double nextSize = magnitude + random.between(-magnitudeVariance, magnitudeVariance);
            boolean blend = automatic && i > 0;
            turned = blend ? turned + (nextTurned - turned) * 0.55 : nextTurned;
            size = blend ? size + (nextSize - size) * 0.55 : nextSize;
            if (automatic && i < 4) size *= i * 0.0625 + 0.75;
            kicks[i * 2] = turned;
            kicks[i * 2 + 1] = size;
        }
        return kicks;
    }

    // The punch at `base` seconds, and the grid of samples that has been worked out from there.
    private double base;
    private double basePitch;
    private double baseYaw;
    private double basePitchSpeed;
    private double baseYawSpeed;
    private int sample;
    private double pitchBefore;
    private double yawBefore;
    private double pitchAfter;
    private double yawAfter;
    private double pitchSpeed;
    private double yawSpeed;
    private boolean still = true;

    private Object weapon;
    private double place;
    private double lastShot;

    private double pitch;
    private double yaw;

    /**
     * A shot leaves; {@link #pitch()} and {@link #yaw()} then say where its bullet goes. The kick
     * itself only moves the shots after it.
     *
     * @param seconds  the time of the shot
     * @param sentMs   the time in the packet of the shot, the same number on both sides
     * @param instance which gun fires; another one starts at the beginning of its own pattern
     * @param ordered  whether the gun goes through its kicks in order (automatic fire) or takes any
     * @param recovery seconds until the place in the pattern has fallen to a hundredth after a pause
     */
    public void shot(double seconds, long sentMs, Object instance, double[] kicks, boolean ordered,
                     double cycle, double recovery) {
        if (seconds < lastShot) clear();
        if (!instance.equals(weapon)) {
            weapon = instance;
            place = 0.0;
        } else {
            double pause = seconds - lastShot - cycle * 1.1;
            if (pause > 0.0) place *= Math.pow(0.01, pause / Math.max(0.05, recovery));
        }
        int entry = ordered ? (int) place & ENTRIES - 1 : entryOf(sentMs);
        place = Math.floor(place) + 1.0;

        at(seconds);
        double bulletPitch = pitch;
        double bulletYaw = yaw;
        at(seconds + TICK);
        double left = still ? 0.0 : Math.exp(-VELOCITY_DECAY * (seconds + TICK / 2.0 - base));
        double pitchKick = basePitchSpeed * left;
        double yawKick = baseYawSpeed * left;
        if (Math.hypot(pitchKick, yawKick) < CUTOFF) pitchKick = yawKick = 0.0;
        double direction = Math.toRadians(kicks[entry * 2]);
        start(seconds + TICK / 2.0, pitch / BULLET_SCALE, yaw / BULLET_SCALE,
                pitchKick - Math.cos(direction) * kicks[entry * 2 + 1], yawKick - Math.sin(direction) * kicks[entry * 2 + 1]);
        pitch = bulletPitch;
        yaw = bulletYaw;
        lastShot = seconds;
    }

    /** Works out where a bullet would go at this time, which must not be before the last shot. */
    public void at(double seconds) {
        if (still || seconds < lastShot || seconds - base > GONE_SECONDS) {
            pitch = yaw = 0.0;
            return;
        }
        // The kick is booked half a tick after the shot; until then the aim is where it will start from.
        double grid = Math.max(0.0, (seconds - base) / SAMPLE);
        // A frame can be drawn before a shot that is a few milliseconds older gets its turn.
        if (grid < sample) start(base, basePitch, baseYaw, basePitchSpeed, baseYawSpeed);
        while (sample + 1 < grid) step();
        double part = Math.clamp(grid - sample, 0.0, 1.0);
        pitch = (pitchBefore + (pitchAfter - pitchBefore) * part) * BULLET_SCALE;
        yaw = (yawBefore + (yawAfter - yawBefore) * part) * BULLET_SCALE;
    }

    public double pitch() {
        return pitch;
    }

    public double yaw() {
        return yaw;
    }

    public void clear() {
        still = true;
        weapon = null;
        place = 0.0;
        base = 0.0;
        lastShot = 0.0;
        pitch = yaw = 0.0;
    }

    /** Guns without an order take one of their kicks by the time of the shot, which both sides know. */
    static int entryOf(long sentMs) {
        return (int) (sentMs * 0x9E3779B97F4A7C15L >>> 58);
    }

    private void start(double seconds, double atPitch, double atYaw, double withPitchSpeed, double withYawSpeed) {
        base = seconds;
        basePitch = atPitch;
        baseYaw = atYaw;
        basePitchSpeed = pitchSpeed = withPitchSpeed;
        baseYawSpeed = yawSpeed = withYawSpeed;
        pitchAfter = atPitch;
        yawAfter = atYaw;
        still = false;
        sample = -1;
        step();
    }

    /** From one sample to the next: decay, a steady pull back, then the way the speed carries it. */
    private void step() {
        pitchBefore = pitchAfter;
        yawBefore = yawAfter;
        double oldPitchSpeed = pitchSpeed;
        double oldYawSpeed = yawSpeed;
        pitchSpeed *= SAMPLE_VELOCITY_DECAY;
        yawSpeed *= SAMPLE_VELOCITY_DECAY;
        if (Math.hypot(pitchSpeed, yawSpeed) < CUTOFF) pitchSpeed = yawSpeed = 0.0;
        double nextPitch = pitchBefore * SAMPLE_DECAY;
        double nextYaw = yawBefore * SAMPLE_DECAY;
        double length = Math.hypot(nextPitch, nextYaw);
        double keep = length > SAMPLE_LINEAR ? 1.0 - SAMPLE_LINEAR / length : 0.0;
        pitchAfter = nextPitch * keep + (oldPitchSpeed + pitchSpeed) * SAMPLE / 2.0;
        yawAfter = nextYaw * keep + (oldYawSpeed + yawSpeed) * SAMPLE / 2.0;
        sample++;
    }

    /** The "minimal standard" generator with a shuffle table, as Valve's engines use it for seeds. */
    private static final class SeededStream {
        private static final long MULTIPLIER = 16_807L;
        private static final long MODULUS = 2_147_483_647L;
        private static final int SLOTS = 32;
        private static final long SLOT_SIZE = 1L + (MODULUS - 1L) / SLOTS;

        private final long[] slots = new long[SLOTS];
        private long state;
        private long last;

        SeededStream(int seed) {
            state = Math.max(1L, Math.abs((long) seed));
            for (int i = 0; i < 8; i++) advance();
            for (int i = SLOTS - 1; i >= 0; i--) {
                advance();
                slots[i] = state;
            }
            last = slots[0];
        }

        private void advance() {
            state = state * MULTIPLIER % MODULUS;
        }

        double between(double low, double high) {
            advance();
            int slot = (int) (last / SLOT_SIZE);
            last = slots[slot];
            slots[slot] = state;
            return low + (high - low) * Math.min((double) last / MODULUS, 1.0 - 1.2e-7);
        }
    }
}
