package com.tacz.guns.util.math;

/**
 * 二阶弹簧。原先每个实例占一条 {@code sleep(6)} 后台循环；现在在调用 {@link #get()} / {@link #update(float)}
 * 的线程上按经过时间积分，手感参数保持不变。
 *
 * <p>每 6 毫秒走一步，不足一步的时间留到下一次，所以快慢和帧数、和一帧里读几次都没有关系。
 * 两步之间按比例往下一步的位置靠，高帧数时不会一跳一跳。例外见 {@link #steppedPerRead}。</p>
 */
public class SecondOrderDynamics {
    private static final float STEP_SECONDS = 0.05f;
    private static final float STEP_INTERVAL = 0.006f;
    private static final long STEP_NANOS = 6_000_000L;
    /** 约 2.4 秒的模拟时长。长时间没读取后再读，弹簧也能收敛到旧线程版本会到达的位置。 */
    private static final int MAX_STEPS = 400;

    /** {@code -Dtacz.fixedspring=0} 让所有弹簧都退回旧做法，见 {@link #steppedPerRead}。 */
    public static boolean fixedSpeed = !"0".equals(System.getProperty("tacz.fixedspring"));

    private final float k1;
    private final float k2;
    private final float k3;
    private final boolean stepsPerRead;

    private float py;
    private float pyd;
    private float px;
    private float target;
    private long lastNs;
    /** 已经过去、但还不够走一步的时间。 */
    private long pendingNs;
    private boolean started;
    private boolean stopped;

    /**
     * @param f  Natural frequency
     * @param z  Damping coefficient
     * @param r  Initial velocity
     * @param x0 Initial position
     */
    public SecondOrderDynamics(float f, float z, float r, float x0) {
        this(f, z, r, x0, false);
    }

    SecondOrderDynamics(float f, float z, float r, float x0, boolean stepsPerRead) {
        this.stepsPerRead = stepsPerRead;
        k1 = (float) (z / (Math.PI * f));
        k2 = (float) (1 / ((2 * Math.PI * f) * (2 * Math.PI * f)));
        k3 = (float) (r * z / (2 * Math.PI * f));

        py = px = x0;
        pyd = 0;
        target = x0;
    }

    /** 旧做法：每次读取至少走一步，帧数越高、一帧里读得越多，走得越快。只给开镜的三个弹簧用（两个视野、一个举枪）。 */
    public static SecondOrderDynamics steppedPerRead(float f, float z, float r, float x0) {
        return new SecondOrderDynamics(f, z, r, x0, true);
    }

    public float update(float x) {
        if (fixedSpeed && !started) {
            // 第一次用时没有「从哪里来」。视野弹簧的起点是 0，不这样的话进世界时视野会从 0 慢慢张开
            return snap(x);
        }
        target = x;
        return get();
    }

    public float snap(float x) {
        target = x;
        px = x;
        py = x;
        pyd = 0;
        lastNs = 0L;
        pendingNs = 0L;
        started = true;
        return x;
    }

    public float get() {
        advance();
        if (Float.isNaN(py)) {
            py = 0;
        }
        if (Float.isNaN(pyd)) {
            pyd = 0;
        }
        float value = py + 0.05f * pyd;
        if (pendingNs > 0L) {
            // value 是「现在」的位置，再走一步会到 value + 0.05 * nextVelocity()
            value += 0.05f * nextVelocity() * ((float) pendingNs / STEP_NANOS);
        }
        return value;
    }

    public void stop() {
        this.stopped = true;
    }

    private void advance() {
        if (stopped) {
            return;
        }
        long now = nanoTime();
        if (lastNs == 0L) {
            lastNs = now;
            return;
        }
        if (fixedSpeed && !stepsPerRead) {
            pendingNs += Math.max(0L, now - lastNs);
            lastNs = now;
            long due = pendingNs / STEP_NANOS;
            pendingNs %= STEP_NANOS;
            for (long i = Math.min(MAX_STEPS, due); i > 0; i--) {
                step();
            }
            return;
        }
        pendingNs = 0L;
        float elapsed = (now - lastNs) / 1_000_000_000f;
        lastNs = now;
        if (elapsed <= 0f) {
            return;
        }
        int steps = Math.min(MAX_STEPS, Math.max(1, Math.round(elapsed / STEP_INTERVAL)));
        for (int i = 0; i < steps; i++) {
            step();
        }
    }

    private void step() {
        if (Float.isNaN(py)) {
            py = 0;
        }
        if (Float.isNaN(pyd)) {
            pyd = 0;
        }
        float y = py + STEP_SECONDS * pyd;
        pyd = nextVelocity();
        px = target;
        py = y;
    }

    private float nextVelocity() {
        float t = STEP_SECONDS;
        float xd = (target - px) / t;
        return pyd + t * (px + k3 * xd - py - k1 * pyd) / k2;
    }

    /** 测试里换成假时钟。 */
    long nanoTime() {
        return System.nanoTime();
    }
}
