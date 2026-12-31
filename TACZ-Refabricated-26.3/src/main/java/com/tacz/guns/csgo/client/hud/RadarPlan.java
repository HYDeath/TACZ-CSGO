package com.tacz.guns.csgo.client.hud;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.InflaterInputStream;

/**
 * The floor plan of a map as the server has read it from the blocks, and how it is painted: floors light, higher
 * ones lighter, what stands on them dark, a light line around, the sites tinted. Plain arithmetic, on any thread.
 */
public final class RadarPlan {
    /** @param radius how far from its middle the C4 can be planted */
    public record Site(String name, float x, float y, float z, float radius) {}

    /** Whoever stands from {@code low} on and below {@code high} sees this one. A cell is {@link #NOTHING}, {@link #COVER} or a height. */
    public record Layer(int low, int high, int base, byte[] cells) {}

    /** Opaque and see-through pixels, alpha first as everywhere here. */
    public record Picture(int w, int h, int[] pixels) {}

    static final int NOTHING = 0;
    static final int COVER = 1;
    static final int FLOOR = 2;

    private static final int PROTOCOL = 1;
    private static final int MOST_CELLS = 4_000_000;
    private static final int MOST_BYTES = 40_000_000;
    /** Blocks without anything around the plan, so that nothing is smeared at its edge. */
    public static final int EDGE = 1;
    private static final int MOST_PIXELS = 1024;
    private static final int MOST_PER_BLOCK = 4;

    private static final int LOWEST = 0xFF6F7A80;
    private static final int HIGHEST = 0xFF99A2A6;
    private static final int BOX = 0xFF4B5359;
    private static final int LINE = 0x8CE1E8EE;
    private static final int STEP = 0x40E1E8EE;
    private static final int SITE = 0x38EC7850;
    private static final int SITE_LINE = 0xFFE08055;
    /** A map without much height still has this many blocks between the darkest and the lightest floor. */
    private static final int LEAST_RANGE = 8;
    /** A floor on another level is only hinted at. */
    private static final int OTHER_LEVEL = 0x48;
    /** How bright the floors below this one are where it has none itself. */
    private static final float DEEP = 0.35f;
    /** The site is the floor around its middle and not the one above or below. */
    private static final int SITE_HEIGHT = 3;

    public final int x;
    public final int z;
    public final int wide;
    public final int deep;
    public final List<Layer> layers;
    public final List<Site> sites;

    RadarPlan(int x, int z, int wide, int deep, List<Layer> layers, List<Site> sites) {
        this.x = x;
        this.z = z;
        this.wide = wide;
        this.deep = deep;
        this.layers = List.copyOf(layers);
        this.sites = List.copyOf(sites);
    }

