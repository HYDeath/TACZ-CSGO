package com.tacz.guns.csgo.client.hud;

import java.util.ArrayList;
import java.util.List;

/** Finds places for small pictures in a large one: in rows, each as high as the first picture in it. */
final class Shelf {
    /** Free pixels between two pictures, so that none shows at the edge of its neighbour. */
    static final int SPACE = 1;

    private static final class Row {
        private final int y;
        private final int height;
        private int x;

        private Row(int y, int height) {
            this.y = y;
            this.height = height;
        }
    }

    private final int size;
    private final List<Row> rows = new ArrayList<>();
    private int bottom;

    Shelf(int size) { this.size = size; }

    /** @return x and y in one number, x in the lower half; -1 when there is no room */
    long place(int w, int h) {
        int needW = w + SPACE;
        int needH = h + SPACE;
        Row best = null;
        for (Row row : rows) {
            // A row much higher than the picture is kept for higher ones.
            if (row.height < needH || row.height > needH * 3 / 2 + 2 || row.x + needW > size) continue;
            if (best == null || row.height < best.height) best = row;
        }
        if (best == null) {
            if (needW > size || bottom + needH > size) return lastChance(needW, needH);
            best = new Row(bottom, needH);
            bottom += needH;
            rows.add(best);
        }
        return take(best, needW);
    }

    private long lastChance(int needW, int needH) {
        for (Row row : rows) if (row.height >= needH && row.x + needW <= size) return take(row, needW);
        return -1L;
    }

    private static long take(Row row, int width) {
        long place = (long) row.y << 32 | row.x;
        row.x += width;
        return place;
    }
}
