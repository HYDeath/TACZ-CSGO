package com.tacz.guns.util.math;

/**
 * 二阶弹簧。原先每个实例占一条 {@code sleep(6)} 后台循环；现在在调用 {@link #get()} / {@link #update(float)}
 * 的线程上按经过时间积分，手感参数保持不变。
 */
public class SecondOrderDynamics {
    private static final float STEP_SECONDS = 0.05f;
    private static final float STEP_INTERVAL = 0.006f;
    /** 约 2.4 秒的模拟时长。长时间没读取后再读，弹簧也能收敛到旧线程版本会到达的位置。 */
    private static final int MAX_STEPS = 400;

    private final float k1;
    private final float k2;
    private final float k3;

    private float py;
    private float pyd;
    private float px;
    private float target;
    private long lastNs;
    private boolean stopped;

    /**
     * @param f  Natural frequency
     * @param z  Damping coefficient
     * @param r  Initial velocity
     * @param x0 Initial position
     */
    public SecondOrderDynamics(float f, float z, float r, float x0) {
        k1 = (float) (z / (Math.PI * f));
        k2 = (float) (1 / ((2 * Math.PI * f) * (2 * Math.PI * f)));
        k3 = (float) (r * z / (2 * Math.PI * f));

        py = px = x0;
        pyd = 0;
        target = x0;
    }

    public float update(float x) {
        target = x;
        return get();
    }

    public float snap(float x) {
        target = x;
        px = x;
        py = x;
        pyd = 0;
        lastNs = 0L;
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
        return py + 0.05f * pyd;
    }

    public void stop() {
        this.stopped = true;
    }

    private void advance() {
        if (stopped) {
            return;
        }
        long now = System.nanoTime();
        if (lastNs == 0L) {
            lastNs = now;
            return;
        }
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
        float t = STEP_SECONDS;
        float xd = (target - px) / t;
        float y = py + t * pyd;
        pyd = pyd + t * (px + k3 * xd - py - k1 * pyd) / k2;
        px = target;
        py = y;
    }
}
