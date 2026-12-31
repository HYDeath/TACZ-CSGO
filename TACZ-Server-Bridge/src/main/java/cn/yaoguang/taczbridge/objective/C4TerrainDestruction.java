package cn.yaoguang.taczbridge.objective;

import cn.yaoguang.taczbridge.TaczBridgePlugin;
import cn.yaoguang.taczbridge.protection.ResidenceProtection;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.logging.Level;

/**
 * Terrain destruction of the C4-破坏 item. Folia-safe pipeline:
 *
 * <ol>
 *   <li>every chunk of the blast sphere is snapshotted on the region thread that owns it,</li>
 *   <li>{@link C4TerrainBlast} works out, off the main threads, which blocks the blast
 *       destroys (a round pit plus the hemisphere above it, radius = the C4 blast radius),</li>
 *   <li>the blocks are removed on the owning region threads, nearest first, a few thousand per
 *       tick, so the crater grows like a shockwave and never stalls a region,</li>
 *   <li>finally the blocks next to the crater that need physics (water, sand, torches...) are
 *       re-placed so they flow/fall/pop like after a vanilla explosion.</li>
 * </ol>
 *
 * <p>Any block inside a Residence claim is never touched, whoever owns the claim.
 */
public final class C4TerrainDestruction {
    private static final long MAX_GRID_CELLS = 40_000_000L;

    /**
     * Tunables from {@code c4-destroy} in config.yml. The radius is deliberately not one of them:
     * it always follows {@link C4ExplosionDamage#RADIUS}.
     */
    public record Settings(boolean enabled, int maxRadius, double depthRatio, int blocksPerTick,
                           int settlePerTick, boolean drops, int maxDropItems,
                           boolean requireResidence, Set<String> blockedWorlds) {
        public Settings {
            blockedWorlds = Set.copyOf(blockedWorlds);
        }

        public static Settings from(FileConfiguration config) {
            return new Settings(
                    config.getBoolean("c4-destroy.enabled", true),
                    clamp(config.getInt("c4-destroy.max-radius", 128), 1, 256),
                    depthRatio(config.getDouble("c4-destroy.depth-ratio", C4TerrainBlast.DEFAULT_DEPTH_RATIO)),
                    clamp(config.getInt("c4-destroy.blocks-per-tick", 2000), 50, 50_000),
                    clamp(config.getInt("c4-destroy.settle-per-tick", 300), 10, 5_000),
                    config.getBoolean("c4-destroy.drops.enabled", true),
                    clamp(config.getInt("c4-destroy.drops.max-items", 4096), 0, 65_536),
                    config.getBoolean("c4-destroy.require-residence", true),
                    blockedWorlds(config));
        }

        private static int clamp(int value, int min, int max) {
            return Math.max(min, Math.min(max, value));
        }

        /** {@code [0, 1]}. A missing or broken value falls back to one third of the radius. */
        private static double depthRatio(double configured) {
            if (!Double.isFinite(configured)) return C4TerrainBlast.DEFAULT_DEPTH_RATIO;
            return Math.max(0.0, Math.min(1.0, configured));
        }

        private static Set<String> blockedWorlds(FileConfiguration config) {
            Set<String> worlds = new HashSet<>();
            for (String name : config.getStringList("c4-destroy.blocked-worlds")) {
                if (name != null && !name.isBlank()) worlds.add(name.trim());
            }
            return worlds;
        }
    }

    private final TaczBridgePlugin plugin;
    private final ResidenceProtection residence;
    private final Settings settings;
    private final C4BlastMaterials materials;

    public C4TerrainDestruction(TaczBridgePlugin plugin, ResidenceProtection residence, Settings settings) {
        this.plugin = plugin;
        this.residence = residence;
        this.settings = settings;
        this.materials = C4BlastMaterials.create();
    }

    public boolean requireResidence() {
        return settings.requireResidence();
    }

    /** True when Residence is loaded and its claim lookup can be called. */
    public boolean residenceReady() {
        return residence.isOperational();
    }

    /** Somebody owns the land here, or Residence cannot say. */
    public boolean isClaimed(Location location) {
        return residence.isClaimed(location);
    }

    public Set<String> blockedWorlds() {
        return settings.blockedWorlds();
    }

