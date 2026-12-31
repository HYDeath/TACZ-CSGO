package cn.sh1rocu.tacz.client;

import com.tacz.guns.client.bridge.SmokeVisualStore;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.UUID;

/** 烟雾弹的固定场景（26.1.2 和 26.3 相同）：空地、门口、走廊、里面、两种颜色、夜里、长到一半、快散完、被炸开。每一刻都停在同一个时间。 */
final class TaczDevSmokeShots {
    /** The server's numbers (SmokeCells there): the ring and how thick it is; and how many cells it fills in the open. */
    private static final double RING = 1.55;
    private static final double LIFT = 1.73;
    private static final int MOST = 146;
    private static final int WHOLE = 360;

    /** @param blast how many ticks ago it was driven apart, -1 if not; 100 more: how many ticks ago three bullets went through it */
    private record Cloud(int side, double x, double z, int age, int blast) {}

    private static Vec3 stage;
    private static List<Cloud> clouds = List.of();
    private static final Map<Cloud, int[]> CELLS = new HashMap<>();

    private TaczDevSmokeShots() {}

    static void add(List<TaczDevUiShots.Shot> all, String only) {
        String[] times = {"day", "night"};
        for (String time : times) {
            scene(all, only, "cloud" + time, "open", time, 0, 1.62, -9, 0, 0, new Cloud(0, 0, 0, 100, -1));
            scene(all, only, "clouddoor" + time, "door", time, 0, 1.62, -8, 0, 0, new Cloud(1, 0, 0, 100, -1));
        }
        scene(all, only, "cloudsides", "open", "day", 0, 2.5, -15, 0, 4, new Cloud(1, -5, 0, 100, -1), new Cloud(2, 5, 0, 100, -1));
        scene(all, only, "clouddoorback", "door", "day", 0, 1.62, 8, 180, 0, new Cloud(1, 0, 0, 100, -1));
        scene(all, only, "cloudcorridor", "corridor", "day", 0.5, 1.62, -12, 0, 0, new Cloud(2, 0, 0, 100, -1));
        scene(all, only, "cloudin", "open", "day", 0, 1.62, 0, 0, 0, new Cloud(2, 0, 0, 100, -1));
        scene(all, only, "cloudint", "open", "day", 0, 1.62, 0, 0, 0, new Cloud(1, 0, 0, 100, -1));
        scene(all, only, "cloudinnight", "open", "night", 0, 1.62, 0, 0, 0, new Cloud(0, 0, 0, 100, -1));
        scene(all, only, "cloudrim", "open", "day", 0, 1.62, -3.4, 0, 0, new Cloud(0, 0, 0, 100, -1));
        scene(all, only, "cloudnear", "open", "day", 0, 1.62, -4.4, 0, 0, new Cloud(0, 0, 0, 100, -1));
        scene(all, only, "cloudabove", "open", "day", 0, 7, -6, 0, 45, new Cloud(0, 0, 0, 100, -1));
        scene(all, only, "cloudfar", "open", "day", 0, 1.62, -15.5, 0, 0, new Cloud(0, 0, 8, 100, -1));
        scene(all, only, "cloudtwo", "open", "day", 0, 1.62, -11, 0, 0, new Cloud(1, -2.5, 0, 100, -1), new Cloud(2, 2.5, 2, 100, -1));
        for (int age : new int[]{2, 5, 9, 14, 340, 350, 358}) scene(all, only, "cloudage" + age, "open", "day", 0, 1.62, -9, 0, 0, new Cloud(0, 0, 0, age, -1));
        for (int shot : new int[]{101, 104, 108}) scene(all, only, "cloudshot" + (shot - 100), "open", "day", 0, 1.62, -7, 0, 0, new Cloud(1, 0, 0, 100, shot));
        // The lower quality of effects may not show more of what is behind.
        scene(all, only, "cloudlow", "open", "day", 0, 1.62, -9, 0, 0, new Cloud(1, 0, 0, 100, -1));
        scene(all, only, "cloudlownight", "open", "night", 0, 1.62, -9, 0, 0, new Cloud(2, 0, 0, 100, -1));
        scene(all, only, "cloudlownear", "open", "day", 0, 1.62, -4.4, 0, 0, new Cloud(0, 0, 0, 100, -1));
        scene(all, only, "cloudlowfar", "open", "day", 0, 1.62, -15.5, 0, 0, new Cloud(0, 0, 0, 100, -1));
        // Whatever is switched off, seen from the same place and from inside; "free" is the place without a smoke.
        for (String look : new String[]{"all", "decreased", "minimal", "nothing", "fabulous"}) {
            scene(all, only, "cloudlook" + look, "open", "day", 0, 1.62, -9, 0, 0, new Cloud(0, 0, 0, 100, -1));
            scene(all, only, "cloudlook" + look + "in", "open", "day", 0, 1.62, 0, 0, 0, new Cloud(0, 0, 0, 100, -1));
        }
        scene(all, only, "cloudlookfree", "open", "day", 0, 1.62, -9, 0, 0);
        for (int blast : new int[]{1, 3, 5, 32, 40}) scene(all, only, "cloudblast" + blast, "open", "day", 0, 1.62, -9, 0, 0, new Cloud(0, 0, 0, 100, blast));
    }