    /** @return null when it cannot be read */
    public static RadarPlan read(byte[] packed) {
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(new InflaterInputStream(new ByteArrayInputStream(packed)).readNBytes(MOST_BYTES)))) {
            if (in.readUnsignedByte() != PROTOCOL) return null;
            int x = in.readInt();
            int z = in.readInt();
            int wide = in.readUnsignedShort();
            int deep = in.readUnsignedShort();
            if (wide == 0 || deep == 0 || wide * (long) deep > MOST_CELLS) return null;
            List<Layer> layers = new ArrayList<>();
            for (int left = in.readUnsignedByte(); left > 0; left--) {
                int low = in.readShort();
                int high = in.readShort();
                int base = in.readShort();
                byte[] cells = new byte[wide * deep];
                in.readFully(cells);
                layers.add(new Layer(low, high, base, cells));
            }
            List<Site> sites = new ArrayList<>();
            for (int left = in.readUnsignedByte(); left > 0; left--) {
                byte[] name = new byte[in.readUnsignedByte()];
                in.readFully(name);
                sites.add(new Site(new String(name, java.nio.charset.StandardCharsets.UTF_8), in.readFloat(), in.readFloat(), in.readFloat(), in.readFloat()));
            }
            return layers.isEmpty() ? null : new RadarPlan(x, z, wide, deep, layers, sites);
        } catch (IOException | RuntimeException broken) {
            return null;
        }
    }

    /** Which plan somebody sees whose feet are at this height. A half slab counts as the floor above it, as in the plan. */
    public int layerAt(double feet) {
        int y = (int) Math.floor(feet + 0.501);
        for (int i = 0; i < layers.size() - 1; i++) if (y < layers.get(i).high()) return i;
        return layers.size() - 1;
    }

    // ── The picture ──

    public int perBlock() { return Math.clamp(MOST_PIXELS / Math.max(wide, deep), 1, MOST_PER_BLOCK); }

    private int cell(Layer layer, int cx, int cz) {
        return cx < 0 || cz < 0 || cx >= wide || cz >= deep ? NOTHING : layer.cells()[cz * wide + cx] & 255;
    }

    /** Whether the C4 can be planted by somebody who stands there, as the server's BombRuntimeService.siteAllows. */
    public boolean plantable(double x, double y, double z) {
        for (Site site : sites) if (Math.abs(y - site.y()) <= 1.25 && Math.hypot(x - site.x(), z - site.z()) <= site.radius()) return true;
        return false;
    }

    private boolean inSite(Layer layer, int cx, int cz) {
        int code = cell(layer, cx, cz);
        if (code < FLOOR) return false;
        int height = layer.base() + code - FLOOR;
        for (Site site : sites) {
            if (Math.abs(height - site.y()) <= SITE_HEIGHT && Math.hypot(x + cx + 0.5 - site.x(), z + cz + 0.5 - site.z()) <= site.radius()) return true;
        }
        return false;
    }

    static int over(int below, int above) {
        int a = above >>> 24;
        if (a == 255 || below >>> 24 == 0) return above;
        int b = below >>> 24;
        int alpha = a + b * (255 - a) / 255;
        int mixed = alpha << 24;
        for (int shift = 0; shift < 24; shift += 8) {
            int channel = ((above >>> shift & 255) * a + (below >>> shift & 255) * b * (255 - a) / 255) / alpha;
            mixed |= Math.min(255, channel) << shift;
        }
        return mixed;
    }

    private static int shade(float part) {
        int mixed = 0xFF000000;
        for (int shift = 0; shift < 24; shift += 8) {
            mixed |= Math.round((LOWEST >>> shift & 255) + Math.clamp(part, 0.0f, 1.0f) * ((HIGHEST >>> shift & 255) - (LOWEST >>> shift & 255))) << shift;
        }
        return mixed;
    }

    /** What is around the plan is see-through. North is up. */
    public Picture paint(int index) {
        return new Painter(index).paint();
    }

    private final class Painter {
        private final int index;
        private final Layer layer;
        private final int per = perBlock();
        private final int line = Math.max(1, Math.round(0.6f * per));
        private final int w = (wide + 2 * EDGE) * per;
        private final int h = (deep + 2 * EDGE) * per;
        private final int[] pixels = new int[w * h];

        /** For each floor up to this one how far its brightest place is above its base. */
        private final int[] ranges;

        Painter(int index) {
            this.index = index;
            layer = layers.get(index);
            ranges = new int[index + 1];
            for (int i = 0; i <= index; i++) {
                ranges[i] = LEAST_RANGE;
                for (byte cell : layers.get(i).cells()) ranges[i] = Math.max(ranges[i], (cell & 255) - FLOOR);
            }
        }

        /** The next floor down there, as one looks at a street from a balcony. @return whether there is one */
        private boolean below(int cx, int cz) {
            for (int i = index - 1; i >= 0; i--) {
                int code = cell(layers.get(i), cx, cz);
                if (code == NOTHING) continue;
                int color = code == COVER ? BOX : shade((code - FLOOR) / (float) ranges[i]);
                int dark = 0xFF000000;
                for (int shift = 0; shift < 24; shift += 8) dark |= Math.round((color >>> shift & 255) * DEEP) << shift;
                area(cx, cz, 0, 0, per, per, dark);
                return true;
            }
            return false;
        }

        Picture paint() {
            for (int cz = 0; cz < deep; cz++) {
                for (int cx = 0; cx < wide; cx++) {
                    int code = cell(layer, cx, cz);
                    if (code >= FLOOR) {
                        area(cx, cz, 0, 0, per, per, shade((code - FLOOR) / (float) ranges[index]));
                        if (inSite(layer, cx, cz)) area(cx, cz, 0, 0, per, per, SITE);
                    } else if (code == COVER) {
                        area(cx, cz, 0, 0, per, per, BOX);
                    } else if (!below(cx, cz)) {
                        boolean elsewhere = false;
                        for (Layer other : layers) elsewhere |= cell(other, cx, cz) >= FLOOR;
                        if (elsewhere) area(cx, cz, 0, 0, per, per, OTHER_LEVEL << 24 | LOWEST & 0xFFFFFF);
                    }
                }
            }
            for (int cz = 0; cz < deep; cz++) for (int cx = 0; cx < wide; cx++) if (cell(layer, cx, cz) >= FLOOR) around(cx, cz);
            return new Picture(w, h, pixels);
        }

        /** The line around the floor stands outside of it; the one of a site inside. */
        private void around(int cx, int cz) {
            boolean site = inSite(layer, cx, cz);
            int code = cell(layer, cx, cz);
            for (int side = 0; side < 4; side++) {
                int dx = side == 0 ? -1 : side == 1 ? 1 : 0;
                int dz = side == 2 ? -1 : side == 3 ? 1 : 0;
                int beside = cell(layer, cx + dx, cz + dz);
                if (site && !inSite(layer, cx + dx, cz + dz)) {
                    area(cx, cz, dx > 0 ? per - line : 0, dz > 0 ? per - line : 0, dx == 0 ? per : line, dz == 0 ? per : line, SITE_LINE);
                } else if (beside >= FLOOR && code - beside >= 2) {
                    area(cx, cz, dx > 0 ? per - 1 : 0, dz > 0 ? per - 1 : 0, dx == 0 ? per : 1, dz == 0 ? per : 1, STEP);
                }
                if (beside != NOTHING) continue;
                line(cx + dx, cz + dz, dx, dz);
                // The corner to the next side, clockwise.
                int cornerX = dx - dz;
                int cornerZ = dz + dx;
                if (cell(layer, cx - dz, cz + dx) == NOTHING && cell(layer, cx + cornerX, cz + cornerZ) == NOTHING) line(cx + cornerX, cz + cornerZ, cornerX, cornerZ);
            }
        }

        /** Along the side of this block that faces the floor, which lies against the direction. */
        private void line(int cx, int cz, int dx, int dz) {
            int left = (cx + EDGE) * per + (dx < 0 ? per - line : 0);
            int top = (cz + EDGE) * per + (dz < 0 ? per - line : 0);
            for (int row = top; row < top + (dz == 0 ? per : line); row++) {
                for (int column = left; column < left + (dx == 0 ? per : line); column++) {
                    int under = pixels[row * w + column];
                    pixels[row * w + column] = under >>> 24 == 0xFF ? over(under, LINE) : LINE;
                }
            }
        }

        private void area(int cx, int cz, int fromX, int fromZ, int sizeX, int sizeZ, int color) {
            int left = (cx + EDGE) * per + fromX;
            int top = (cz + EDGE) * per + fromZ;
            for (int row = top; row < top + sizeZ; row++) {
                for (int column = left; column < left + sizeX; column++) pixels[row * w + column] = over(pixels[row * w + column], color);
            }
        }
    }
}
