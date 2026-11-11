package com.tacz.guns.client.renderer.block;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.block.TargetBlock;
import com.tacz.guns.block.entity.TargetBlockEntity;
import com.tacz.guns.client.model.bedrock.BedrockModel;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.resource.InternalAssetLoader;
import com.tacz.guns.config.client.RenderConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class TargetRenderer implements BlockEntityRenderer<TargetBlockEntity, TargetRenderer.State> {
    private static final String UPPER_NAME = "target_upper";
    private static final String HEAD_NAME = "head";
    private static final Map<UUID, Identifier> SKIN_CACHE = new ConcurrentHashMap<>();

    public TargetRenderer(BlockEntityRendererProvider.Context context) {
    }

    public static Optional<BedrockModel> getModel() {
        return InternalAssetLoader.getBedrockModel(InternalAssetLoader.TARGET_MODEL_LOCATION);
    }

    private static Identifier resolveSkin(GameProfile gameProfile) {
        UUID id = gameProfile.id();
        Identifier cached = SKIN_CACHE.get(id);
        if (cached != null) {
            return cached;
        }
        Minecraft.getInstance().getSkinManager().get(gameProfile).thenAccept(opt ->
                opt.ifPresent(skin -> SKIN_CACHE.put(id, skin.body().texturePath())));
        PlayerSkin defaultSkin = DefaultPlayerSkin.get(gameProfile);
        return defaultSkin.body().texturePath();
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(TargetBlockEntity blockEntity, State state, float partialTick, Vec3 cameraPos, ModelFeatureRenderer.CrumblingOverlay crumblingOverlay) {
        BlockEntityRenderState.extractBase(blockEntity, state, crumblingOverlay);
        state.blockEntity = blockEntity;
        state.partialTick = partialTick;
    }

    @Override
    public void submit(State state, PoseStack poseStack, SubmitNodeCollector submitNodeCollector, CameraRenderState cameraRenderState) {
        TargetBlockEntity blockEntity = state.blockEntity;
        if (blockEntity == null) {
            return;
        }
        float partialTick = state.partialTick;
        int combinedLightIn = state.lightCoords;
        getModel().ifPresent(model -> {
            MultiBufferSource.BufferSource bufferIn = com.tacz.guns.client.compat.TaczClientAccess.bufferSource();

            BlockState blockState = blockEntity.getBlockState();
            Direction facing = blockState.getValue(TargetBlock.FACING);
            BedrockPart headModel = model.getNode(HEAD_NAME);
            BedrockPart upperModel = model.getNode(UPPER_NAME);
            float deg = -Mth.lerp(partialTick, blockEntity.oRot, blockEntity.rot);
            upperModel.xRot = (float) Math.toRadians(deg);
            headModel.visible = false;

            poseStack.pushPose();
            poseStack.translate(0.5, 0.225, 0.5);
            poseStack.rotate(Axis.YN.rotationDegrees(facing.get2DDataValue() * 90));
            poseStack.rotate(Axis.ZN.rotationDegrees(180));
            poseStack.translate(0, -1.275, 0.0125);
            RenderType renderType = RenderTypes.entityTranslucent(InternalAssetLoader.TARGET_TEXTURE_LOCATION, true);
            model.render(poseStack, ItemDisplayContext.NONE, renderType, combinedLightIn, OverlayTexture.NO_OVERLAY);
            if (blockEntity.getOwner() != null) {
                poseStack.translate(0, 1.25, 0);
                poseStack.rotate(Axis.XP.rotationDegrees(deg));
                Identifier skin = resolveSkin(blockEntity.getOwner());
                headModel.visible = true;
                RenderType skullRenderType = RenderTypes.entityCutout(skin, true);
                headModel.render(poseStack, ItemDisplayContext.NONE, bufferIn.getBuffer(skullRenderType), combinedLightIn, OverlayTexture.NO_OVERLAY);
            }
            poseStack.popPose();
            bufferIn.endBatch();
        });
    }

    @Override
    public int getViewDistance() {
        return RenderConfig.TARGET_RENDER_DISTANCE.get();
    }

    @Override
    public boolean shouldRenderOffScreen() {
        return true;
    }

    public static class State extends BlockEntityRenderState {
        public TargetBlockEntity blockEntity;
        public float partialTick;
    }
}
