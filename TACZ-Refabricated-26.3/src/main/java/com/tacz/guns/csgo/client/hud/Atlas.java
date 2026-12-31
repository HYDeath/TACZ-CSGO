package com.tacz.guns.csgo.client.hud;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.tacz.guns.client.compat.TaczClientAccess;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.texture.DynamicTexture;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * The one texture with everything the match UI is made of: letters, icons, silhouettes, round corners and a
 * white spot for plain areas. So all of it is drawn at once.
 *
 * <p>It is filled when something is first needed. When the window changes its size, or the texture is full, it
 * begins anew: whoever keeps a {@link Sprite} has to compare the {@link #generation()}.
 */
public final class Atlas {
    /** Where a mask lies in the texture. */
    public static final class Sprite {
        public final int w;
        public final int h;
        final float u0;
        final float v0;
        final float u1;
        final float v1;

        Sprite(int x, int y, int w, int h, int size) {
            this.w = w;
            this.h = h;
            u0 = x / (float) size;
            v0 = y / (float) size;
            u1 = (x + w) / (float) size;
            v1 = (y + h) / (float) size;
        }
    }

    /** A picture with a texture of its own. */
    public static final class Picture {
        private final DynamicTexture texture;
        final TextureSetup setup;

        private Picture(DynamicTexture texture) {
            this.texture = texture;
            this.setup = smooth(texture);
        }

        /** It is not needed any more; a frame that was not drawn yet may still use it. */
        public void retire() { RETIRED.add(new Old(texture, System.nanoTime())); }
    }

    private record Old(DynamicTexture texture, long since) {}

    private static final int MOST = 4096;
    private static final long KEPT_NANOS = 1_000_000_000L;
    /** More than one frame can use. Dragging the edge of the window makes one for every frame. */
    private static final int MOST_KEPT = 4;

    /** Textures that a frame which was not drawn yet may still use. */
    private static final Deque<Old> RETIRED = new ArrayDeque<>();
    private static DynamicTexture texture;
    private static TextureSetup setup;
    private static Shelf shelf;
    private static int size;
    private static int width;
    private static int height;
    private static boolean full;
    private static volatile boolean stale;
    private static int generation;
    private static float white;

    private Atlas() {}

    static int generation() { return generation; }

    static TextureSetup setup() { return setup; }

    /** The middle of the white spot, in both directions. */
    static float white() { return white; }

    /** The packs were loaded again, from whatever thread: the next frame reads fonts and pictures anew. */
    public static void renew() { stale = true; }

    private static TextureSetup smooth(DynamicTexture texture) {
        return TextureSetup.singleTexture(texture.getTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
    }

    /** @param pixels row by row, alpha first */
    public static Picture picture(String name, int w, int h, int[] pixels) {
        DynamicTexture own = new DynamicTexture(name, w, h, true);
        own.upload();
        try (NativeImage image = new NativeImage(w, h, false)) {
            for (int row = 0; row < h; row++) for (int column = 0; column < w; column++) image.setPixel(column, row, pixels[row * w + column]);
            TaczClientAccess.upload(own.getTexture(), image, 0, 0);
        }
        return new Picture(own);
    }

    /** Called before anything of a frame is drawn. */
    static void prepare(int windowWidth, int windowHeight) {
        while (!RETIRED.isEmpty() && (RETIRED.size() > MOST_KEPT || System.nanoTime() - RETIRED.peek().since > KEPT_NANOS)) {
            RETIRED.poll().texture.close();
        }
        if (stale) {
            stale = false;
            Letters.close();
            Silhouette.clear();
            width = 0;
        }
        boolean resized = windowWidth != width || windowHeight != height;
        if (!resized && !full) return;
        // Everything for one window of 1080 lines takes about half of the smallest.
        size = resized ? Math.min(MOST, Math.max(windowWidth, windowHeight * 16 / 9) > 2200 ? 2048 : 1024) : Math.min(MOST, size * 2);
        width = windowWidth;
        height = windowHeight;
        full = false;
        if (texture != null) RETIRED.add(new Old(texture, System.nanoTime()));
        texture = new DynamicTexture("tacz match ui", size, size, true);
        texture.upload();
        setup = smooth(texture);
        shelf = new Shelf(size);
        generation++;
        Mask spot = Mask.empty(4, 4);
        java.util.Arrays.fill(spot.alpha(), (byte) 0xFF);
        add(spot);
        white = 2.0f / size;
    }

    /** @return null when there is no room; then the next frame begins with a larger texture */
    static Sprite add(Mask mask) {
        long place = full ? -1L : shelf.place(mask.w(), mask.h());
        if (place < 0) {
            full = true;
            return null;
        }
        int x = (int) place;
        int y = (int) (place >> 32);
        try (NativeImage image = new NativeImage(mask.w(), mask.h(), false)) {
            byte[] alpha = mask.alpha();
            for (int row = 0; row < mask.h(); row++) {
                for (int column = 0; column < mask.w(); column++) image.setPixelABGR(column, row, alpha[row * mask.w() + column] << 24 | 0xFFFFFF);
            }
            TaczClientAccess.upload(texture.getTexture(), image, x, y);
        }
        return new Sprite(x, y, mask.w(), mask.h(), size);
    }
}
