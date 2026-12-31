package com.tacz.guns.csgo.client.hud;

import com.tacz.guns.csgo.client.hud.Atlas.Sprite;
import com.tacz.guns.csgo.client.hud.Letters.Glyph;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;

/**
 * Draws in real pixels of the window, whatever GUI scale Minecraft uses. Everything but pictures of players
 * comes from one texture, so it is gathered and drawn together.
 *
 * <p>There is one, for the render thread; {@link #begin} and {@link #end} enclose what is drawn with it.
 */
public final class Canvas {
    private static final Canvas INSTANCE = new Canvas();
    /** Which corners of a rectangle are round. */
    public static final int TOP = 1;
    public static final int BOTTOM = 2;
    public static final int ALL = TOP | BOTTOM;
    /** A circle of 32 strips differs from a round one by less than a pixel, even in 4K. */
    private static final int DISC_STRIPS = 32;

    private final Matrix3x2f pose = new Matrix3x2f();
    private GuiGraphicsExtractor g;
    private Batch batch;
    private Rect clip;
    private int alpha = 255;

    private Canvas() {}

    public static Canvas begin(GuiGraphicsExtractor graphics) {
        var window = Minecraft.getInstance().getWindow();
        Atlas.prepare(window.getWidth(), window.getHeight());
        float pixel = 1.0f / Math.max(1, window.getGuiScale());
        graphics.pose().pushMatrix();
        graphics.pose().scale(pixel, pixel);
        INSTANCE.g = graphics;
        INSTANCE.pose.set(graphics.pose());
        INSTANCE.clip = null;
        INSTANCE.alpha = 255;
        return INSTANCE;
    }

    public void end() {
        flush();
        g.pose().popMatrix();
    }

    /** For what the game has to draw itself: what follows lies above all that was drawn until now. */
    public GuiGraphicsExtractor graphics() {
        flush();
        return g;
    }

    private void flush() {
        if (batch == null) return;
        batch.finish();
        g.guiRenderState.addGuiElement(batch);
        batch = null;
    }

    /** Everything that follows is drawn with this part of its opacity, of 255. */
    public void opacity(int value) { alpha = value; }

    // ── Areas ──

    private Batch batch() {
        if (batch == null) batch = Batch.take(pose, Atlas.setup());
        return batch;
    }

    private int color(int color) { return alpha == 255 ? color : HudStyle.fade(color, alpha); }

