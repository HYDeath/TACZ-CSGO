package com.tacz.guns.util.math;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 弹簧的快慢不能跟着帧数变：用假时钟按不同帧数走同一段输入，曲线要重合。 */
class SecondOrderDynamicsTest {
    /** 游戏里用到的全部参数：举枪、改装界面、跳跃、切换瞄具视角、世界和手部视野。 */
    private static final float[][] SPRINGS = {{1.2F, 1.2F, 0.5F}, {1F, 1.2F, 0.5F}, {0.28F, 1F, 0.65F}, {0.35F, 1.2F, 0.3F}, {0.5F, 1.2F, 0.5F}};
    private static final int[] FRAME_RATES = {60, 166, 240, 1000};

    @AfterEach
    void restore() {
        SecondOrderDynamics.fixedSpeed = true;
    }

    private static final class Spring extends SecondOrderDynamics {
        private long now = 1;

        Spring(float[] p, float start) {
            this(p, start, false);
        }

        Spring(float[] p, float start, boolean stepsPerRead) {
            super(p[0], p[1], p[2], start, stepsPerRead);
        }

        @Override
        long nanoTime() {
            return now;
        }

        float at(double seconds, float target, int reads) {
            now = 1 + Math.round(seconds * 1e9);
            float value = update(target);
            for (int i = 1; i < reads; i++) {
                now += 20_000;
                value = get();
            }
            return value;
        }
    }

    /** 0.25 秒开镜，停住，再用 0.25 秒收镜。 */
    private static float input(double t) {
        return (float) (Math.clamp((t - 0.1) / 0.25, 0, 1) - Math.clamp((t - 1) / 0.25, 0, 1));
    }

    private static float[] curve(float[] spring, int frameRate, int reads) {
        Spring s = new Spring(spring, 0);
        float[] out = new float[frameRate * 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = s.at((double) i / frameRate, input((double) i / frameRate), reads);
        }
        return out;
    }

    /** 两条曲线在同一时刻最多差多少（满程是 1）。 */
    private static double difference(float[] slow, int slowRate, float[] fast, int fastRate) {
        double worst = 0;
        for (int i = 0; i < slow.length; i++) {
            double at = (double) i / slowRate * fastRate;
            int before = Math.min((int) at, fast.length - 2);
            worst = Math.max(worst, Math.abs(slow[i] - (fast[before] + (at - before) * (fast[before + 1] - fast[before]))));
        }
        return worst;
    }

    @Test
    void sameCurveAtEveryFrameRate() {
        StringBuilder report = new StringBuilder("biggest difference from the 1000 fps curve, full travel = 1\n");
        for (boolean fixed : new boolean[]{false, true}) {
            SecondOrderDynamics.fixedSpeed = fixed;
            for (int rate : FRAME_RATES) {
                for (int reads = 1; reads <= 3; reads += 2) {
                    double worst = 0;
                    for (float[] spring : SPRINGS) {
                        worst = Math.max(worst, difference(curve(spring, rate, reads), rate, curve(spring, 1000, 1), 1000));
                    }
                    report.append(fixed ? "fixed " : "old   ").append(rate).append(" fps, ").append(reads).append(" reads: ").append(String.format("%.4f", worst)).append('\n');
                    if (fixed) {
                        assertTrue(worst < (rate == 60 ? 0.06 : 0.025), report.toString());
                    }
                }
            }
        }
        System.out.println(report);
    }

    /** 正好 6 毫秒一帧、一帧读一次时，新旧做法每一位都相同：速度就是原来 166 帧的速度。 */
    @Test
    void equalsTheOldWayAtOneStepPerFrame() {
        for (float[] spring : SPRINGS) {
            List<Float> old = new ArrayList<>(), now = new ArrayList<>();
            for (List<Float> out : List.of(old, now)) {
                SecondOrderDynamics.fixedSpeed = out == now;
                Spring s = new Spring(spring, 0);
                for (int i = 0; i < 400; i++) {
                    out.add(s.at(i * 0.006, input(i * 0.006), 1));
                }
            }
            assertEquals(old, now);
        }
    }

    @Test
    void readingAgainInTheSameMomentChangesNothing() {
        Spring s = new Spring(SPRINGS[0], 0);
        for (int i = 0; i < 300; i++) {
            float first = s.at(i * 0.001, input(i * 0.001), 1);
            for (int k = 0; k < 5; k++) {
                assertEquals(first, s.get());
            }
        }
    }

