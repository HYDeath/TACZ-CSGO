package com.tacz.guns.csgo.client.hud;

/**
 * What a match covers at the top of the window, in the middle: for the HUDs of other mods, which put themselves below
 * it. They find it as a {@code Supplier<int[]>} under {@link #KEY} in the object share of Fabric.
 */
public final class MatchTop {
    public static final String KEY = "tacz:match_top";

    /** Left, top, right and bottom in pixels of the window. Always the same array. */
    private final int[] box = new int[4];
    private boolean any;

    public void clear() { any = false; }

    /** @return null while there is nothing */
    public int[] box() { return any ? box : null; }

    public void add(Rect r) { if (!r.empty()) add(r.x(), r.y(), r.right(), r.bottom()); }

    private void add(int left, int top, int right, int bottom) {
        box[0] = any ? Math.min(box[0], left) : left;
        box[1] = any ? Math.min(box[1], top) : top;
        box[2] = any ? Math.max(box[2], right) : right;
        box[3] = any ? Math.max(box[3], bottom) : bottom;
        any = true;
    }

    /** The clock, the scores, the faces with the bomb of a carrier below them, and after a round the damage. */
    public void score(MatchHudLayout at) {
        add(at.clock);
        add(at.counterTerrorists);
        Rect faces = at.terrorists;
        add(faces);
        if (!faces.empty()) add(faces.x(), faces.y(), faces.right(), faces.bottom() + at.carrier);
        add(at.report);
    }

    /** Who won the round, with the band that goes {@code reach} to both sides. */
    public void result(MatchHudLayout at, int reach) {
        add(at.result);
        int middle = at.result.x() + at.result.w() / 2;
        add(middle - reach, at.result.y(), middle + reach, at.result.y() + at.resultHead);
    }

    /** Messages one below the other, each {@code height} high. */
    public void messages(Rect area, int count, int height) {
        if (!area.empty() && count > 0) add(area.x(), area.y(), area.right(), area.y() + count * height);
    }
}
