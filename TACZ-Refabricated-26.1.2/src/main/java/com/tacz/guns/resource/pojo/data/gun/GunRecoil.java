package com.tacz.guns.resource.pojo.data.gun;

import com.google.gson.annotations.SerializedName;
import org.apache.commons.math3.analysis.interpolation.SplineInterpolator;
import org.apache.commons.math3.analysis.polynomials.PolynomialFunction;
import org.apache.commons.math3.analysis.polynomials.PolynomialSplineFunction;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

public class GunRecoil {
    private static final SplineInterpolator INTERPOLATOR = new SplineInterpolator();

    @SerializedName("pitch")
    @Nullable
    private GunRecoilKeyFrame[] pitch;

    @SerializedName("yaw")
    @Nullable
    private GunRecoilKeyFrame[] yaw;

    public GunRecoilKeyFrame[] getPitch() {
        return pitch;
    }

    public void setPitch(@Nullable GunRecoilKeyFrame[] pitch) {
        this.pitch = pitch;
    }

    public GunRecoilKeyFrame[] getYaw() {
        return yaw;
    }

    public void setYaw(@Nullable GunRecoilKeyFrame[] yaw) {
        this.yaw = yaw;
    }

    /**
     * 返回经过随机取值、缩放后摄像机垂直后坐力的样条插值函数。
     *
     * @param modifier 配件对后坐力的修改
     * @return 样条插值函数
     */
    @Nullable
    public PolynomialSplineFunction genPitchSplineFunction(float modifier) {
        return getSplineFunction(pitch, modifier);
    }

    /**
     * 返回经过随机取值、缩放后摄像机水平后坐力的样条插值函数。
     *
     * @param modifier 配件对后坐力的修改
     * @return 样条插值函数
     */
    @Nullable
    public PolynomialSplineFunction genYawSplineFunction(float modifier) {
        return getSplineFunction(yaw, modifier);
    }

    @Nullable
    private PolynomialSplineFunction getSplineFunction(GunRecoilKeyFrame[] keyFrames, float modifier) {
        if (keyFrames == null || keyFrames.length == 0) {
            return null;
        }
        // 先插入原点 (0,0)，再拼关键帧；SplineInterpolator 至少需要 3 个点
        List<Double> times = new ArrayList<>(keyFrames.length + 1);
        List<Double> values = new ArrayList<>(keyFrames.length + 1);
        times.add(0.0);
        values.add(0.0);
        for (GunRecoilKeyFrame keyFrame : keyFrames) {
            double t = keyFrame.getTime() * 1000.0 + 30.0;
            // 时间轴必须严格递增，重复/回退帧直接跳过
            if (t <= times.get(times.size() - 1)) {
                t = times.get(times.size() - 1) + 1.0;
            }
            float[] value = keyFrame.getValue();
            double v = (value[0] + Math.random() * (value[1] - value[0])) * modifier;
            times.add(t);
            values.add(v);
        }
        if (times.size() < 2) {
            return null;
        }
        double[] timeArr = times.stream().mapToDouble(Double::doubleValue).toArray();
        double[] valueArr = values.stream().mapToDouble(Double::doubleValue).toArray();
        // 仅 2 点时样条不可用，退化为线性段，避免 NumberIsTooSmallException 断线
        if (timeArr.length == 2) {
            return linearSpline(timeArr, valueArr);
        }
        try {
            return INTERPOLATOR.interpolate(timeArr, valueArr);
        } catch (RuntimeException e) {
            // 异常数据绝不抛出到网络包处理路径
            return linearSpline(timeArr, valueArr);
        }
    }

    /**
     * 用分段一次多项式构造“伪样条”，满足 PolynomialSplineFunction 对节点数的要求。
     */
    private static PolynomialSplineFunction linearSpline(double[] times, double[] values) {
        int n = times.length;
        if (n < 2) {
            return null;
        }
        PolynomialFunction[] polynomials = new PolynomialFunction[n - 1];
        for (int i = 0; i < n - 1; i++) {
            double dt = times[i + 1] - times[i];
            if (dt == 0) {
                dt = 1.0;
            }
            double slope = (values[i + 1] - values[i]) / dt;
            // P(x) = values[i] + slope * (x - times[i])，相对节点局部坐标
            polynomials[i] = new PolynomialFunction(new double[]{values[i], slope});
        }
        return new PolynomialSplineFunction(times, polynomials);
    }
}
