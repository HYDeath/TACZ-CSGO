package cn.yaoguang.taczbridge.crafting;

import java.util.List;
import java.util.Set;

/**
 * Which stacks a recipe takes, and how many of each. Only small records, so that it runs without a server.
 *
 * <p>Two rows may accept some of the same materials. Then the row that is served first must not take what only
 * the other one can use, so the rows are filled as a flow: a row that finds nothing free asks another row to
 * move to a different stack.
 */
public final class IngredientPlan {
    /** NAMED: only a name of its own, taken last. SPECIAL: lore, enchantments, data of a plugin and so on, never taken. */
    public enum Kind { PLAIN, NAMED, SPECIAL }

    /**
     * @param type      name of the material
     * @param proxyType "GUN" or "ATTACHMENT" for an item of the mod, otherwise empty
     * @param clean     for an item of the mod: nothing on it that would be lost
     */
    public record Stack(String type, int amount, Kind kind, String proxyType, String proxyId, boolean clean) {
        public static Stack material(String type, int amount, Kind kind) {
            return new Stack(type, amount, kind, "", "", true);
        }

        public static Stack proxy(String type, int amount, Kind kind, String proxyType, String proxyId, boolean clean) {
            return new Stack(type, amount, kind, proxyType, proxyId, clean);
        }
    }

    /** Either materials of which any will do, or one gun or attachment. */
    public record Row(Set<String> types, int count, String proxyType, String proxyId) {
        public static Row materials(Set<String> types, int count) {
            return new Row(types, count, "", "");
        }

        public static Row proxy(String proxyType, String proxyId, int count) {
            return new Row(Set.of(), count, proxyType, proxyId);
        }

        /** The right thing, whether or not it may be taken. */
        private boolean matches(Stack stack) {
            return proxyType.isEmpty()
                    ? stack.proxyType().isEmpty() && types.contains(stack.type())
                    : proxyType.equalsIgnoreCase(stack.proxyType()) && proxyId.equalsIgnoreCase(stack.proxyId());
        }

        private boolean accepts(Stack stack) {
            return matches(stack) && stack.kind() != Kind.SPECIAL && stack.clean();
        }
    }

    /**
     * @param taken   how many of each stack go, in the order of the stacks; nothing at all when something is missing
     * @param missing how many each row still needs
     * @param passed  whether a row left a stack alone that would be the right thing otherwise
     */
    public record Result(int[] taken, int[] missing, boolean[] passed) {
        public boolean complete() {
            for (int count : missing) if (count > 0) return false;
            return true;
        }
    }

    private final List<Row> rows;
    private final List<Stack> stacks;
    /** What each row takes of each stack. */
    private final int[][] flow;
    private final int[] used;

    private IngredientPlan(List<Row> rows, List<Stack> stacks) {
        this.rows = rows;
        this.stacks = stacks;
        this.flow = new int[rows.size()][stacks.size()];
        this.used = new int[stacks.size()];
    }

    /** @param stacks one entry for each slot, null for an empty one */
    public static Result plan(List<Row> rows, List<Stack> stacks) {
        IngredientPlan plan = new IngredientPlan(rows, stacks);
        int[] missing = new int[rows.size()];
        for (int row = 0; row < missing.length; row++) missing[row] = Math.max(0, rows.get(row).count());
        // A stack that is in use stays in use, so plain stacks first leaves as few named ones as possible to take.
        plan.fill(missing, false);
        plan.fill(missing, true);

        boolean[] passed = new boolean[rows.size()];
        for (int row = 0; row < passed.length; row++) {
            for (Stack stack : stacks) {
                if (stack != null && rows.get(row).matches(stack) && !rows.get(row).accepts(stack)) passed[row] = true;
            }
        }
        Result result = new Result(plan.used, missing, passed);
        return result.complete() ? result : new Result(new int[stacks.size()], missing, passed);
    }

    /** How a number of items is laid into stacks. */
    public static int[] stackSizes(int count, int maxStackSize) {
        int max = Math.max(1, maxStackSize);
        int[] sizes = new int[Math.max(0, (count + max - 1) / max)];
        for (int i = 0; i < sizes.length; i++) sizes[i] = Math.min(max, count - i * max);
        return sizes;
    }

    private void fill(int[] missing, boolean named) {
        for (int row = 0; row < missing.length; row++) {
            while (missing[row] > 0) {
                int got = take(row, missing[row], named, new boolean[rows.size()]);
                if (got == 0) break;
                missing[row] -= got;
            }
        }
    }

    /** Gives a row some of what it needs. @return how many, 0 when there is no way */
    private int take(int row, int wanted, boolean named, boolean[] asked) {
        asked[row] = true;
        for (int slot = 0; slot < used.length; slot++) {
            if (!usable(row, slot, named)) continue;
            int free = Math.min(wanted, stacks.get(slot).amount() - used[slot]);
            if (free <= 0) continue;
            flow[row][slot] += free;
            used[slot] += free;
            return free;
        }
        for (int slot = 0; slot < used.length; slot++) {
            if (!usable(row, slot, named)) continue;
            for (int other = 0; other < flow.length; other++) {
                if (asked[other] || flow[other][slot] <= 0) continue;
                int moved = take(other, Math.min(wanted, flow[other][slot]), named, asked);
                if (moved == 0) continue;
                flow[other][slot] -= moved;
                flow[row][slot] += moved;
                return moved;
            }
        }
        return 0;
    }

    private boolean usable(int row, int slot, boolean named) {
        Stack stack = stacks.get(slot);
        return stack != null && (named || stack.kind() == Kind.PLAIN) && rows.get(row).accepts(stack);
    }
}