    /**
     * Starts the crater for a C4-破坏 that just exploded. Must be called on the region thread that
     * owns {@code center}; returns immediately (the crater forms over the following ticks).
     */
    public void detonate(World world, Location center) {
        if (!settings.enabled() || world == null || center == null) return;
        if (C4Variant.worldBlocked(world.getName(), settings.blockedWorlds())) {
            if (plugin.isDebug()) {
                plugin.getLogger().info("[C4-Destroy] skipped crater in blocked world " + world.getName());
            }
            return;
        }
        if (settings.requireResidence() && !residence.isOperational()) {
            plugin.getLogger().warning("[C4-Destroy] skipped crater because Residence is not available");
            return;
        }
        double radius = C4TerrainBlast.destructionRadius(C4ExplosionDamage.RADIUS, settings.maxRadius());
        double depth = C4TerrainBlast.craterDepth(radius, settings.depthRatio());
        if (radius <= 0.0) return;

        // The plant sits on the ground, so this Y is the crater's reference plane.
        double originX = center.getX();
        double groundY = center.getY();
        double originZ = center.getZ();
        int minX = (int) Math.floor(originX - radius);
        int maxX = (int) Math.floor(originX + radius);
        int minZ = (int) Math.floor(originZ - radius);
        int maxZ = (int) Math.floor(originZ + radius);
        int minY = Math.max(world.getMinHeight(), (int) Math.floor(groundY - depth));
        int maxY = Math.min(world.getMaxHeight() - 1, (int) Math.floor(groundY + radius));
        if (maxY < minY) return;
        long cellCount = (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
        if (cellCount > MAX_GRID_CELLS) {
            plugin.getLogger().warning("[C4-Destroy] blast volume " + cellCount
                    + " cells exceeds the safety limit; lower c4-destroy.max-radius");
            return;
        }

        List<int[]> chunks = new ArrayList<>();
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                if (chunkOutsideBlast(cx, cz, originX, originZ, radius)) continue;
                // Never schedule on (and thereby load/generate) a chunk nobody has loaded:
                // it stays unknown, which the blast treats as untouchable.
                if (!world.isChunkLoaded(cx, cz)) continue;
                chunks.add(new int[]{cx, cz});
            }
        }
        if (chunks.isEmpty()) return;