    private static void scene(List<TaczDevUiShots.Shot> all, String only, String name, String room, String time, double x, double y, double z, float yaw, float pitch, Cloud... shown) {
        TaczDevUiShots.scene(all, only, name, client -> {
            com.tacz.guns.config.client.RenderConfig.CS2_EFFECTS_HIGH.set(!name.contains("low") && !name.contains("nothing"));
            look(client, name);
            stage(client, room, time, x, y, z, yaw, pitch);
            CELLS.clear();
            clouds = List.of(shown);
        }, 50);
    }

    private static boolean changed;

    private static void look(Minecraft client, String name) {
        boolean asked = name.startsWith("cloudlook");
        if (!asked && !changed) return;
        changed = asked;
        var options = client.options;
        options.applyGraphicsPreset(name.contains("nothing") ? net.minecraft.client.GraphicsPreset.FAST : name.contains("fabulous") ? net.minecraft.client.GraphicsPreset.FABULOUS : net.minecraft.client.GraphicsPreset.FANCY);
        options.renderDistance().set(name.contains("nothing") ? 2 : 8);
        options.particles().set(name.contains("minimal") || name.contains("nothing") ? net.minecraft.server.level.ParticleStatus.MINIMAL
                : name.contains("decreased") ? net.minecraft.server.level.ParticleStatus.DECREASED : net.minecraft.server.level.ParticleStatus.ALL);
        com.tacz.guns.GunMod.LOGGER.info("LOOK {}: particles {}, graphics {}, sees {}", name, options.particles().get(), options.graphicsPreset().get(), options.renderDistance().get());
    }

    static Vec3 at() { return stage; }

    /** One smoke beside something else. */
    static void smoke(double x, double z, int age) {
        CELLS.clear();
        clouds = List.of(new Cloud(1, x, z, age, -1));
    }

    /** Two of them, one behind the other. */
    static void smokes(double z, double farZ, int age) {
        CELLS.clear();
        clouds = List.of(new Cloud(1, 0, z, age, -1), new Cloud(2, 0, farZ, age, -1));
    }

    /** Whether a flame could stand there. */
    static boolean free(Level level, double x, double z) { return level.getBlockState(BlockPos.containing(stage.x + x, stage.y + 0.1, stage.z + z)).isAir(); }

