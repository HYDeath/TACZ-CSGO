package cn.yaoguang.taczbridge.listener;

import cn.yaoguang.taczbridge.crafting.WorkbenchProfileStore;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A placed table looks at the player, and its model stands on its own cells. */
class WorkbenchFacingTest {
    private static final List<BlockFace> SIDES = List.of(BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST);

    @Test
    void theFrontLooksAtThePlayer() {
        for (BlockFace look : SIDES) {
            double yaw = Math.toRadians(WorkbenchPlaceListener.displayYaw(look));
            assertEquals(-look.getModX(), -Math.sin(yaw), 1.0e-6, look.name());
            assertEquals(-look.getModZ(), Math.cos(yaw), 1.0e-6, look.name());
        }
    }

    /**
     * The model of the gun smith table reaches one block to its own +x, the one of vvip also one block to its front.
     * The game turns an item display half around, and the table renderer turns the model upside down, which swaps x.
     */
    @Test
    void theModelStandsOnItsCells() {
        for (BlockFace look : SIDES) {
            double turn = Math.toRadians(180.0 - WorkbenchPlaceListener.displayYaw(look));
            Set<String> model = new HashSet<>();
            for (int x = 0; x < 2; x++) for (int z = 0; z < 2; z++) {
                double mx = -x, mz = -z;
                model.add(Math.round(mx * Math.cos(turn) + mz * Math.sin(turn)) + "," + Math.round(-mx * Math.sin(turn) + mz * Math.cos(turn)));
            }
            Set<String> cells = new HashSet<>();
            var profile = new WorkbenchProfileStore.Profile("vvip:vvip_table", "tacz:workbench_b", 2, 2, 1, "");
            for (Block cell : WorkbenchPlaceListener.footprint(at(0, 0), profile, look)) cells.add(cell.getX() + "," + cell.getZ());
            assertEquals(4, cells.size());
            assertTrue(cells.equals(model), look + " model " + model + " cells " + cells);
        }
    }

    @Test
    void theModelStandsOnTheFloor() {
        assertEquals(0.5f, WorkbenchPlaceListener.lift(64.0));
        assertEquals(0.5f, WorkbenchPlaceListener.lift(-60.0));
        assertEquals(0.0f, WorkbenchPlaceListener.lift(64.5));
    }

    private static Block at(int x, int z) {
        return (Block) Proxy.newProxyInstance(Block.class.getClassLoader(), new Class<?>[]{Block.class}, (proxy, method, args) ->
                switch (method.getName()) {
                    case "getX" -> x;
                    case "getZ" -> z;
                    case "getRelative" -> args.length == 2 && args[0] instanceof BlockFace face
                            ? at(x + face.getModX() * (int) args[1], z + face.getModZ() * (int) args[1]) : proxy;
                    default -> null;
                });
    }
}
