package cn.yaoguang.taczbridge.radar;

import cn.yaoguang.csgoarena.service.RadarSource;
import org.bukkit.Bukkit;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.Openable;
import org.bukkit.plugin.Plugin;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * The ground and the plan of one map, read from its blocks once and kept in a file.
 *
 * @param packed the message with the plan that the clients get: protocol 1, the version, and the plan deflated
 */
public record RadarScan(RadarGround ground, RadarPlan plan, int version, byte[] packed) {
    private static final int FILE = 2;
    private static final int PROTOCOL = 1;
    /** Chunks that are read at the same time; each is copied in a tick of its own. */
    private static final int AT_ONCE = 4;
    /** A message to a client may not be longer. */
    private static final int MOST_PACKED = 1_000_000;

    private static RadarScan of(RadarGround ground, RadarPlan plan) {
        byte[] encoded = plan.encode();
        int version = RadarPlan.version(encoded);
        return new RadarScan(ground, plan, version, pack(version, encoded));
    }

    static byte[] pack(int version, byte[] content) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bytes.write(PROTOCOL);
        for (int shift = 24; shift >= 0; shift -= 8) bytes.write(version >>> shift);
        try (DeflaterOutputStream out = new DeflaterOutputStream(bytes, new Deflater(Deflater.BEST_COMPRESSION))) {
            out.write(content);
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
        return bytes.toByteArray();
    }

    public boolean sendable() { return problem() == null; }

    // ── From the blocks ──

    /** @param problem why there is no picture, for the admin, or null */
    public record Result(RadarScan scan, String problem, boolean again) {
        static Result no(String problem) { return new Result(null, problem, false); }
    }

    /** One reading of a map. */
    private static final class Reading {
        final Plugin plugin;
        final World world;
        final RadarSource.Field field;
        final RadarGround ground;
        final Consumer<Result> done;
        final ConcurrentLinkedQueue<int[]> chunks = new ConcurrentLinkedQueue<>();
        final AtomicInteger left;
        final AtomicInteger unread = new AtomicInteger();
        volatile boolean tooHigh;

        Reading(Plugin plugin, World world, RadarSource.Field field, RadarGround ground, Consumer<Result> done) {
            this.plugin = plugin;
            this.world = world;
            this.field = field;
            this.ground = ground;
            this.done = done;
            for (int cx = ground.x >> 4; cx <= ground.x + ground.wide - 1 >> 4; cx++) {
                for (int cz = ground.z >> 4; cz <= ground.z + ground.deep - 1 >> 4; cz++) chunks.add(new int[]{cx, cz});
            }
            left = new AtomicInteger(chunks.size());
        }

        void next() {
            int[] chunk = chunks.poll();
            if (chunk == null) return;
            if (tooHigh) {
                ready(null);
                return;
            }
            // Not generated means there is nothing: such a chunk stays empty.
            world.getChunkAtAsync(chunk[0], chunk[1], false).whenComplete((loaded, error) -> {
                if (loaded == null) {
                    if (error != null) failed(error);
                    ready(null);
                    return;
                }
                Runnable copy = () -> {
                    ChunkSnapshot blocks = null;
                    try {
                        blocks = loaded.getChunkSnapshot(false, false, false);
                    } catch (RuntimeException broken) {
                        failed(broken);
                    }
                    ready(blocks);
                };
                if (Bukkit.isOwnedByCurrentRegion(world, chunk[0], chunk[1])) copy.run();
                else Bukkit.getRegionScheduler().execute(plugin, world, chunk[0], chunk[1], copy);
            });
        }

        private void failed(Throwable error) {
            if (unread.getAndIncrement() == 0) plugin.getLogger().warning("[Radar] A chunk of " + field.mapId() + " could not be read: " + error);
        }

        private void ready(ChunkSnapshot copy) {
            if (!plugin.isEnabled()) return;
            Bukkit.getAsyncScheduler().runNow(plugin, task -> {
                try {
                    if (copy != null) add(ground, copy, world.getMinHeight(), field.doors());
                } catch (RuntimeException broken) {
                    failed(broken);
                }
                synchronized (ground) {
                    tooHigh |= tooMany(ground);
                }
                if (left.decrementAndGet() == 0) done.accept(finish());
                else next();
            });
        }

