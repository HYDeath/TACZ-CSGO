package cn.sh1rocu.tacz.compat;

import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HolsteredGunRenderTest {
    private static final float EPS = 1.0e-5f;

    @Test
    void matchesVanillaLivingEntityRendererLayerSpace() {
        // Vanilla (LivingEntityRenderer.submit + AvatarRenderer.scale), applied after setupRotations.
        Matrix4f vanilla = new Matrix4f().scale(-1, -1, 1).scale(0.9375f).translate(0, -1.501f, 0);

        PoseStack stack = new PoseStack();
        HolsteredGunRender.bodyRootToHumanoidLayer(stack);

        assertTrue(stack.last().pose().equals(vanilla, EPS), "converted: " + stack.last().pose());
    }

    @Test
    void gunShowOffsetLandsWhereItWouldOnAVanillaPlayer() {
        // HumanoidOffhandRender places a gun at translate(-x/16, 1.5 - y/16, z/16) in layer space. Seen from body
        // root (feet at origin, y up) that must be (x, y + 0.016, z) / 16 * 15/16: same height above the feet
        // as on a vanilla player, x mirrored back by the flip.
        float x = 4f, y = 13f, z = -2.5f;
        PoseStack stack = new PoseStack();
        HolsteredGunRender.bodyRootToHumanoidLayer(stack);
        stack.translate(-x / 16f, 1.5f - y / 16f, z / 16f);

        Vector3f origin = stack.last().pose().getTranslation(new Vector3f());
        assertEquals(x / 16f * 0.9375f, origin.x, EPS);
        assertEquals((y / 16f + 0.001f) * 0.9375f, origin.y, EPS);
        assertEquals(z / 16f * 0.9375f, origin.z, EPS);
    }

    @Test
    void conversionIsBalancedOnThePoseStack() {
        PoseStack stack = new PoseStack();
        stack.pushPose();
        HolsteredGunRender.bodyRootToHumanoidLayer(stack);
        stack.popPose();
        assertTrue(stack.last().pose().equals(new Matrix4f(), EPS));
    }
}
