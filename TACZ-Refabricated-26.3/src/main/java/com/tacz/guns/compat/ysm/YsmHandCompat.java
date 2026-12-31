package com.tacz.guns.compat.ysm;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.GunMod;
import com.tacz.guns.util.RenderHelper;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;

/**
 * TACZ-only bridge to OpenYSM first-person hands.
 *
 * <p>OpenYSM skips {@code AvatarRenderer.renderRightHand} while a TACZ gun is
 * held, so TACZ must call {@code ReplacePlayerHandRenderEvent.onRenderArm}
 * itself. That API still applies vanilla empty-hand offsets
 * {@code translate(±0.25, 1.8)} + {@code scale(-1,-1,1)}; those are inverted
 * here so the character mesh stays on the gun-bone pose. The arm geo is still
 * in character space, so {@code LeftArm}/{@code RightArm} bind-pose pivots are
 * translated <em>before</em> invert ({@code -pivot/16}) onto the gun locator.
 *
 * <p>TACZ {@code LeftHandRender} applies 180°Z for Steve {@code ModelPart}
 * arms. That rotation is cancelled here before align: Bedrock YSM +Y is up,
 * Steve local +Y is down the arm, so keeping 180°Z throws the YSM hand off
 * the grip. After cancel, the vanilla arm {@code ModelPart} pos
 * {@code (±5, 2, 0)/16} is applied as {@code 180Z × pos} so the shoulder
 * sits where TACZ authored the Steve attach. Unofficial Fabric TACZ keeps
 * 180°Z because it only draws Steve arms.</p>
 */
@Environment(EnvType.CLIENT)
public final class YsmHandCompat {
    private static final String MOD_ID = "yes_steve_model";
    private static final String EVENT_CLASS = "com.elfmcys.yesstevemodel.client.event.ReplacePlayerHandRenderEvent";
    private static final String CONTEXT_CLASS = "com.elfmcys.yesstevemodel.client.renderer.RenderContext";
    private static final String BUFFER_CLASS = "rip.ysm.render.YsmBufferSource";
    private static final String CAPABILITY_CLASS = "com.elfmcys.yesstevemodel.capability.PlayerCapability";

    private static boolean resolved;
    private static boolean available;
    private static boolean failureLogged;
    private static Method onRenderArm;
    private static Method enterContext;
    private static Method exitContext;

    private static boolean pivotResolved;
    private static boolean pivotAvailable;
    private static Method capabilityGet;
    private static Method getTextureLocation;
    private static Method bufferImmediate;
    private static Method bufferRelease;
    private static Method getModelAssembly;
    private static Method getAnimationBundle;
    private static Method getArmModel;
    private static final Map<HumanoidArm, MeasuredArm> MEASURED = new EnumMap<>(HumanoidArm.class);

    /** @param pivot 这个模型没有这条手臂时是 {@code null} */
    private record MeasuredArm(WeakReference<Object> model, float @Nullable [] pivot) {
    }

    private YsmHandCompat() {
    }

    /** @param clipped 正在开镜、镜片里不能出现手臂时，按贴图和 YSM 原来的渲染类型，给出「镜内不画」的那种；平时是 {@code null} */
    public static boolean tryRenderArm(LocalPlayer player, HumanoidArm hand, PoseStack poseStack,
                                       SubmitNodeCollector collector, int packedLight,
                                       @Nullable BiFunction<Identifier, RenderType, RenderType> clipped) {
        if (player == null || hand == null || poseStack == null || collector == null || !ensureAvailable()) {
            return false;
        }
        Identifier texture = clipped == null ? null : lookupTexture(player);
        if (texture != null) {
            collector = RenderHelper.replaceRenderType(collector, type -> clipped.apply(texture, type));
        }
        final Object bufferSource;
        try {
            bufferSource = bufferImmediate.invoke(null);
        } catch (Throwable throwable) {
            giveUp("could not get a buffer from YSM", throwable);
            return false;
        }
        poseStack.pushPose();
        cancelTaczSteveHandRotation(poseStack);
        applySteveArmPartOffset(poseStack, hand);
        alignShoulderToGunLocator(poseStack, player, hand);
        invertVanillaFirstPersonOffset(poseStack, hand);
        boolean entered = false;
        try {
            enterContext.invoke(null, collector, null);
            entered = true;
            Object replaced = onRenderArm.invoke(null, player, hand, poseStack, bufferSource, collector, packedLight);
            return Boolean.TRUE.equals(replaced);
        } catch (Throwable throwable) {
            giveUp("YSM could not draw the arm", throwable);
            return false;
        } finally {
            try {
                bufferRelease.invoke(bufferSource); // 里面如果还攒着东西，这一步会提交，所以要赶在离开 YSM 的上下文之前
            } catch (Throwable throwable) {
                giveUp("YSM could not submit the arm", throwable);
            }
            if (entered) {
                try {
                    exitContext.invoke(null);
                } catch (Throwable ignored) {
                }
            }
            poseStack.popPose();
        }
    }

