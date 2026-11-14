package cn.sh1rocu.tacz.compat;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.GunMod;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Step D of docs/INVESTIGATION_YSM_TACZ.md: records who transforms a held gun, and where it ends up.
 *
 * <p>A render path that owns the hand-to-gun transform opens a frame with {@link #begin}. Every later
 * {@link #mark} on the same thread logs the pose <em>relative to that frame's reference pose</em>, so the
 * numbers do not depend on the camera and can be compared between the local player and an observer, or
 * between the YSM body path and the vanilla arm path. A mark without an open frame logs the absolute pose
 * (camera/view space), which is what the first-person path wants.
 *
 * <p>Ownership contract (verified 2026-11-13, see docs/STEP_D_TRANSFORM_OWNERSHIP.md):
 * <ul>
 *     <li>{@code ysm-body}: OpenYSM's hand locator owns hand-to-item placement; TACZ adds only the gun-pack
 *     third-person origin and scale.</li>
 *     <li>{@code vanilla-arm}: vanilla {@code ItemInHandLayer} owns hand-to-item placement; TACZ adds the same
 *     gun-local transforms.</li>
 *     <li>{@code tacz-first-person}: TACZ's first-person renderer owns everything; YSM draws only arms.</li>
 * </ul>
 * Logged only when {@link YsmTaczDiagnostics#ENABLED}; each (entity, owner, stage) is rate-limited.
 */
public final class GunPoseProbe {
    private static final long INTERVAL_NS = 1_000_000_000L;
    private static final ThreadLocal<Frame> FRAME = new ThreadLocal<>();
    private static final Map<String, Long> LAST_LOG = new ConcurrentHashMap<>();

    private GunPoseProbe() {
    }

    public static boolean isEnabled() {
        return YsmTaczDiagnostics.ENABLED;
    }

    /** Opens a frame whose reference is the current pose. Nested begins replace the frame until {@link #end}. */
    public static void begin(String owner, LivingEntity entity, PoseStack poseStack, String context) {
        if (!YsmTaczDiagnostics.ENABLED || poseStack == null) return;
        Matrix4f inverse = new Matrix4f(poseStack.last().pose()).invert();
        UUID id = entity == null ? null : entity.getUUID();
        boolean local = entity != null && entity == Minecraft.getInstance().player;
        FRAME.set(new Frame(owner, id, local, context, inverse, FRAME.get(), 0));
    }

    /** Opens an absolute (view-space) frame, used by first-person rendering. */
    public static void beginAbsolute(String owner, LivingEntity entity, String context) {
        if (!YsmTaczDiagnostics.ENABLED) return;
        UUID id = entity == null ? null : entity.getUUID();
        boolean local = entity != null && entity == Minecraft.getInstance().player;
        FRAME.set(new Frame(owner, id, local, context, null, FRAME.get(), 0));
    }

    public static void end() {
        if (!YsmTaczDiagnostics.ENABLED) return;
        Frame frame = FRAME.get();
        if (frame == null) return;
        if (frame.submits() > 1) {
            log(frame, "submitCount", "count=" + frame.submits()
                    + " (extra hand-group locators render the gun more than once per frame)");
        }
        if (frame.parent() == null) {
            FRAME.remove();
        } else {
            FRAME.set(frame.parent());
        }
    }

    /** Owner of the current frame, or null when none is open. TACZ uses it to label the gun-local stages. */
    public static String currentOwner() {
        Frame frame = YsmTaczDiagnostics.ENABLED ? FRAME.get() : null;
        return frame == null ? null : frame.owner();
    }

    /** Counts one gun submission inside the current frame (the YSM hand plus any extra hand-group locators). */
    public static void countSubmit() {
        if (!YsmTaczDiagnostics.ENABLED) return;
        Frame frame = FRAME.get();
        if (frame != null) FRAME.set(frame.withSubmits(frame.submits() + 1));
    }

    public static void mark(String stage, PoseStack poseStack) {
        if (!YsmTaczDiagnostics.ENABLED || poseStack == null) return;
        Frame frame = FRAME.get();
        if (frame == null) {
            frame = new Frame("unowned", null, false, "?", null, null, 0);
        }
        Matrix4f pose = new Matrix4f(poseStack.last().pose());
        Matrix4f relative = frame.inverseReference() == null ? pose : relative(frame.inverseReference(), pose);
        log(frame, "stage=" + stage, describe(relative, frame.inverseReference() == null ? "view" : "reference"));
    }

    private static void log(Frame frame, String key, String detail) {
        String rateKey = frame.entity() + "|" + frame.owner() + "|" + frame.context() + "|" + key;
        long now = System.nanoTime();
        Long previous = LAST_LOG.get(rateKey);
        if (previous != null && now - previous < INTERVAL_NS) return;
        LAST_LOG.put(rateKey, now);
        GunMod.LOGGER.info("[YsmTaczDiag] phase=pose owner={} entity={} local={} ctx={} {} {}",
                frame.owner(), frame.entity(), frame.local(), frame.context(), key, detail);
    }

    /**
     * {@code inverse(reference) * pose}: the transform from the frame's reference space to the stage pose. Any
     * camera/world transform shared by both cancels out, which is what makes local and observer logs comparable.
     */
    static Matrix4f relative(Matrix4f inverseReference, Matrix4f pose) {
        return new Matrix4f(inverseReference).mul(pose);
    }

    /** Origin, basis directions and per-axis scale; enough to compare placement and orientation. */
    static String describe(Matrix4f m, String space) {
        Vector3f origin = m.getTranslation(new Vector3f());
        Vector3f x = m.getColumn(0, new Vector3f());
        Vector3f y = m.getColumn(1, new Vector3f());
        Vector3f z = m.getColumn(2, new Vector3f());
        return String.format(java.util.Locale.ROOT,
                "space=%s origin=(%.4f,%.4f,%.4f) xDir=%s yDir=%s zDir=%s scale=(%.4f,%.4f,%.4f) det=%.4f",
                space, noNegativeZero(origin.x), noNegativeZero(origin.y), noNegativeZero(origin.z), dir(x), dir(y), dir(z), x.length(), y.length(), z.length(),
                m.determinant3x3());
    }

    private static String dir(Vector3f v) {
        float length = v.length();
        if (length < 1.0e-6f) return "(0,0,0)";
        return String.format(java.util.Locale.ROOT, "(%.3f,%.3f,%.3f)",
                noNegativeZero(v.x / length), noNegativeZero(v.y / length), noNegativeZero(v.z / length));
    }

    /** Rounds tiny values to 0 so logs never show "-0.000", which would break diffing local vs observer logs. */
    private static float noNegativeZero(float value) {
        return Math.abs(value) < 5.0e-4f ? 0.0f : value;
    }

    private record Frame(String owner, UUID entity, boolean local, String context, Matrix4f inverseReference,
                         Frame parent, int submits) {
        Frame withSubmits(int count) {
            return new Frame(owner, entity, local, context, inverseReference, parent, count);
        }
    }
}
