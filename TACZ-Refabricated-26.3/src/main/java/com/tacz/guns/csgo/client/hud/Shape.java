package com.tacz.guns.csgo.client.hud;

import com.tacz.guns.csgo.client.hud.Atlas.Sprite;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

/**
 * Something that can be drawn at any size and keeps every size it was needed in, as long as the texture lives: what is
 * forgotten and made again takes new room in the texture each time.
 */
public abstract class Shape {
    private final Long2ObjectMap<Sprite> sprites = new Long2ObjectOpenHashMap<>();
    private int generation = -1;

    /** @return null when there is nothing to draw */
    abstract Mask make(int w, int h);

    /**
     * @param shadow how far the soft shadow reaches that is wanted instead of the shape itself, or 0
     * @return null when there is nothing to draw, or no room before the next frame
     */
    final Sprite at(int w, int h, int shadow) {
        if (w <= 0 || h <= 0) return null;
        if (generation != Atlas.generation()) {
            generation = Atlas.generation();
            sprites.clear();
        }
        long size = (long) shadow << 48 | (long) w << 24 | h;
        Sprite known = sprites.get(size);
        if (known != null) return known;
        Mask mask = make(w, h);
        if (mask == null) return null;
        Sprite sprite = put(shadow > 0 ? mask.halo(shadow) : mask);
        if (sprite != null) sprites.put(size, sprite);
        return sprite;
    }

    /** @return null when there is no room before the next frame */
    Sprite put(Mask mask) { return Atlas.add(mask); }

    /** How wide it is inside this space, or 0 while there is nothing to draw. */
    public final int width(int w, int h) {
        Sprite sprite = at(w, h, 0);
        return sprite == null ? 0 : sprite.w;
    }

    /** An icon from its outline in a square of 100 units. */
    public static final class Icon extends Shape {
        private final String path;

        public Icon(String path) { this.path = path; }

        @Override
        Mask make(int w, int h) { return Mask.outline(path, 100.0f, Math.min(w, h)); }
    }

    /** The upper left corner of a filled rectangle, as wide as its radius. */
    static final Shape CORNER = new Shape() {
        @Override
        Mask make(int w, int h) { return Mask.corner(w); }
    };

    /** The corner of a frame: the first size is the radius, the second how thick the line is. */
    static final Shape RING = new Shape() {
        @Override
        Mask make(int w, int h) { return Mask.ring(w, h); }
    };

    static final Shape GLOW = new Shape() {
        @Override
        Mask make(int w, int h) { return Mask.glow(w); }
    };
}
