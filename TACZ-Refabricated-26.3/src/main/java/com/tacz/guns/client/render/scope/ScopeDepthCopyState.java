package com.tacz.guns.client.render.scope;

import com.mojang.blaze3d.systems.RenderSystem;
import com.tacz.guns.GunMod;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL32;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * Implements the true ocular screen-space mask around the ordered scope batches:
 *
 * <pre>
 * 1. BACKUP        save the original world depth
 * 2. (ocular draw) the invisible ocular writes near depth into the attachment
 * 3. APERTURE_COPY at the scope-body draw boundary, copy the resulting depth:
 *                  it differs from the world backup only where the ocular rasterized
 * 4. (body draw)   the scope body draws normally; pixels behind the aperture fail depth
 * 5. RESTORE       cleanup geometry writes the original world depth back
 * 6. MASK          reticle draws sample BOTH depths at gl_FragCoord:
 *                  the original world depth and the ocular aperture depth
 * 7.               only pixels where ocularDepth &lt; worldDepth - epsilon may draw
 * 8.               every other pixel discards
 * </pre>
 *
 * The mask needs no stencil attachment and never replaces FBO attachments: the aperture copy
 * is a private sampleable depth texture, and the reticle fragment performs the comparison.
 */
public final class ScopeDepthCopyState {
    public enum Operation {
        NONE,
        BACKUP,
        APERTURE_COPY,
        RESTORE,
        /** Keep fragments inside the ocular (reticles). */
        MASK,
        /** Keep fragments outside the ocular (viewmodel muzzle-flash layers). */
        MASK_OUTSIDE
    }

    public static final String MODE_UNIFORM = "tacz_DepthRestoreMode";
    public static final String SAMPLER_UNIFORM = "tacz_DepthBackupSampler";
    public static final String IRIS_WORLD_DEPTH_UNIFORM = "depthtex2";

    /** Enables the reticle screen-space mask branch. 0 keeps every ordinary shader dormant. */
    public static final String MASK_MODE_UNIFORM = "tacz_ScopeMaskMode";
    public static final String MASK_CENTER_UNIFORM = "tacz_ScopeMaskCenter";
    public static final String MASK_RADIUS_UNIFORM = "tacz_ScopeMaskRadius";
    public static final String MASK_COVERAGE_UNIFORM = "tacz_ScopeMaskCoverage";
    /** Vanilla mask shaders read the pre-ocular world-depth backup from this sampler. */
    public static final String MASK_WORLD_SAMPLER_UNIFORM = "tacz_WorldDepthSampler";
    /** All mask implementations read the post-ocular aperture depth from this sampler. */
    public static final String APERTURE_SAMPLER_UNIFORM = "tacz_ApertureDepthSampler";
    /** Cleanup reads depth after the scope body draw to preserve visible hand geometry. */
    public static final String POST_BODY_SAMPLER_UNIFORM = "tacz_PostBodyDepthSampler";

    private static final ThreadLocal<Operation> CURRENT = ThreadLocal.withInitial(() -> Operation.NONE);
    /** Programs whose scope uniforms were written and still need to be cleared. */
    private static final IntOpenHashSet DIRTY_PROGRAMS = new IntOpenHashSet();
    private static final Int2ObjectOpenHashMap<ProgramUniforms> UNIFORMS = new Int2ObjectOpenHashMap<>();

    private static final class ProgramUniforms {
        int mode = Integer.MIN_VALUE;
        int mask = Integer.MIN_VALUE;
        int maskCenter = Integer.MIN_VALUE;
        int maskRadius = Integer.MIN_VALUE;
        int maskCoverage = Integer.MIN_VALUE;
        int depthBlock = Integer.MIN_VALUE;
        int maskBlock = Integer.MIN_VALUE;
    }

    public static void invalidateUniformCache() {
        UNIFORMS.clear();
        DIRTY_PROGRAMS.clear();
    }

    private static ProgramUniforms uniforms(int program) {
        ProgramUniforms found = UNIFORMS.get(program);
        if (found != null) {
            return found;
        }
        found = new ProgramUniforms();
        found.mode = GL20.glGetUniformLocation(program, MODE_UNIFORM);
        found.mask = GL20.glGetUniformLocation(program, MASK_MODE_UNIFORM);
        found.maskCenter = GL20.glGetUniformLocation(program, MASK_CENTER_UNIFORM);
        found.maskRadius = GL20.glGetUniformLocation(program, MASK_RADIUS_UNIFORM);
        found.maskCoverage = GL20.glGetUniformLocation(program, MASK_COVERAGE_UNIFORM);
        found.depthBlock = GL31.glGetUniformBlockIndex(program, DEPTH_BLOCK);
        found.maskBlock = GL31.glGetUniformBlockIndex(program, MASK_BLOCK);
        UNIFORMS.put(program, found);
        return found;
    }

    /**
     * The ocular depth difference is the mask. A second fixed 80-GUI-pixel ellipse clipped valid
     * optical apertures whenever animation, recoil or pack geometry moved the ocular off center.
     */
    private static final float FULL_DEPTH_MASK_COVERAGE = 1.0F;

