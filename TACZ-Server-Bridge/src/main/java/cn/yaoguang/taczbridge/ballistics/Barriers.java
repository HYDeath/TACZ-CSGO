package cn.yaoguang.taczbridge.ballistics;

import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

/** What an invisible block (BARRIER) is for everything but the feet of a player. */
public enum Barriers {
    /** Outside of a match: a block like any other; the workbench is made of them. */
    BLOCK,
    /** On a map that uses them as walls: light goes through, nothing else does. */
    WINDOW,
    /** In a match: nothing at all, as the player clip of CS2. */
    AIR;

    /** Whether bullets, blades, grenades and blasts go through a block of this kind as if it were not there. */
    public boolean skips(Material material) { return this == AIR && material == Material.BARRIER; }

    /** The same for what somebody sees, such as the light of a flashbang. */
    public Barriers forSight() { return this == WINDOW ? AIR : this; }

    /** The first block with a shape on the way of something that flies. */
    public RayTraceResult trace(World world, Location from, Vector direction, double range) {
        return this != AIR ? world.rayTraceBlocks(from, direction, range, FluidCollisionMode.NEVER, true)
                : world.rayTraceBlocks(from, direction, range, FluidCollisionMode.NEVER, true, block -> block.getType() != Material.BARRIER);
    }

    /** What lies below: also a barrier, unless the place itself is inside of one. */
    public RayTraceResult floor(World world, Location from, double depth) {
        Vector down = new Vector(0, -1, 0);
        return !skips(from.getBlock().getType()) ? world.rayTraceBlocks(from, down, depth, FluidCollisionMode.ALWAYS, true)
                : world.rayTraceBlocks(from, down, depth, FluidCollisionMode.ALWAYS, true, block -> block.getType() != Material.BARRIER);
    }
}
