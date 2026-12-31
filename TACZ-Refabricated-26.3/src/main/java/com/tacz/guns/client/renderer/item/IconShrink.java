package com.tacz.guns.client.renderer.item;

/** Makes pictures smaller without leaving pixels out. Free of game classes so that it can be tested. */
final class IconShrink {
    interface Pixels {
        /** @return ARGB */
        int at(int x, int y);
    }

    private IconShrink() {
    }

    /** Fully there from half on, else not at all. */
    static int solid(int argb) {
        return argb >>> 24 >= 128 ? argb | 0xFF000000 : 0;
    }

    /** Each new pixel is the mean of the pixels it covers, those on its border by their share. Clear ones give no colour. */
    static int[] mean(Pixels from, int width, int height, int newWidth, int newHeight) {
        if (width >= 4 * newWidth && height >= 4 * newHeight) return coarse(from, width, height, newWidth, newHeight);
        double[] sums = new double[newWidth * newHeight * 4];
        double sx = (double) newWidth / width, sy = (double) newHeight / height;
        for (int y = 0; y < height; y++) {
            double top = y * sy, bottom = top + sy;
            for (int x = 0; x < width; x++) {
                int argb = from.at(x, y), alpha = argb >>> 24;
                if (alpha == 0) continue;
                double left = x * sx, right = left + sx;
                for (int ny = (int) top; ny < newHeight && ny < bottom - 1.0e-9; ny++) {
                    double high = Math.min(bottom, ny + 1) - Math.max(top, ny);
                    for (int nx = (int) left; nx < newWidth && nx < right - 1.0e-9; nx++) {
                        double part = high * (Math.min(right, nx + 1) - Math.max(left, nx)) * alpha;
                        int i = 4 * (ny * newWidth + nx);
                        sums[i] += part;
                        sums[i + 1] += part * (argb >> 16 & 0xFF);
                        sums[i + 2] += part * (argb >> 8 & 0xFF);
                        sums[i + 3] += part * (argb & 0xFF);
                    }
                }
            }
        }
        int[] out = new int[newWidth * newHeight];
        for (int i = 0; i < out.length; i++) {
            double alpha = sums[4 * i];
            if (alpha < 0.5) continue;
            out[i] = (int) Math.min(255, Math.round(alpha)) << 24 | (int) Math.round(sums[4 * i + 1] / alpha) << 16
                    | (int) Math.round(sums[4 * i + 2] / alpha) << 8 | (int) Math.round(sums[4 * i + 3] / alpha);
        }
        return out;
    }

    /**
     * For large pictures, which have to be quick: a pixel counts whole for the new pixel its middle lies in, and at
     * least twelve rows and columns are looked at for each new one.
     */
    private static int[] coarse(Pixels from, int width, int height, int newWidth, int newHeight) {
        int step = Math.max(1, Math.min(width / (12 * newWidth), height / (12 * newHeight)));
        int[] column = new int[width];
        for (int x = 0; x < width; x++) column[x] = (int) ((2L * x + 1) * newWidth / (2L * width));
        int[] out = new int[newWidth * newHeight];
        long[] alpha = new long[newWidth], red = new long[newWidth], green = new long[newWidth], blue = new long[newWidth];
        int[] count = new int[newWidth];
        for (int x = 0; x < width; x += step) count[column[x]]++;
        int y = 0;
        for (int row = 0; row < newHeight; row++) {
            int rows = 0;
            for (; y < height && (2L * y + 1) * newHeight / (2L * height) == row; y += step, rows++) {
                for (int x = 0; x < width; x += step) {
                    int argb = from.at(x, y), a = argb >>> 24;
                    if (a == 0) continue;
                    int c = column[x];
                    alpha[c] += a;
                    red[c] += (long) a * (argb >> 16 & 0xFF);
                    green[c] += (long) a * (argb >> 8 & 0xFF);
                    blue[c] += (long) a * (argb & 0xFF);
                }
            }
            for (int c = 0; c < newWidth; c++) {
                long all = alpha[c], pixels = (long) count[c] * rows;
                if (all * 2 >= pixels && pixels > 0) {
                    out[row * newWidth + c] = (int) ((all + pixels / 2) / pixels) << 24 | (int) ((red[c] + all / 2) / all) << 16
                            | (int) ((green[c] + all / 2) / all) << 8 | (int) ((blue[c] + all / 2) / all);
                }
                alpha[c] = red[c] = green[c] = blue[c] = 0;
            }
        }
        return out;
    }
}