    /** Exact pre-ocular world depth (steps 1/5); unused when Iris offers depthtex2 instead. */
    private static final DepthTextureTarget WORLD_TARGET = new DepthTextureTarget();
    /** Depth copied at the body boundary: world depth plus only the ocular differences (step 3). */
    private static final DepthTextureTarget APERTURE_TARGET = new DepthTextureTarget();
    /** Depth after the body draw; differs from APERTURE_TARGET where visible scope geometry survived. */
    private static final DepthTextureTarget POST_BODY_TARGET = new DepthTextureTarget();

    private static int backupSourceFbo;
    /** FBO bound while the ocular aperture drew; retained for diagnostics only. */
    private static int ocularSourceFbo;
    /**
     * Identity of the depth attachment the ocular wrote near depth into (recorded at BACKUP).
     *
     * <p><b>为什么用「深度附件身份」而不是 FBO id 做比对</b>：Iris 会把 LEVEL 渲染在其自建的
     * gbuffer FBO 上执行，并且同一 program 会因为 {@code before/afterTranslucent} 切换
     * 绑定<b>另一块 GlFramebuffer 对象</b>（在我们的 order(-3) 与 order(-2) 两个批次之间实测
     * 发生：fbo 90→94 / 89→93 / 91→95）。但这些 FBO 的深度附件是<b>同一块</b>
     * {@code currentDepthTexture}（Iris {@code RenderTargets#createGbufferFramebuffer} 对每个
     * gbuffer FBO 一律 {@code addDepthAttachment(currentDepthTexture)}，而 currentDepthTexture
     * 就是主渲染目标的深度纹理）。所以「ocular 写入的深度」在换绑后的 FBO 上同样可读，
     * 只看 FBO id 相等会把合法路径整体误杀（4:31/4:33 实测：Iris 下 mask 每次都被拒、
     * reticle 无裁剪外露）。反之，真正的「写错目标」（独立深度的轮廓线/GUI 离屏 FBO 等）
     * 由附件身份准确拦下。</p>
     */
    private static @javax.annotation.Nullable DepthIdentity ocularDepthIdentity;
    /** Identity of the depth attachment the vanilla world backup was blitted from. */
    private static @javax.annotation.Nullable DepthIdentity worldDepthIdentity;
    /** Identity of the depth attachment the aperture copy was taken from (recorded at step 3). */
    private static @javax.annotation.Nullable DepthIdentity apertureDepthIdentity;
    private static boolean backupValid;
    private static boolean maskValid;
    /** Monotonic token and stage prevent a MASK draw from reusing a previous cycle's textures. */
    private static long cycleToken;
    private static long maskCycleToken = -1L;
    private static CycleStage cycleStage = CycleStage.IDLE;
    /** Whether a usable world-depth source exists for the mask (Iris depthtex2 or the vanilla copy). */
    private static boolean maskWorldValid;
    private static boolean useIrisPreHandDepth;
    private static boolean loggedIrisPreHandDepth;
    private static boolean loggedApertureActive;
    private static boolean loggedSelectiveRestoreActive;
    private static boolean loggedMaskActiveIris;
    private static boolean loggedMaskActiveVanilla;
    private static boolean loggedMaskBounds;

    private static final List<OverriddenUnit> OVERRIDDEN_UNITS = new ArrayList<>(3);
    private static boolean loggedActive;
    /**
     * Reasons already logged. A strict "last reason only" dedup floods the log when a degraded
     * cycle alternates between two reasons (e.g. Iris' twin framebuffers), so dedup per reason
     * with a bounded vocabulary instead.
     */
    private static final java.util.Set<String> LOGGED_FAILURES = new java.util.HashSet<>();

    private ScopeDepthCopyState() {
    }

    public static void begin(Operation operation) {
        RenderSystem.assertOnRenderThread();
        CURRENT.set(operation);
    }

