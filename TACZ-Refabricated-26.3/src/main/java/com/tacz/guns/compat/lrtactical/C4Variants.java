package com.tacz.guns.compat.lrtactical;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import net.minecraft.resources.Identifier;

/**
 * The C4 item family.
 *
 * <p>{@code lrtactical:c4_destroy} (C4-破坏) is the plain C4 plus terrain destruction, which the
 * Bridge server does. On the client it must look, hold, plant and cool down exactly like C4, so it
 * has no index/display files of its own: its index is derived from {@code lrtactical:c4} when the
 * data loads, and it borrows C4's display. Edit C4 and C4-破坏 follows automatically. A pack may
 * still ship its own {@code c4_destroy.json}, which then wins.
 */
public final class C4Variants {
    public static final Identifier C4_ID = Identifier.fromNamespaceAndPath("lrtactical", "c4");
    public static final Identifier LEGACY_C4_ID = Identifier.fromNamespaceAndPath("lrtactical", "test_c4");
    public static final Identifier C4_DESTROY_ID = Identifier.fromNamespaceAndPath("lrtactical", "c4_destroy");
    /** Lang key of the item name (assets/tacz/lang). */
    public static final String C4_DESTROY_NAME_KEY = "item.lrtactical.c4_destroy";

    private C4Variants() {
    }

    public static boolean isDestroy(Identifier id) {
        return C4_DESTROY_ID.equals(id);
    }

    /** Anything the player plants with hold-to-plant: C4, the legacy test id, and C4-破坏. */
    public static boolean isC4Family(Identifier id) {
        return C4_ID.equals(id) || LEGACY_C4_ID.equals(id) || isDestroy(id);
    }

    /**
     * LR Tactical's own sample entries ({@code lrtactical:test_knife}, {@code test_grenade}, ...).
     * They ship as index files only, with no display, model or texture, so loading them puts
     * blank items in the creative tab and makes every lookup of their display log a warning.
     * The legacy id {@code lrtactical:test_c4} needs no index: items carrying it read as C4.
     */
    public static boolean isUpstreamSample(Identifier id) {
        return "lrtactical".equals(id.getNamespace()) && id.getPath().startsWith("test_");
    }

    /** The id whose display (model, animation, textures) renders this item. */
    public static Identifier displayId(Identifier id) {
        return isDestroy(id) ? C4_ID : id;
    }

    /** C4's index JSON with only the name swapped for C4-破坏; {@code null} when {@code c4} is unusable. */
    public static JsonElement deriveDestroyIndex(JsonElement c4) {
        if (c4 == null || !c4.isJsonObject()) return null;
        JsonObject copy = c4.getAsJsonObject().deepCopy();
        copy.addProperty("name", C4_DESTROY_NAME_KEY);
        return copy;
    }

    public static String deriveDestroyIndex(String c4Json) {
        if (c4Json == null) return null;
        try {
            JsonElement derived = deriveDestroyIndex(JsonParser.parseString(c4Json));
            return derived == null ? null : derived.toString();
        } catch (JsonParseException ignored) {
            return null;
        }
    }
}
