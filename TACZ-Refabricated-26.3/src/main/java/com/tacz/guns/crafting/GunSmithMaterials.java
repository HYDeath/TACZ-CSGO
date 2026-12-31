package com.tacz.guns.crafting;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The counting rules of the gunsmith table, free of game classes so that they can be tested. */
public final class GunSmithMaterials {
    /** What one stack is worth for one material row. */
    public enum Use {
        /** Not this material. */
        NONE,
        /** Taken first. */
        PLAIN,
        /** Only renamed: counts, but is taken last. */
        NAMED,
        /** Lore, enchantments, plugin data and the like: never taken. */
        SPECIAL,
        /** A gun with added attachments or enchantments: never taken. */
        UNCLEAN
    }

    /** One shown row: the first recipe entry it stands for, and the sum they need. */
    public record Row(int first, int need) {
    }

    /**
     * @param have    what the inventory holds of each row and may be used
     * @param missing what is still short when the rows are paid one after another
     * @param special some stack of this row is left alone because something was done to it
     * @param unclean some gun of this row is left alone
     * @param used    how many of each slot the rows take
     */
    public record Tally(int[] have, int[] missing, boolean[] special, boolean[] unclean, int[] used) {
        public boolean enough() {
            for (int short_ : missing) {
                if (short_ > 0) return false;
            }
            return true;
        }
    }

    private GunSmithMaterials() {
    }

    /** Entries with an equal key accept the same items: one row with the sum, in the order of the first. */
    public static List<Row> merge(List<?> keys, int[] counts) {
        Map<Object, Row> rows = new LinkedHashMap<>();
        for (int i = 0; i < keys.size(); i++) {
            Row old = rows.get(keys.get(i));
            rows.put(keys.get(i), old == null ? new Row(i, counts[i]) : new Row(old.first(), old.need() + counts[i]));
        }
        return new ArrayList<>(rows.values());
    }

    /**
     * The same filling as IngredientPlan of the server. Two rows may share items (any log and oak log): a row that
     * finds nothing free asks another row to move to a different stack.
     *
     * @param need  per row
     * @param sizes size of each inventory slot
     * @param uses  {@code uses[row][slot]}
     */
    public static Tally tally(int[] need, int[] sizes, Use[][] uses) {
        int[] have = new int[need.length];
        boolean[] special = new boolean[need.length];
        boolean[] unclean = new boolean[need.length];
        for (int row = 0; row < need.length; row++) {
            for (int slot = 0; slot < sizes.length; slot++) {
                switch (uses[row][slot]) {
                    case PLAIN, NAMED -> have[row] += sizes[slot];
                    case SPECIAL -> special[row] |= sizes[slot] > 0;
                    case UNCLEAN -> unclean[row] |= sizes[slot] > 0;
                    case NONE -> {
                    }
                }
            }
        }
        int[] missing = need.clone();
        int[][] flow = new int[need.length][sizes.length];
        int[] used = new int[sizes.length];
        // A stack in use stays in use, so plain ones first leaves as few renamed ones as possible to take.
        for (boolean named : new boolean[]{false, true}) {
            for (int row = 0; row < need.length; row++) {
                while (missing[row] > 0) {
                    int got = take(row, missing[row], named, new boolean[need.length], sizes, uses, flow, used);
                    if (got == 0) break;
                    missing[row] -= got;
                }
            }
        }
        return new Tally(have, missing, special, unclean, used);
    }

    private static int take(int row, int wanted, boolean named, boolean[] asked, int[] sizes, Use[][] uses,
                            int[][] flow, int[] used) {
        asked[row] = true;
        for (int slot = 0; slot < sizes.length; slot++) {
            if (!usable(uses[row][slot], named)) continue;
            int free = Math.min(wanted, sizes[slot] - used[slot]);
            if (free <= 0) continue;
            flow[row][slot] += free;
            used[slot] += free;
            return free;
        }
        for (int slot = 0; slot < sizes.length; slot++) {
            if (!usable(uses[row][slot], named)) continue;
            for (int other = 0; other < flow.length; other++) {
                if (asked[other] || flow[other][slot] <= 0) continue;
                int moved = take(other, Math.min(wanted, flow[other][slot]), named, asked, sizes, uses, flow, used);
                if (moved == 0) continue;
                flow[other][slot] -= moved;
                flow[row][slot] += moved;
                return moved;
            }
        }
        return 0;
    }

    private static boolean usable(Use use, boolean named) {
        return use == Use.PLAIN || named && use == Use.NAMED;
    }
}
