package cn.yaoguang.taczbridge.crafting;

import cn.yaoguang.taczbridge.crafting.IngredientPlan.Kind;
import cn.yaoguang.taczbridge.crafting.IngredientPlan.Result;
import cn.yaoguang.taczbridge.crafting.IngredientPlan.Row;
import cn.yaoguang.taczbridge.crafting.IngredientPlan.Stack;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IngredientPlanTest {
    private static Stack plain(String type, int amount) {
        return Stack.material(type, amount, Kind.PLAIN);
    }

    private static Row row(int count, String... types) {
        return Row.materials(Set.of(types), count);
    }

    private static Stack gun(String id, boolean clean) {
        return Stack.proxy("PAPER", 1, Kind.PLAIN, "GUN", id, clean);
    }

    private static int[] nothing(Result result) {
        return new int[result.taken().length];
    }

    @Test
    void scatteredStacksAreAddedUp() {
        Result result = IngredientPlan.plan(List.of(row(70, "IRON_INGOT")), Arrays.asList(
                plain("IRON_INGOT", 30), null, plain("DIRT", 64), plain("IRON_INGOT", 25), plain("IRON_INGOT", 40)));
        assertTrue(result.complete());
        assertArrayEquals(new int[]{30, 0, 0, 25, 15}, result.taken());
    }

    @Test
    void theExactAmountIsEnough() {
        Result result = IngredientPlan.plan(List.of(row(64, "IRON_INGOT"), row(3, "DIAMOND")),
                List.of(plain("IRON_INGOT", 64), plain("DIAMOND", 3)));
        assertTrue(result.complete());
        assertArrayEquals(new int[]{64, 3}, result.taken());
        assertArrayEquals(new int[]{0, 0}, result.missing());
    }

    @Test
    void oneShortTakesNothingAtAll() {
        Result result = IngredientPlan.plan(List.of(row(10, "DIAMOND"), row(64, "IRON_INGOT"), row(2, "STICK")),
                List.of(plain("DIAMOND", 20), plain("IRON_INGOT", 63)));
        assertFalse(result.complete());
        assertArrayEquals(new int[]{0, 1, 2}, result.missing());
        assertArrayEquals(nothing(result), result.taken());
        assertArrayEquals(new boolean[]{false, false, false}, result.passed());
    }

    /** The row that takes any log must leave the oak to the row that takes only oak. */
    @Test
    void rowsThatShareMaterialsDoNotTakeThemFromEachOther() {
        Row any = row(10, "OAK_LOG", "BIRCH_LOG");
        Row oak = row(10, "OAK_LOG");
        List<Stack> stacks = List.of(plain("OAK_LOG", 12), plain("BIRCH_LOG", 8));
        for (List<Row> rows : List.of(List.of(any, oak), List.of(oak, any))) {
            Result result = IngredientPlan.plan(rows, stacks);
            assertTrue(result.complete());
            assertArrayEquals(new int[]{12, 8}, result.taken());
        }
        Result chain = IngredientPlan.plan(List.of(row(5, "A", "B"), row(5, "B", "C"), row(5, "A")),
                List.of(plain("A", 5), plain("B", 5), plain("C", 5)));
        assertTrue(chain.complete());
        assertArrayEquals(new int[]{5, 5, 5}, chain.taken());
    }

    /** What is short is the sum, not what each row sees for itself. */
    @Test
    void sharedMaterialsAreCountedOnce() {
        Result result = IngredientPlan.plan(List.of(row(9, "NETHERITE_INGOT"), row(50, "NETHERITE_INGOT")),
                List.of(plain("NETHERITE_INGOT", 50)));
        assertFalse(result.complete());
        assertEquals(9, result.missing()[0] + result.missing()[1]);
    }

    @Test
    void namedStacksGoLast() {
        List<Stack> stacks = List.of(Stack.material("EMERALD", 64, Kind.NAMED), plain("EMERALD", 10), plain("EMERALD", 5));
        assertArrayEquals(new int[]{0, 10, 2}, IngredientPlan.plan(List.of(row(12, "EMERALD")), stacks).taken());
        assertArrayEquals(new int[]{5, 10, 5}, IngredientPlan.plan(List.of(row(20, "EMERALD")), stacks).taken());
    }

    @Test
    void specialStacksAreNeitherCountedNorTaken() {
        Result result = IngredientPlan.plan(List.of(row(5, "NETHER_STAR")),
                List.of(Stack.material("NETHER_STAR", 64, Kind.SPECIAL), plain("NETHER_STAR", 4)));
        assertArrayEquals(new int[]{1}, result.missing());
        assertArrayEquals(new int[]{0, 0}, result.taken());
        assertArrayEquals(new boolean[]{true}, result.passed());
    }

    @Test
    void onlyABareGunWithTheRightIdIsTaken() {
        List<Row> rows = List.of(Row.proxy("GUN", "mcs2:cs_ak", 1));
        Result equipped = IngredientPlan.plan(rows, List.of(gun("mcs2:cs_ak", false), gun("tacz:ak47", true)));
        assertArrayEquals(new int[]{1}, equipped.missing());
        assertArrayEquals(new boolean[]{true}, equipped.passed());
        assertArrayEquals(new int[]{0, 0}, equipped.taken());

        Result other = IngredientPlan.plan(rows, List.of(gun("tacz:ak47", true)));
        assertArrayEquals(new boolean[]{false}, other.passed());

        Result bare = IngredientPlan.plan(rows, List.of(gun("mcs2:cs_ak", false), gun("mcs2:cs_ak", true)));
        assertTrue(bare.complete());
        assertArrayEquals(new int[]{0, 1}, bare.taken());
        assertFalse(IngredientPlan.plan(rows, List.of(
                Stack.proxy("PAPER", 1, Kind.PLAIN, "ATTACHMENT", "mcs2:cs_ak", true))).complete());
    }

    /** All items of the mod are paper; paper as a material must never be one of them. */
    @Test
    void aGunIsNoPaper() {
        assertFalse(IngredientPlan.plan(List.of(row(1, "PAPER")), List.of(gun("tacz:ak47", true))).complete());
    }

    /** Against a count over all subsets of the rows, which tells how much a flow can reach at best. */
    @Test
    void neverMoreThanNeededAndNeverStuckWhenThereIsAWay() {
        Random random = new Random(20261230);
        String[] types = {"A", "B", "C", "D"};
        for (int run = 0; run < 5_000; run++) {
            List<Row> rows = new ArrayList<>();
            int need = 0;
            for (int i = 1 + random.nextInt(4); i > 0; i--) {
                Set<String> accepted = new HashSet<>();
                accepted.add(types[random.nextInt(types.length)]);
                for (String type : types) if (random.nextInt(3) == 0) accepted.add(type);
                Row row = Row.materials(accepted, 1 + random.nextInt(12));
                rows.add(row);
                need += row.count();
            }
            List<Stack> stacks = new ArrayList<>();
            for (int i = random.nextInt(9); i > 0; i--) {
                stacks.add(random.nextInt(6) == 0 ? null : Stack.material(types[random.nextInt(types.length)],
                        1 + random.nextInt(10), Kind.values()[random.nextInt(3)]));
            }

            Result result = IngredientPlan.plan(rows, stacks);
            int reachable = best(rows, stacks, true);
            assertEquals(need - reachable, Arrays.stream(result.missing()).sum());
            assertEquals(reachable == need, result.complete());
            assertEquals(result.complete() ? need : 0, Arrays.stream(result.taken()).sum());

            int named = 0;
            List<Stack> paid = new ArrayList<>();
            for (int slot = 0; slot < stacks.size(); slot++) {
                Stack stack = stacks.get(slot);
                int taken = result.taken()[slot];
                assertTrue(taken >= 0 && taken <= (stack == null ? 0 : stack.amount()));
                if (taken == 0) continue;
                assertTrue(stack.kind() != Kind.SPECIAL);
                if (stack.kind() == Kind.NAMED) named += taken;
                paid.add(Stack.material(stack.type(), taken, stack.kind()));
            }
            if (!result.complete()) continue;
            assertEquals(need - best(rows, stacks, false), named);
            assertEquals(need, best(rows, paid, true), "what was taken does not pay every row");
        }
    }

    private static int best(List<Row> rows, List<Stack> stacks, boolean named) {
        int least = Integer.MAX_VALUE;
        for (int chosen = 0; chosen < 1 << rows.size(); chosen++) {
            int sum = 0;
            Set<String> types = new HashSet<>();
            for (int row = 0; row < rows.size(); row++) {
                if ((chosen >> row & 1) == 0) sum += rows.get(row).count();
                else types.addAll(rows.get(row).types());
            }
            for (Stack stack : stacks) {
                if (stack != null && types.contains(stack.type())
                        && (stack.kind() == Kind.PLAIN || named && stack.kind() == Kind.NAMED)) sum += stack.amount();
            }
            least = Math.min(least, sum);
        }
        return least;
    }

    @Test
    void largeResultsAreLaidIntoStacks() {
        assertArrayEquals(new int[]{60}, IngredientPlan.stackSizes(60, 64));
        assertArrayEquals(new int[]{64, 64, 2}, IngredientPlan.stackSizes(130, 64));
        assertArrayEquals(new int[]{1, 1, 1}, IngredientPlan.stackSizes(3, 1));
        assertArrayEquals(new int[]{64}, IngredientPlan.stackSizes(64, 64));
    }
}