        private Result finish() {
            if (tooHigh) return Result.no("范围太大：去掉上下没有方块的部分以后还超过 1 亿格（" + ground.wide + " × " + ground.deep + "，高度 "
                    + ground.lowest() + " 到 " + ground.highest() + "）。请把地图范围改小。");
            if (unread.get() > 0) return new Result(null, "有 " + unread.get() + " 个区块读不出来，过一会儿会自己再读一次。", true);
            try {
                List<double[]> spawns = new ArrayList<>();
                for (RadarSource.Spot spot : field.spawns()) spawns.add(new double[]{spot.x(), spot.y(), spot.z()});
                List<RadarPlan.Site> sites = new ArrayList<>();
                for (RadarSource.Site site : field.sites()) sites.add(new RadarPlan.Site(site.name(), (float) site.x(), (float) site.y(), (float) site.z(), (float) site.radius()));
                RadarScan scan = of(ground, RadarPlan.of(ground, spawns, sites));
                return new Result(scan, scan.problem(), false);
            } catch (RuntimeException error) {
                plugin.getLogger().warning("[Radar] No picture of " + field.mapId() + ": " + error);
                return Result.no("画图时出错，详细内容在控制台里。");
            }
        }
    }

    static boolean tooMany(RadarGround ground) { return (long) ground.used() * ground.wide * ground.deep > RadarGround.MOST_BLOCKS; }

    /** Why the clients get no picture of it, or null. Who sees whom is known all the same. */
    public String problem() {
        if (plan.layers.isEmpty()) return "从出生点出发找不到能走的地面。请检查出生点是不是在地图范围里面。";
        if (packed.length > MOST_PACKED) return "图太大（" + packed.length + " 字节），发不到客户端。请把地图范围改小。";
        return null;
    }

    /** Any thread. {@code done} gets what came out of it, on whatever thread. */
    public static void read(Plugin plugin, World world, RadarSource.Field field, Consumer<Result> done) {
        int[] from = field.from().clone();
        int[] to = field.to().clone();
        // A corner is saved as the place on top of the block that was clicked: the floor itself lies one below.
        from[1] = Math.max(from[1] - 1, world.getMinHeight());
        to[1] = Math.min(to[1], world.getMaxHeight() - 1);
        for (int i = 0; i < 3; i++) {
            if (to[i] >= from[i]) continue;
            done.accept(Result.no("地图范围不对：里面一格方块也没有。请重新设置两个边界点。"));
            return;
        }
        long wide = to[0] - (long) from[0] + 1;
        long deep = to[2] - (long) from[2] + 1;
        if (wide > RadarGround.MOST_SIDE || deep > RadarGround.MOST_SIDE || wide * deep > RadarGround.MOST_COLUMNS) {
            done.accept(Result.no("范围太大：" + wide + " × " + deep + " 格，一边最多 " + RadarGround.MOST_SIDE + " 格，面积最多 " + RadarGround.MOST_COLUMNS / 10_000
                    + " 万格。请把地图范围改小。"));
            return;
        }
        Reading reading = new Reading(plugin, world, field, new RadarGround(from[0], from[1], from[2], (int) wide, to[1] - from[1] + 1, (int) deep), done);
        for (int i = 0; i < AT_ONCE; i++) reading.next();
    }

    private static void add(RadarGround ground, ChunkSnapshot copy, int bottom, boolean doors) {
        int baseX = copy.getX() << 4;
        int baseZ = copy.getZ() << 4;
        int[] kinds = new int[256];
        for (int y = ground.y; y < ground.y + ground.high; y++) {
            if (copy.isSectionEmpty((y - bottom) >> 4)) continue;
            for (int i = 0; i < 256; i++) {
                int x = baseX + (i & 15);
                int z = baseZ + (i >> 4);
                if (!ground.inside(x, y, z)) {
                    kinds[i] = 0;
                    continue;
                }
                Material material = copy.getBlockType(i & 15, y, i >> 4);
                kinds[i] = Kinds.of(material);
                if (!isDoor(material.name()) || doors && !material.name().startsWith("IRON_")) continue;
                // Nobody can open it: closed it is a wall, or a floor when it lies.
                if (copy.getBlockData(i & 15, y, i >> 4) instanceof Openable door && !door.isOpen()) kinds[i] |= RadarGround.SOLID;
            }
            synchronized (ground) {
                for (int i = 0; i < 256; i++) if (kinds[i] != 0) ground.set(baseX + (i & 15), y, baseZ + (i >> 4), kinds[i]);
            }
        }
    }