    /** @return whether GlCommandEncoder should execute the pending draw. */
    public static boolean beforeDraw() {
        RenderSystem.assertOnRenderThread();
        Operation operation = CURRENT.get();
        if (operation == Operation.NONE && DIRTY_PROGRAMS.isEmpty()) {
            return true;
        }
        int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        return switch (operation) {
            case BACKUP -> {
                disableScopeBranches(program);
                cycleToken++;
                cycleStage = CycleStage.BACKUP;
                maskCycleToken = -1L;
                maskValid = false;
                maskWorldValid = false;
                // Recorded on BOTH the Iris and vanilla paths: this is the surface the ocular draw
                // is about to write near depth into, and step 3 must copy exactly this surface.
                // Note the depth attachment identity is the durable key — Iris rebinds a different
                // GlFramebuffer (sharing the same depth texture) between our ordered batches, so
                // comparing FBO ids would veto every valid Iris cycle (observed fbo 90->94/89->93/91->95).
                ocularSourceFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
                ocularDepthIdentity = captureDepthIdentity();
                if (program > 0
                        && GL20.glGetUniformLocation(program, MODE_UNIFORM) >= 0
                        && GL20.glGetUniformLocation(program, IRIS_WORLD_DEPTH_UNIFORM) >= 0) {
                    // Iris copies exact world depth before HAND_SOLID into depthtex2.
                    useIrisPreHandDepth = true;
                    backupValid = true;
                    maskWorldValid = true;
                    if (!loggedIrisPreHandDepth) {
                        loggedIrisPreHandDepth = true;
                        GunMod.LOGGER.info("[TACZ Scope] Using Iris depthtex2 as exact pre-hand depth backup.");
                    }
                } else {
                    useIrisPreHandDepth = false;
                    maskWorldValid = backupCurrentDepth();
                }
                yield true;
            }
            case APERTURE_COPY -> {
                // Step 3 runs at the body draw boundary: nothing but the ocular draw at order -3 has
                // written depth since the world backup, so this copy isolates the ocular footprint.
                disableScopeBranches(program);
                maskValid = cycleStage == CycleStage.BACKUP
                        && copyApertureDepth() && maskWorldValid;
                cycleStage = maskValid ? CycleStage.APERTURE_COPIED : CycleStage.INVALID;
                yield true;
            }
            case RESTORE -> prepareRestoreDraw(program);
            case MASK -> prepareMaskDraw(program, 1);
            case MASK_OUTSIDE -> prepareMaskDraw(program, 2);
            case NONE -> {
                if (program > 0 && DIRTY_PROGRAMS.remove(program)) {
                    disableScopeBranches(program);
                }
                yield true;
            }
        };
    }