    static void cancelTaczSteveHandRotation(PoseStack poseStack) {
        poseStack.rotate(Axis.ZP.rotationDegrees(180.0f));
    }

    static void applySteveArmPartOffset(PoseStack poseStack, HumanoidArm hand) {
        float[] offset = YsmHandAlignMath.steveArmInGunSpace(hand == HumanoidArm.LEFT);
        poseStack.translate(offset[0], offset[1], offset[2]);
    }

    static void invertVanillaFirstPersonOffset(PoseStack poseStack, HumanoidArm hand) {
        poseStack.scale(-1.0f, -1.0f, 1.0f);
        if (hand == HumanoidArm.LEFT) {
            poseStack.translate(-0.25d, -1.8d, 0.0d);
        } else {
            poseStack.translate(0.25d, -1.8d, 0.0d);
        }
    }

    static void alignShoulderToGunLocator(PoseStack poseStack, LocalPlayer player, HumanoidArm hand) {
        float[] pivot = lookupArmRootPivotPixels(player, hand);
        if (pivot == null) {
            return;
        }
        float[] align = YsmHandAlignMath.shoulderAlignBlocks(pivot[0], pivot[1], pivot[2]);
        poseStack.translate(align[0], align[1], align[2]);
    }

    @Nullable
    private static Identifier lookupTexture(LocalPlayer player) {
        if (!ensurePivotApi()) {
            return null;
        }
        try {
            Optional<?> capability = (Optional<?>) capabilityGet.invoke(null, player);
            return capability.isEmpty() ? null : (Identifier) getTextureLocation.invoke(capability.get());
        } catch (Throwable throwable) {
            alignmentOff(throwable);
            return null;
        }
    }

    private static float[] lookupArmRootPivotPixels(LocalPlayer player, HumanoidArm hand) {
        if (!ensurePivotApi()) {
            return null;
        }
        try {
            Object optional = capabilityGet.invoke(null, player);
            if (!(optional instanceof Optional<?> capOptional) || capOptional.isEmpty()) {
                return null;
            }
            Object assembly = getModelAssembly.invoke(capOptional.get());
            Object bundle = assembly == null ? null : getAnimationBundle.invoke(assembly);
            Object armModel = bundle == null ? null : getArmModel.invoke(bundle);
            if (armModel == null) {
                return null;
            }
            // 按模型对象记，不按模型名：换模型时名字先变，新模型载入完之前给的还是旧的，按名字记就一直错下去
            MeasuredArm measured = MEASURED.get(hand);
            if (measured == null || measured.model().get() != armModel) {
                measured = new MeasuredArm(new WeakReference<>(armModel), measureArm(armModel, hand == HumanoidArm.LEFT ? "LeftArm" : "RightArm"));
                MEASURED.put(hand, measured);
            }
            return measured.pivot();
        } catch (Throwable throwable) {
            alignmentOff(throwable);
            return null;
        }
    }

