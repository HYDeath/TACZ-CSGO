package com.tacz.guns.client.event;

import org.apache.commons.math3.analysis.interpolation.SplineInterpolator;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class RecoilCurveTest {
    /** AK-47 的俯仰数据，时间按 GunRecoil 加 30 毫秒。 */
    private static final double[] TIMES = {0, 30, 130, 480, 630};
    private static final double[] VALUES = {0, 0.66, 0.66, -0.175, 0};

    private static RecoilCurve ak47() {
        return RecoilCurve.of(new SplineInterpolator().interpolate(TIMES, VALUES));
    }

    /** 按帧读一枪，读到 until 毫秒为止；下一枪开始前再读最后一次，和 CameraSetupEvent 一样。 */
    private static double shot(double frame, double until) {
        RecoilCurve curve = ak47();
        double turned = 0;
        for (double time = frame / 3; time < until; time += frame) {
            turned += curve.advance(time);
        }
        return turned + curve.advance(until);
    }

    @Test
    void aBurstClimbsTheSameAtEveryFrameRate() {
        double exact = new SplineInterpolator().interpolate(TIMES, VALUES).value(100);
        for (double fps : new double[]{20, 60, 166, 600, 2000}) {
            assertEquals(exact, shot(1000 / fps, 100), 1e-9, fps + " fps");
        }
    }

    /** 三连发，间隔 66 毫秒。每发等到下一帧才处理，一帧里可能处理两发，和 CameraSetupEvent 一样按该击发的时刻算。 */
    @Test
    void aBurstClimbsTheSameWhenTwoShotsWaitForTheSameFrame() {
        double exact = 2 * new SplineInterpolator().interpolate(TIMES, VALUES).value(66) + new SplineInterpolator().interpolate(TIMES, VALUES).value(300);
        for (double frame : new double[]{1.7, 16.7, 50, 100, 250}) {
            RecoilCurve curve = null;
            double turned = 0;
            int shot = 0;
            for (double now = frame / 3; ; now += frame) {
                for (; shot < 3 && shot * 66 <= now; shot++) {
                    turned += curve == null ? 0 : curve.advance(66);
                    curve = ak47();
                }
                double sinceLast = Math.min(now - (shot - 1) * 66, 300);
                turned += curve.advance(sinceLast);
                if (shot == 3 && sinceLast == 300) {
                    break;
                }
            }
            assertEquals(exact, turned, 1e-9, frame + " ms per frame");
        }
    }

    @Test
    void oneShotEndsWhereTheGunDataSays() {
        for (double fps : new double[]{5, 60, 166, 600}) {
            assertEquals(0, shot(1000 / fps, 5000), 1e-9, fps + " fps");
        }
    }

    @Test
    void nothingMovesAfterTheEndOrBeforeTheStart() {
        RecoilCurve curve = ak47();
        assertEquals(0, curve.advance(-5), 1e-12);
        curve.advance(630);
        assertEquals(0, curve.advance(700), 1e-12);
        assertEquals(0, curve.advance(1e9), 1e-12);
        assertNull(RecoilCurve.of(null));
    }
}