        Blast blast = new Blast(world, minX, minY, minZ, maxX - minX + 1, maxY - minY + 1, maxZ - minZ + 1,
                originX, groundY, originZ, radius, depth, chunks);
        if (plugin.isDebug()) {
            plugin.getLogger().info("[C4-Destroy] crater at " + world.getName() + " "
                    + (int) originX + "," + (int) groundY + "," + (int) originZ
                    + " radius=" + radius + " depth=" + depth + " chunks=" + chunks.size());
        }
        for (int i = 0; i < chunks.size(); i++) {
            int index = i;
            int[] chunk = chunks.get(i);
            plugin.getServer().getRegionScheduler().execute(plugin, world, chunk[0], chunk[1],
                    () -> blast.capture(index));
        }
    }

    static boolean chunkOutsideBlast(int chunkX, int chunkZ, double originX, double originZ, double radius) {
        double dx = Math.max(Math.max(chunkX * 16.0 - originX, originX - (chunkX * 16.0 + 16.0)), 0.0);
        double dz = Math.max(Math.max(chunkZ * 16.0 - originZ, originZ - (chunkZ * 16.0 + 16.0)), 0.0);
        return dx * dx + dz * dz > radius * radius;
    }

    /** Grid cell index -> world block coordinates, shared (read-only) by the region tasks. */
    private record Decoder(int minX, int minY, int minZ, int sizeX, int sizeZ) {
        int x(int cell) {
            return minX + cell % sizeX;
        }

        int z(int cell) {
            return minZ + (cell / sizeX) % sizeZ;
        }

        int y(int cell) {
            return minY + cell / (sizeX * sizeZ);
        }
    }

    private record DropAt(ItemStack stack, Location at) {
    }

    private static final class PendingDrop {
        private final ItemStack prototype;
        private final Location at;
        private int amount;

        private PendingDrop(ItemStack prototype, Location at) {
            this.prototype = prototype;
            this.at = at;
        }
    }

    /** One explosion: its snapshots, then its scheduled destruction. */
    private final class Blast {
        private final World world;
        private final int minX;
        private final int minY;
        private final int minZ;
        private final int sizeX;
        private final int sizeY;
        private final int sizeZ;
        private final double originX;
        private final double groundY;
        private final double originZ;
        private final double radius;
        private final double depth;
        private final int[] chunkX;
        private final int[] chunkZ;
        private final AtomicReferenceArray<ChunkSnapshot> snapshots;
        private final AtomicInteger pending;
        private final AtomicBoolean failed = new AtomicBoolean();
        private final AtomicInteger dropBudget = new AtomicInteger(
                settings.drops() ? settings.maxDropItems() : 0);

        private Blast(World world, int minX, int minY, int minZ, int sizeX, int sizeY, int sizeZ,
                      double originX, double groundY, double originZ, double radius, double depth,
                      List<int[]> chunks) {
            this.world = world;
            this.minX = minX;
            this.minY = minY;
            this.minZ = minZ;
            this.sizeX = sizeX;
            this.sizeY = sizeY;
            this.sizeZ = sizeZ;
            this.originX = originX;
            this.groundY = groundY;
            this.originZ = originZ;
            this.radius = radius;
            this.depth = depth;
            this.chunkX = new int[chunks.size()];
            this.chunkZ = new int[chunks.size()];
            for (int i = 0; i < chunks.size(); i++) {
                chunkX[i] = chunks.get(i)[0];
                chunkZ[i] = chunks.get(i)[1];
            }
            this.snapshots = new AtomicReferenceArray<>(chunks.size());
            this.pending = new AtomicInteger(chunks.size());
        }

        /** Runs on the region thread that owns chunk {@code index}. */
        private void capture(int index) {
            ChunkSnapshot snapshot = null;
            try {
                if (world.isChunkLoaded(chunkX[index], chunkZ[index])) {
                    Chunk chunk = world.getChunkAt(chunkX[index], chunkZ[index], false);
                    if (chunk != null && chunk.isLoaded()) snapshot = chunk.getChunkSnapshot(false, false, false);
                }
            } catch (RuntimeException error) {
                fail("snapshot of chunk " + chunkX[index] + "," + chunkZ[index], error);
            }
            snapshots.set(index, snapshot);
            if (pending.decrementAndGet() == 0) {
                plugin.getServer().getAsyncScheduler().runNow(plugin, task -> plan());
            }
        }

        /** Runs off the main threads: classify, compute the crater, schedule it. */
        private void plan() {
            try {
                C4TerrainBlast.Grid grid = new C4TerrainBlast.Grid(sizeX, sizeY, sizeZ);
                grid.fillImpassable();
                boolean[] settleCandidate = new boolean[grid.size()];
                int maxY = minY + sizeY - 1;
                for (int i = 0; i < chunkX.length; i++) {
                    ChunkSnapshot snapshot = snapshots.get(i);
                    if (snapshot == null) continue;
                    for (int lz = 0; lz < 16; lz++) {
                        int worldZ = chunkZ[i] * 16 + lz;
                        if (worldZ < minZ || worldZ >= minZ + sizeZ) continue;
                        for (int lx = 0; lx < 16; lx++) {
                            int worldX = chunkX[i] * 16 + lx;
                            if (worldX < minX || worldX >= minX + sizeX) continue;
                            for (int y = minY; y <= maxY; y++) {
                                Material material = snapshot.getBlockType(lx, y, lz);
                                int cell = grid.index(worldX - minX, y - minY, worldZ - minZ);
                                grid.setIndex(cell, materials.destructible(material));
                                settleCandidate[cell] = materials.needsSettle(material);
                            }
                        }
                    }
                }
                C4TerrainBlast.Result result = C4TerrainBlast.compute(
                        grid, originX - minX, groundY - minY, originZ - minZ, radius, depth);
                if (result.size() == 0) return;

                List<C4BlastSchedule.Batch> waves = C4BlastSchedule.waves(
                        grid, result.cells(), minX, minZ, settings.blocksPerTick(), 1);
                int lastDelay = waves.get(waves.size() - 1).delayTicks();
                int[] settle = C4BlastSchedule.settleCells(grid, result.cells(), settleCandidate);
                List<C4BlastSchedule.Batch> settleWaves = C4BlastSchedule.waves(
                        grid, settle, minX, minZ, settings.settlePerTick(), lastDelay + 2);
                Decoder decoder = new Decoder(minX, minY, minZ, sizeX, sizeZ);
                if (plugin.isDebug()) {
                    plugin.getLogger().info("[C4-Destroy] " + result.size() + " blocks over " + lastDelay
                            + " ticks, " + settle.length + " to settle");
                }
                var regions = plugin.getServer().getRegionScheduler();
                for (C4BlastSchedule.Batch batch : waves) {
                    regions.runDelayed(plugin, world, batch.chunkX(), batch.chunkZ(),
                            task -> destroy(batch, decoder), batch.delayTicks());
                }
                for (C4BlastSchedule.Batch batch : settleWaves) {
                    regions.runDelayed(plugin, world, batch.chunkX(), batch.chunkZ(),
                            task -> settle(batch, decoder), batch.delayTicks());
                }
            } catch (Throwable error) {
                fail("planning", error);
            }
        }

        /** Runs on the region thread that owns the batch's chunk. */
        private void destroy(C4BlastSchedule.Batch batch, Decoder decoder) {
            try {
                if (!world.isChunkLoaded(batch.chunkX(), batch.chunkZ())) return;
                Location probe = new Location(world, 0, 0, 0);
                Map<Material, PendingDrop> plain = new EnumMap<>(Material.class);
                List<DropAt> special = new ArrayList<>();
                for (int cell : batch.cells()) {
                    int x = decoder.x(cell);
                    int y = decoder.y(cell);
                    int z = decoder.z(cell);
                    Block block = world.getBlockAt(x, y, z);
                    Material type = block.getType();
                    // The world may have changed since the snapshot: re-check what is really there.
                    if (!materials.destructible(type)) continue;
                    // Block centre, so a claim that contains this block is seen even on its edge.
                    probe.set(x + 0.5, y + 0.5, z + 0.5);
                    if (residence.isClaimed(probe) || plugin.getCombatGate().belongsToMap(block)) continue;
                    if (dropBudget.get() > 0) collectDrops(block, type, plain, special);
                    block.setType(Material.AIR, false);
                }
                spawnDrops(plain, special);
            } catch (RuntimeException error) {
                fail("destroying a batch", error);
            }
        }

        /** Re-places surviving blocks beside the crater with physics on. Never touches claims. */
        private void settle(C4BlastSchedule.Batch batch, Decoder decoder) {
            try {
                if (!world.isChunkLoaded(batch.chunkX(), batch.chunkZ())) return;
                Location probe = new Location(world, 0, 0, 0);
                for (int cell : batch.cells()) {
                    int x = decoder.x(cell);
                    int y = decoder.y(cell);
                    int z = decoder.z(cell);
                    Block block = world.getBlockAt(x, y, z);
                    if (!materials.needsSettle(block.getType())) continue;
                    probe.set(x + 0.5, y + 0.5, z + 0.5);
                    if (residence.isClaimed(probe) || plugin.getCombatGate().belongsToMap(block)) continue;
                    BlockState state = block.getState();
                    block.setType(Material.AIR, false);
                    state.update(true, true);
                }
            } catch (RuntimeException error) {
                fail("settling a batch", error);
            }
        }

        private void collectDrops(Block block, Material type, Map<Material, PendingDrop> plain,
                                  List<DropAt> special) {
            Location at = block.getLocation().add(0.5, 0.5, 0.5);
            Collection<ItemStack> drops = block.getDrops();
            for (ItemStack stack : drops) addDrop(stack, at, plain, special);
            if (materials.isContainer(type) && block.getState() instanceof Container container) {
                for (ItemStack item : container.getSnapshotInventory().getContents()) {
                    if (item != null && !item.getType().isAir()) addDrop(item, at, plain, special);
                }
            }
        }

        private void addDrop(ItemStack stack, Location at, Map<Material, PendingDrop> plain,
                             List<DropAt> special) {
            if (stack == null || stack.getType().isAir() || stack.getAmount() <= 0) return;
            if (dropBudget.get() <= 0) return;
            dropBudget.addAndGet(-stack.getAmount());
            if (stack.hasItemMeta()) {
                special.add(new DropAt(stack.clone(), at));
                return;
            }
            PendingDrop drop = plain.computeIfAbsent(stack.getType(), type -> new PendingDrop(stack.clone(), at));
            drop.amount += stack.getAmount();
        }

        private void spawnDrops(Map<Material, PendingDrop> plain, List<DropAt> special) {
            for (PendingDrop drop : plain.values()) {
                int max = Math.max(1, drop.prototype.getMaxStackSize());
                int left = drop.amount;
                while (left > 0) {
                    int count = Math.min(max, left);
                    ItemStack stack = drop.prototype.clone();
                    stack.setAmount(count);
                    world.dropItemNaturally(drop.at, stack);
                    left -= count;
                }
            }
            for (DropAt drop : special) world.dropItemNaturally(drop.at(), drop.stack());
        }

        private void fail(String stage, Throwable error) {
            if (failed.compareAndSet(false, true)) {
                plugin.getLogger().log(Level.WARNING, "[C4-Destroy] failed while " + stage, error);
            }
        }
    }
}
