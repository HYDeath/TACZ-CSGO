package com.tacz.guns.csgo.client.hud;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A picture of opacity only; it gets its colour when it is drawn. Plain arithmetic: every mask is made at
 * exactly the size it has on the screen, so nothing is ever scaled there and every edge stays sharp.
 */
public record Mask(int w, int h, byte[] alpha) {
    /** Lines into which one pixel is divided when an outline is filled. */
    private static final int STEPS = 16;

    public static Mask empty(int w, int h) { return new Mask(w, h, new byte[w * h]); }

    int at(int x, int y) { return x < 0 || y < 0 || x >= w || y >= h ? 0 : alpha[y * w + x] & 0xFF; }

    // ── Shapes ──

    /** The upper left quarter of a filled circle. */
    static Mask corner(int radius) {
        return round(radius, (distance) -> radius - distance);
    }

    /** The upper left quarter of a ring whose line is {@code thick} wide, inside the radius. */
    static Mask ring(int radius, int thick) {
        return round(radius, distance -> Math.min(radius - distance, distance - (radius - thick)));
    }

    private interface Inside {
        /** How far a point at this distance from the centre is inside; half a pixel to both sides of the edge is smooth. */
        double by(double distance);
    }

    private static Mask round(int radius, Inside inside) {
        Mask mask = empty(radius, radius);
        for (int y = 0; y < radius; y++) {
            for (int x = 0; x < radius; x++) {
                double in = inside.by(Math.hypot(radius - x - 0.5, radius - y - 0.5));
                mask.alpha[y * radius + x] = (byte) Math.round(255 * Math.clamp(in + 0.5, 0.0, 1.0));
            }
        }
        return mask;
    }