    /**
     * 手臂骨骼的轴心，但高度按手尖来：原版手臂从肩到手尖是 10 像素，YSM 模型多半更长（酒狐 14 像素）。
     * 枪上的点是照原版手臂定的，对齐肩膀的话手会多伸出去一截，机瞄时盖住准星。
     *
     * @return 没有这根骨骼时是 {@code null}
     */
    private static float[] measureArm(Object armModel, String boneName) throws ReflectiveOperationException {
        List<?> bones = (List<?>) read(armModel, "bakedBones");
        float[] pivot = null;
        float handEnd = Float.POSITIVE_INFINITY;
        for (int i = 0; bones != null && i < bones.size(); i++) {
            Object bone = bones.get(i);
            if (boneName.equals(read(bone, "name"))) {
                pivot = new float[]{(Float) read(bone, "pivotX"), (Float) read(bone, "pivotY"), (Float) read(bone, "pivotZ")};
            } else if (!isUnder(bones, bone, boneName)) {
                continue;
            }
            for (Object cube : (List<?>) read(bone, "cubes")) {
                for (Object quad : (List<?>) read(cube, "quads")) {
                    for (Vector3f corner : (Vector3f[]) read(quad, "positions")) {
                        handEnd = Math.min(handEnd, corner.y * 16.0f);
                    }
                }
            }
        }
        if (pivot != null && handEnd != Float.POSITIVE_INFINITY) {
            pivot[1] = YsmHandAlignMath.shoulderForHandEnd(handEnd);
        }
        return pivot;
    }

    private static boolean isUnder(List<?> bones, Object bone, String boneName) throws ReflectiveOperationException {
        int parent = (Integer) read(bone, "parentIdx");
        for (int steps = 0; parent >= 0 && steps < bones.size(); steps++) {
            Object above = bones.get(parent);
            if (boneName.equals(read(above, "name"))) {
                return true;
            }
            parent = (Integer) read(above, "parentIdx");
        }
        return false;
    }

    private static Object read(Object from, String field) throws ReflectiveOperationException {
        return from.getClass().getField(field).get(from);
    }

    private static boolean ensureAvailable() {
        if (resolved) {
            return available;
        }
        resolved = true;
        if (!FabricLoader.getInstance().isModLoaded(MOD_ID) && !classPresent(EVENT_CLASS)) {
            available = false;
            return false;
        }
        try {
            Class<?> eventClass = Class.forName(EVENT_CLASS);
            Class<?> contextClass = Class.forName(CONTEXT_CLASS);
            // 26.3 原版没有 MultiBufferSource 了，YSM 换成了自己的缓冲类
            Class<?> bufferClass = Class.forName(BUFFER_CLASS);
            bufferImmediate = bufferClass.getMethod("immediate");
            bufferRelease = bufferClass.getMethod("release");
            onRenderArm = eventClass.getMethod(
                    "onRenderArm",
                    Player.class,
                    HumanoidArm.class,
                    PoseStack.class,
                    bufferClass,
                    SubmitNodeCollector.class,
                    int.class);
            enterContext = contextClass.getMethod("enter", SubmitNodeCollector.class, CameraRenderState.class);
            exitContext = contextClass.getMethod("exit");
            available = true;
        } catch (Throwable throwable) {
            giveUp("this YSM version has no known way to draw one arm", throwable);
        }
        return available;
    }

    /** 以后都用原版手臂。必须写日志：以前 YSM 换了接口，这里一声不响，谁也不知道 YSM 手臂早就没有了。 */
    private static void giveUp(String why, Throwable cause) {
        if (available || !failureLogged) {
            failureLogged = true;
            GunMod.LOGGER.warn("[TACZ] First-person arms stay vanilla while a gun is held: {}", why, cause);
        }
        available = false;
    }

    /** 手臂照画，但位置不对齐，开镜时镜片里也会看见它。只会发生一次，之后不再查。 */
    private static void alignmentOff(Throwable cause) {
        pivotAvailable = false;
        GunMod.LOGGER.warn("[TACZ] YSM arms are drawn without alignment and without clipping in scopes", cause);
    }

    private static boolean ensurePivotApi() {
        if (pivotResolved) {
            return pivotAvailable;
        }
        pivotResolved = true;
        try {
            Class<?> capabilityClass = Class.forName(CAPABILITY_CLASS);
            capabilityGet = capabilityClass.getMethod("get", Player.class);
            getTextureLocation = capabilityClass.getMethod("getTextureLocation");
            getModelAssembly = capabilityClass.getMethod("getModelAssembly");
            getAnimationBundle = getModelAssembly.getReturnType().getMethod("getAnimationBundle");
            getArmModel = getAnimationBundle.getReturnType().getMethod("getArmModel");
            pivotAvailable = true;
        } catch (Throwable throwable) {
            alignmentOff(throwable);
        }
        return pivotAvailable;
    }

    private static boolean classPresent(String name) {
        try {
            Class.forName(name, false, YsmHandCompat.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException ignored) {
            return false;
        }
    }
}
