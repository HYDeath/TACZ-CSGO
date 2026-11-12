package com.tacz.guns.compat.ysm;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.GunMod;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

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
    private static final String CAPABILITY_CLASS = "com.elfmcys.yesstevemodel.capability.PlayerCapability";
    private static final float[] MISSING_PIVOT = new float[0];

    private static boolean resolved;
    private static boolean available;
    private static Method onRenderArm;
    private static Method enterContext;
    private static Method exitContext;

    private static boolean pivotResolved;
    private static boolean pivotAvailable;
    private static Method capabilityGet;
    private static Method getModelId;
    private static Method multiBufferSourceImmediate;
    private static Method getModelAssembly;
    private static Method getAnimationBundle;
    private static Method getArmModel;
    private static Method getBoneName;
    private static Method getPivotX;
    private static Method getPivotY;
    private static Method getPivotZ;
    private static Field bonesField;
    private static final ConcurrentHashMap<String, float[]> pivotCache = new ConcurrentHashMap<>();

    private YsmHandCompat() {
    }

    public static boolean tryRenderArm(LocalPlayer player, HumanoidArm hand, PoseStack poseStack,
                                       SubmitNodeCollector collector, int packedLight) {
        if (player == null || hand == null || poseStack == null || collector == null || !ensureAvailable()) {
            return false;
        }
        Minecraft minecraft = Minecraft.getInstance();
        final Object bufferSource;
        try {
            // OpenYSM 的手部 API 仍以 MultiBufferSource 为参数；26.3 原版已无此类，
            // 只在 OpenYSM（或其依赖）自带兼容类时存在，因此全程反射，缺失时回落原版手臂。
            bufferSource = multiBufferSourceImmediate.invoke(null, 256);
        } catch (Throwable throwable) {
            available = false;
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
            GunMod.LOGGER.debug("[TACZ] OpenYSM onRenderArm failed; falling back to vanilla arms", throwable);
            available = false;
            return false;
        } finally {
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
        poseStack.mulPose(Axis.ZP.rotationDegrees(180.0f));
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

    private static float[] lookupArmRootPivotPixels(LocalPlayer player, HumanoidArm hand) {
        if (!ensurePivotApi()) {
            return null;
        }
        try {
            Object optional = capabilityGet.invoke(null, player);
            if (!(optional instanceof Optional<?> capOptional) || capOptional.isEmpty()) {
                return null;
            }
            Object capability = capOptional.get();
            String modelId = (String) getModelId.invoke(capability);
            if (modelId == null || modelId.isEmpty()) {
                return null;
            }
            String cacheKey = modelId + '|' + hand.name();
            float[] cached = pivotCache.get(cacheKey);
            if (cached != null) {
                return cached == MISSING_PIVOT ? null : cached;
            }
            Object assembly = getModelAssembly.invoke(capability);
            if (assembly == null) {
                return null;
            }
            resolveBoneAccess(assembly);
            if (bonesField == null || getBoneName == null) {
                return null;
            }
            Object bundle = getAnimationBundle.invoke(assembly);
            Object armModel = getArmModel.invoke(bundle);
            if (armModel == null) {
                pivotCache.put(cacheKey, MISSING_PIVOT);
                return null;
            }
            @SuppressWarnings("unchecked")
            List<Object> bones = (List<Object>) bonesField.get(armModel);
            String boneName = hand == HumanoidArm.LEFT ? "LeftArm" : "RightArm";
            for (Object bone : bones) {
                if (boneName.equals(getBoneName.invoke(bone))) {
                    float[] pivot = new float[]{
                            (Float) getPivotX.invoke(bone),
                            (Float) getPivotY.invoke(bone),
                            (Float) getPivotZ.invoke(bone)
                    };
                    pivotCache.put(cacheKey, pivot);
                    return pivot;
                }
            }
            pivotCache.put(cacheKey, MISSING_PIVOT);
            return null;
        } catch (Throwable throwable) {
            GunMod.LOGGER.debug("[TACZ] OpenYSM arm pivot lookup failed", throwable);
            pivotAvailable = false;
            return null;
        }
    }

    private static void resolveBoneAccess(Object assembly) throws ReflectiveOperationException {
        if (getBoneName != null) {
            return;
        }
        getAnimationBundle = assembly.getClass().getMethod("getAnimationBundle");
        Object bundle = getAnimationBundle.invoke(assembly);
        getArmModel = bundle.getClass().getMethod("getArmModel");
        Object armModel = getArmModel.invoke(bundle);
        if (armModel == null) {
            return;
        }
        bonesField = armModel.getClass().getField("bones");
        @SuppressWarnings("unchecked")
        List<Object> bones = (List<Object>) bonesField.get(armModel);
        if (bones == null || bones.isEmpty()) {
            return;
        }
        Class<?> boneClass = bones.getFirst().getClass();
        getBoneName = boneClass.getMethod("getName");
        getPivotX = boneClass.getMethod("getPivotX");
        getPivotY = boneClass.getMethod("getPivotY");
        getPivotZ = boneClass.getMethod("getPivotZ");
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
            Class<?> multiBufferSourceClass = Class.forName("net.minecraft.client.renderer.MultiBufferSource");
            multiBufferSourceImmediate = multiBufferSourceClass.getMethod("immediate", int.class);
            onRenderArm = eventClass.getMethod(
                    "onRenderArm",
                    Player.class,
                    HumanoidArm.class,
                    PoseStack.class,
                    multiBufferSourceClass,
                    SubmitNodeCollector.class,
                    int.class);
            enterContext = contextClass.getMethod("enter", SubmitNodeCollector.class, CameraRenderState.class);
            exitContext = contextClass.getMethod("exit");
            available = true;
        } catch (Throwable throwable) {
            GunMod.LOGGER.debug("[TACZ] OpenYSM hand API not linked", throwable);
            available = false;
        }
        return available;
    }

    private static boolean ensurePivotApi() {
        if (pivotResolved) {
            return pivotAvailable;
        }
        pivotResolved = true;
        try {
            Class<?> capabilityClass = Class.forName(CAPABILITY_CLASS);
            capabilityGet = capabilityClass.getMethod("get", Player.class);
            getModelId = capabilityClass.getMethod("getModelId");
            getModelAssembly = capabilityClass.getMethod("getModelAssembly");
            pivotAvailable = true;
        } catch (Throwable throwable) {
            GunMod.LOGGER.debug("[TACZ] OpenYSM arm pivot API not linked", throwable);
            pivotAvailable = false;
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
