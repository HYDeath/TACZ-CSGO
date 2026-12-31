package cn.yaoguang.taczbridge.objective;

import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.type.Door;
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.block.data.type.TrapDoor;
import cn.yaoguang.taczbridge.ballistics.Barriers;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BlastBlocksTest {
    /** Block data without a server: answers the getters named in {@code state}. */
    private static <T> T block(Class<T> type, Map<String, Object> state) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, method, args) -> {
            Object value = state.get(method.getName());
            if (value == null) throw new IllegalStateException("not set: " + method.getName());
            return value;
        }));
    }

    @Test
    void fullBlocksGlassAndWallsStopIt() {
        for (String name : new String[]{"GLASS", "RED_STAINED_GLASS", "GLASS_PANE", "COBBLESTONE_WALL", "PACKED_ICE",
                "GLOWSTONE", "SEA_LANTERN", "TNT", "OBSERVER", "WAXED_COPPER_BULB"}) {
            assertEquals(BlastField.CLOSED, BlastBlocks.mask(name, false), name);
        }
        assertEquals(BlastField.CLOSED, BlastBlocks.mask("STONE", true));
    }

    @Test
    void whatHasGapsLetsItThrough() {
        for (String name : new String[]{"OAK_FENCE", "OAK_FENCE_GATE", "IRON_BARS", "LADDER", "OAK_LEAVES", "TORCH",
                "WALL_TORCH", "OAK_WALL_SIGN", "CHEST", "WATER", "SHORT_GRASS"}) {
            assertEquals(0, BlastBlocks.mask(name, false), name);
        }
    }

    @Test
    void invisibleBlocksAreWallsOnlyWhereTheMapSaysSo() {
        assertEquals(0, BlastBlocks.barrier(Barriers.AIR));
        assertEquals(BlastField.CLOSED, BlastBlocks.barrier(Barriers.WINDOW));
        assertEquals(BlastField.CLOSED, BlastBlocks.barrier(Barriers.BLOCK));
    }

    @Test
    void slabsCloseTheirOwnHalf() {
        assertEquals(BlastField.DOWN, BlastBlocks.mask(block(Slab.class, Map.of("getType", Slab.Type.BOTTOM))));
        assertEquals(BlastField.UP, BlastBlocks.mask(block(Slab.class, Map.of("getType", Slab.Type.TOP))));
        assertEquals(BlastField.CLOSED, BlastBlocks.mask(block(Slab.class, Map.of("getType", Slab.Type.DOUBLE))));
    }

    @Test
    void stairsCloseTheFloorAndTheBack() {
        assertEquals(BlastField.DOWN | BlastField.EAST, BlastBlocks.mask(block(Stairs.class, Map.of(
                "getHalf", Bisected.Half.BOTTOM, "getFacing", BlockFace.EAST, "getShape", Stairs.Shape.STRAIGHT))));
        assertEquals(BlastField.UP | BlastField.NORTH | BlastField.WEST, BlastBlocks.mask(block(Stairs.class, Map.of(
                "getHalf", Bisected.Half.TOP, "getFacing", BlockFace.NORTH, "getShape", Stairs.Shape.INNER_LEFT))));
        assertEquals(BlastField.DOWN, BlastBlocks.mask(block(Stairs.class, Map.of(
                "getHalf", Bisected.Half.BOTTOM, "getFacing", BlockFace.EAST, "getShape", Stairs.Shape.OUTER_LEFT))));
    }

    /** Minecraft puts the panel of a door that faces east on the west edge of the block. */
    @Test
    void doorsCloseTheSideWhereThePanelStands() {
        assertEquals(BlastField.WEST, BlastBlocks.mask(block(Door.class, Map.of(
                "isOpen", false, "getFacing", BlockFace.EAST))));
        assertEquals(BlastField.SOUTH, BlastBlocks.mask(block(Door.class, Map.of(
                "isOpen", true, "getFacing", BlockFace.EAST, "getHinge", Door.Hinge.RIGHT))));
        assertEquals(BlastField.NORTH, BlastBlocks.mask(block(Door.class, Map.of(
                "isOpen", true, "getFacing", BlockFace.EAST, "getHinge", Door.Hinge.LEFT))));
    }

    @Test
    void trapdoorsAreALidOrAPanel() {
        assertEquals(BlastField.DOWN, BlastBlocks.mask(block(TrapDoor.class, Map.of(
                "isOpen", false, "getHalf", Bisected.Half.BOTTOM))));
        assertEquals(BlastField.UP, BlastBlocks.mask(block(TrapDoor.class, Map.of(
                "isOpen", false, "getHalf", Bisected.Half.TOP))));
        assertEquals(BlastField.SOUTH, BlastBlocks.mask(block(TrapDoor.class, Map.of(
                "isOpen", true, "getFacing", BlockFace.NORTH))));
    }
}
