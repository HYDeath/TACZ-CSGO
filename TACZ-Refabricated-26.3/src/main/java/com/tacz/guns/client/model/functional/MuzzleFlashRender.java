package com.tacz.guns.client.model.functional;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.client.model.BedrockGunModel;
import com.tacz.guns.client.model.IFunctionalSubmitter;
import com.tacz.guns.client.model.SlotModel;
import com.tacz.guns.client.model.bedrock.BedrockModel;
import com.tacz.guns.client.render.scope.ScopeRenderTypes;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.pojo.display.gun.MuzzleFlash;
import com.tacz.guns.client.util.TaczClientDiagnostics;
import com.tacz.guns.compat.iris.IrisCompat;
import com.tacz.guns.resource.modifier.custom.SilenceModifier;
import com.tacz.guns.util.RenderHelper;
import it.unimi.dsi.fastutil.Pair;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

public class MuzzleFlashRender implements IFunctionalSubmitter {
    private static final SlotModel MUZZLE_FLASH_MODEL = new SlotModel(true);
    /**
     * 50ms 显示时间
     */
    private static final long TIME_RANGE = 50;
    public static boolean isSelf = false;
    private static long shootTimeStamp = -1;
    private static boolean muzzleFlashStartMark = false;
    private static float muzzleFlashRandomRotate = 0;
    private static Matrix3f muzzleFlashNormal = new Matrix3f();
    private static Matrix4f muzzleFlashPose = new Matrix4f();

    private final BedrockGunModel bedrockGunModel;

    public MuzzleFlashRender(BedrockGunModel bedrockGunModel) {
        this.bedrockGunModel = bedrockGunModel;
    }

    public static void onShoot() {
        shootTimeStamp = System.currentTimeMillis();
        muzzleFlashStartMark = true;
        muzzleFlashRandomRotate = (float) (Math.random() * 360);
        TaczClientDiagnostics.infoEvery("muzzle-flash", "on-shoot", 500,
                "onShoot timestamp={}", shootTimeStamp);
    }

    private static void renderMissingFlash(BedrockGunModel model, PoseStack poseStack, ItemDisplayContext transformType, int light, int overlay) {
        SubmitNodeCollector collector = RenderHelper.getCurrentHandSubmitNodeCollector();
        RenderType renderType = RenderTypes.entityTranslucent(MissingTextureAtlasSprite.getLocation());
        if (collector != null) {
            submitFlashGeometry(collector, poseStack, renderType, 0.35f, -1.0f, light, overlay);
            return;
        }
        if (!transformType.firstPerson()) {
            MultiBufferSource.BufferSource source = com.tacz.guns.client.compat.TaczClientAccess.bufferSource();
            renderFlashGeometry(poseStack, source.getBuffer(renderType), 0.35f, -1.0f, light, overlay);
            if (!IrisCompat.endBatch(source)) {
                source.endBatch();
            }
        }
    }

    public static void renderFirstPerson(PoseStack poseStack, BedrockGunModel bedrockModel, ItemStack currentGunItem, int light, int overlay) {
        if (IrisCompat.isRenderShadow() || !RenderHelper.hasCurrentSubmitNodeCollector()) {
            return;
        }
        long time = System.currentTimeMillis() - shootTimeStamp;
        if (time > TIME_RANGE) {
            return;
        }
        var muzzlePath = bedrockModel.getMuzzleFlashPosPath();
        if (muzzlePath == null) {
            TaczClientDiagnostics.warnEvery("muzzle-flash", "missing-node", 3000,
                    "using root fallback for first-person flash: gun={}", currentGunItem);
            renderIfNotSilenced(currentGunItem, bedrockModel, poseStack, time, light, overlay, false);
            return;
        }
        PoseStack muzzlePose = new PoseStack();
        muzzlePose.last().normal().set(poseStack.last().normal());
        muzzlePose.last().pose().set(poseStack.last().pose());
        for (var part : muzzlePath) {
            part.translateAndRotateAndScale(muzzlePose);
        }
        renderIfNotSilenced(currentGunItem, bedrockModel, muzzlePose, time, light, overlay, false);
    }

