package com.tacz.guns.csgo.client.hud;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2f;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;

/**
 * Any number of four-cornered pieces of the {@link Atlas}, one over the other in the order they came, that the
 * game draws at once. After that the object is used again.
 */
final class Batch implements GuiElementRenderState {
    private static final Deque<Batch> FREE = new ArrayDeque<>();
    private static final int MOST_FREE = 16;

    private final Matrix3x2f pose = new Matrix3x2f();
    private TextureSetup setup;
    private ScreenRectangle bounds;
    /** x, y, u and v of every corner. */
    private float[] corners = new float[16 * 256];
    private int[] colors = new int[4 * 256];
    private int count;
    private float left;
    private float top;
    private float right;
    private float bottom;

    static Batch take(Matrix3x2f pose, TextureSetup setup) {
        Batch batch = FREE.isEmpty() ? new Batch() : FREE.poll();
        batch.pose.set(pose);
        batch.setup = setup;
        batch.count = 0;
        batch.left = batch.top = Float.MAX_VALUE;
        batch.right = batch.bottom = -Float.MAX_VALUE;
        return batch;
    }

    boolean empty() { return count == 0; }

    /** The corners go around: upper left, lower left, lower right, upper right. */
    void corner(float x, float y, float u, float v, int color) {
        if (count == colors.length) {
            corners = Arrays.copyOf(corners, 2 * corners.length);
            colors = Arrays.copyOf(colors, 2 * colors.length);
        }
        int at = 4 * count;
        corners[at] = x;
        corners[at + 1] = y;
        corners[at + 2] = u;
        corners[at + 3] = v;
        colors[count++] = color;
        left = Math.min(left, x);
        right = Math.max(right, x);
        top = Math.min(top, y);
        bottom = Math.max(bottom, y);
    }

    void finish() {
        int x = (int) Math.floor(left);
        int y = (int) Math.floor(top);
        bounds = new ScreenRectangle(x, y, (int) Math.ceil(right) - x, (int) Math.ceil(bottom) - y).transformMaxBounds(pose);
    }

    @Override
    public void buildVertices(VertexConsumer consumer) {
        for (int i = 0; i < count; i++) {
            int at = 4 * i;
            consumer.addVertexWith2DPose(pose, corners[at], corners[at + 1]).setUv(corners[at + 2], corners[at + 3]).setColor(colors[i]);
        }
        if (FREE.size() < MOST_FREE) FREE.add(this);
    }

    @Override
    public RenderPipeline pipeline() { return RenderPipelines.GUI_TEXTURED; }

    @Override
    public TextureSetup textureSetup() { return setup; }

    @Override
    public ScreenRectangle scissorArea() { return null; }

    @Override
    public ScreenRectangle bounds() { return bounds; }
}