    /** What each material is, asked once. */
    private static final class Kinds {
        private static final byte[] KNOWN = new byte[Material.values().length];

        static int of(Material material) {
            int at = material.ordinal();
            if (KNOWN[at] == 0) KNOWN[at] = (byte) (1 + (material.isAir() ? 0 : kind(material.name(), material.isSolid(), material.isOccluding())));
            return KNOWN[at] - 1;
        }
    }

    static boolean isDoor(String name) { return name.endsWith("_DOOR") || name.endsWith("FENCE_GATE") || name.endsWith("TRAPDOOR"); }

    /**
     * More hides somebody here than in PlayerLos, which must not make an enemy vanish whom one sees over a stair: a dot
     * that comes a little late is no harm, one through a closed door is.
     */
    static int kind(String name, boolean solid, boolean occluding) {
        // Nobody goes through an invisible block, but everybody looks through it.
        if (name.equals("BARRIER")) return RadarGround.SOLID;
        int kind = 0;
        boolean open = name.contains("SIGN") || name.contains("BANNER") || name.endsWith("PRESSURE_PLATE") || isDoor(name);
        if (solid && !open) kind |= RadarGround.SOLID;
        boolean hides = name.endsWith("_STAIRS") || name.endsWith("_SLAB") || name.endsWith("_DOOR") || name.endsWith("TRAPDOOR") || name.endsWith("_WALL")
                || name.endsWith("CHEST") || name.endsWith("PISTON") || name.equals("DIRT_PATH") || name.equals("FARMLAND");
        if (hides || occluding && !name.contains("GLASS") && !name.contains("LEAVES")) kind |= RadarGround.DARK;
        if (name.equals("LADDER") || name.equals("VINE") || name.equals("WATER") || name.equals("SCAFFOLDING") || name.startsWith("TWISTING_VINES")
                || name.startsWith("WEEPING_VINES")) kind |= RadarGround.CLIMB;
        return kind;
    }

    // ── In a file ──

    /** The scan belongs to the area, the spawns and the sites it was made for. */
    public static String about(RadarSource.Field field) {
        StringBuilder text = new StringBuilder(field.world()).append(java.util.Arrays.toString(field.from())).append(java.util.Arrays.toString(field.to()));
        for (RadarSource.Spot spot : field.spawns()) text.append(spot);
        for (RadarSource.Site site : field.sites()) text.append(site);
        if (field.doors()) text.append(" doors");
        return text.toString();
    }

    public void save(Path file, RadarSource.Field field) throws IOException {
        Files.createDirectories(file.getParent());
        Path fresh = file.resolveSibling(file.getFileName() + "." + Integer.toHexString(version) + ".new");
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(fresh)))) {
            out.writeInt(FILE);
            out.writeUTF(about(field));
            ground.write(out);
            byte[] encoded = plan.encode();
            out.writeInt(encoded.length);
            out.write(encoded);
        }
        Files.move(fresh, file, StandardCopyOption.REPLACE_EXISTING);
    }

    /** @return null when there is none for exactly this map */
    public static RadarScan load(Path file, RadarSource.Field field) {
        if (!Files.isRegularFile(file)) return null;
        try (DataInputStream in = new DataInputStream(new GZIPInputStream(Files.newInputStream(file)))) {
            if (in.readInt() != FILE || !in.readUTF().equals(about(field))) return null;
            RadarGround ground = RadarGround.read(in);
            return of(ground, RadarPlan.decode(in.readNBytes(in.readInt())));
        } catch (IOException | RuntimeException broken) {
            return null;
        }
    }
}