    /** 1000 帧时每帧都在动，没有哪一帧顶得上一整步。 */
    @Test
    void movesSmoothlyBetweenSteps() {
        for (float[] spring : SPRINGS) {
            float[] steps = new float[334], frames = curve(spring, 1000, 1);
            Spring s = new Spring(spring, 0);
            for (int i = 0; i < steps.length; i++) {
                steps[i] = s.at(i * 0.006, input(i * 0.006), 1);
            }
            assertTrue(biggestChange(frames) < 0.35 * biggestChange(steps), biggestChange(frames) + " of " + biggestChange(steps));
            for (int i = 110; i < 300; i++) {
                assertTrue(frames[i] > frames[i - 1], "stands still at " + i + " ms");
            }
        }
    }

    private static double biggestChange(float[] curve) {
        double worst = 0;
        for (int i = 1; i < curve.length; i++) {
            worst = Math.max(worst, Math.abs(curve[i] - curve[i - 1]));
        }
        return worst;
    }

    /** 哪个弹簧用哪种走法是定好的：开镜的三个弹簧一起按旧做法走，只固定其中一个，高帧数时枪和放大就不同时到位。改这里之前先问。 */
    @Test
    void everySpringKeepsItsMode() throws Exception {
        Map<String, String> made = new TreeMap<>();
        for (String owner : List.of("CameraSetupEvent", "FirstPersonRenderGunEvent")) {
            ClassNode node = new ClassNode();
            try (InputStream in = getClass().getResourceAsStream("/com/tacz/guns/client/event/" + owner + ".class")) {
                new ClassReader(in).accept(node, 0);
            }
            for (MethodNode method : node.methods) {
                for (AbstractInsnNode insn : method.instructions) {
                    if (insn instanceof MethodInsnNode call && call.owner.equals("com/tacz/guns/util/math/SecondOrderDynamics")
                            && call.getNext() instanceof FieldInsnNode field) {
                        made.put(field.name, call.name);
                    }
                }
            }
        }
        assertEquals(Map.of("WORLD_FOV_DYNAMICS", "steppedPerRead", "ITEM_MODEL_FOV_DYNAMICS", "steppedPerRead",
                "AIMING_DYNAMICS", "steppedPerRead", "REFIT_OPENING_DYNAMICS", "<init>",
                "JUMPING_DYNAMICS", "<init>", "SWITCH_VIEW_DYNAMICS", "<init>"), made);
    }

    /** 开镜的弹簧不受开关影响：任何帧数、一帧读一次或两次、中途直接跳到目标，都和旧做法每一位相同。 */
    @Test
    void aimingSpringsMoveExactlyAsBefore() {
        for (float[] spring : List.of(SPRINGS[0], SPRINGS[4])) for (int rate : FRAME_RATES) {
            for (int reads = 1; reads <= 2; reads++) {
                List<Float> old = new ArrayList<>(), now = new ArrayList<>();
                for (List<Float> out : List.of(old, now)) {
                    SecondOrderDynamics.fixedSpeed = out == now;
                    Spring s = new Spring(spring, 70, true);
                    s.snap(70);
                    for (int i = 0; i < rate * 2; i++) {
                        float progress = input((double) i / rate);
                        out.add(s.at((double) i / rate, 70 - 50 * progress, reads));
                        if (progress >= 0.97F) {
                            out.add(s.snap(70 - 50 * progress));
                        }
                    }
                }
                assertEquals(old, now);
            }
        }
        assertTrue(new Spring(SPRINGS[4], 0, true).at(0, 70, 1) == 70, "starts at the first target");
    }

    /** 第一次用要直接从目标开始，不能从起点慢慢过去。 */
    @Test
    void startsAtTheFirstTarget() {
        Spring s = new Spring(SPRINGS[0], 0);
        for (int i = 0; i < 100; i++) {
            assertEquals(70, s.at(i * 0.001, 70, 2));
        }
    }

    /** 很久没读（切出游戏）以后再读，弹簧已经停在目标上。 */
    @Test
    void catchesUpAfterALongPause() {
        for (float[] spring : SPRINGS) {
            Spring s = new Spring(spring, 0);
            s.at(0, 0, 1);
            s.at(0.01, 1, 1);
            assertEquals(1, s.at(60, 1, 1), 0.001);
            assertEquals(1, s.at(60.001, 1, 1), 0.001);
        }
    }
}