    private static void renderMuzzleFlash(GunDisplayInstance display, PoseStack poseStack, BedrockGunModel bedrockModel, long time, int light, int overlay, boolean deferOnLegacy) {
        MuzzleFlash muzzleFlash = display.getMuzzleFlash();
        if (muzzleFlash == null || muzzleFlash.getTexture() == null) {
            TaczClientDiagnostics.warnEvery("muzzle-flash", String.valueOf(display.getModelTexture()), 3000,
                    "missing muzzle flash texture for display texture={}", display.getModelTexture());
            renderMissingFlash(bedrockModel, poseStack, ItemDisplayContext.FIRST_PERSON_RIGHT_HAND, light, overlay);
            return;
        }
        // 每一帧都刷新枪口矩阵，避免移动时火光停在开火瞬间位置（相对枪口漂移）
        // 与 1.20.1 意图一致：火光应附着在 muzzle_flash 节点当前 pose 上
        muzzleFlashNormal = new Matrix3f(poseStack.last().normal());
        muzzleFlashPose = new Matrix4f(poseStack.last().pose());
        muzzleFlashStartMark = false;
        if (RenderHelper.hasCurrentSubmitNodeCollector() || !deferOnLegacy) {
            doRender(light, overlay, muzzleFlash, time);
        } else {
            bedrockModel.delegateRender((poseStack1, vertexConsumer1, transformType1, delegateLight, delegateOverlay) -> doRender(delegateLight, delegateOverlay, muzzleFlash, time));
        }
    }

    private static void doRender(int light, int overlay, MuzzleFlash muzzleFlash, long time) {
        if (muzzleFlashNormal == null || muzzleFlashPose == null) {
            return;
        }
        float scale = 0.5f * muzzleFlash.getScale();
        float scaleTime = TIME_RANGE / 2.0f;
        scale = time < scaleTime ? scale * (time / scaleTime) : scale;

        PoseStack poseStack = new PoseStack();
        poseStack.last().normal().mul(muzzleFlashNormal);
        poseStack.last().pose().mul(muzzleFlashPose);
        SubmitNodeCollector collector = RenderHelper.getCurrentHandSubmitNodeCollector();
        if (collector != null) {
            boolean clipToScopeExterior = ScopeRenderTypes.hasScheduledViewmodelAperture();
            RenderType backgroundType = clipToScopeExterior
                    ? ScopeRenderTypes.flashTranslucentClipped(muzzleFlash.getTexture())
                    : RenderTypes.entityTranslucent(muzzleFlash.getTexture());
            RenderType glowType = clipToScopeExterior
                    ? ScopeRenderTypes.flashSwirlClipped(muzzleFlash.getTexture())
                    : RenderTypes.energySwirl(muzzleFlash.getTexture(), 1, 1);
            TaczClientDiagnostics.infoEvery("muzzle-flash", String.valueOf(muzzleFlash.getTexture()), 1000,
                    "submit collector texture={} scale={} light={} overlay={}", muzzleFlash.getTexture(), scale, light, overlay);
            submitFlashGeometry(collector, poseStack, backgroundType, scale, -1.0f, light, overlay);
            submitFlashGeometry(collector, poseStack, glowType, scale / 2.0f, -0.9f, light, overlay);
            return;
        }

        MultiBufferSource.BufferSource bufferSource = com.tacz.guns.client.compat.TaczClientAccess.bufferSource();
        TaczClientDiagnostics.infoEvery("muzzle-flash", String.valueOf(muzzleFlash.getTexture()) + ":fallback", 1000,
                "submit fallback texture={} scale={} light={} overlay={}", muzzleFlash.getTexture(), scale, light, overlay);
        renderFlashGeometry(poseStack, bufferSource.getBuffer(RenderTypes.entityTranslucent(muzzleFlash.getTexture())),
                scale, -1.0f, light, overlay);
        renderFlashGeometry(poseStack, bufferSource.getBuffer(RenderTypes.energySwirl(muzzleFlash.getTexture(), 1, 1)),
                scale / 2.0f, -0.9f, light, overlay);
        if (!IrisCompat.endBatch(bufferSource)) {
            bufferSource.endBatch();
        }
    }

