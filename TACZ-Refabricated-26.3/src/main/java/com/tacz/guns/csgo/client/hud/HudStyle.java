package com.tacz.guns.csgo.client.hud;

/** Colours of the match UI: CS2's gold for the terrorists and blue for the counter-terrorists on dark glass. */
public final class HudStyle {
    public static final int T = 0xFFECC86F;
    public static final int CT = 0xFFA5CBF7;
    public static final int[] SIDE = {T, CT, 0xFFC8CED4};
    public static final int TEXT = 0xFFE9EDF2;
    public static final int MUTED = 0xFFB9BFC7;
    public static final int WARN = 0xFFFF5A4D;
    /** The own side has lost. */
    public static final int LOST = 0xFFE0665A;

    public static final int PANEL = 0xCC121417;
    /** The strip at the top of a panel, over {@link #PANEL}. */
    public static final int HEADER = 0x8C08090B;
    public static final int WHITE = 0xFFFFFFFF;
    public static final int DIM = 0xFF8D949C;
    /** Cannot be bought or used now. */
    public static final int OFF = 0xFF6F757D;
    public static final int READY = 0xFF93D36B;
    public static final int GO = 0xFF4F9A34;
    /** The edge of the kills one had a part in. */
    public static final int OWN = 0xFFC8372D;
    public static final int SHADOW = 0xD9000000;

    private HudStyle() {}

    /** The same colour with its opacity multiplied by {@code alpha} of 255. */
    public static int fade(int color, int alpha) {
        return alpha >= 255 ? color : ((color >>> 24) * alpha / 255) << 24 | color & 0xFFFFFF;
    }
}