    /** Full in the middle, nothing at the edge and in the corners. */
    static Mask glow(int size) {
        Mask mask = empty(size, size);
        double half = size / 2.0;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                double distance = Math.hypot(x + 0.5 - half, y + 0.5 - half) / half;
                double left = Math.max(0.0, 1.0 - distance);
                // Smooth at both ends, or the eye sees rings.
                mask.alpha[y * size + x] = (byte) Math.round(255 * left * left * (3 - 2 * left));
            }
        }
        return mask;
    }

    /**
     * Fills an outline in the notation of SVG paths (M L H V C S Z, small letters are relative) and, for circles,
     * {@code O x y r}. Where outlines overlap, the inner one is a hole. {@code T k x y} makes what follows
     * {@code k} times as large and moves it; only the big letters may be used then.
     *
     * @param view the outline lives in a square of this size, which becomes {@code size} pixels
     */
    static Mask outline(String path, float view, int size) {
        List<double[]> edges = new ArrayList<>();
        new Pen(edges, size / (double) view).draw(path);
        Mask mask = empty(size, size);
        double[] crossings = new double[edges.size()];
        float[] row = new float[size + 1];
        for (int y = 0; y < size; y++) {
            Arrays.fill(row, 0.0f);
            for (int step = 0; step < STEPS; step++) {
                double line = y + (step + 0.5) / STEPS;
                int count = 0;
                for (double[] edge : edges) {
                    if (edge[1] <= line == edge[3] <= line) continue;
                    crossings[count++] = edge[0] + (line - edge[1]) / (edge[3] - edge[1]) * (edge[2] - edge[0]);
                }
                Arrays.sort(crossings, 0, count);
                for (int i = 0; i + 1 < count; i += 2) cover(row, size, crossings[i], crossings[i + 1]);
            }
            for (int x = 0; x < size; x++) mask.alpha[y * size + x] = (byte) Math.min(255, Math.round(255 * row[x] / STEPS));
        }
        return mask;
    }

    private static void cover(float[] row, int size, double from, double to) {
        double left = Math.clamp(from, 0, size);
        double right = Math.clamp(to, 0, size);
        for (int x = (int) left; x < right; x++) row[x] += (float) (Math.min(right, x + 1) - Math.max(left, x));
    }

    private static final class Pen {
        private final List<double[]> edges;
        private final double scale;
        private String path;
        private int at;
        private double x;
        private double y;
        private double startX;
        private double startY;
        private double handleX;
        private double handleY;
        private double factor = 1;
        private double moveX;
        private double moveY;

        private Pen(List<double[]> edges, double scale) {
            this.edges = edges;
            this.scale = scale;
        }

        private boolean number() {
            while (at < path.length() && (path.charAt(at) == ' ' || path.charAt(at) == ',')) at++;
            return at < path.length() && (Character.isDigit(path.charAt(at)) || path.charAt(at) == '-' || path.charAt(at) == '.');
        }

        private double next() {
            if (!number()) throw new IllegalArgumentException("number expected at " + at + " of " + path);
            int from = at++;
            boolean point = path.charAt(from) == '.';
            while (at < path.length() && (Character.isDigit(path.charAt(at)) || path.charAt(at) == '.' && !point)) point |= path.charAt(at++) == '.';
            return Double.parseDouble(path.substring(from, at));
        }

        private void line(double toX, double toY) {
            edges.add(new double[] {(x * factor + moveX) * scale, (y * factor + moveY) * scale, (toX * factor + moveX) * scale, (toY * factor + moveY) * scale});
            x = toX;
            y = toY;
        }

        private void curve(double ax, double ay, double bx, double by, double toX, double toY) {
            double fromX = x;
            double fromY = y;
            for (int i = 1; i <= 12; i++) {
                double t = i / 12.0;
                double s = 1 - t;
                line(s * s * s * fromX + 3 * s * s * t * ax + 3 * s * t * t * bx + t * t * t * toX,
                        s * s * s * fromY + 3 * s * s * t * ay + 3 * s * t * t * by + t * t * t * toY);
            }
            handleX = 2 * toX - bx;
            handleY = 2 * toY - by;
        }

        private void close() {
            if (x != startX || y != startY) line(startX, startY);
        }

        private void draw(String text) {
            path = text;
            while (true) {
                while (at < path.length() && path.charAt(at) == ' ') at++;
                if (at >= path.length()) break;
                char command = path.charAt(at++);
                do step(command); while (number());
            }
            close();
        }

        private void step(char command) {
            boolean relative = Character.isLowerCase(command);
            double dx = relative ? x : 0;
            double dy = relative ? y : 0;
            char kind = Character.toUpperCase(command);
            switch (kind) {
                case 'M' -> {
                    close();
                    x = startX = dx + next();
                    y = startY = dy + next();
                }
                case 'L' -> line(dx + next(), dy + next());
                case 'H' -> line(dx + next(), y);
                case 'V' -> line(x, dy + next());
                case 'C' -> curve(dx + next(), dy + next(), dx + next(), dy + next(), dx + next(), dy + next());
                case 'S' -> curve(handleX, handleY, dx + next(), dy + next(), dx + next(), dy + next());
                case 'O' -> {
                    close();
                    double centerX = next();
                    double centerY = next();
                    double radius = next();
                    x = startX = centerX + radius;
                    y = startY = centerY;
                    for (int i = 1; i <= 48; i++) line(centerX + radius * Math.cos(Math.PI * i / 24), centerY + radius * Math.sin(Math.PI * i / 24));
                    x = startX;
                    y = startY;
                }
                case 'T' -> {
                    close();
                    factor = next();
                    moveX = next();
                    moveY = next();
                    x = startX = y = startY = 0;
                }
                case 'Z' -> close();
                default -> throw new IllegalArgumentException("unknown command " + command + " in " + path);
            }
            if (kind != 'C' && kind != 'S') {
                handleX = x;
                handleY = y;
            }
        }
    }

    // ── Pictures of the packs ──

    /** Only the part that is not empty; null when all of it is. */
    Mask trimmed() {
        int left = w;
        int right = -1;
        int top = h;
        int bottom = -1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if (at(x, y) <= 40) continue;
                left = Math.min(left, x);
                right = Math.max(right, x);
                top = Math.min(top, y);
                bottom = y;
            }
        }
        if (right < 0) return null;
        Mask part = empty(right - left + 1, bottom - top + 1);
        for (int y = 0; y < part.h; y++) System.arraycopy(alpha, (top + y) * w + left, part.alpha, y * part.w, part.w);
        return part;
    }

    /** As large as fits into the space without changing its shape. */
    Mask fitted(int spaceW, int spaceH) {
        double factor = Math.min(spaceW / (double) w, spaceH / (double) h);
        return scaled(Math.max(1, (int) Math.round(w * factor)), Math.max(1, (int) Math.round(h * factor)));
    }

    /**
     * Every new pixel is the average of the old ones it covers. A picture that gets larger would be blurred by
     * that, so its edge is made steeper again.
     */
    Mask scaled(int toW, int toH) {
        if (toW == w && toH == h) return this;
        float[] wide = new float[toW * h];
        float[][] weights = weights(w, toW);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < toW; x++) {
                float sum = 0;
                float[] weight = weights[x];
                for (int i = 1; i < weight.length; i++) sum += weight[i] * at(Math.clamp((int) weight[0] + i - 1, 0, w - 1), y);
                wide[y * toW + x] = sum;
            }
        }
        Mask result = empty(toW, toH);
        weights = weights(h, toH);
        double steeper = Math.max(1.0, Math.min(4.0, toW / (double) w));
        for (int y = 0; y < toH; y++) {
            float[] weight = weights[y];
            for (int x = 0; x < toW; x++) {
                float sum = 0;
                for (int i = 1; i < weight.length; i++) sum += weight[i] * wide[Math.clamp((int) weight[0] + i - 1, 0, h - 1) * toW + x];
                result.alpha[y * toW + x] = (byte) Math.round(Math.clamp((sum - 127.5) * steeper + 127.5, 0.0, 255.0));
            }
        }
        return result;
    }

    /** For every new pixel: the first old one, then how much each counts. A soft cubic, wider the smaller the picture gets. */
    private static float[][] weights(int from, int to) {
        float[][] all = new float[to][];
        double ratio = from / (double) to;
        double reach = Math.max(1.0, ratio);
        for (int i = 0; i < to; i++) {
            double center = (i + 0.5) * ratio - 0.5;
            int first = (int) Math.ceil(center - 2 * reach);
            int last = (int) Math.floor(center + 2 * reach);
            float[] weight = new float[last - first + 2];
            weight[0] = first;
            double sum = 0;
            for (int k = first; k <= last; k++) sum += weight[k - first + 1] = (float) cubic(Math.abs(k - center) / reach);
            for (int k = 1; k < weight.length; k++) weight[k] /= (float) sum;
            all[i] = weight;
        }
        return all;
    }

    /** Catmull-Rom. */
    private static double cubic(double x) {
        return x < 1 ? 1.5 * x * x * x - 2.5 * x * x + 1 : x < 2 ? -0.5 * x * x * x + 2.5 * x * x - 4 * x + 2 : 0;
    }

    /** A soft shadow of the picture that reaches this many pixels further on every side. */
    Mask halo(int reach) {
        int toW = w + 2 * reach;
        int toH = h + 2 * reach;
        float[] now = new float[toW * toH];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) now[(y + reach) * toW + x + reach] = at(x, y);
        // Two runs of a box in both directions are close enough to a bell.
        int box = Math.max(1, reach / 2);
        for (int run = 0; run < 2; run++) {
            now = blurred(now, toW, toH, box, 1, toW);
            now = blurred(now, toW, toH, box, toW, 1);
        }
        Mask result = empty(toW, toH);
        // The blur made thin strokes faint; a shadow has to be dark right at the edge of the letter.
        for (int i = 0; i < now.length; i++) result.alpha[i] = (byte) Math.min(255, Math.round(now[i] * 1.9f));
        return result;
    }

    private static float[] blurred(float[] from, int w, int h, int box, int step, int otherStep) {
        float[] to = new float[from.length];
        int length = step == 1 ? w : h;
        int lines = step == 1 ? h : w;
        for (int line = 0; line < lines; line++) {
            int start = line * otherStep;
            float sum = 0;
            for (int i = -box; i < length; i++) {
                if (i + box < length) sum += from[start + (i + box) * step];
                if (i - box - 1 >= 0) sum -= from[start + (i - box - 1) * step];
                if (i >= 0) to[start + i * step] = sum / (2 * box + 1);
            }
        }
        return to;
    }
}
