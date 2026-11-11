package com.tacz.guns.client.model.functional;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.index.ClientAttachmentIndex;
import com.tacz.guns.client.resource.pojo.display.LaserConfig;
import com.tacz.guns.compat.ar.ARCompat;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.util.LaserColorUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nonnull;
import java.util.List;

public class BeamRenderer {
    public static final Identifier LASER_BEAM_TEXTURE = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "textures/entity/beam.png");
    private static final LaserConfig DEFAULT_LASER_CONFIG = new LaserConfig();

    /**
     * 收集器重载（瞄具/枪械 submit 快照路径使用）。本 fork 的 legacy 立即模式 BeamRenderer
     * 在第一人称手部 pass 里仍能正常刷新（FirstPersonRenderEvent 会创建并 endBatch 一个
     * bufferSource），因此这里直接委托给既有 4 参路径，collector 参数仅为与上游 submit 调用点
     * 保持签名一致；不改变现有渲染行为，也保留 AR 加速路径。
     */
    public static void renderLaserBeam(ItemStack stack, PoseStack poseStack, ItemDisplayContext transformType, @Nonnull List<BedrockPart> path, @javax.annotation.Nullable net.minecraft.client.renderer.SubmitNodeCollector collector) {
        renderLaserBeam(stack, poseStack, transformType, path);
    }

    public static void renderLaserBeam(ItemStack stack, PoseStack poseStack, ItemDisplayContext transformType, @Nonnull List<BedrockPart> path) {
        if (stack == null || !transformType.firstPerson() && !(transformType == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND)) {
            return;
        }

        if (ARCompat.shouldAccelerate() && renderLaserBeamAccelerated(stack, poseStack, transformType, path)) {
            return;
        }

        MultiBufferSource.BufferSource bufferSource = com.tacz.guns.client.compat.TaczClientAccess.bufferSource();
        VertexConsumer builder = bufferSource.getBuffer(LaserBeamRenderState.getLaserBeam());
        poseStack.pushPose();
        {
            for (int i = 0; i < path.size(); ++i) {
                path.get(i).translateAndRotateAndScale(poseStack);
            }

            LaserConfig laserConfig = getLaserConfig(stack);

            int color = LaserColorUtil.getLaserColor(stack, laserConfig);
            int r = (color >> 16) & 0xFF;
            int g = (color >> 8) & 0xFF;
            int b = color & 0xFF;

            stringVertex(transformType.firstPerson() ? -laserConfig.getLength() : -laserConfig.getLengthThird(),
                    transformType.firstPerson() ? laserConfig.getWidth() : laserConfig.getWidthThird(),
                    builder, poseStack.last(), r, g, b, RenderConfig.ENABLE_LASER_FADE_OUT.get());
        }
        poseStack.popPose();
    }

    public static boolean renderLaserBeamAccelerated(ItemStack stack, PoseStack poseStack, ItemDisplayContext transformType, @Nonnull List<BedrockPart> path) {
        // 获取VertexConsumer拓展方法
        var builder = com.tacz.guns.client.compat.TaczClientAccess.bufferSource()
                .getBuffer(LaserBeamRenderState.getLaserBeamEntity()); //替换为LASER_BEAM_ENTITY确保镭射和枪体在同一个format的同一层

        // 加速渲染的实现机制是每个VertexFormat一个bufferSource, 每个bufferSource维护一个Map<层编号, 层>
        // 因此如果镭射和枪体不在一个format, 则可能出现镭射无法正确被模板缓冲剔除掉
        // 因为枪体渲染完成之后已经擦除了模板缓冲区, 再到下一个format镭射开始渲染时就读取不到模板缓冲了

        // 如果不支持则回退
        if (!ARCompat.isAccelerated(builder)) {
            return false;
        }

        poseStack.pushPose();
        {
            for (int i = 0; i < path.size(); ++i) {
                path.get(i).translateAndRotateAndScale(poseStack);
            }

            var laserConfig = getLaserConfig(stack);

            // 这里直接调用及其容易触发类加载(编译期常量?), 所以封装到ARCompat中
            ARCompat.renderLaser(
                    builder,
                    transformType.firstPerson() ? -laserConfig.getLength() : -laserConfig.getLengthThird(), //z
                    transformType.firstPerson() ? laserConfig.getWidth() : laserConfig.getWidthThird(), //width
                    RenderConfig.ENABLE_LASER_FADE_OUT.get(), //fadeOut
                    poseStack,
                    //不透明的镭射颜色
                    (255 << 24) | (LaserColorUtil.getLaserColor(stack, laserConfig) & 0xFF_FF_FF)
            );
        }
        poseStack.popPose();

        // 渲染完成, 阻止后续原始方法的渲染
        return true;
    }

    private static LaserConfig getLaserConfig(ItemStack stack) {
        if (stack == null) {
            return DEFAULT_LASER_CONFIG;
        }

        if (stack.getItem() instanceof IAttachment iAttachment) {
            return TimelessAPI.getClientAttachmentIndex(iAttachment.getAttachmentId(stack))
                    .map(ClientAttachmentIndex::getLaserConfig)
                    .orElse(DEFAULT_LASER_CONFIG);
        }

        if (stack.getItem() instanceof IGun) {
            return TimelessAPI.getGunDisplay(stack)
                    .map(GunDisplayInstance::getLaserConfig)
                    .orElse(DEFAULT_LASER_CONFIG);
        }

        return DEFAULT_LASER_CONFIG;
    }

    private static void stringVertex(float z, float width, VertexConsumer pConsumer, PoseStack.Pose pPose, int r, int g, int b, boolean fadeOut) {
        float halfWidth = width / 2;
        int endAlpha = fadeOut ? 0 : 255;
        int light = LightCoordsUtil.pack(15, 15);
        pConsumer.addVertex(pPose, -halfWidth, -halfWidth, 0).setColor(r, g, b, 255).setUv(0, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pPose, 0.0F, 1.0F, 0.0F);
        pConsumer.addVertex(pPose, -halfWidth, halfWidth, 0).setColor(r, g, b, 255).setUv(0, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pPose, 0.0F, 1.0F, 0.0F);
        pConsumer.addVertex(pPose, -halfWidth, halfWidth, z).setColor(r, g, b, endAlpha).setUv(1, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pPose, 0.0F, 1.0F, 0.0F);
        pConsumer.addVertex(pPose, -halfWidth, -halfWidth, z).setColor(r, g, b, endAlpha).setUv(1, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pPose, 0.0F, 1.0F, 0.0F);

        pConsumer.addVertex(pPose, -halfWidth, halfWidth, 0).setColor(r, g, b, 255).setUv(0, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pPose, 0.0F, 1.0F, 0.0F);
        pConsumer.addVertex(pPose, halfWidth, halfWidth, 0).setColor(r, g, b, 255).setUv(0, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pPose, 0.0F, 1.0F, 0.0F);
        pConsumer.addVertex(pPose, halfWidth, halfWidth, z).setColor(r, g, b, endAlpha).setUv(1, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pPose, 0.0F, 1.0F, 0.0F);
        pConsumer.addVertex(pPose, -halfWidth, halfWidth, z).setColor(r, g, b, endAlpha).setUv(1, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pPose, 0.0F, 1.0F, 0.0F);

        pConsumer.addVertex(pPose, halfWidth, halfWidth, 0).setColor(r, g, b, 255).setUv(0, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pPose, 0.0F, 1.0F, 0.0F);
        pConsumer.addVertex(pPose, halfWidth, -halfWidth, 0).setColor(r, g, b, 255).setUv(0, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pPose, 0.0F, 1.0F, 0.0F);
        pConsumer.addVertex(pPose, halfWidth, -halfWidth, z).setColor(r, g, b, endAlpha).setUv(1, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pPose, 0.0F, 1.0F, 0.0F);
        pConsumer.addVertex(pPose, halfWidth, halfWidth, z).setColor(r, g, b, endAlpha).setUv(1, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pPose, 0.0F, 1.0F, 0.0F);

        pConsumer.addVertex(pPose, halfWidth, -halfWidth, 0).setColor(r, g, b, 255).setUv(0, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pPose, 0.0F, 1.0F, 0.0F);
        pConsumer.addVertex(pPose, -halfWidth, -halfWidth, 0).setColor(r, g, b, 255).setUv(0, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pPose, 0.0F, 1.0F, 0.0F);
        pConsumer.addVertex(pPose, -halfWidth, -halfWidth, z).setColor(r, g, b, endAlpha).setUv(1, 1).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pPose, 0.0F, 1.0F, 0.0F);
        pConsumer.addVertex(pPose, halfWidth, -halfWidth, z).setColor(r, g, b, endAlpha).setUv(1, 0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pPose, 0.0F, 1.0F, 0.0F);
    }

    public static class LaserBeamRenderState {
        // 26.1.2: RenderStateShard/RenderType.CompositeState 已删除。
        // 用原版自发光半透明 RenderType 近似旧的加法混合激光效果。
        public static RenderType getLaserBeam() {
            return RenderTypes.entityTranslucentEmissive(LASER_BEAM_TEXTURE);
        }

        public static RenderType getLaserBeamEntity() {
            return RenderTypes.entityTranslucentEmissive(LASER_BEAM_TEXTURE);
        }
    }
}
