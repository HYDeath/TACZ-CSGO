package com.tacz.guns.client.render.scope;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.ColoredRectangleRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.joml.Matrix3x2f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CsgoSniperScopeOverlayTest {

    @Test
    void sniperAdsHidesViewmodel() {
        assertTrue(CsgoSniperScopeOverlay.shouldHideViewmodel(true, true));
        assertFalse(CsgoSniperScopeOverlay.shouldHideViewmodel(true, false));
        assertFalse(CsgoSniperScopeOverlay.shouldHideViewmodel(false, true));
        assertFalse(CsgoSniperScopeOverlay.shouldHideViewmodel(false, false));
    }

    /** 合并后的矩形盖住的像素必须和一行一行画的完全相同，包括奇数宽高和很小的窗口。 */
    @Test
    void mergedBlackoutCoversTheSamePixels() {
        int[][] sizes = {{640, 360}, {427, 240}, {853, 480}, {961, 541}, {333, 777}, {1920, 1080}, {21, 13}, {8, 8}, {1, 1}};
        for (int[] size : sizes) {
            int w = size[0], h = size[1];
            boolean[] expected = new boolean[w * h], actual = new boolean[w * h];
            int[] rows = {0};
            CsgoSniperScopeOverlay.shape(w, h, (x0, y0, x1, y1) -> {
                rows[0]++;
                paint(expected, w, h, x0, y0, x1, y1);
            });
            int[] merged = ScopeBlackoutRenderState.rectangles(w, h);
            for (int i = 0; i < merged.length; i += 4) {
                assertTrue(merged[i] < merged[i + 2] && merged[i + 1] < merged[i + 3]);
                paint(actual, w, h, merged[i], merged[i + 1], merged[i + 2], merged[i + 3]);
            }
            assertArrayEquals(expected, actual, w + "x" + h);
            assertTrue(merged.length / 4 <= rows[0]);
        }
        assertTrue(ScopeBlackoutRenderState.rectangles(640, 360).length / 4 < 400);
    }

    /** 用游戏自己的分层规则按顺序涂一遍：黑边盖住先画的，被后画的盖住，新旧画法每个像素的颜色都相同。 */
    @Test
    void otherHudElementsKeepTheirOrder() {
        int w = 427, h = 240;
        int[] old = composite(w, h, state -> CsgoSniperScopeOverlay.shape(w, h, (x0, y0, x1, y1) -> state.addGuiElement(rectangle(x0, y0, x1, y1, 0xFF000000))));
        int[] merged = composite(w, h, state -> state.addGuiElement(new ScopeBlackoutRenderState(new Matrix3x2f(), ScopeBlackoutRenderState.rectangles(w, h),
                null, new ScreenRectangle(0, 0, w, h))));
        assertArrayEquals(old, merged);
        assertEquals(0xFF000000, merged[h / 2 * w + w / 2]);  // 十字线盖住先画的击中标记
        assertEquals(0xFF0000FF, merged[(h - 10) * w + w / 2]);  // 快捷栏在黑边上面
        assertEquals(0xFF00FF00, merged[h / 2 * w + w / 2 + 50]);  // 后画的标题在十字线上面
        assertEquals(0xFF00FFFF, merged[h / 2 * w + w / 2 + 30]);  // 更后画的在标题上面
    }

    private static int[] composite(int w, int h, java.util.function.Consumer<GuiRenderState> blackout) {
        GuiRenderState state = new GuiRenderState();
        state.addGuiElement(rectangle(w / 2 - 8, h / 2 - 8, w / 2 + 8, h / 2 + 8, 0xFFFF0000));
        state.addGuiElement(rectangle(0, 0, 60, 20, 0xFFFFFF00));
        blackout.accept(state);
        state.addGuiElement(rectangle(w / 2 - 91, h - 22, w / 2 + 91, h, 0xFF0000FF));
        state.addGuiElement(rectangle(w / 2 + 20, h / 2 - 5, w / 2 + 60, h / 2 + 5, 0xFF00FF00));
        state.addGuiElement(rectangle(w / 2 + 25, h / 2 - 20, w / 2 + 40, h / 2 + 20, 0xFF00FFFF));
        int[] pixels = new int[w * h];
        state.forEachElement(element -> {
            float[] corner = new float[4];
            int[] vertex = {0};
            element.buildVertices((VertexConsumer) java.lang.reflect.Proxy.newProxyInstance(CsgoSniperScopeOverlayTest.class.getClassLoader(), new Class<?>[]{VertexConsumer.class}, (self, method, args) -> {
                if (method.isDefault()) {
                    return java.lang.reflect.InvocationHandler.invokeDefault(self, method, args);
                }
                if (method.getName().equals("addVertex")) {
                    int i = vertex[0]++ % 4;
                    if (i == 0 || i == 2) {
                        corner[i] = (float) args[0];
                        corner[i + 1] = (float) args[1];
                    }
                } else if (method.getName().equals("setColor") && vertex[0] % 4 == 0) {
                    for (int y = Math.max(0, (int) corner[1]); y < Math.min(h, (int) corner[3]); y++) {
                        java.util.Arrays.fill(pixels, y * w + Math.max(0, (int) corner[0]), y * w + Math.max(0, Math.min(w, (int) corner[2])), (int) args[0]);
                    }
                }
                return self;
            }));
        }, GuiRenderState.TraverseRange.ALL);
        return pixels;
    }

    private static ColoredRectangleRenderState rectangle(int x0, int y0, int x1, int y1, int color) {
        return new ColoredRectangleRenderState(RenderPipelines.GUI, TextureSetup.noTexture(), new Matrix3x2f(), Math.min(x0, x1), Math.min(y0, y1), Math.max(x0, x1), Math.max(y0, y1), color, color, null);
    }

    private static void paint(boolean[] pixels, int w, int h, int x0, int y0, int x1, int y1) {
        for (int y = Math.max(0, y0); y < Math.min(h, y1); y++) {
            for (int x = Math.max(0, x0); x < Math.min(w, x1); x++) {
                pixels[y * w + x] = true;
            }
        }
    }
}
