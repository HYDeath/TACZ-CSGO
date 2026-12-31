package com.tacz.guns.client.render.scope;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;

import javax.annotation.Nullable;
import java.util.Arrays;

/**
 * 高倍镜的黑边和十字线，合成一个界面元素。
 *
 * <p>一行一行调用 {@code fill} 时，几百个矩形每加一个都要和前面所有的逐个比有没有重叠，开镜那一帧
 * 八成的时间花在这里。合成一个元素后只比一次。元素的范围是整个屏幕，颜色全不透明，所以和它重叠的
 * 其他 HUD 前后顺序不变：先画的在下面，后画的在上面。</p>
 */
record ScopeBlackoutRenderState(Matrix3x2fc pose, int[] rectangles,
                                @Nullable ScreenRectangle scissorArea,
                                @Nullable ScreenRectangle bounds) implements GuiElementRenderState {
    private static int cachedWidth = -1;
    private static int cachedHeight = -1;
    private static int[] cached;

    static void add(GuiGraphicsExtractor graphics, int width, int height) {
        if (width != cachedWidth || height != cachedHeight) {
            cached = rectangles(width, height);
            cachedWidth = width;
            cachedHeight = height;
        }
        Matrix3x2f pose = new Matrix3x2f(graphics.pose());
        ScreenRectangle scissor = graphics.scissorStack.peek();
        ScreenRectangle screen = new ScreenRectangle(0, 0, width, height).transformMaxBounds(pose);
        graphics.guiRenderState.addGuiElement(new ScopeBlackoutRenderState(pose, cached, scissor,
                scissor == null ? screen : scissor.intersection(screen)));
    }

    /** 每 4 个数一个矩形（x0, y0, x1, y1）；上下相邻、左右边界相同的行并成一个，看不见的不要。 */
    static int[] rectangles(int width, int height) {
        int[][] out = {new int[256]};
        int[] size = {0};
        CsgoSniperScopeOverlay.shape(width, height, (x0, y0, x1, y1) -> {
            if (x1 <= x0 || y1 <= y0) {
                return;
            }
            int[] r = out[0];
            int n = size[0];
            // 每行依次给出左、右两块，所以要并的那一块在前面第一个或第二个
            for (int i = n - 4; i >= 0 && i >= n - 8; i -= 4) {
                if (r[i] == x0 && r[i + 2] == x1 && r[i + 3] == y0) {
                    r[i + 3] = y1;
                    return;
                }
            }
            if (n == r.length) {
                r = out[0] = Arrays.copyOf(r, n * 2);
            }
            r[n] = x0;
            r[n + 1] = y0;
            r[n + 2] = x1;
            r[n + 3] = y1;
            size[0] = n + 4;
        });
        return Arrays.copyOf(out[0], size[0]);
    }

    /** 顶点顺序和 {@code ColoredRectangleRenderState} 相同。 */
    @Override
    public void buildVertices(VertexConsumer consumer) {
        int[] r = this.rectangles;
        for (int i = 0; i < r.length; i += 4) {
            consumer.addVertexWith2DPose(this.pose, r[i], r[i + 1]).setColor(CsgoSniperScopeOverlay.BLACKOUT);
            consumer.addVertexWith2DPose(this.pose, r[i], r[i + 3]).setColor(CsgoSniperScopeOverlay.BLACKOUT);
            consumer.addVertexWith2DPose(this.pose, r[i + 2], r[i + 3]).setColor(CsgoSniperScopeOverlay.BLACKOUT);
            consumer.addVertexWith2DPose(this.pose, r[i + 2], r[i + 1]).setColor(CsgoSniperScopeOverlay.BLACKOUT);
        }
    }

    @Override
    public RenderPipeline pipeline() {
        return RenderPipelines.GUI;
    }

    @Override
    public TextureSetup textureSetup() {
        return TextureSetup.noTexture();
    }
}
