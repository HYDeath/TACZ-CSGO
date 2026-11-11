package cn.sh1rocu.tacz.util;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;

public final class ScrollingTextUtil {
    private ScrollingTextUtil() {
    }

    public static void renderScrollingString(GuiGraphicsExtractor guiGraphics, Font font, Component text, int minX, int minY, int maxX, int maxY, int color) {
        int textWidth = font.width(text);
        int y = (minY + maxY - 9) / 2 + 1;
        int boxWidth = maxX - minX;
        if (textWidth > boxWidth) {
            int overflow = textWidth - boxWidth;
            double time = (double) Util.getMillis() / 1000.0;
            double cycle = Math.max((double) overflow * 0.5, 3.0);
            double t = Math.sin(Math.PI / 2 * Math.cos(Math.PI * 2 * time / cycle)) / 2.0 + 0.5;
            double offset = Mth.lerp(t, 0.0, overflow);
            guiGraphics.enableScissor(minX, minY, maxX, maxY);
            guiGraphics.text(font, text, minX - (int) offset, y, color);
            guiGraphics.disableScissor();
        } else {
            int centerX = Mth.clamp((maxX + minX) / 2, minX, maxX - textWidth / 2);
            guiGraphics.centeredText(font, text, centerX, y, color);
        }
    }
}