    private static void submitFlashGeometry(SubmitNodeCollector collector, PoseStack poseStack, RenderType renderType,
                                            float scale, float yOffset, int light, int overlay) {
        PoseStack snapshot = new PoseStack();
        snapshot.last().normal().set(poseStack.last().normal());
        snapshot.last().pose().set(poseStack.last().pose());
        collector.submitCustomGeometry(snapshot, renderType,
                (pose, buffer) -> renderFlashGeometry(snapshot, buffer, scale, yOffset, light, overlay));
    }

    private static void renderFlashGeometry(PoseStack poseStack, VertexConsumer buffer, float scale, float yOffset,
                                            int light, int overlay) {
        poseStack.pushPose();
        poseStack.scale(scale, scale, scale);
        poseStack.rotate(Axis.ZP.rotationDegrees(muzzleFlashRandomRotate));
        poseStack.translate(0, yOffset, 0);
        MUZZLE_FLASH_MODEL.renderToBuffer(poseStack, buffer, light, overlay, 1.0F, 1.0F, 1.0F, 1.0F);
        poseStack.popPose();
    }

    private static void renderIfNotSilenced(ItemStack currentGunItem, BedrockGunModel bedrockGunModel,
                                            PoseStack poseStack, long time, int light, int overlay,
                                            boolean deferOnLegacy) {
        TimelessAPI.getGunDisplay(currentGunItem).ifPresent(display -> {
            ItemStack muzzleAttachment = bedrockGunModel.getCurrentAttachmentItem().get(AttachmentType.MUZZLE);
            IAttachment iAttachment = IAttachment.getIAttachmentOrNull(muzzleAttachment);
            if (iAttachment == null) {
                renderMuzzleFlash(display, poseStack, bedrockGunModel, time, light, overlay, deferOnLegacy);
                return;
            }
            Identifier attachmentId = iAttachment.getAttachmentId(muzzleAttachment);
            TimelessAPI.getCommonAttachmentIndex(attachmentId).ifPresentOrElse(index -> {
                var modifier = index.getData().getModifier();
                if (!(modifier.get(SilenceModifier.ID) != null
                        && modifier.get(SilenceModifier.ID).getValue() instanceof Pair<?, ?> pair
                        && ((Pair<Integer, Boolean>) pair).right())) {
                    renderMuzzleFlash(display, poseStack, bedrockGunModel, time, light, overlay, deferOnLegacy);
                } else {
                    TaczClientDiagnostics.infoEvery("muzzle-flash", String.valueOf(attachmentId) + ":silenced", 1000,
                            "skip silenced muzzle attachment={}", attachmentId);
                }
            }, () -> renderMuzzleFlash(display, poseStack, bedrockGunModel, time, light, overlay, deferOnLegacy));
        });
    }

