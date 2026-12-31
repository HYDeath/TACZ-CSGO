package cn.yaoguang.csgoarena.service;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Openable;
import org.bukkit.block.data.type.Door;
import org.bukkit.block.data.type.Gate;
import org.bukkit.block.data.type.TrapDoor;
import org.bukkit.plugin.Plugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Doors that somebody has moved in a match, on maps where that is allowed. Every round begins with all of them as
 * they were built. They are kept in a file as well: a server that stops in the middle of a round puts them back
 * when it starts again.
 */
public final class MapDoors {
    /** The block, of a door the lower one. */
    record Place(String world, int x, int y, int z) {
        String line(boolean open) { return x + " " + y + " " + z + " " + open + " " + world; }
    }

    private record Moved(UUID room, boolean built) {}

    private final Plugin plugin;
    private final Path file;
    private final Map<Place, Moved> moved = new ConcurrentHashMap<>();

    public MapDoors(Plugin plugin, Path file) {
        this.plugin = plugin;
        this.file = file;
    }

    /** Whether a hand moves it: not one of iron. */
    public static boolean moves(BlockData data) {
        return (data instanceof Door || data instanceof TrapDoor || data instanceof Gate) && !data.getMaterial().name().startsWith("IRON_");
    }

    /** Somebody of this room is about to move it. On the thread of the block. */
    public void moving(UUID room, Block block) {
        if (!(block.getBlockData() instanceof Openable door)) return;
        Block low = door instanceof Door two && two.getHalf() == Bisected.Half.TOP ? block.getRelative(BlockFace.DOWN) : block;
        Place place = new Place(low.getWorld().getName(), low.getX(), low.getY(), low.getZ());
        if (moved.putIfAbsent(place, new Moved(room, door.isOpen())) == null) save();
    }

    /** Puts the doors of this room back, each on the thread of its place. */
    public void restore(UUID room) {
        moved.forEach((place, was) -> {
            if (was.room().equals(room)) restore(place, was);
        });
    }

    private void restore(Place place, Moved was) {
        World world = plugin.getServer().getWorld(place.world());
        // A server that stops cannot do it any more; the file is for that.
        if (world == null || !plugin.isEnabled()) return;
        plugin.getServer().getRegionScheduler().execute(plugin, world, place.x() >> 4, place.z() >> 4, () -> {
            Block low = world.getBlockAt(place.x(), place.y(), place.z());
            put(low, was.built());
            if (low.getBlockData() instanceof Door) put(low.getRelative(BlockFace.UP), was.built());
            if (moved.remove(place, was)) save();
        });
    }

    /** Without telling the blocks around it: sand beside a door stays where it is. */
    private static void put(Block block, boolean open) {
        if (!(block.getBlockData() instanceof Openable door) || door.isOpen() == open || block.getType() == Material.BARREL) return;
        door.setOpen(open);
        block.setBlockData(door, false);
    }

    // ── For a server that stopped in between ──

    public void start() {
        List<String> lines;
        try {
            if (!Files.isRegularFile(file)) return;
            lines = Files.readAllLines(file);
        } catch (IOException error) {
            plugin.getLogger().warning("[Arena] " + file + " could not be read: " + error.getMessage());
            return;
        }
        UUID nobody = new UUID(0L, 0L);
        for (String line : lines) {
            String[] part = line.split(" ", 5);
            if (part.length < 5) continue;
            try {
                moved.putIfAbsent(new Place(part[4], Integer.parseInt(part[0]), Integer.parseInt(part[1]), Integer.parseInt(part[2])), new Moved(nobody, Boolean.parseBoolean(part[3])));
            } catch (NumberFormatException broken) {
                // Somebody has written into the file.
            }
        }
        restore(nobody);
    }

    private synchronized void save() {
        List<String> lines = new ArrayList<>();
        moved.forEach((place, was) -> lines.add(place.line(was.built())));
        try {
            if (lines.isEmpty()) {
                Files.deleteIfExists(file);
                return;
            }
            Files.createDirectories(file.getParent());
            Files.write(file, lines);
        } catch (IOException error) {
            plugin.getLogger().warning("[Arena] " + file + " could not be written: " + error.getMessage());
        }
    }
}
