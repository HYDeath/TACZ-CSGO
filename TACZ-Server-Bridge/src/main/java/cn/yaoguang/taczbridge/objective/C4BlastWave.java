package cn.yaoguang.taczbridge.objective;

import cn.yaoguang.taczbridge.ballistics.Barriers;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Works out the {@link BlastField} of a match bomb while it still ticks. The blocks are copied
 * by the regions that own them, the spreading runs off the game threads. Doors count the way
 * they stood when the copy was made, {@link #LEAD_MILLIS} before the explosion.
 */
public final class C4BlastWave {
    public static final long LEAD_MILLIS = 3_000L;
    private static final int HALF_HEIGHT = 48;
    private static final int MAX_VISITED = 2_600_000;
    private static final int SHAPED = -1;
    private static final Map<Material, Integer> MASKS = new ConcurrentHashMap<>();

    private C4BlastWave() {}

    /**
     * @param reach    longest path that still hurts, in blocks
     * @param barriers what invisible blocks are in this match
     */
    public static CompletableFuture<BlastField> prepare(Plugin plugin, World world, Location center, double reach, Barriers barriers) {
        double x = center.getX();
        // The bomb lies on the ground: just above it, or it would start inside the floor.
        double y = center.getY() + 0.1;
        double z = center.getZ();
        Map<Long, ChunkSnapshot> chunks = new ConcurrentHashMap<>();
        List<CompletableFuture<Void>> copies = new ArrayList<>();
        for (int cx = chunk(x - reach); cx <= chunk(x + reach); cx++) {
            for (int cz = chunk(z - reach); cz <= chunk(z + reach); cz++) {
                // Never load a chunk for this: nobody stands in it, and it stays closed.
                if (C4TerrainDestruction.chunkOutsideBlast(cx, cz, x, z, reach) || !world.isChunkLoaded(cx, cz)) continue;
                int chunkX = cx;
                int chunkZ = cz;
                CompletableFuture<Void> copy = new CompletableFuture<>();
                copies.add(copy);
                plugin.getServer().getRegionScheduler().execute(plugin, world, cx, cz, () -> {
                    try {
                        if (world.isChunkLoaded(chunkX, chunkZ)) {
                            chunks.put(C4BlastSchedule.chunkKey(chunkX, chunkZ),
                                    world.getChunkAt(chunkX, chunkZ).getChunkSnapshot(false, false, false));
                        }
                        copy.complete(null);
                    } catch (RuntimeException failed) {
                        copy.completeExceptionally(failed);
                    }
                });
            }
        }
        int bottom = world.getMinHeight();
        int top = world.getMaxHeight();
        CompletableFuture<BlastField> field = new CompletableFuture<>();
        CompletableFuture.allOf(copies.toArray(CompletableFuture[]::new)).whenComplete((done, failed) -> {
            if (failed != null) {
                field.completeExceptionally(failed);
                return;
            }
            plugin.getServer().getAsyncScheduler().runNow(plugin, task -> {
                try {
                    field.complete(BlastField.spread(x, y, z, reach, HALF_HEIGHT, MAX_VISITED,
                            (bx, by, bz) -> by >= top ? 0 : by < bottom ? BlastField.CLOSED
                                    : mask(chunks.get(C4BlastSchedule.chunkKey(bx >> 4, bz >> 4)), bx & 15, by, bz & 15, barriers)));
                } catch (RuntimeException | Error broken) {
                    field.completeExceptionally(broken);
                }
            });
        });
        return field;
    }

    private static int mask(ChunkSnapshot chunk, int x, int y, int z, Barriers barriers) {
        if (chunk == null) return BlastField.CLOSED;
        Material material = chunk.getBlockType(x, y, z);
        if (material == Material.BARRIER) return BlastBlocks.barrier(barriers);
        int mask = MASKS.computeIfAbsent(material, type -> type.isAir() ? 0
                : BlastBlocks.shaped(type.name()) ? SHAPED : BlastBlocks.mask(type.name(), type.isOccluding()));
        return mask == SHAPED ? BlastBlocks.mask(chunk.getBlockData(x, y, z)) : mask;
    }

    private static int chunk(double block) { return (int) Math.floor(block) >> 4; }
}