    public static void end() {
        for (int i = OVERRIDDEN_UNITS.size() - 1; i >= 0; i--) {
            OverriddenUnit unit = OVERRIDDEN_UNITS.get(i);
            int previousActiveTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit.unit());
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, unit.previousBinding());
            GL13.glActiveTexture(previousActiveTexture);
        }
        OVERRIDDEN_UNITS.clear();
        CURRENT.set(Operation.NONE);
    }

    private static void disableScopeBranches(int program) {
        if (program <= 0) {
            return;
        }
        zeroUniform(program, MODE_UNIFORM);
        zeroUniform(program, MASK_MODE_UNIFORM);
    }

    private static void zeroUniform(int program, String name) {
        if (MODE_UNIFORM.equals(name)) {
            setDepthMode(program, 0);
            return;
        }
        if (MASK_MODE_UNIFORM.equals(name)) {
            setMask(program, 0, 0.5F, 0.5F, 1.0F, 1.0F, 1.0F);
            return;
        }
        int location = GL20.glGetUniformLocation(program, name);
        if (location >= 0) {
            GL20.glUniform1i(location, 0);
        }
    }

    private static final int DEPTH_BLOCK_BINDING = 7;
    private static final int MASK_BLOCK_BINDING = 6;
    private static final String DEPTH_BLOCK = "TaczDepthRestore";
    private static final String MASK_BLOCK = "TaczScopeMask";
    private static int depthUbo;
    private static int maskUbo;
    private static final ByteBuffer DEPTH_UBO_DATA = ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder());
    private static final ByteBuffer MASK_UBO_DATA = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder());

    private static boolean hasUniformBlock(int program, String block) {
        if (program <= 0) {
            return false;
        }
        int index = DEPTH_BLOCK.equals(block) ? uniforms(program).depthBlock : uniforms(program).maskBlock;
        return index != GL31.GL_INVALID_INDEX;
    }

    private static boolean canSetDepthMode(int program) {
        return program > 0 && (uniforms(program).mode >= 0 || hasUniformBlock(program, DEPTH_BLOCK));
    }

    private static boolean canSetMask(int program) {
        return program > 0 && (uniforms(program).mask >= 0 || hasUniformBlock(program, MASK_BLOCK));
    }

    private static boolean setDepthMode(int program, int mode) {
        int location = uniforms(program).mode;
        if (location >= 0) {
            if (mode != 0) {
                DIRTY_PROGRAMS.add(program);
            }
            GL20.glUniform1i(location, mode);
            return true;
        }
        if (!hasUniformBlock(program, DEPTH_BLOCK)) {
            return false;
        }
        if (mode != 0) {
            DIRTY_PROGRAMS.add(program);
        }
        DEPTH_UBO_DATA.clear();
        DEPTH_UBO_DATA.putInt(mode);
        while (DEPTH_UBO_DATA.position() < DEPTH_UBO_DATA.capacity()) {
            DEPTH_UBO_DATA.put((byte) 0);
        }
        DEPTH_UBO_DATA.flip();
        if (depthUbo == 0) {
            depthUbo = GL15.glGenBuffers();
        }
        int previous = GL15.glGetInteger(GL31.GL_UNIFORM_BUFFER_BINDING);
        GL15.glBindBuffer(GL31.GL_UNIFORM_BUFFER, depthUbo);
        GL15.glBufferData(GL31.GL_UNIFORM_BUFFER, DEPTH_UBO_DATA, GL15.GL_DYNAMIC_DRAW);
        GL31.glUniformBlockBinding(program, uniforms(program).depthBlock, DEPTH_BLOCK_BINDING);
        GL30.glBindBufferBase(GL31.GL_UNIFORM_BUFFER, DEPTH_BLOCK_BINDING, depthUbo);
        GL15.glBindBuffer(GL31.GL_UNIFORM_BUFFER, previous);
        return true;
    }

    private static boolean setMask(int program, int mode, float centerX, float centerY, float radiusX, float radiusY, float coverage) {
        ProgramUniforms uniforms = uniforms(program);
        int location = uniforms.mask;
        if (location >= 0) {
            if (mode != 0) {
                DIRTY_PROGRAMS.add(program);
            }
            GL20.glUniform1i(location, mode);
            int center = uniforms.maskCenter;
            int radius = uniforms.maskRadius;
            int coverageLocation = uniforms.maskCoverage;
            if (center >= 0) {
                GL20.glUniform2f(center, centerX, centerY);
            }
            if (radius >= 0) {
                GL20.glUniform2f(radius, radiusX, radiusY);
            }
            if (coverageLocation >= 0) {
                GL20.glUniform1f(coverageLocation, coverage);
            }
            return true;
        }
        if (!hasUniformBlock(program, MASK_BLOCK)) {
            return false;
        }
        if (mode != 0) {
            DIRTY_PROGRAMS.add(program);
        }
        MASK_UBO_DATA.clear();
        MASK_UBO_DATA.putInt(mode);
        MASK_UBO_DATA.putInt(0);
        MASK_UBO_DATA.putFloat(centerX);
        MASK_UBO_DATA.putFloat(centerY);
        MASK_UBO_DATA.putFloat(radiusX);
        MASK_UBO_DATA.putFloat(radiusY);
        MASK_UBO_DATA.putFloat(coverage);
        while (MASK_UBO_DATA.position() < MASK_UBO_DATA.capacity()) {
            MASK_UBO_DATA.put((byte) 0);
        }
        MASK_UBO_DATA.flip();
        if (maskUbo == 0) {
            maskUbo = GL15.glGenBuffers();
        }
        int previous = GL15.glGetInteger(GL31.GL_UNIFORM_BUFFER_BINDING);
        GL15.glBindBuffer(GL31.GL_UNIFORM_BUFFER, maskUbo);
        GL15.glBufferData(GL31.GL_UNIFORM_BUFFER, MASK_UBO_DATA, GL15.GL_DYNAMIC_DRAW);
        GL31.glUniformBlockBinding(program, uniforms(program).maskBlock, MASK_BLOCK_BINDING);
        GL30.glBindBufferBase(GL31.GL_UNIFORM_BUFFER, MASK_BLOCK_BINDING, maskUbo);
        GL15.glBindBuffer(GL31.GL_UNIFORM_BUFFER, previous);
        return true;
    }

    private static boolean backupCurrentDepth() {
        backupValid = copyCurrentDepth(WORLD_TARGET, "world depth backup");
        worldDepthIdentity = backupValid ? captureDepthIdentity() : null;
        if (backupValid && !loggedActive) {
            loggedActive = true;
            DepthTextureTarget target = WORLD_TARGET;
            GunMod.LOGGER.info("[TACZ Scope] Exact ocular depth backup active (fbo={}, size={}x{}, format=0x{}).",
                    backupSourceFbo, target.width(), target.height(), Integer.toHexString(target.internalFormat()));
        }
        return backupValid;
    }

    private static boolean copyApertureDepth() {
        if (!backupValid) {
            logFailure("ocular aperture copy skipped: no valid world-depth backup in this cycle");
            return false;
        }
        int sourceFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        DepthIdentity currentDepth = captureDepthIdentity();
        if (ocularDepthIdentity == null || !ocularDepthIdentity.equals(currentDepth)) {
            logFailure("ocular aperture copy depth attachment " + currentDepth
                    + " (fbo " + sourceFbo + ") does not match the ocular-written depth "
                    + ocularDepthIdentity + " (fbo " + ocularSourceFbo + ")");
            return false;
        }
        boolean copied = copyCurrentDepth(APERTURE_TARGET, "ocular aperture depth");
        if (copied) {
            apertureDepthIdentity = currentDepth;
        }
        if (copied && !loggedApertureActive) {
            loggedApertureActive = true;
            GunMod.LOGGER.info("[TACZ Scope] Ocular aperture screen-space mask active.");
        }
        return copied;
    }

    private static boolean copyCurrentDepth(DepthTextureTarget target, String debugName) {
        int sourceFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        DepthInfo depth = inspectDepthAttachment();
        if (sourceFbo == 0 || depth == null || depth.samples() != 0 || !target.ensure(depth)) {
            logFailure("cannot prepare sampleable " + debugName + " for fbo=" + sourceFbo);
            return false;
        }

        clearGlErrors();
        int previousRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int previousDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, sourceFbo);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, target.framebuffer());
        GL30.glBlitFramebuffer(
                0, 0, depth.width(), depth.height(),
                0, 0, depth.width(), depth.height(),
                GL11.GL_DEPTH_BUFFER_BIT,
                GL11.GL_NEAREST
        );
        int error = GL11.glGetError();
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previousRead);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousDraw);

        boolean copied = error == GL11.GL_NO_ERROR;
        backupSourceFbo = copied ? sourceFbo : 0;
        if (!copied) {
            logFailure(debugName + " blit failed with GL error 0x" + Integer.toHexString(error));
        }
        return copied;
    }

    private static boolean prepareRestoreDraw(int program) {
        if (cycleStage != CycleStage.APERTURE_COPIED || !backupValid || program <= 0) {
            cycleStage = CycleStage.INVALID;
            maskValid = false;
            return false;
        }

        // Under Iris the cleanup program is the shared HAND shader: a mask flag left over from a
        // reticle draw must never survive into the restore draw (and vice versa below).
        zeroUniform(program, MASK_MODE_UNIFORM);

        int destinationFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        DepthInfo destination = inspectDepthAttachment();
        DepthIdentity currentDepth = captureDepthIdentity();

        // Capture depth AFTER the scope body. Comparing it with APERTURE_TARGET lets the cleanup
        // distinguish untouched invisible-ocular pixels from visible scope geometry that wrote a
        // nearer depth. The old unconditional restore erased both, allowing later Iris water,
        // particles and clouds to composite over low-power sight internals.
        boolean selectiveRestore = maskValid
                && destination != null
                && destination.width() == APERTURE_TARGET.width()
                && destination.height() == APERTURE_TARGET.height()
                && destination.internalFormat() == APERTURE_TARGET.internalFormat()
                && apertureDepthIdentity != null
                && apertureDepthIdentity.equals(currentDepth)
                && copyCurrentDepth(POST_BODY_TARGET, "post-scope-body depth");

        int apertureLocation = GL20.glGetUniformLocation(program, APERTURE_SAMPLER_UNIFORM);
        int postBodyLocation = GL20.glGetUniformLocation(program, POST_BODY_SAMPLER_UNIFORM);
        if (selectiveRestore && (apertureLocation < 0 || postBodyLocation < 0)) {
            selectiveRestore = false;
            logFailure("cleanup shader has no selective depth-preservation samplers; using legacy restore");
        }
        if (selectiveRestore && !loggedSelectiveRestoreActive) {
            loggedSelectiveRestoreActive = true;
            GunMod.LOGGER.info("[TACZ Scope] Selective depth cleanup active; visible scope depth will survive world restore.");
        }

        if (useIrisPreHandDepth) {
            int irisDepthLocation = GL20.glGetUniformLocation(program, IRIS_WORLD_DEPTH_UNIFORM);
            if (!canSetDepthMode(program) || irisDepthLocation < 0) {
                cycleStage = CycleStage.INVALID;
                maskValid = false;
                logFailure("Iris cleanup shader has no depthtex2 restore branch");
                return false;
            }
            if (selectiveRestore) {
                int apertureUnit = bindDepthTexture(1, APERTURE_TARGET.texture());
                int postBodyUnit = bindDepthTexture(2, POST_BODY_TARGET.texture());
                GL20.glUniform1i(apertureLocation, apertureUnit);
                GL20.glUniform1i(postBodyLocation, postBodyUnit);
            }
            // Mode 2 preserves body depth; mode 1 is the old fail-safe unconditional restore.
            setDepthMode(program, selectiveRestore ? 2 : 1);
            backupValid = false;
            cycleStage = CycleStage.RESTORED;
            maskCycleToken = cycleToken;
            return true;
        }

        // Same shared-depth rule as the aperture copy: a different FBO is allowed only when it
        // carries the same depth attachment. Vanilla additionally validates the world backup format.
        if (worldDepthIdentity == null || !worldDepthIdentity.equals(currentDepth)
                || destination == null
                || destination.width() != WORLD_TARGET.width()
                || destination.height() != WORLD_TARGET.height()
                || destination.internalFormat() != WORLD_TARGET.internalFormat()) {
            backupValid = false;
            cycleStage = CycleStage.INVALID;
            maskValid = false;
            logFailure("depth restore target does not match the backed-up hand depth attachment (fbo "
                    + destinationFbo + ", backup fbo " + backupSourceFbo + ")");
            return false;
        }

        int samplerLocation = GL20.glGetUniformLocation(program, SAMPLER_UNIFORM);
        if (!canSetDepthMode(program) || samplerLocation < 0) {
            cycleStage = CycleStage.INVALID;
            maskValid = false;
            logFailure("active cleanup shader has no depth-restore uniforms");
            return false;
        }

        if (selectiveRestore) {
            int apertureUnit = bindDepthTexture(1, APERTURE_TARGET.texture());
            int postBodyUnit = bindDepthTexture(2, POST_BODY_TARGET.texture());
            int worldUnit = bindDepthTexture(3, WORLD_TARGET.texture());
            GL20.glUniform1i(apertureLocation, apertureUnit);
            GL20.glUniform1i(postBodyLocation, postBodyUnit);
            GL20.glUniform1i(samplerLocation, worldUnit);
        } else {
            int worldUnit = bindDepthTexture(1, WORLD_TARGET.texture());
            GL20.glUniform1i(samplerLocation, worldUnit);
        }
        setDepthMode(program, selectiveRestore ? 2 : 1);
        backupValid = false;
        cycleStage = CycleStage.RESTORED;
        maskCycleToken = cycleToken;
        return true;
    }

    /**
     * Steps 6-8: bind the world-depth backup and the ocular aperture copy, then enable the mask
     * branch. When anything is missing the draw falls back to the previous unmasked behavior
     * (mode stays 0) for non-mask draws. MASK and MASK_OUTSIDE fail closed so a
     * missed aperture cycle cannot paint an unmasked fullscreen blackout.
     */
    private static boolean prepareMaskDraw(int program, int maskMode) {
        boolean failClosed = maskMode == 1 || maskMode == 2;
        if (program <= 0) {
            return !failClosed;
        }
        int maskLocation = GL20.glGetUniformLocation(program, MASK_MODE_UNIFORM);
        boolean legacyMask = maskLocation >= 0;
        if (!legacyMask && !hasUniformBlock(program, MASK_BLOCK)) {
            if (failClosed) {
                logFailure("scope mask draw skipped: active shader has no mask branch");
            }
            return !failClosed;
        }
        int centerLocation = GL20.glGetUniformLocation(program, MASK_CENTER_UNIFORM);
        int radiusLocation = GL20.glGetUniformLocation(program, MASK_RADIUS_UNIFORM);
        int coverageLocation = GL20.glGetUniformLocation(program, MASK_COVERAGE_UNIFORM);
        if (legacyMask && (centerLocation < 0 || radiusLocation < 0 || coverageLocation < 0)) {
            setMask(program, 0, 0.5F, 0.5F, 1.0F, 1.0F, 1.0F);
            if (failClosed) {
                logFailure("scope mask draw skipped: missing ocular-depth mask uniforms");
            }
            return !failClosed;
        }
        // The mask and restore branches share Iris' HAND shader; never let the restore flag bleed
        // into the reticle draw.
        zeroUniform(program, MODE_UNIFORM);
        if (!maskValid || cycleStage != CycleStage.RESTORED || maskCycleToken != cycleToken) {
            setMask(program, 0, 0.5F, 0.5F, 1.0F, 1.0F, 1.0F);
            if (failClosed) {
                logFailure("scope mask draw skipped: no complete aperture cycle for this submission");
            }
            return !failClosed;
        }

        DepthInfo destination = inspectDepthAttachment();
        DepthIdentity currentDepth = captureDepthIdentity();
        if (destination == null
                || destination.width() != APERTURE_TARGET.width()
                || destination.height() != APERTURE_TARGET.height()
                || destination.internalFormat() != APERTURE_TARGET.internalFormat()
                || apertureDepthIdentity == null || !apertureDepthIdentity.equals(currentDepth)) {
            setMask(program, 0, 0.5F, 0.5F, 1.0F, 1.0F, 1.0F);
            logFailure("scope mask target does not match the aperture copy surface (depth "
                    + currentDepth + " vs copied " + apertureDepthIdentity + ")");
            return !failClosed;
        }

        int apertureLocation = GL20.glGetUniformLocation(program, APERTURE_SAMPLER_UNIFORM);
        int irisWorldLocation = GL20.glGetUniformLocation(program, IRIS_WORLD_DEPTH_UNIFORM);
        int worldLocation = GL20.glGetUniformLocation(program, MASK_WORLD_SAMPLER_UNIFORM);

        if (apertureLocation < 0) {
            setMask(program, 0, 0.5F, 0.5F, 1.0F, 1.0F, 1.0F);
            logFailure("reticle shader has no ocular aperture sampler");
            return !failClosed;
        }
        boolean irisWorld = useIrisPreHandDepth && irisWorldLocation >= 0;
        // The vanilla branch may only bind a world-depth sampler when this cycle actually blitted
        // the backup; otherwise texture 0 would discard every reticle pixel.
        if (!irisWorld && (worldLocation < 0 || WORLD_TARGET.texture() == 0)) {
            setMask(program, 0, 0.5F, 0.5F, 1.0F, 1.0F, 1.0F);
            logFailure("reticle shader has no usable world-depth source for the ocular mask");
            return !failClosed;
        }

        // The ocular copy occupies the highest unit; the vanilla world backup sits one below it.
        // Iris mask shaders sample its depthtex2 instead of the second unit.
        int apertureUnit = bindDepthTexture(1, APERTURE_TARGET.texture());
        GL20.glUniform1i(apertureLocation, apertureUnit);
        if (!irisWorld) {
            int worldUnit = bindDepthTexture(2, WORLD_TARGET.texture());
            GL20.glUniform1i(worldLocation, worldUnit);
        }
        // The actual rasterized ocular depth difference is authoritative. Keep the legacy uniforms
        // initialized for shader compatibility, but make their bounds cover the entire framebuffer.
        setMask(program, maskMode, 0.5F, 0.5F, 1.0F, 1.0F, FULL_DEPTH_MASK_COVERAGE);
        if (!loggedMaskBounds) {
            loggedMaskBounds = true;
            GunMod.LOGGER.info("[TACZ Scope] ocular-depth-only mask active; fixed 80 GUI-pixel bound disabled (framebuffer={}x{}).",
                    APERTURE_TARGET.width(), APERTURE_TARGET.height());
        }
        // 1 keeps the ocular interior (reticles); 2 discards it (muzzle flash/viewmodel FX).
        // Log each mask flavour once: toggling a shader pack switches between them mid-session,
        // and a single boolean would hide the Iris path ever becoming active.
        if (irisWorld ? !loggedMaskActiveIris : !loggedMaskActiveVanilla) {
            if (irisWorld) {
                loggedMaskActiveIris = true;
            } else {
                loggedMaskActiveVanilla = true;
            }
            GunMod.LOGGER.info("[TACZ Scope] Scope draws now masked by the ocular aperture depth"
                    + (irisWorld ? " (Iris depthtex2 world source)." : " (vanilla world-depth backup)."));
        }
        return true;
    }

    /**
     * Binds a depth texture to a high texture unit that vanilla/Iris sampler setup does not use,
     * records the previous binding for {@link #end()}, and returns the unit index.
     *
     * @param fromTop 1 selects {@code GL_MAX_TEXTURE_IMAGE_UNITS - 1}, 2 selects the unit below it
     */
    private static int bindDepthTexture(int fromTop, int texture) {
        int textureUnit = Math.max(3, GL11.glGetInteger(GL20.GL_MAX_TEXTURE_IMAGE_UNITS) - fromTop);
        int previousActiveTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + textureUnit);
        int previousBinding = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL13.glActiveTexture(previousActiveTexture);
        OVERRIDDEN_UNITS.add(new OverriddenUnit(textureUnit, previousBinding));
        return textureUnit;
    }

    /**
     * Captures the identity of the depth attachment of the currently bound framebuffer, as
     * {@code (objectType, objectName)}. Two framebuffers sharing one depth texture strip (e.g.
     * Iris' before/after-translucent twins) report equal identities; a genuinely different
     * depth surface (outline targets, GUI offscreen buffers, missing attachment) does not.
     */
    private static @javax.annotation.Nullable DepthIdentity captureDepthIdentity() {
        int type = GL30.glGetFramebufferAttachmentParameteri(
                GL30.GL_FRAMEBUFFER,
                GL30.GL_DEPTH_ATTACHMENT,
                GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE
        );
        if (type == GL11.GL_NONE) {
            return null;
        }
        int name = GL30.glGetFramebufferAttachmentParameteri(
                GL30.GL_FRAMEBUFFER,
                GL30.GL_DEPTH_ATTACHMENT,
                GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME
        );
        if (name == 0) {
            return null;
        }
        return new DepthIdentity(type, name);
    }

    private static DepthInfo inspectDepthAttachment() {
        int type = GL30.glGetFramebufferAttachmentParameteri(
                GL30.GL_FRAMEBUFFER,
                GL30.GL_DEPTH_ATTACHMENT,
                GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE
        );
        if (type == GL11.GL_NONE) {
            return null;
        }
        int name = GL30.glGetFramebufferAttachmentParameteri(
                GL30.GL_FRAMEBUFFER,
                GL30.GL_DEPTH_ATTACHMENT,
                GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME
        );

        if (type == GL11.GL_TEXTURE) {
            int level = GL30.glGetFramebufferAttachmentParameteri(
                    GL30.GL_FRAMEBUFFER,
                    GL30.GL_DEPTH_ATTACHMENT,
                    GL30.GL_FRAMEBUFFER_ATTACHMENT_TEXTURE_LEVEL
            );
            int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, name);
            int width = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, level, GL11.GL_TEXTURE_WIDTH);
            int height = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, level, GL11.GL_TEXTURE_HEIGHT);
            int format = GL11.glGetTexLevelParameteri(
                    GL11.GL_TEXTURE_2D, level, GL11.GL_TEXTURE_INTERNAL_FORMAT);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, previousTexture);
            return width > 0 && height > 0 ? new DepthInfo(width, height, format, 0) : null;
        }

        if (type == GL30.GL_RENDERBUFFER) {
            int previousRenderbuffer = GL11.glGetInteger(GL30.GL_RENDERBUFFER_BINDING);
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, name);
            int width = GL30.glGetRenderbufferParameteri(GL30.GL_RENDERBUFFER, GL30.GL_RENDERBUFFER_WIDTH);
            int height = GL30.glGetRenderbufferParameteri(GL30.GL_RENDERBUFFER, GL30.GL_RENDERBUFFER_HEIGHT);
            int format = GL30.glGetRenderbufferParameteri(
                    GL30.GL_RENDERBUFFER, GL30.GL_RENDERBUFFER_INTERNAL_FORMAT);
            int samples = GL30.glGetRenderbufferParameteri(
                    GL30.GL_RENDERBUFFER, GL30.GL_RENDERBUFFER_SAMPLES);
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, previousRenderbuffer);
            return width > 0 && height > 0 ? new DepthInfo(width, height, format, samples) : null;
        }
        return null;
    }

    private static TextureAllocation textureAllocation(int internalFormat) {
        if (internalFormat == GL30.GL_DEPTH24_STENCIL8) {
            return new TextureAllocation(GL30.GL_DEPTH_STENCIL, GL30.GL_UNSIGNED_INT_24_8);
        }
        if (internalFormat == GL32.GL_DEPTH32F_STENCIL8) {
            return new TextureAllocation(GL30.GL_DEPTH_STENCIL, GL32.GL_FLOAT_32_UNSIGNED_INT_24_8_REV);
        }
        if (internalFormat == GL14.GL_DEPTH_COMPONENT16) {
            return new TextureAllocation(GL11.GL_DEPTH_COMPONENT, GL11.GL_UNSIGNED_SHORT);
        }
        if (internalFormat == GL14.GL_DEPTH_COMPONENT24) {
            return new TextureAllocation(GL11.GL_DEPTH_COMPONENT, GL11.GL_UNSIGNED_INT);
        }
        if (internalFormat == GL14.GL_DEPTH_COMPONENT32 || internalFormat == GL30.GL_DEPTH_COMPONENT32F) {
            return new TextureAllocation(GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT);
        }
        return null;
    }

    private static boolean isPackedDepthStencil(int internalFormat) {
        return internalFormat == GL30.GL_DEPTH24_STENCIL8
                || internalFormat == GL32.GL_DEPTH32F_STENCIL8;
    }

    private static void clearGlErrors() {
        while (GL11.glGetError() != GL11.GL_NO_ERROR) {
            // drain stale errors so blit diagnostics are attributable
        }
    }

    private static void logFailure(String reason) {
        if (LOGGED_FAILURES.size() > 32) {
            LOGGED_FAILURES.clear();
        }
        if (LOGGED_FAILURES.add(reason)) {
            GunMod.LOGGER.warn("[TACZ Scope] {}", reason);
        }
    }

    private record DepthInfo(int width, int height, int internalFormat, int samples) {
    }

    /** GL object identity of a framebuffer's depth attachment: {@code OBJECT_TYPE + OBJECT_NAME}. */
    private record DepthIdentity(int objectType, int objectName) {
    }

    private record TextureAllocation(int externalFormat, int type) {
    }

    private record OverriddenUnit(int unit, int previousBinding) {
    }

    private enum CycleStage {
        IDLE,
        BACKUP,
        APERTURE_COPIED,
        RESTORED,
        INVALID
    }

    /** A private sampleable depth texture plus the depth-only FBO wrapped around it. */
    private static final class DepthTextureTarget {
        private int framebuffer;
        private int texture;
        private int width;
        private int height;
        private int internalFormat;

        int framebuffer() {
            return this.framebuffer;
        }

        int texture() {
            return this.texture;
        }

        int width() {
            return this.width;
        }

        int height() {
            return this.height;
        }

        int internalFormat() {
            return this.internalFormat;
        }

        boolean ensure(DepthInfo depth) {
            if (this.framebuffer == 0 || !GL30.glIsFramebuffer(this.framebuffer)) {
                this.framebuffer = GL30.glGenFramebuffers();
            }
            if (this.texture == 0 || !GL11.glIsTexture(this.texture)) {
                this.texture = GL11.glGenTextures();
                this.width = 0;
                this.height = 0;
                this.internalFormat = 0;
            }

            int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, this.texture);
            if (this.width != depth.width()
                    || this.height != depth.height()
                    || this.internalFormat != depth.internalFormat()) {
                TextureAllocation allocation = textureAllocation(depth.internalFormat());
                if (allocation == null) {
                    GL11.glBindTexture(GL11.GL_TEXTURE_2D, previousTexture);
                    return false;
                }
                GL11.glTexImage2D(
                        GL11.GL_TEXTURE_2D,
                        0,
                        depth.internalFormat(),
                        depth.width(),
                        depth.height(),
                        0,
                        allocation.externalFormat(),
                        allocation.type(),
                        (java.nio.ByteBuffer) null
                );
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_COMPARE_MODE, GL11.GL_NONE);
                this.width = depth.width();
                this.height = depth.height();
                this.internalFormat = depth.internalFormat();
            }

            int previousRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            int previousDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, this.framebuffer);
            GL32.glFramebufferTexture(
                    GL30.GL_FRAMEBUFFER,
                    isPackedDepthStencil(depth.internalFormat())
                            ? GL30.GL_DEPTH_STENCIL_ATTACHMENT
                            : GL30.GL_DEPTH_ATTACHMENT,
                    this.texture,
                    0
            );
            GL11.glDrawBuffer(GL11.GL_NONE);
            GL11.glReadBuffer(GL11.GL_NONE);
            int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);

            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previousRead);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousDraw);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, previousTexture);
            return status == GL30.GL_FRAMEBUFFER_COMPLETE;
        }
    }
}
