package com.tacz.guns.csgo.client.hud;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * The corner Xaero's minimap covers, from its own settings file: it has no public way to ask for it.
 * Without a readable file it is taken to be where it is by default, in the upper left corner.
 */
public record MinimapBounds(int x, int y, boolean fromRight, boolean fromBottom, boolean centered) {
    private static final MinimapBounds DEFAULT = new MinimapBounds(0, 0, false, false, false);
    private static final String LINE_START = "module;id=xaerominimap:minimap;";
    /** The map with the line of coordinates below it, as a part of the smaller side of the window. */
    private static final float EDGE = 0.26f;

    /** @return null without the mod */
    public static MinimapBounds load() {
        FabricLoader loader = FabricLoader.getInstance();
        if (!loader.isModLoaded("xaerominimap") && !loader.isModLoaded("xaerominimapfair")) return null;
        for (String name : List.of("xaerominimap.txt", "xaero/minimap.txt", "xaero/lib/hud.txt")) {
            Path file = loader.getConfigDir().resolve(name);
            if (!Files.isRegularFile(file)) continue;
            try {
                MinimapBounds found = parse(Files.readAllLines(file));
                if (found != null) return found;
            } catch (IOException | RuntimeException ignored) {
                // Somebody else's file: the default place is good enough.
            }
        }
        return DEFAULT;
    }

    static MinimapBounds parse(List<String> lines) {
        for (String line : lines) {
            if (!line.startsWith(LINE_START)) continue;
            int x = 0;
            int y = 0;
            boolean right = false;
            boolean bottom = false;
            boolean centered = false;
            for (String part : line.toLowerCase(Locale.ROOT).split(";")) {
                int at = part.indexOf('=');
                if (at < 0) continue;
                String value = part.substring(at + 1);
                switch (part.substring(0, at)) {
                    case "x" -> x = Integer.parseInt(value);
                    case "y" -> y = Integer.parseInt(value);
                    case "fromright" -> right = Boolean.parseBoolean(value);
                    case "frombottom" -> bottom = Boolean.parseBoolean(value);
                    case "centered" -> centered = Boolean.parseBoolean(value);
                    default -> { }
                }
            }
            return new MinimapBounds(x, y, right, bottom, centered);
        }
        return null;
    }

    public Rect in(int width, int height, int gui) {
        int edge = Math.round(EDGE * Math.min(width, height));
        int left = centered ? (width - edge) / 2 : fromRight ? width - edge - x * gui : x * gui;
        int top = fromBottom ? height - edge - y * gui : y * gui;
        // In the middle of the top it cannot be made room for; at the bottom it is the hotbar's business.
        if (centered || top > height / 2) return Rect.NONE;
        left = Math.clamp(left, 0, width - edge);
        top = Math.clamp(top, 0, height - edge);
        return new Rect(left, top, edge, edge);
    }
}
