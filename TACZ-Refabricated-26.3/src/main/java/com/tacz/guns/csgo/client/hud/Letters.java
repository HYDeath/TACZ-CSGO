package com.tacz.guns.csgo.client.hud;

import com.tacz.guns.GunMod;
import com.tacz.guns.csgo.client.hud.Atlas.Sprite;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.font.providers.FreeTypeUtil;
import net.minecraft.resources.Identifier;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.freetype.FT_Bitmap;
import org.lwjgl.util.freetype.FT_Face;
import org.lwjgl.util.freetype.FT_GlyphSlot;
import org.lwjgl.util.freetype.FreeType;

import java.io.InputStream;
import java.nio.ByteBuffer;

/**
 * The letters of the match UI, made at exactly the size they have on the screen: D-DIN for digits and Latin,
 * Noto Sans SC for Chinese. What neither has is left to the game's own font.
 *
 * <p>The game's font system is not used for them, because it makes letters for one size of the window and
 * scales them for every other. Its FreeType library is not used either: ours is only touched while drawing, so
 * nothing has to wait for the threads that load the game's fonts.
 */
final class Letters {
    /** Without pictures inside the font, and with lines moved onto whole pixels up and down only. */
    private static final int LOAD = FreeType.FT_LOAD_NO_BITMAP | FreeType.FT_RENDER_MODE_LIGHT << 16 | FreeType.FT_LOAD_RENDER;
    private static final Face[] FACES = {new Face("d_din_bold"), new Face("noto_sans_sc_medium_subset")};
    /** Part of the size of the letters that digits and capitals are high. */
    private static final float CAPITAL = 0.69f;

    private static final Int2ObjectMap<Int2ObjectMap<Glyph>> SIZES = new Int2ObjectOpenHashMap<>();
    private static int generation = -1;
    private static long library;

    private Letters() {}

    /** One letter of one size. */
    static final class Glyph {
        /** How far the next letter is away. */
        final float advance;
        /** From the pen on the base line to the upper left corner of the picture. */
        final int left;
        final int top;
        /** Not zero when the game's own font has to draw this. */
        final int foreign;
        private final Mask mask;
        private Sprite sprite;
        private Sprite shadow;

        private Glyph(float advance, int left, int top, Mask mask, int foreign) {
            this.advance = advance;
            this.left = left;
            this.top = top;
            this.mask = mask;
            this.foreign = foreign;
        }

        /** @return null for a space, or when the texture has no room before the next frame */
        Sprite sprite() {
            if (sprite == null && mask != null) sprite = Atlas.add(mask);
            return sprite;
        }

        Sprite shadow(int reach) {
            if (shadow == null && mask != null) shadow = Atlas.add(mask.halo(reach));
            return shadow;
        }
    }

    private static final class Face {
        private final String file;
        private ByteBuffer memory;
        private FT_Face face;
        private boolean tried;
        private int size;

        private Face(String file) { this.file = file; }

        /** @return the number of the letter in the file, or 0 */
        private int find(int code) {
            if (!tried) open();
            return face == null ? 0 : FreeType.FT_Get_Char_Index(face, code);
        }

        private void open() {
            tried = true;
            Identifier id = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "font/" + file + ".ttf");
            try (InputStream in = Minecraft.getInstance().getResourceManager().open(id); MemoryStack stack = MemoryStack.stackPush()) {
                byte[] bytes = in.readAllBytes();
                memory = MemoryUtil.memAlloc(bytes.length).put(bytes).flip();
                PointerBuffer pointer = stack.mallocPointer(1);
                if (library == 0L) {
                    FreeTypeUtil.assertError(FreeType.FT_Init_FreeType(pointer), "Starting FreeType");
                    library = pointer.get(0);
                }
                FreeTypeUtil.assertError(FreeType.FT_New_Memory_Face(library, memory, 0L, pointer), "Opening " + id);
                face = FT_Face.create(pointer.get(0));
                FreeTypeUtil.assertError(FreeType.FT_Select_Charmap(face, FreeType.FT_ENCODING_UNICODE), "Letters of " + id);
            } catch (Exception e) {
                GunMod.LOGGER.error("[TACZ] no font {}, the match UI uses the one of the game", id, e);
                close();
            }
        }

        private void close() {
            if (face != null) FreeType.FT_Done_Face(face);
            face = null;
            MemoryUtil.memFree(memory);
            memory = null;
        }

        private Glyph load(int index, int pixels) {
            if (size != pixels) {
                FreeType.FT_Set_Pixel_Sizes(face, 0, pixels);
                size = pixels;
            }
            FT_GlyphSlot slot = FreeType.FT_Load_Glyph(face, index, LOAD) == 0 ? face.glyph() : null;
            if (slot == null) return new Glyph(0, 0, 0, null, 0);
            // The unrounded width: rounding every letter would make words visibly wider or narrower.
            float advance = slot.linearHoriAdvance() / 65536.0f;
            FT_Bitmap bitmap = slot.bitmap();
            int w = bitmap.width();
            int h = bitmap.rows();
            ByteBuffer pixelsOf = w > 0 && h > 0 ? bitmap.buffer(Math.abs(bitmap.pitch()) * h) : null;
            if (pixelsOf == null) return new Glyph(advance, 0, 0, null, 0);
            Mask mask = Mask.empty(w, h);
            for (int y = 0; y < h; y++) pixelsOf.get(y * Math.abs(bitmap.pitch()), mask.alpha(), y * w, w);
            return new Glyph(advance, slot.bitmap_left(), -slot.bitmap_top(), mask, 0);
        }
    }

    static Glyph glyph(int code, int size) {
        if (generation != Atlas.generation()) {
            generation = Atlas.generation();
            SIZES.clear();
        }
        Int2ObjectMap<Glyph> glyphs = SIZES.get(size);
        if (glyphs == null) SIZES.put(size, glyphs = new Int2ObjectOpenHashMap<>());
        Glyph glyph = glyphs.get(code);
        if (glyph == null) glyphs.put(code, glyph = load(code, size));
        return glyph;
    }

    private static Glyph load(int code, int size) {
        for (Face face : FACES) {
            int index = face.find(code);
            if (index != 0) return face.load(index, size);
        }
        return new Glyph(Minecraft.getInstance().font.width(Character.toString(code)) * foreignPixel(size), 0, 0, null, code);
    }

    /** Real pixels for one pixel of the game's font, so that its letters are about as high as ours. */
    static int foreignPixel(int size) { return Math.max(1, Math.round(size / 9.0f)); }

    /** From the middle of a line down to the line on which the letters stand. */
    static int base(int size) { return Math.round(size * CAPITAL / 2); }

    /** Reads the files again when they are next needed. */
    static void close() {
        for (Face face : FACES) {
            face.close();
            face.tried = false;
            face.size = 0;
        }
        if (library != 0L) FreeType.FT_Done_FreeType(library);
        library = 0L;
        SIZES.clear();
    }
}
