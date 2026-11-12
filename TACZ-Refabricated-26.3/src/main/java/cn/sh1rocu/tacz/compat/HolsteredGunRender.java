package cn.sh1rocu.tacz.compat;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.client.renderer.other.HumanoidOffhandRender;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.entity.LivingEntity;

/**
 * Holstered TACZ guns (off-hand gun at the hip, non-selected hotbar guns on the back) for player renderers
 * that replace vanilla's layers, such as OpenYSM, which calls this through reflection.
 *
 * <p>Vanilla draws these from {@code ItemInHandLayer} (see {@code ItemInHandLayerMixin}), which a replaced
 * player renderer never runs. The gun-pack {@code offhand_show}/{@code hotbar_show} offsets are authored in
 * vanilla humanoid layer space, so this converts from body-root space to that space and reuses the same
 * renderer. The guns then sit exactly where they would on a vanilla player of the same size.
 */
public final class HolsteredGunRender {
    /** {@code AvatarRenderer.scale}: vanilla shrinks the player model to 15/16 before its layers run. */
    public static final float PLAYER_MODEL_SCALE = 0.9375f;
    /** {@code LivingEntityRenderer.submit}: {@code translate(0, -1.501, 0)} after the flip and model scale. */
    public static final float MODEL_ORIGIN_OFFSET = 1.501f;

    private HolsteredGunRender() {
    }

    /**
     * @param bodyRootPose pose after the renderer's body rotations ({@code setupRotations}): feet at the origin,
     *                     y up, block units, and nothing model-specific applied. The pose is restored on return.
     */
    public static void submitFromBodyRoot(LivingEntity entity, PoseStack bodyRootPose, SubmitNodeCollector collector,
                                          int packedLight) {
        if (entity == null || bodyRootPose == null || collector == null) {
            return;
        }
        bodyRootPose.pushPose();
        try {
            bodyRootToHumanoidLayer(bodyRootPose);
            HumanoidOffhandRender.renderGun(entity, bodyRootPose, collector, packedLight);
        } finally {
            bodyRootPose.popPose();
        }
    }

    /** Applies vanilla's player-model transform that sits between {@code setupRotations} and the layers. */
    static void bodyRootToHumanoidLayer(PoseStack poseStack) {
        poseStack.scale(-1.0f, -1.0f, 1.0f);
        poseStack.scale(PLAYER_MODEL_SCALE, PLAYER_MODEL_SCALE, PLAYER_MODEL_SCALE);
        poseStack.translate(0.0f, -MODEL_ORIGIN_OFFSET, 0.0f);
    }
}
