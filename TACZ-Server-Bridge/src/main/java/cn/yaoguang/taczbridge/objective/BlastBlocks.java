package cn.yaoguang.taczbridge.objective;

import cn.yaoguang.taczbridge.ballistics.Barriers;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Door;
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.block.data.type.TrapDoor;

/**
 * What a block does to the shockwave of a C4, as a mask of the faces it closes:
 * <ul>
 *   <li>full blocks, glass, panes and walls: closed;</li>
 *   <li>a slab or a closed trapdoor: closed towards its own half, open along the other one;</li>
 *   <li>stairs: closed below (or above) and at the back;</li>
 *   <li>a door or an open trapdoor: closed on the side where the panel stands;</li>
 *   <li>fences, gates, bars, ladders, leaves, plants and furniture: open;</li>
 *   <li>invisible blocks: as the map wants them, see {@link #barrier}.</li>
 * </ul>
 */
final class BlastBlocks {
    /** Full blocks that the game does not call occluding. */
    private static final java.util.Set<String> FULL = java.util.Set.of("SLIME_BLOCK", "HONEY_BLOCK", "FARMLAND",
            "DIRT_PATH", "PISTON", "STICKY_PISTON", "GLOWSTONE", "SEA_LANTERN", "REDSTONE_BLOCK", "OBSERVER", "TNT",
            "BEACON", "REDSTONE_LAMP", "SOUL_SAND", "MUD");

    private BlastBlocks() {}

    /** True for blocks whose mask depends on how they are placed. */
    static boolean shaped(String name) {
        return name.endsWith("_SLAB") || name.endsWith("_STAIRS") || name.endsWith("DOOR");
    }

    static int mask(String name, boolean occluding) {
        if (name.equals("LIGHT") || name.equals("STRUCTURE_VOID")) return 0;
        boolean closed = occluding || name.endsWith("GLASS") || name.endsWith("GLASS_PANE") || name.endsWith("_WALL")
                || name.endsWith("ICE") || name.endsWith("SHULKER_BOX") || name.endsWith("COPPER_BULB")
                || FULL.contains(name);
        return closed ? BlastField.CLOSED : 0;
    }

    /** Open, unless the map uses them as walls: then for a blast as well as for bullets. */
    static int barrier(Barriers barriers) { return barriers == Barriers.AIR ? 0 : BlastField.CLOSED; }

    static int mask(BlockData data) {
        return switch (data) {
            case Slab slab -> switch (slab.getType()) {
                case BOTTOM -> BlastField.DOWN;
                case TOP -> BlastField.UP;
                case DOUBLE -> BlastField.CLOSED;
            };
            case Stairs stairs -> half(stairs) | switch (stairs.getShape()) {
                case STRAIGHT -> face(stairs.getFacing());
                case INNER_LEFT -> face(stairs.getFacing()) | face(left(stairs.getFacing()));
                case INNER_RIGHT -> face(stairs.getFacing()) | face(right(stairs.getFacing()));
                case OUTER_LEFT, OUTER_RIGHT -> 0;
            };
            // Open, it leans on the block it hangs from, behind its facing.
            case TrapDoor trap -> trap.isOpen() ? face(trap.getFacing().getOppositeFace()) : half(trap);
            case Door door -> face(!door.isOpen() ? door.getFacing().getOppositeFace()
                    : door.getHinge() == Door.Hinge.RIGHT ? right(door.getFacing()) : left(door.getFacing()));
            default -> 0;
        };
    }

    private static int half(Bisected block) {
        return block.getHalf() == Bisected.Half.BOTTOM ? BlastField.DOWN : BlastField.UP;
    }

    private static int face(BlockFace face) {
        return switch (face) {
            case WEST -> BlastField.WEST;
            case EAST -> BlastField.EAST;
            case NORTH -> BlastField.NORTH;
            case SOUTH -> BlastField.SOUTH;
            default -> 0;
        };
    }

    private static BlockFace right(BlockFace face) {
        return switch (face) {
            case NORTH -> BlockFace.EAST;
            case EAST -> BlockFace.SOUTH;
            case SOUTH -> BlockFace.WEST;
            default -> BlockFace.NORTH;
        };
    }

    private static BlockFace left(BlockFace face) { return right(face).getOppositeFace(); }
}
