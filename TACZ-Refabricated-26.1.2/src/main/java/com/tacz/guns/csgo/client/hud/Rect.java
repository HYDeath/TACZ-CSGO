package com.tacz.guns.csgo.client.hud;

/** A rectangle in real pixels of the window. An empty one is not drawn. */
public record Rect(int x, int y, int w, int h) {
    public static final Rect NONE = new Rect(0, 0, 0, 0);

    public int right() { return x + w; }
    public int bottom() { return y + h; }
    public boolean empty() { return w <= 0 || h <= 0; }

    public boolean overlaps(Rect other) {
        return !empty() && !other.empty() && x < other.right() && other.x < right() && y < other.bottom() && other.y < bottom();
    }

    /** Whether the two share columns of the screen, wherever they are up and down. */
    boolean sharesColumns(Rect other) {
        return !empty() && !other.empty() && x < other.right() && other.x < right();
    }

    public boolean contains(double px, double py) {
        return px >= x && px < right() && py >= y && py < bottom();
    }

    public Rect inset(int by) {
        return new Rect(x + by, y + by, Math.max(0, w - 2 * by), Math.max(0, h - 2 * by));
    }
}