    @Override
    @SuppressWarnings("unchecked")
    public void extract(ExtractionContext context) {
        if (IrisCompat.isRenderShadow()
                || (!isSelf && context.displayContext() != null && context.displayContext().firstPerson())) {
            return;
        }
        long time = System.currentTimeMillis() - shootTimeStamp;
        if (time < 0 || time > TIME_RANGE) {
            return;
        }
        ItemStack currentGunItem = bedrockGunModel.getCurrentGunItem();
        GunDisplayInstance display = TimelessAPI.getGunDisplay(currentGunItem).orElse(null);
        if (display == null || display.getMuzzleFlash() == null) {
            return;
        }
        ItemStack muzzleAttachment = bedrockGunModel.getCurrentAttachmentItem().get(AttachmentType.MUZZLE);
        IAttachment attachment = IAttachment.getIAttachmentOrNull(muzzleAttachment);
        if (attachment != null) {
            var index = TimelessAPI.getCommonAttachmentIndex(attachment.getAttachmentId(muzzleAttachment)).orElse(null);
            if (index != null) {
                var modifier = index.getData().getModifier();
                if (modifier.containsKey(SilenceModifier.ID)
                        && modifier.get(SilenceModifier.ID).getValue() instanceof Pair<?, ?> pair
                        && ((Pair<Integer, Boolean>) pair).right()) {
                    TaczClientDiagnostics.infoEvery("muzzle-flash", String.valueOf(attachment.getAttachmentId(muzzleAttachment)) + ":silenced", 1000,
                            "skip silenced muzzle attachment={}", attachment.getAttachmentId(muzzleAttachment));
                    return;
                }
            }
        }

        MuzzleFlash flash = display.getMuzzleFlash();
        if (flash.getTexture() == null) {
            TaczClientDiagnostics.warnEvery("muzzle-flash", String.valueOf(display.getModelTexture()), 3000,
                    "missing muzzle flash texture for display texture={}", display.getModelTexture());
            return;
        }
        float scale = 0.5f * flash.getScale();
        float scaleTime = TIME_RANGE / 2.0f;
        if (time < scaleTime) {
            scale *= time / scaleTime;
        }
        float frozenScale = scale;
        float frozenRotation = muzzleFlashRandomRotate;
        PoseStack frozenPose = context.poseStack();
        int light = context.light();
        int overlay = context.overlay();
        muzzleFlashStartMark = false;

        boolean clip = context.displayContext() != null && context.displayContext().firstPerson()
                && ScopeRenderTypes.hasScheduledViewmodelAperture();
        RenderType backgroundType = clip ? ScopeRenderTypes.flashTranslucentClipped(flash.getTexture())
                : RenderTypes.entityTranslucent(flash.getTexture());
        RenderType glowType = clip ? ScopeRenderTypes.flashSwirlClipped(flash.getTexture())
                : RenderTypes.energySwirl(flash.getTexture(), 1, 1);
        TaczClientDiagnostics.infoEvery("muzzle-flash", String.valueOf(flash.getTexture()), 1000,
                "submit collector texture={} scale={} light={} overlay={}", flash.getTexture(), scale, light, overlay);
        context.add(collector -> {
            PoseStack backgroundPose = copyPose(frozenPose);
            backgroundPose.scale(frozenScale, frozenScale, frozenScale);
            backgroundPose.rotate(Axis.ZP.rotationDegrees(frozenRotation));
            backgroundPose.translate(0, -1, 0);
            collector.submitCustomGeometry(backgroundPose, backgroundType,
                    (pose, buffer) -> MUZZLE_FLASH_MODEL.renderToBuffer(backgroundPose, buffer, light, overlay, 1, 1, 1, 1));

            PoseStack glowPose = copyPose(frozenPose);
            glowPose.scale(frozenScale / 2, frozenScale / 2, frozenScale / 2);
            glowPose.rotate(Axis.ZP.rotationDegrees(frozenRotation));
            glowPose.translate(0, -0.9, 0);
            collector.submitCustomGeometry(glowPose, glowType,
                    (pose, buffer) -> MUZZLE_FLASH_MODEL.renderToBuffer(glowPose, buffer, light, overlay, 1, 1, 1, 1));
        });
    }

    private static PoseStack copyPose(PoseStack source) {
        PoseStack copy = new PoseStack();
        copy.last().pose().set(source.last().pose());
        copy.last().normal().set(source.last().normal());
        return copy;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void render(PoseStack poseStack, VertexConsumer vertexBuffer, ItemDisplayContext transformType, int light, int overlay) {
        if (IrisCompat.isRenderShadow()) {
            return;
        }
        if (!isSelf && transformType.firstPerson()) {
            return;
        }
        long time = System.currentTimeMillis() - shootTimeStamp;
        if (time > TIME_RANGE) {
            return;
        }
        renderIfNotSilenced(bedrockGunModel.getCurrentGunItem(), bedrockGunModel, poseStack, time, light, overlay, true);
    }
}
