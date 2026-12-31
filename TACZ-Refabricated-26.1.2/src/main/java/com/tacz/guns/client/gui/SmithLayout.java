package com.tacz.guns.client.gui;

/** Sizes of the gunsmith screen, free of game classes so that they can be tested. */
final class SmithLayout {
    /** The panel is 344 wide and the F button stands 10 left of it; the side texture is 187 high. */
    static final int NEEDED_WIDTH = 354;
    static final int NEEDED_HEIGHT = 188;

    private SmithLayout() {
    }

    /**
     * @return the factor the whole screen is drawn at. 1 when the window has room; otherwise, when possible, the
     * factor of a lower GUI scale, so that every pixel of the textures and letters stays whole.
     */
    static float fitScale(int guiScale, int width, int height) {
        if (width >= NEEDED_WIDTH && height >= NEEDED_HEIGHT) return 1f;
        for (int lower = guiScale - 1; lower >= 1; lower--) {
            if ((long) width * guiScale >= (long) NEEDED_WIDTH * lower
                    && (long) height * guiScale >= (long) NEEDED_HEIGHT * lower) {
                return lower / (float) guiScale;
            }
        }
        return Math.min(width / (float) NEEDED_WIDTH, height / (float) NEEDED_HEIGHT);
    }

    /**
     * @param wanted    the size the text is meant to have, such as 0.5
     * @param perGuiUnit screen pixels of one GUI unit
     * @return the nearest size at which one pixel of a letter is a whole number of screen pixels, at least one
     */
    static float textScale(float wanted, float perGuiUnit) {
        return Math.max(1, Math.round(wanted * perGuiUnit)) / perGuiUnit;
    }

    /**
     * The same for letters of 16 dots, such as Chinese ones: they are drawn 8 units high, so a dot is half a unit,
     * and below two pixels a unit whole strokes are lost. Never larger than normal text.
     */
    static float fineTextScale(float wanted, float perGuiUnit) {
        return Math.min(1f, 2 * Math.max(1, Math.round(wanted * perGuiUnit / 2)) / perGuiUnit);
    }

    /** Whether the text has letters that the game draws with 16 dots. */
    static boolean isFine(String text) {
        return text.codePoints().anyMatch(c -> c >= 0x2E80);
    }
}
