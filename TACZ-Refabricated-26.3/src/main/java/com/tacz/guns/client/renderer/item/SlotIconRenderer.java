package com.tacz.guns.client.renderer.item;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.util.RenderHelper;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * Flat icon for the 26.3 GUI item atlas.
 *
 * <p>The inventory flat light points mostly down ({@code y = -1}). A Z-facing
 * normal only catches about 80% of it, which is why the icons looked dim.
 * The normal is {@code (0, 1, 0)} in local space so the atlas Y-flip turns it
 * into that downward light.</p>
 */
public final class SlotIconRenderer {
    private SlotIconRenderer() {}

    /** @return true when the GUI atlas accepted the icon and the caller must not also draw the old slot model */
    public static boolean submitIfGui(PoseStack poseStack, ItemDisplayContext context,
                                      Identifier texture, int light, int overlay) {
        if (context != ItemDisplayContext.GUI) {
            return false;
        }
        SubmitNodeCollector collector = RenderHelper.getCurrentHandSubmitNodeCollector();
        if (collector == null) {
            return false;
        }
        submit(poseStack, collector, texture, light, overlay);
        return true;
    }

    public static void submit(PoseStack poseStack, SubmitNodeCollector collector,
                              Identifier texture, int light, int overlay) {
        Identifier resolved = texture != null ? texture : MissingTextureAtlasSprite.getLocation();
        collector.submitCustomGeometry(poseStack, RenderTypes.entityCutout(resolved), (pose, buffer) -> {
            Matrix4f model = pose.pose();
            Matrix3f normal = pose.normal();
            face(buffer, model, normal, light, overlay, 1f);
            face(buffer, model, normal, light, overlay, -1f);
        });
    }

    private static void face(VertexConsumer buffer, Matrix4f model, Matrix3f normal,
                             int light, int overlay, float nz) {
        if (nz > 0f) {
            vertex(buffer, model, normal, light, overlay, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f);
            vertex(buffer, model, normal, light, overlay, 1f, 1f, 0f, 1f, 0f, 0f, 1f, 0f);
            vertex(buffer, model, normal, light, overlay, 1f, 0f, 0f, 1f, 1f, 0f, 1f, 0f);
            vertex(buffer, model, normal, light, overlay, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 0f);
        } else {
            vertex(buffer, model, normal, light, overlay, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f);
            vertex(buffer, model, normal, light, overlay, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 0f);
            vertex(buffer, model, normal, light, overlay, 1f, 0f, 0f, 1f, 1f, 0f, 1f, 0f);
            vertex(buffer, model, normal, light, overlay, 1f, 1f, 0f, 1f, 0f, 0f, 1f, 0f);
        }
    }

    private static void vertex(VertexConsumer buffer, Matrix4f model, Matrix3f normal,
                               int light, int overlay,
                               float x, float y, float z, float u, float v,
                               float nx, float ny, float nz) {
        Vector3f n = new Vector3f(nx, ny, nz).mul(normal);
        Vector4f p = new Vector4f(x, y, z, 1f).mul(model);
        buffer.addVertex(p.x(), p.y(), p.z())
                .setColor(1f, 1f, 1f, 1f)
                .setUv(u, v)
                .setOverlay(overlay)
                .setLight(light)
                .setNormal(n.x(), n.y(), n.z());
    }
}
