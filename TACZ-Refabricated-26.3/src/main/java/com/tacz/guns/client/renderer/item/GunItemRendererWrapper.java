package com.tacz.guns.client.renderer.item;

import cn.sh1rocu.simplebedrockmodel.api.event.ViewportEvent;
import com.google.common.base.Suppliers;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.util.Mth;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.animation.statemachine.LuaAnimationStateMachine;
import com.tacz.guns.api.client.event.BeforeRenderHandEvent;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.animation.screen.RefitTransform;
import com.tacz.guns.client.animation.statemachine.GunAnimationConstant;
import com.tacz.guns.client.animation.statemachine.GunAnimationStateContext;
import com.tacz.guns.client.event.CameraSetupEvent;
import com.tacz.guns.client.event.FirstPersonRenderGunEvent;
import com.tacz.guns.client.model.BedrockGunModel;
import com.tacz.guns.client.model.SlotModel;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.model.functional.MuzzleFlashRender;
import com.tacz.guns.client.model.functional.ShellRender;
import com.tacz.guns.client.render.scope.CsgoSniperScopeOverlay;
import com.tacz.guns.client.renderer.other.ScopedViewStability;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.pojo.TransformScale;
import com.tacz.guns.util.RenderDistance;
import com.tacz.guns.util.math.MathUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.apache.commons.lang3.tuple.Pair;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import static net.minecraft.world.item.ItemDisplayContext.*;

/**
 * 负责主要的枪械动画模型渲染。额外的效果见 {@link FirstPersonRenderGunEvent}
 */
public class GunItemRendererWrapper extends AnimateGeoItemRenderer<BedrockGunModel, GunAnimationStateContext> {
    private static final SlotModel SLOT_GUN_MODEL = new SlotModel();
    private static final Map<String, Long> RESOLUTION_DIAGNOSTIC_TIMES = new ConcurrentHashMap<>();
    private static final long RESOLUTION_DIAGNOSTIC_INTERVAL_NS = 5_000_000_000L;
    private static BedrockGunModel lastModel = null;
    public static final Vector3f muzzleRenderOffset = new Vector3f();

    /** Set only while ItemInHandLayer synchronously submits the entity's main-hand item. */
    public static boolean IS_MAIN_HAND_SUBMIT = false;

    public static final Supplier<GunItemRendererWrapper> INSTANCE = Suppliers.memoize(GunItemRendererWrapper::new);

    public GunItemRendererWrapper() {
        super();
    }

    @Override
    public GunAnimationStateContext initContext(ItemStack stack, Player player, float partialTick) {
        GunAnimationStateContext context = new GunAnimationStateContext();
        this.updateContext(context, stack, player, partialTick);
        return context;
    }

    @Override
    public void updateContext(GunAnimationStateContext context, ItemStack stack, Player player, float partialTick) {
        context.setPartialTicks(partialTick);
        context.setCurrentGunItem(stack);
    }

    @Override
    public void tryInit(ItemStack stack, Player player, float partialTick) {
        super.tryInit(stack, player, partialTick);
    }

    @Override
    public void tryExit(ItemStack stack, long putAwayTime) {
        var stateMachine = getStateMachine(stack);
        if (stateMachine == null) {
            return;
        }
        stateMachine.processContextIfExist(context -> {
            context.setPutAwayTime(putAwayTime / 1000F);
            context.setCurrentGunItem(stack);
        });
        if (stateMachine.isInitialized()) {
            stateMachine.trigger(GunAnimationConstant.INPUT_PUT_AWAY);
//            KeepingItemRenderer.getRenderer().keep(stack, putAwayTime);
            stateMachine.exit();
            stateMachine.setExitingTime(putAwayTime + 50);
        }
    }

    @Override
    public long getPutAwayTime(ItemStack stack) {
        if (stack.getItem() instanceof IGun iGun) {
            return TimelessAPI.getCommonGunIndex(iGun.getGunId(stack))
                    .map(index -> (long) (index.getGunData().getPutAwayTime() * 1000L))
                    .orElse(0L);
        }
        return 0;
    }

    @Nullable
    @Override
    public LuaAnimationStateMachine<GunAnimationStateContext> getStateMachine(ItemStack stack) {
        return TimelessAPI.getGunDisplay(stack).map(GunDisplayInstance::getAnimationStateMachine).orElse(null);
    }

    @Override
    public BedrockGunModel getModel(ItemStack stack) {
        return TimelessAPI.getGunDisplay(stack).map(GunDisplayInstance::getGunModel).orElse(null);
    }

