package com.tacz.guns.client.event;

import org.apache.commons.math3.analysis.polynomials.PolynomialSplineFunction;
import org.jetbrains.annotations.Nullable;

/**
 * 一枪的镜头后坐力，俯仰或水平一条。每次读取只给出「从上次读到现在」转了多少。
 *
 * <p>读得再稀，加起来也正好等于曲线：时间超过末尾就停在末尾，不会把最后不满一帧的那段丢掉。</p>
 */
final class RecoilCurve {
    private final PolynomialSplineFunction curve;
    private final double end;
    private double applied;

    private RecoilCurve(PolynomialSplineFunction curve) {
        this.curve = curve;
        double[] knots = curve.getKnots();
        this.end = knots[knots.length - 1];
    }

    @Nullable
    static RecoilCurve of(@Nullable PolynomialSplineFunction curve) {
        return curve == null ? null : new RecoilCurve(curve);
    }

    /** @param elapsed 离开火多少毫秒 */
    double advance(double elapsed) {
        double now = curve.value(Math.clamp(elapsed, 0, end));
        double change = now - applied;
        applied = now;
        return change;
    }
}
