package com.tacz.guns.client.renderer.item.drop;

import cn.sh1rocu.tacz.compat.meshloader.render.PolyMeshGpuRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.renderer.item.ThrowableItemRenderer;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The box around a model as it is drawn on the ground: which way it is long and which way it is flat. The packs do
 * not say it, so the corners of the model are looked at once.
 */
final class DropShape {
    private static final Map<Object, DropShape> KNOWN = new WeakHashMap<>();

    final Vector3f center = new Vector3f();
    /** Halved, in blocks as drawn. */
    final float length;
    final float width;
    final float thickness;
    /** As large as in the hand. */
    final float scale;
    /** It has a front, and that one looks up; everything else lies on either side. */
    final boolean faced;
    /** The model is still being read, so this is no more than about right. */
    private boolean guess;
    /** From the axes of the box to those of the model. */
    private final Matrix3f axes = new Matrix3f();

    DropShape(float minX, float minY, float minZ, float maxX, float maxY, float maxZ, float scale) {
        this.scale = scale;
        faced = false;
        center.set((minX + maxX) / 2, (minY + maxY) / 2, (minZ + maxZ) / 2);
        float[] half = {(maxX - minX) / 2 * scale, (maxY - minY) / 2 * scale, (maxZ - minZ) / 2 * scale};
        int l = half[0] >= half[1] && half[0] >= half[2] ? 0 : half[1] >= half[2] ? 1 : 2;
        int t = l == 0 ? 1 : 0;
        for (int i = 0; i < 3; i++) if (i != l && half[i] < half[t]) t = i;
        length = half[l];
        width = half[3 - l - t];
        thickness = half[t];
        Vector3f along = new Vector3f().setComponent(l, 1.0f);
        Vector3f up = new Vector3f().setComponent(t, 1.0f);
        axes.set(along, up.cross(along, new Vector3f()), up);
    }

    boolean isGuess() { return guess; }

    /** The C4 is as thick as it is wide, so its box does not say that the keys are on its front. */
    private DropShape(DropShape side) {
        center.set(side.center);
        length = side.length;
        width = side.thickness;
        thickness = side.width;
        scale = side.scale;
        faced = true;
        Vector3f along = side.axes.getColumn(0, new Vector3f());
        Vector3f front = side.axes.getColumn(1, new Vector3f());
        axes.set(along, front.cross(along, new Vector3f()), front);
    }

    private static DropShape about(float scale) {
        return new DropShape(-0.05f, 0.0f, -0.4f, 0.05f, 0.25f, 0.4f, scale);
    }

    /** Turns the model so that its length points along {@code along} and its flat side along {@code up}. */
    Quaternionf turned(Vector3f along, Vector3f up, Quaternionf out) {
        Matrix3f world = new Matrix3f(along, up.cross(along, new Vector3f()), up);
        return out.setFromNormalized(world.mul(axes.transpose(new Matrix3f())));
    }

    /** How far below its middle it reaches when it is turned so. */
    float below(Vector3f along, Vector3f up) {
        float across = up.z * along.x - up.x * along.z;
        return Math.abs(along.y) * length + Math.abs(across) * width + Math.abs(up.y) * thickness;
    }

    static DropShape of(ItemStack stack, ItemStackRenderState item) {
        Object key = null;
        float scale = 1.0f;
        if (stack.getItem() instanceof IGun) {
            var display = TimelessAPI.getGunDisplay(stack).orElse(null);
            key = display;
            var sizes = display == null || display.getTransform() == null ? null : display.getTransform().getScale();
            if (sizes != null && sizes.getThirdPerson() != null && sizes.getGround() != null && sizes.getGround().x() > 0.0f) {
                scale = sizes.getThirdPerson().x() / sizes.getGround().x();
            }
            // Until the model is there its picture is drawn, and that says nothing about the gun.
            if (display != null && display.getGunModel() == null) {
                DropShape shape = about(scale);
                shape.guess = true;
                return shape;
            }
        } else if (stack.getItem() instanceof ThrowableCompatItem) {
            key = ThrowableItemRenderer.stillModel(stack);
        }
        if (key == null) {
            AABB box = item.getModelBoundingBox();
            return new DropShape((float) box.minX, (float) box.minY, (float) box.minZ, (float) box.maxX, (float) box.maxY, (float) box.maxZ, 1.0f);
        }
        DropShape known = KNOWN.get(key);
        if (known == null) {
            known = measure(item, scale);
            if (stack.getItem() instanceof ThrowableCompatItem thing && thing.getThrowableId(stack).getPath().equals("c4")) known = new DropShape(known);
            KNOWN.put(key, known);
        }
        return known;
    }

    private static DropShape measure(ItemStackRenderState item, float scale) {
        Corners corners = new Corners();
        InvocationHandler[] handler = new InvocationHandler[1];
        handler[0] = (proxy, method, args) -> switch (method.getName()) {
            case "submitCustomGeometry" -> {
                ((SubmitNodeCollector.CustomGeometryRenderer) args[2]).render(((PoseStack) args[0]).last(), corners);
                yield null;
            }
            case "order" -> proxy;
            case "hashCode" -> 0;
            case "equals" -> proxy == args[0];
            case "toString" -> "corners";
            default -> null;
        };
        SubmitNodeCollector collector = (SubmitNodeCollector) Proxy.newProxyInstance(
                DropShape.class.getClassLoader(), new Class<?>[]{SubmitNodeCollector.class}, handler[0]);
        PolyMeshGpuRenderer.measuring = true;
        try {
            item.submit(new PoseStack(), collector, 0, OverlayTexture.NO_OVERLAY, 0);
        } catch (RuntimeException broken) {
            GunMod.LOGGER.warn("[TACZ] cannot measure a dropped item: {}", broken.toString());
        } finally {
            PolyMeshGpuRenderer.measuring = false;
        }
        if (!(corners.maxX - corners.minX < 8.0f && corners.maxY - corners.minY < 8.0f && corners.maxZ - corners.minZ < 8.0f)
                || corners.maxX < corners.minX) {
            return about(scale);
        }
        return new DropShape(corners.minX, corners.minY, corners.minZ, corners.maxX, corners.maxY, corners.maxZ, scale);
    }

    private static final class Corners implements VertexConsumer {
        private float minX = Float.POSITIVE_INFINITY;
        private float minY = Float.POSITIVE_INFINITY;
        private float minZ = Float.POSITIVE_INFINITY;
        private float maxX = Float.NEGATIVE_INFINITY;
        private float maxY = Float.NEGATIVE_INFINITY;
        private float maxZ = Float.NEGATIVE_INFINITY;

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
            maxZ = Math.max(maxZ, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) { return this; }

        @Override
        public VertexConsumer setColor(int color) { return this; }

        @Override
        public VertexConsumer setUv(float u, float v) { return this; }

        @Override
        public VertexConsumer setUv1(int u, int v) { return this; }

        @Override
        public VertexConsumer setUv2(int u, int v) { return this; }

        @Override
        public VertexConsumer setUv3(float u, float v) { return this; }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) { return this; }

        @Override
        public VertexConsumer setLineWidth(float width) { return this; }
    }
}