    private static int mix(int a, int b, float part) {
        if (a == b) return a;
        int mixed = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            mixed |= Math.round((a >>> shift & 255) + part * ((b >>> shift & 255) - (a >>> shift & 255))) << shift;
        }
        return mixed;
    }

    /** One piece with a colour in every corner: upper left, upper right, lower left, lower right. */
    private void piece(float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1, int a, int b, int c, int d) {
        if ((a | b | c | d) >>> 24 == 0 || x1 <= x0 || y1 <= y0) return;
        if (clip != null) {
            float left = Math.max(x0, clip.x());
            float right = Math.min(x1, clip.right());
            float top = Math.max(y0, clip.y());
            float bottom = Math.min(y1, clip.bottom());
            if (right <= left || bottom <= top) return;
            if (left != x0 || right != x1 || top != y0 || bottom != y1) {
                float w = x1 - x0;
                float h = y1 - y0;
                float fromX = (left - x0) / w;
                float toX = (right - x0) / w;
                float fromY = (top - y0) / h;
                float toY = (bottom - y0) / h;
                int newA = mix(mix(a, b, fromX), mix(c, d, fromX), fromY);
                int newB = mix(mix(a, b, toX), mix(c, d, toX), fromY);
                int newC = mix(mix(a, b, fromX), mix(c, d, fromX), toY);
                int newD = mix(mix(a, b, toX), mix(c, d, toX), toY);
                piece(batch(), left, top, right, bottom, u0 + fromX * (u1 - u0), v0 + fromY * (v1 - v0), u0 + toX * (u1 - u0), v0 + toY * (v1 - v0),
                        newA, newB, newC, newD);
                return;
            }
        }
        piece(batch(), x0, y0, x1, y1, u0, v0, u1, v1, a, b, c, d);
    }

    private static void piece(Batch to, float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1, int a, int b, int c, int d) {
        to.corner(x0, y0, u0, v0, a);
        to.corner(x0, y1, u0, v1, c);
        to.corner(x1, y1, u1, v1, d);
        to.corner(x1, y0, u1, v0, b);
    }

    /** With a colour in every corner: upper left, upper right, lower left, lower right. */
    public void gradient(int x, int y, int w, int h, int a, int b, int c, int d) {
        float white = Atlas.white();
        piece(x, y, x + w, y + h, white, white, white, white, color(a), color(b), color(c), color(d));
    }

    public void fill(int x, int y, int w, int h, int color) { gradient(x, y, w, h, color, color, color, color); }

    public void fill(Rect r, int color) { fill(r.x(), r.y(), r.w(), r.h(), color); }

    /** From one colour at the top to another at the bottom. */
    public void down(Rect r, int top, int bottom) { gradient(r.x(), r.y(), r.w(), r.h(), top, top, bottom, bottom); }

    /** From one colour at the left to another at the right. */
    public void across(Rect r, int left, int right) { gradient(r.x(), r.y(), r.w(), r.h(), left, right, left, right); }

    private void sprite(Sprite sprite, float x, float y, float w, float h, boolean mirrored, boolean upsideDown, int color) {
        piece(x, y, x + w, y + h, mirrored ? sprite.u1 : sprite.u0, upsideDown ? sprite.v1 : sprite.v0,
                mirrored ? sprite.u0 : sprite.u1, upsideDown ? sprite.v0 : sprite.v1, color, color, color, color);
    }

    private void corners(Rect r, Sprite corner, int radius, int which, int color) {
        if (corner == null) return;
        if ((which & TOP) != 0) {
            sprite(corner, r.x(), r.y(), radius, radius, false, false, color);
            sprite(corner, r.right() - radius, r.y(), radius, radius, true, false, color);
        }
        if ((which & BOTTOM) != 0) {
            sprite(corner, r.x(), r.bottom() - radius, radius, radius, false, true, color);
            sprite(corner, r.right() - radius, r.bottom() - radius, radius, radius, true, true, color);
        }
    }

    private static int radius(Rect r, int radius) { return Math.max(0, Math.min(radius, Math.min(r.w(), r.h()) / 2)); }

    public void round(Rect r, int radius, int color) { round(r, radius, ALL, color); }

    public void round(Rect r, int radius, int which, int color) {
        radius = radius(r, radius);
        if (radius == 0) {
            fill(r, color);
            return;
        }
        int top = (which & TOP) != 0 ? radius : 0;
        int bottom = (which & BOTTOM) != 0 ? radius : 0;
        fill(r.x() + radius, r.y(), r.w() - 2 * radius, top, color);
        fill(r.x(), r.y() + top, r.w(), r.h() - top - bottom, color);
        fill(r.x() + radius, r.bottom() - bottom, r.w() - 2 * radius, bottom, color);
        corners(r, Shape.CORNER.at(radius, radius, 0), radius, which, color(color));
    }

    /** A line of {@code thick} pixels along the inside of the edge. */
    public void frame(Rect r, int radius, int thick, int color) {
        radius = Math.max(thick, radius(r, radius));
        fill(r.x() + radius, r.y(), r.w() - 2 * radius, thick, color);
        fill(r.x() + radius, r.bottom() - thick, r.w() - 2 * radius, thick, color);
        fill(r.x(), r.y() + radius, thick, r.h() - 2 * radius, color);
        fill(r.right() - thick, r.y() + radius, thick, r.h() - 2 * radius, color);
        corners(r, Shape.RING.at(radius, thick, 0), radius, ALL, color(color));
    }

    /** An edge of short lines with gaps between them. */
    public void dashed(Rect r, int thick, int dash, int color) {
        for (int x = r.x(); x < r.right(); x += 2 * dash) {
            int w = Math.min(dash, r.right() - x);
            fill(x, r.y(), w, thick, color);
            fill(x, r.bottom() - thick, w, thick, color);
        }
        for (int y = r.y() + 2 * dash; y < r.bottom() - dash; y += 2 * dash) {
            int h = Math.min(dash, r.bottom() - y);
            fill(r.x(), y, thick, h, color);
            fill(r.right() - thick, y, thick, h, color);
        }
    }

    /** Colour at the left side of a rounded rectangle that fades until {@code reach}. */
    public void shine(Rect r, int radius, int reach, int color) {
        Sprite corner = Shape.CORNER.at(radius, radius, 0);
        if (corner != null) {
            sprite(corner, r.x(), r.y(), radius, radius, false, false, color(color));
            sprite(corner, r.x(), r.bottom() - radius, radius, radius, false, true, color(color));
        }
        fill(r.x(), r.y() + radius, radius, r.h() - 2 * radius, color);
        gradient(r.x() + radius, r.y(), reach - radius, r.h(), color, color & 0xFFFFFF, color, color & 0xFFFFFF);
    }

    /** Light in the middle that fades towards the edge. */
    public void glow(Rect r, int color) {
        Sprite glow = Shape.GLOW.at(128, 128, 0);
        if (glow != null) sprite(glow, r.x(), r.y(), r.w(), r.h(), false, false, color(color));
    }

    // ── Shapes ──

    /** A shape in the middle of the space; {@code shadow} is how far its soft shadow reaches, or 0. */
    public void shape(Shape shape, Rect space, int shadow, int color) {
        shape(shape, space, shadow, 0.5f, color);
    }

    /** @param across where in the space it stands: 0 at the left, 1 at the right */
    public void shape(Shape shape, Rect space, int shadow, float across, int color) {
        Sprite sprite = shape.at(space.w(), space.h(), 0);
        if (sprite == null) return;
        int x = space.x() + Math.round((space.w() - sprite.w) * across);
        int y = space.y() + (space.h() - sprite.h) / 2;
        if (shadow > 0) {
            Sprite dark = shape.at(space.w(), space.h(), shadow);
            if (dark != null) sprite(dark, x - shadow, y - shadow + 1, dark.w, dark.h, false, false, color(HudStyle.fade(HudStyle.SHADOW, color >>> 24)));
        }
        sprite(sprite, x, y, sprite.w, sprite.h, false, false, color(color));
    }

    public void icon(Shape icon, int x, int y, int size, int shadow, int color) {
        shape(icon, new Rect(x, y, size, size), shadow, color);
    }

    /** An icon turned around its centre; {@code (dx, dy)} is where its right side points then. */
    public void turned(Shape icon, float centerX, float centerY, int size, float dx, float dy, int shadow, int color) {
        float length = Math.max(1.0e-4f, (float) Math.hypot(dx, dy));
        turned(icon.at(size, size, shadow), centerX, centerY + 1, dx / length, dy / length, color(HudStyle.fade(HudStyle.SHADOW, color >>> 24)));
        turned(icon.at(size, size, 0), centerX, centerY, dx / length, dy / length, color(color));
    }

    /** A shape of {@code size} pixels anywhere, also between two pixels, turned like an icon and without a shadow. */
    public void spot(Shape shape, float centerX, float centerY, int size, float dx, float dy, int color) {
        turned(shape.at(size, size, 0), centerX, centerY, dx, dy, color(color));
    }

    private void turned(Sprite sprite, float centerX, float centerY, float cos, float sin, int color) {
        if (sprite == null || color >>> 24 == 0) return;
        float x = sprite.w / 2.0f;
        float y = sprite.h / 2.0f;
        Batch to = batch();
        to.corner(centerX - x * cos + y * sin, centerY - x * sin - y * cos, sprite.u0, sprite.v0, color);
        to.corner(centerX - x * cos - y * sin, centerY - x * sin + y * cos, sprite.u0, sprite.v1, color);
        to.corner(centerX + x * cos - y * sin, centerY + x * sin + y * cos, sprite.u1, sprite.v1, color);
        to.corner(centerX + x * cos + y * sin, centerY + x * sin - y * cos, sprite.u1, sprite.v0, color);
    }

    // ── Text; y is the middle of its digits and capitals ──

    /** @return the width it has, at most {@code room} */
    public int text(Line line, int x, int y, int size, int room, int color, boolean shadow) {
        int width = line.fit(size, room);
        if (width == 0 || color >>> 24 == 0) return width;
        int base = y + Letters.base(size);
        int own = color(color);
        if (shadow) {
            int reach = Math.clamp(Math.round(size / 8.0f), 2, 5);
            int dark = color(HudStyle.fade(HudStyle.SHADOW, color >>> 24));
            for (int i = 0; i < line.shown; i++) shadow(line.glyphs[i], x + line.xs[i], base, reach, dark);
            if (line.points != null) shadow(line.points, x + line.pointsAt, base, reach, dark);
        }
        for (int i = 0; i < line.shown; i++) {
            int special = line.colors[i];
            letter(line.glyphs[i], x + line.xs[i], base, size, special == 0 ? own : color(HudStyle.fade(special, color >>> 24)), shadow);
        }
        if (line.points != null) letter(line.points, x + line.pointsAt, base, size, own, shadow);
        return width;
    }

    private void shadow(Glyph glyph, int x, int base, int reach, int color) {
        Sprite sprite = glyph.shadow(reach);
        if (sprite != null) sprite(sprite, x + glyph.left - reach, base + glyph.top - reach + 1, sprite.w, sprite.h, false, false, color);
    }

    private void letter(Glyph glyph, int x, int base, int size, int color, boolean shadow) {
        Sprite sprite = glyph.sprite();
        if (sprite != null) sprite(sprite, x + glyph.left, base + glyph.top, sprite.w, sprite.h, false, false, color);
        // The game draws text with almost no alpha as opaque.
        if (glyph.foreign == 0 || color >>> 24 < 8) return;
        int pixel = Letters.foreignPixel(size);
        GuiGraphicsExtractor to = graphics();
        to.pose().pushMatrix();
        to.pose().translate(x, base - 7 * pixel);
        to.pose().scale(pixel, pixel);
        to.text(Minecraft.getInstance().font, Character.toString(glyph.foreign), 0, 0, color, shadow);
        to.pose().popMatrix();
    }

    public void centered(Line line, int center, int y, int size, int room, int color, boolean shadow) {
        text(line, center - line.fit(size, room) / 2, y, size, room, color, shadow);
    }

    public void right(Line line, int right, int y, int size, int room, int color, boolean shadow) {
        text(line, right - line.fit(size, room), y, size, room, color, shadow);
    }

    // ── Pictures with a texture of their own ──

    /** The whole of a picture. */
    public void picture(Atlas.Picture picture, Rect r) {
        flush();
        Batch whole = Batch.take(pose, picture.setup);
        int color = color(HudStyle.WHITE);
        whole.corner(r.x(), r.y(), 0.0f, 0.0f, color);
        whole.corner(r.x(), r.bottom(), 0.0f, 1.0f, color);
        whole.corner(r.right(), r.bottom(), 1.0f, 1.0f, color);
        whole.corner(r.right(), r.y(), 1.0f, 0.0f, color);
        whole.finish();
        g.guiRenderState.addGuiElement(whole);
    }

    /**
     * A round piece of a picture, turned: {@code (u, v)} is what lies in its middle, {@code (acrossU, acrossV)} how
     * much of the picture one pixel to the right is; one pixel down is the same turned by a quarter.
     */
    public void disc(Atlas.Picture picture, float centerX, float centerY, float radius, float u, float v, float acrossU, float acrossV, float downU, float downV) {
        flush();
        Batch round = Batch.take(pose, picture.setup);
        int color = color(HudStyle.WHITE);
        float lastY = -radius;
        float lastX = 0.0f;
        for (int i = 1; i <= DISC_STRIPS; i++) {
            float y = -radius * (float) Math.cos(Math.PI * i / DISC_STRIPS);
            float x = radius * (float) Math.sin(Math.PI * i / DISC_STRIPS);
            round.corner(centerX - lastX, centerY + lastY, u - lastX * acrossU + lastY * downU, v - lastX * acrossV + lastY * downV, color);
            round.corner(centerX - x, centerY + y, u - x * acrossU + y * downU, v - x * acrossV + y * downV, color);
            round.corner(centerX + x, centerY + y, u + x * acrossU + y * downU, v + x * acrossV + y * downV, color);
            round.corner(centerX + lastX, centerY + lastY, u + lastX * acrossU + lastY * downU, v + lastX * acrossV + lastY * downV, color);
            lastX = x;
            lastY = y;
        }
        round.finish();
        g.guiRenderState.addGuiElement(round);
    }

    /** The face of a player's skin with its hat. */
    public void face(Identifier skin, int x, int y, int size, int color) {
        GuiGraphicsExtractor to = graphics();
        int own = color(color);
        to.blit(RenderPipelines.GUI_TEXTURED, skin, x, y, 8.0f, 8.0f, size, size, 8, 8, 64, 64, own);
        to.blit(RenderPipelines.GUI_TEXTURED, skin, x, y, 40.0f, 8.0f, size, size, 8, 8, 64, 64, own);
    }

    /** What follows is cut at this rectangle until {@link #unclip}. */
    public void clip(Rect r) {
        flush();
        clip = r;
        g.enableScissor(r.x(), r.y(), r.right(), r.bottom());
    }

    public void unclip() {
        flush();
        clip = null;
        g.disableScissor();
    }
}