    static void stage(Minecraft client, String room, String time, double x, double y, double z, float yaw, float pitch) {
        client.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF);
        TaczDevUiShots.hideHud(client);
        if (stage == null) stage = Vec3.atBottomCenterOf(client.player.blockPosition().atY(Math.min(250, client.player.blockPosition().getY() + 60)));
        build(client.level, room);
        command(client, "time set " + (time.equals("day") ? "noon" : "midnight"));
        command(client, "weather clear");
        client.player.setDeltaMovement(Vec3.ZERO);
        client.player.getAbilities().flying = true;
        client.player.snapTo(stage.x + x, stage.y + y - client.player.getEyeHeight(), stage.z + z, yaw, pitch);
    }

    /** Every tick again, so that the age stands still. */
    static void keep(Minecraft client, String shot) {
        if (stage == null) return;
        if (!shot.startsWith("cloud") && !shot.startsWith("blazesmoke")) {
            if (!clouds.isEmpty()) SmokeVisualStore.clear();
            clouds = List.of();
            return;
        }
        client.player.setDeltaMovement(Vec3.ZERO);
        SmokeVisualStore.clear();
        for (int i = 0; i < clouds.size(); i++) {
            Cloud cloud = clouds.get(i);
            boolean bullets = cloud.blast > 100;
            show(client.level, new UUID(7L, i), cloud.side, stage.add(cloud.x, 0.05, cloud.z), cloud.age, WHOLE, bullets ? -1 : cloud.blast, CELLS.computeIfAbsent(cloud, key -> flood(client.level, stage.add(cloud.x, 0.05, cloud.z))));
            if (!bullets) continue;
            for (int k = 0; k < 3; k++) SmokeVisualStore.shot(stage.x + 9, stage.y + 1.3 + 0.3 * k, stage.z - 0.6 * k, stage.x - 9, stage.y + 1.2 + 0.4 * k, stage.z - 0.6 * k);
            for (int past = 100; past < cloud.blast; past++) SmokeVisualStore.tick(client);
        }
    }

    /** A smoke as the server would have it, for other checks as well. */
    static void show(Level level, UUID id, int side, Vec3 at, int age, int duration, int blast, int[] cells) {
        SmokeVisualStore.cells(id, side, age, duration, at.x, at.y + LIFT, at.z, cells, blast < 0 ? -1 : age - blast, age - blast + 30, new double[]{at.x - 0.8, at.y + 0.3, at.z - 0.6});
    }

    private static void command(Minecraft client, String command) {
        var server = client.getSingleplayerServer();
        if (server != null) server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command));
    }

    /** Only on this side: the server knows nothing of it. */
    private static void build(Level level, String room) {
        BlockPos middle = BlockPos.containing(stage);
        for (int x = -16; x <= 16; x++) {
            for (int z = -16; z <= 16; z++) {
                set(level, middle.offset(x, -1, z), (x + z & 1) == 0 ? Blocks.SMOOTH_STONE : Blocks.POLISHED_ANDESITE);
                for (int y = 0; y < 6; y++) {
                    boolean wall = room.equals("door") ? z == -2 && Math.abs(x) <= 6 && y < 5 && !(x == 0 && y < 2)
                            : room.equals("corridor") && Math.abs(z) <= 13 && (y == 3 && x >= -1 && x <= 2 || y < 3 && (x == -1 || x == 2));
                    // Nothing of these two may be seen through a smoke.
                    boolean target = y < 2 && z == 6 && x == 0;
                    set(level, middle.offset(x, y, z), wall ? Blocks.STONE_BRICKS : target ? net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("magenta_concrete")) : Blocks.AIR);
                }
            }
        }
        set(level, middle.offset(-8, 0, 3), Blocks.GLOWSTONE);
    }

    private static void set(Level level, BlockPos at, Block block) {
        if (!level.getBlockState(at).is(block)) level.setBlock(at, block.defaultBlockState(), 2);
    }

    /** Roughly what the server does: from block to block, the ones first that lie next in the open. */
    static int[] flood(Level level, Vec3 from) {
        record Reached(BlockPos at, double cost) {}
        PriorityQueue<Reached> open = new PriorityQueue<>(java.util.Comparator.comparingDouble(Reached::cost));
        Set<BlockPos> taken = new HashSet<>();
        List<Integer> cells = new ArrayList<>();
        open.add(new Reached(BlockPos.containing(from).above(), 0.0));
        while (!open.isEmpty() && cells.size() < 3 * MOST) {
            Reached next = open.poll();
            if (!taken.add(next.at)) continue;
            cells.addAll(List.of(next.at.getX(), next.at.getY(), next.at.getZ()));
            for (Direction side : Direction.values()) {
                BlockPos to = next.at.relative(side);
                if (taken.contains(to) || !level.getBlockState(to).isAir()) continue;
                double flat = Math.max(0.0, Math.hypot(to.getX() + 0.5 - from.x, to.getZ() + 0.5 - from.z) - RING);
                open.add(new Reached(to, Math.max(next.cost + 0.05, Math.hypot(flat, to.getY() + 0.5 - from.y - LIFT))));
            }
        }
        return cells.stream().mapToInt(Integer::intValue).toArray();
    }
}