    @Override
    public Identifier getTextureLocation(ItemStack stack) {
        return TimelessAPI.getGunDisplay(stack).map(GunDisplayInstance::getModelTexture).orElse(null);
    }

    @Override
    public void applyLevelCameraAnimation(ViewportEvent.ComputeCameraAngles event, ItemStack stack, LocalPlayer player) {
        if (!(stack.getItem() instanceof IGun iGun)) {
            return;
        }
        Optional.ofNullable(getModel(stack)).ifPresent(model -> {
            if (lastModel != model) {
                // 切换枪械模型的时候清理一下摄像机动画数据，以避免上一次播放到一半的摄像机动画影响观感。
                model.cleanCameraAnimationTransform();
                lastModel = model;
            }
            IClientPlayerGunOperator clientPlayerGunOperator = IClientPlayerGunOperator.fromLocalPlayer(player);
            float partialTicks = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true);
            float aimingProgress = clientPlayerGunOperator.getClientAimingProgress(partialTicks);
            float zoom = iGun.getAimingZoom(stack);
            float multiplier = ScopedViewStability.cameraAnimationMultiplier(aimingProgress, zoom);
            this.applyLevelCameraAnimation(event, stack, multiplier);
        });
    }

    @Override
    public void applyItemInHandCameraAnimation(BeforeRenderHandEvent event, ItemStack stack, LocalPlayer player) {
        if (!(stack.getItem() instanceof IGun iGun)) {
            return;
        }
        Optional.ofNullable(getModel(stack)).ifPresent(model -> {
            PoseStack poseStack = event.getPoseStack();
            IClientPlayerGunOperator clientPlayerGunOperator = IClientPlayerGunOperator.fromLocalPlayer(player);
            float partialTicks = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true);
            float aimingProgress = clientPlayerGunOperator.getClientAimingProgress(partialTicks);
            float zoom = iGun.getAimingZoom(stack);
            float multiplier = ScopedViewStability.cameraAnimationMultiplier(aimingProgress, zoom);
            Quaternionf quaternion = MathUtil.multiplyQuaternion(model.getCameraAnimationObject().rotationQuaternion, multiplier);
            if (Float.isFinite(quaternion.x()) && Float.isFinite(quaternion.y())
                    && Float.isFinite(quaternion.z()) && Float.isFinite(quaternion.w())) {
                poseStack.rotate(quaternion);
            }
            // 截至目前，摄像机动画数据已消费完毕。是否有更好的清理动画数据的方法？
            model.cleanCameraAnimationTransform();
        });
    }

    @Override
    public void renderFirstPerson(LocalPlayer player, ItemStack stack, ItemDisplayContext ctx, PoseStack poseStack, SubmitNodeCollector submitNodeCollector,
                                  int light, float partialTick) {
        if (!(stack.getItem() instanceof IGun)) {
            return;
        }

        TimelessAPI.getGunDisplay(stack).ifPresent(display -> {
            BedrockGunModel gunModel = display.getGunModel();
            var animationStateMachine = display.getAnimationStateMachine();
            if (gunModel == null) {
                return;
            }

            // 在渲染之前，先更新动画，让动画数据写入模型
            if (animationStateMachine != null) {
                animationStateMachine.processContextIfExist(context -> {
                    updateContext(context, stack, player, partialTick);
                });
                animationStateMachine.update();
            }

            poseStack.pushPose();
            Matrix4f handBasePose = new Matrix4f(poseStack.last().pose());
            try {
                if (CsgoSniperScopeOverlay.shouldHideViewmodel(player, stack)) {
                    gunModel.cleanAnimationTransform();
                    return;
                }
                // 逆转原版 renderHandsWithItems 施加在手上的转身摇晃（视角延滞）效果，改为写入模型动画数据中。
                // 26.1.2 的 renderHandsWithItems 会先按 (getViewXRot - lerp(xBobO,xBob)) 对 pose 施加 mulPose，
                // 再调用 renderArmWithItem；而 TACZ 取消的是 renderArmWithItem，因此这段原版摇晃已经烘进了传入的
                // poseStack。若不逆转，疾跑/移动时 xBob/yBob 随水平移速震荡，会让第一人称枪身鬼畜（三人称走
                // 另一条渲染路径、飞行时水平移速≈0，均不受影响，与实测现象一致）。
                float xRotOffset = Mth.lerp(partialTick, player.xBobO, player.xBob);
                float yRotOffset = Mth.lerp(partialTick, player.yBobO, player.yBob);
                float xRot = player.getViewXRot(partialTick) - xRotOffset;
                float yRot = player.getViewYRot(partialTick) - yRotOffset;
                poseStack.rotate(Axis.XP.rotationDegrees(xRot * -0.1F));
                poseStack.rotate(Axis.YP.rotationDegrees(yRot * -0.1F));
                BedrockPart swayRoot = gunModel.getRootNode();
                boolean reloadBlocking = IClientPlayerGunOperator.fromLocalPlayer(player)
                        .getDataHolder().isReloadBlockingActions();
                if (swayRoot != null && !reloadBlocking) {
                    xRot = (float) Math.tanh(xRot / 25) * 25;
                    yRot = (float) Math.tanh(yRot / 25) * 25;
                    swayRoot.offsetX += yRot * 0.1F / 16F / 3F;
                    swayRoot.offsetY += -xRot * 0.1F / 16F / 3F;
                    swayRoot.additionalQuaternion.mul(Axis.XP.rotationDegrees(xRot * 0.05F));
                    swayRoot.additionalQuaternion.mul(Axis.YP.rotationDegrees(yRot * 0.05F));
                }
                // 从渲染原点 (0, 24, 0) 移动到模型原点 (0, 0, 0)
                poseStack.translate(0, 1.5f, 0);
                // 基岩版模型是上下颠倒的，需要翻转过来。
                poseStack.rotate(Axis.ZP.rotationDegrees(180f));
                // 应用持枪姿态变换，如第一人称摄像机定位
                FirstPersonRenderGunEvent.applyFirstPersonGunTransform(player, stack, poseStack, gunModel, partialTick);

                boolean muzzleFlashIsSelf = MuzzleFlashRender.isSelf;
                boolean shellIsSelf = ShellRender.isSelf;
                boolean renderHand = gunModel.getRenderHand();
                MuzzleFlashRender.isSelf = true;
                ShellRender.isSelf = true;
                try {
                    if (RefitTransform.getOpeningProgress() != 0) {
                        gunModel.setRenderHand(false);
                    }
                    // 每帧重置深度光圈标记，避免上一帧的 aperture 误裁本帧枪口火焰。
                    com.tacz.guns.client.render.scope.ScopeRenderTypes.beginViewmodelSubmission();
                    RenderType renderType = display.enablesTransparency()
                            ? RenderTypes.entityTranslucent(display.getModelTexture())
                            : RenderTypes.entityCutout(display.getModelTexture());
                    com.tacz.guns.client.event.FirstPersonRenderContext.runWithCollector(submitNodeCollector, () ->
                            gunModel.render(poseStack, stack, ctx, renderType, display.getModelTexture(), light, OverlayTexture.NO_OVERLAY));
                    cacheMuzzlePosition(poseStack, gunModel, handBasePose);
                    gunModel.cleanAnimationTransform();
                } finally {
                    gunModel.setRenderHand(renderHand);
                    MuzzleFlashRender.isSelf = muzzleFlashIsSelf;
                    ShellRender.isSelf = shellIsSelf;
                }
            } finally {
                poseStack.popPose();
                if (submitNodeCollector == null) {
                    gunModel.cleanAnimationTransform();
                }
            }
        });
    }

    private static void cacheMuzzlePosition(PoseStack poseStack, BedrockGunModel gunModel,
                                            Matrix4f handBasePose) {
        if (gunModel.getMuzzleFlashPosPath() == null) {
            muzzleRenderOffset.zero();
            return;
        }
        poseStack.pushPose();
        for (BedrockPart bedrockPart : gunModel.getMuzzleFlashPosPath()) {
            bedrockPart.translateAndRotateAndScale(poseStack);
        }
        Matrix4f socketPose = new Matrix4f(poseStack.last().pose());
        poseStack.popPose();

        Vector3f basePosition = handBasePose.getTranslation(new Vector3f());
        Vector3f viewOffset = socketPose.getTranslation(new Vector3f()).sub(basePosition);
        Matrix3f baseRotation = handBasePose.get3x3(new Matrix3f());
        float scaleX = baseRotation.getColumn(0, new Vector3f()).length();
        float scaleY = baseRotation.getColumn(1, new Vector3f()).length();
        float scaleZ = baseRotation.getColumn(2, new Vector3f()).length();
        if (scaleX > 1.0e-6f && scaleY > 1.0e-6f && scaleZ > 1.0e-6f) {
            baseRotation.m00(baseRotation.m00() / scaleX).m01(baseRotation.m01() / scaleX).m02(baseRotation.m02() / scaleX);
            baseRotation.m10(baseRotation.m10() / scaleY).m11(baseRotation.m11() / scaleY).m12(baseRotation.m12() / scaleY);
            baseRotation.m20(baseRotation.m20() / scaleZ).m21(baseRotation.m21() / scaleZ).m22(baseRotation.m22() / scaleZ);
        }
        baseRotation.transpose().transform(viewOffset);

        double itemRenderFov = CameraSetupEvent.ITEM_MODEL_FOV_DYNAMICS.get();
        double levelRenderFov = CameraSetupEvent.WORLD_FOV_DYNAMICS.get();
        if (Double.isFinite(itemRenderFov) && Double.isFinite(levelRenderFov)
                && itemRenderFov > 1.0 && levelRenderFov > 1.0) {
            double itemTan = Math.tan(itemRenderFov / 2 * Math.PI / 180);
            double worldTan = Math.tan(levelRenderFov / 2 * Math.PI / 180);
            if (worldTan > 1e-6 && Double.isFinite(itemTan / worldTan)) {
                viewOffset.z = (float) (viewOffset.z * itemTan / worldTan);
            }
        }
        if (Float.isFinite(viewOffset.x()) && Float.isFinite(viewOffset.y())
                && Float.isFinite(viewOffset.z())) {
            muzzleRenderOffset.set(viewOffset);
        } else {
            muzzleRenderOffset.zero();
        }
    }

    @Override
    public void renderByItem(@Nonnull ItemStack stack, @Nonnull ItemDisplayContext transformType, @Nonnull PoseStack poseStack, @Nonnull MultiBufferSource pBuffer,
                             int pPackedLight, int pPackedOverlay) {
        if (!(stack.getItem() instanceof IGun)) {
            return;
        }
        poseStack.pushPose();
        TimelessAPI.getGunDisplay(stack).ifPresentOrElse(gunIndex -> {
            Identifier requestedGunId = ((IGun) stack.getItem()).getGunId(stack);
            Identifier requestedDisplayId = ((IGun) stack.getItem()).getGunDisplayId(stack);
            BedrockGunModel resolvedModel = gunIndex.getGunModel();
            Identifier resolvedTexture = gunIndex.getModelTexture();
            logResolutionDiagnostic(requestedGunId, requestedDisplayId, gunIndex, resolvedModel, resolvedTexture, transformType);
            // 第一人称就不渲染了，交给别的地方
            if (transformType == FIRST_PERSON_LEFT_HAND || transformType == FIRST_PERSON_RIGHT_HAND) {
                return;
            }
            // 左手不等于副手：左利手玩家的主手提交仍需渲染。
            if (transformType == THIRD_PERSON_LEFT_HAND && !IS_MAIN_HAND_SUBMIT) {
                return;
            }
            // GUI 特殊渲染
            if (transformType == GUI) {
                renderSlotTexture(poseStack, pBuffer, transformType, pPackedLight, pPackedOverlay, gunIndex.getSlotTexture());
                return;
            }
            // 剩下的渲染
            BedrockGunModel gunModel;
            Identifier gunTexture;
            Pair<BedrockGunModel, Identifier> lodModel = gunIndex.getLodModel();
            if (lodModel == null || RenderDistance.inRenderHighPolyModelDistance(poseStack)) {
                gunModel = gunIndex.getGunModel();
                gunTexture = gunIndex.getModelTexture();
            } else {
                gunModel = lodModel.getLeft();
                gunTexture = lodModel.getRight();
            }
            if (gunModel == null) {
                renderSlotTexture(poseStack, pBuffer, transformType, pPackedLight, pPackedOverlay, gunIndex.getSlotTexture());
                return;
            }
            // 移动到模型原点
            poseStack.translate(0.5, 2, 0.5);
            // 反转模型
            poseStack.scale(-1, -1, 1);
            // 应用定位组的变换（位移和旋转，不包括缩放）
            applyPositioningTransform(transformType, gunIndex.getTransform().getScale(), gunModel, poseStack);
            // 应用 display 数据中的第三人称缩放，保持模型几何与定位组一致
            applyScaleTransform(transformType, gunIndex.getTransform().getScale(), poseStack);
            // 渲染枪械模型
            RenderType renderType = RenderTypes.entityCutout(gunTexture);
            gunModel.render(poseStack, stack, transformType, renderType, pPackedLight, pPackedOverlay);
        }, () -> {
            // 没有这个 gunID，渲染个错误材质提醒别人
            renderSlotTexture(poseStack, pBuffer, transformType, pPackedLight, pPackedOverlay, MissingTextureAtlasSprite.getLocation());
        });
        poseStack.popPose();
    }

    private static void logResolutionDiagnostic(Identifier requestedGunId, Identifier requestedDisplayId,
                                                 GunDisplayInstance display, BedrockGunModel model,
                                                 Identifier texture, ItemDisplayContext context) {
        if (!com.tacz.guns.client.util.TaczClientDiagnostics.isEnabled()) {
            return;
        }
        String key = String.valueOf(requestedGunId) + '|' + requestedDisplayId + '|' + context;
        long now = System.nanoTime();
        Long previous = RESOLUTION_DIAGNOSTIC_TIMES.putIfAbsent(key, now);
        if (previous != null && now - previous < RESOLUTION_DIAGNOSTIC_INTERVAL_NS) {
            return;
        }
        RESOLUTION_DIAGNOSTIC_TIMES.put(key, now);
        GunMod.LOGGER.info("[TACZ-DIAG][gun-render-resolve] requestedGunId={} requestedDisplayId={} resolvedDisplayId={} modelIdentity={} modelResource={} textureResource={} context={}",
                requestedGunId, requestedDisplayId, display.getDisplayId(),
                model == null ? "null" : System.identityHashCode(model), display.getModelResource(), texture, context);
    }

    private static void renderSlotTexture(PoseStack poseStack, MultiBufferSource bufferSource, ItemDisplayContext context,
                                          int packedLight, int packedOverlay, Identifier texture) {
        if (SlotIconRenderer.submitIfGui(poseStack, context, texture, packedLight, packedOverlay)) {
            return;
        }
        poseStack.translate(0.5, 1.5, 0.5);
        poseStack.rotate(Axis.ZN.rotationDegrees(180));
        VertexConsumer buffer = bufferSource.getBuffer(RenderTypes.entityTranslucent(texture));
        SLOT_GUN_MODEL.renderToBuffer(poseStack, buffer, packedLight, packedOverlay, 1.0F, 1.0F, 1.0F, 1.0F);
    }

    private static void applyPositioningTransform(ItemDisplayContext transformType, TransformScale scale, BedrockGunModel model,
                                                  PoseStack poseStack) {
        switch (transformType) {
            case FIXED -> applyPositioningNodeTransform(model.getFixedOriginPath(), poseStack, scale.getFixed());
            case GROUND -> applyPositioningNodeTransform(model.getGroundOriginPath(), poseStack, scale.getGround());
            case THIRD_PERSON_RIGHT_HAND, THIRD_PERSON_LEFT_HAND ->
                    applyPositioningNodeTransform(model.getThirdPersonHandOriginPath(), poseStack, scale.getThirdPerson());
        }
    }

    private static void applyScaleTransform(ItemDisplayContext transformType, TransformScale scale, PoseStack poseStack) {
        if (scale == null) {
            return;
        }
        Vector3f vector3f = null;
        switch (transformType) {
            case FIXED -> vector3f = scale.getFixed();
            case GROUND -> vector3f = scale.getGround();
            case THIRD_PERSON_RIGHT_HAND, THIRD_PERSON_LEFT_HAND -> vector3f = scale.getThirdPerson();
        }
        if (vector3f != null) {
            poseStack.translate(0, 1.5, 0);
            poseStack.scale(vector3f.x(), vector3f.y(), vector3f.z());
            poseStack.translate(0, -1.5, 0);
        }
    }

    private static void applyPositioningNodeTransform(List<BedrockPart> nodePath, PoseStack poseStack, Vector3f scale) {
        if (nodePath == null) {
            return;
        }
        if (scale == null) {
            scale = new Vector3f(1, 1, 1);
        }
        // 应用定位组的反向位移、旋转，使定位组的位置就是渲染中心
        poseStack.translate(0, 1.5, 0);
        for (int i = nodePath.size() - 1; i >= 0; i--) {
            BedrockPart t = nodePath.get(i);
            poseStack.rotate(Axis.XN.rotation(t.xRot));
            poseStack.rotate(Axis.YN.rotation(t.yRot));
            poseStack.rotate(Axis.ZN.rotation(t.zRot));
            if (t.getParent() != null) {
                poseStack.translate(-t.x * scale.x() / 16.0F, -t.y * scale.y() / 16.0F, -t.z * scale.z() / 16.0F);
            } else {
                poseStack.translate(-t.x * scale.x() / 16.0F, (1.5F - t.y / 16.0F) * scale.y(), -t.z * scale.z() / 16.0F);
            }
        }
        poseStack.translate(0, -1.5, 0);
    }
}
