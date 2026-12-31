package com.tacz.guns.csgo.client.hud;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The crosshair of a match. Lengths are in units of the GUI scale and drawn in real pixels.
 *
 * @param gap   from the middle piece to an arm, standing still
 * @param color without alpha
 * @param alpha in percent
 * @param top   whether there is an arm above the middle
 * @param opens whether it gets wider as the shots get less accurate
 */
public record Crosshair(double arm, double thick, double gap, double outline, int color, int alpha, boolean dot, boolean top, boolean opens) {
    public static final Crosshair DEFAULT = new Crosshair(4, 1, 2, 0, 0xFFFFFF, 90, true, true, true);
    public static final double MOST_ARM = 12;
    public static final double LEAST_THICK = 0.25;
    public static final double MOST_THICK = 3;
    public static final double MOST_GAP = 10;
    public static final double MOST_OUTLINE = 1;
    public static final int LEAST_ALPHA = 20;

    private static final Pattern CODE = Pattern.compile("ZX-([0-9.]{1,5})-([0-9.]{1,5})-([0-9.]{1,5})-([0-9.]{1,5})-([0-9A-Fa-f]{6})-(\\d{1,3})-([01])([01])([01])");

    public interface Sink {
        void fill(int left, int top, int right, int bottom, int argb);
    }

    public Crosshair {
        arm = Math.clamp(arm, 0, MOST_ARM);
        thick = Math.clamp(thick, LEAST_THICK, MOST_THICK);
        gap = Math.clamp(gap, 0, MOST_GAP);
        outline = Math.clamp(outline, 0, MOST_OUTLINE);
        color &= 0xFFFFFF;
        alpha = Math.clamp(alpha, LEAST_ALPHA, 100);
    }

    /** With something in the hand that is no gun of CS2. */
    public static double opened(double horizontalSpeed, boolean airborne) {
        return Math.min(4.0, horizontalSpeed * 12.0) + (airborne ? 2 : 0);
    }

    /**
     * @param x    the middle, in pixels of the window
     * @param unit pixels per unit
     * @param wider units the gap is wider now; less than 0 for someone who crouches
     */
    public void draw(Sink sink, int x, int y, double unit, double wider) {
        int t = Math.max(1, (int) Math.round(thick * unit));
        int a = (int) Math.round(arm * unit);
        int g = (int) Math.round(Math.max(0, gap + (opens ? wider : 0)) * unit);
        int o = outline <= 0 ? 0 : Math.max(1, (int) Math.round(outline * unit));
        int left = x - t / 2;
        int above = y - t / 2;
        int strength = Math.round(alpha * 255 / 100.0f) << 24;
        for (int pass = o > 0 ? 0 : 1; pass < 2; pass++) {
            int grow = pass == 0 ? o : 0;
            int argb = strength | (pass == 0 ? 0 : color);
            if (dot) piece(sink, left, above, left + t, above + t, grow, argb);
            if (a <= 0) continue;
            piece(sink, left - g - a, above, left - g, above + t, grow, argb);
            piece(sink, left + t + g, above, left + t + g + a, above + t, grow, argb);
            if (top) piece(sink, left, above - g - a, left + t, above - g, grow, argb);
            piece(sink, left, above + t + g, left + t, above + t + g + a, grow, argb);
        }
    }

    private static void piece(Sink sink, int left, int top, int right, int bottom, int grow, int argb) {
        sink.fill(left - grow, top - grow, right + grow, bottom + grow, argb);
    }

    /** For a friend, who puts it in on the page of the crosshair. */
    public String code() {
        return String.format(Locale.ROOT, "ZX-%s-%s-%s-%s-%06X-%d-%d%d%d", number(arm), number(thick), number(gap), number(outline), color, alpha,
                dot ? 1 : 0, top ? 1 : 0, opens ? 1 : 0);
    }

    public static String number(double value) { return value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value); }

    /** @return null when it is no such code */
    public static Crosshair read(String code) {
        Matcher m = CODE.matcher(code == null ? "" : code.trim());
        if (!m.matches()) return null;
        try {
            return new Crosshair(Double.parseDouble(m.group(1)), Double.parseDouble(m.group(2)), Double.parseDouble(m.group(3)), Double.parseDouble(m.group(4)),
                    Integer.parseInt(m.group(5), 16), Integer.parseInt(m.group(6)), m.group(7).equals("1"), m.group(8).equals("1"), m.group(9).equals("1"));
        } catch (NumberFormatException two) { // points in one number
            return null;
        }
    }
}
