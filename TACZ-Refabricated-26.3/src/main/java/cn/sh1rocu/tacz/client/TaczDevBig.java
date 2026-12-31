package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.client.bridge.FireVisualStore;
import com.tacz.guns.client.bridge.SmokeVisualStore;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.csgo.client.CsgoRadar;
import com.tacz.guns.csgo.client.CsgoRadarMap;
import com.tacz.guns.csgo.client.hud.RadarPlan;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * A defusal match on a large decorated city (330 x 271 blocks, already placed) instead of the flat test map: publishing,
 * spawns, radar, buying, shots in the open and through a house, grenades, the C4, frame times, and everything back
 * afterwards. The plugin MapTest compares the blocks before and after (read the server log). Roles big (operator) and botbig.
 */
final class TaczDevBig {
    private static final String ROOM = "bigroom";
    private static final String MAP = "bigmap";
    private static final String HOST = "TaczSelfCheck";
    private static final String ENEMY = "TaczBot";
    private static final String AK = "cs2_wt:ak47";
    private static final String M4 = "cs2_wt:m4a1";
    private static final String SMOKE = "lrtactical:smoke_grenade";
    private static final String MOLOTOV = "lrtactical:molotov";
    private static final String HE = "lrtactical:m67";
    private static final String C4 = "lrtactical:c4";
    private static final String BOX = "3000 -62 3000 3329 13 3270";
    /** Where both wait before and after the match: a platform of stone west of the map. */
    private static final BlockPos HOME = new BlockPos(2970, -35, 3110);
    /** The street level around the places that are known. */
    private static final int LOW = -40;
    private static final int HIGH = -30;

    private static BlockPos tSpawn;
    private static BlockPos ctSpawn;
    private static BlockPos siteA;
    private static BlockPos siteB;
    private static BlockPos lane;
    private static BlockPos laneEnd;
    private static BlockPos wall;
    private static BlockPos wallEnd;
    private static BlockPos lookout;
    private static BlockPos view;
    private static long snapAt;
    private static long plantedAt;
    private static float health;
    private static int waits;

    private static boolean hooked;
    private static boolean measuring;
    private static long lastFrame;
    private static long measureFrom;
    private static final List<Double> FRAMES = new ArrayList<>();
    private static boolean vsync;
    private static int limit;

    private TaczDevBig() {}

    // ── helpers ──

    /** Waits for something, but goes on after {@code most}: the check that follows fails, and the room is still closed at the end. */
    private static void until(List<Step> steps, long most, Predicate<Minecraft> done, Consumer<Minecraft> then, Consumer<Minecraft> meanwhile) {
        long[] since = {0L};
        steps.add(new Step(0L, client -> {
            since[0] = 0L;
            then.accept(client);
        }, "big-wait-" + waits++, client -> {
            if (since[0] == 0L) since[0] = System.currentTimeMillis();
            return done.test(client) || System.currentTimeMillis() - since[0] >= most;
        }, most + 30_000L, meanwhile));
    }

    private static void until(List<Step> steps, long most, Predicate<Minecraft> done) {
        until(steps, most, done, client -> { }, client -> arenaAction("refresh", ""));
    }

    private static void phase(List<Step> steps, int round, String phase, long most) {
        until(steps, most, client -> in(round, phase));
    }

    private static boolean in(int round, String phase) {
        return matchActive() && CsgoMatchHudState.roundNumber() == round && phase.equals(CsgoMatchHudState.phase());
    }

    private static void pause(List<Step> steps, long delay) { steps.add(new Step(delay, client -> { })); }

    private static boolean at(Minecraft client, BlockPos pos, double within) {
        return pos != null && Math.hypot(client.player.getX() - pos.getX() - 0.5, client.player.getZ() - pos.getZ() - 0.5) <= within
                && Math.abs(client.player.getY() - pos.getY()) < 0.6;
    }

    private static String where(Minecraft client) {
        return String.format(Locale.ROOT, "at %.2f %.2f %.2f", client.player.getX(), client.player.getY(), client.player.getZ());
    }

    private static String text(BlockPos pos) { return pos == null ? "none" : pos.getX() + " " + pos.getY() + " " + pos.getZ(); }

    private static double flat(BlockPos a, BlockPos b) { return a == null || b == null ? 0.0 : Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ()); }

    private static void tp(String who, BlockPos pos, float yaw, float pitch) {
        consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f %.0f %.0f", who, pos.getX() + 0.5, (double) pos.getY(), pos.getZ() + 0.5, yaw, pitch));
    }

    private static void put(List<Step> steps, String who, Supplier<BlockPos> pos, float yaw) {
        steps.add(new Step(200L, client -> {
            if (pos.get() != null) tp(who, pos.get(), yaw, 0.0f);
        }));
    }

    private static float yawTo(Minecraft client, Vec3 to) {
        return (float) Math.toDegrees(Math.atan2(-(to.x - client.player.getX()), to.z - client.player.getZ()));
    }

    private static void aim(Minecraft client, BlockPos feet, double height) {
        if (feet == null) return;
        Vec3 to = new Vec3(feet.getX() + 0.5, feet.getY() + height, feet.getZ() + 0.5);
        double flat = Math.hypot(to.x - client.player.getX(), to.z - client.player.getZ());
        client.player.setYRot(yawTo(client, to));
        client.player.setXRot((float) -Math.toDegrees(Math.atan2(to.y - client.player.getEyeY(), flat)));
    }

    private static int slotOf(Minecraft client, String gun) {
        for (int i = 0; i < 9; i++) if (gun.equals(gunIdAt(client, i))) return i;
        return -1;
    }

    private static boolean has(Minecraft client, String throwable) {
        for (int i = 0; i < 9; i++) if (isThrowable(client.player.getInventory().getItem(i), throwable)) return true;
        return false;
    }

    private static int diamonds(Minecraft client) {
        int count = 0;
        for (int i = 0; i < client.player.getInventory().getContainerSize(); i++) {
            var stack = client.player.getInventory().getItem(i);
            if (stack.is(Items.DIAMOND)) count += stack.getCount();
        }
        return count;
    }

    // ── looking for places ──

    private static boolean full(Minecraft client, BlockPos pos) { return client.level.getBlockState(pos).isCollisionShapeFullBlock(client.level, pos); }

    /** A full block to stand on and three blocks of air above it. */
    private static boolean stands(Minecraft client, BlockPos pos) {
        return full(client, pos.below()) && client.level.getBlockState(pos).isAir() && client.level.getBlockState(pos.above()).isAir()
                && client.level.getBlockState(pos.above(2)).isAir();
    }

    /** Everybody of a side gets an offset of up to two blocks: all of it has to be level and free. */
    private static boolean wide(Minecraft client, BlockPos pos) {
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) if (!stands(client, pos.offset(x, 0, z))) return false;
        return true;
    }

    /** The nearest place from the middle outwards, and there the highest one. */
    private static BlockPos find(Minecraft client, int cx, int cz, int radius, int low, int high, Predicate<BlockPos> right) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int r = 0; r <= radius; r++) {
            for (int x = -r; x <= r; x++) {
                for (int z = -r; z <= r; z += Math.abs(x) == r ? 1 : Math.max(1, 2 * r)) {
                    for (int y = high; y >= low; y--) {
                        pos.set(cx + x, y, cz + z);
                        if (stands(client, pos) && right.test(pos.immutable())) return pos.immutable();
                    }
                }
            }
        }
        return null;
    }

    /** The other end of an open level strip of 8 blocks that begins here, or null. */
    private static BlockPos open(Minecraft client, BlockPos from) {
        for (int[] way : new int[][]{{1, 0}, {0, 1}}) {
            boolean free = true;
            for (int i = -1; free && i <= 9; i++) {
                for (int side = -1; free && side <= 1; side++) free = stands(client, from.offset(way[0] * i + way[1] * side, 0, way[1] * i + way[0] * side));
            }
            if (free) return from.offset(way[0] * 8, 0, way[1] * 8);
        }
        return null;
    }

    /**
     * The other end of a line of 6 to 16 blocks with at least four full blocks in a row in it at chest height, or null.
     * No bullet of CS2 gets through more than 90 units, which is 2.3 blocks; one thin wall it would go through.
     */
    private static BlockPos behind(Minecraft client, BlockPos from) {
        for (int[] way : new int[][]{{1, 0}, {0, 1}, {-1, 0}, {0, -1}}) {
            int run = 0;
            int longest = 0;
            for (int far = 1; far <= 16; far++) {
                BlockPos to = from.offset(way[0] * far, 0, way[1] * far);
                if (far >= 6 && longest >= 4 && stands(client, to)) return to;
                run = full(client, to.above()) ? run + 1 : 0;
                longest = Math.max(longest, run);
            }
        }
        return null;
    }

    private static boolean sees(Minecraft client, BlockPos from, BlockPos to) {
        Vec3 eye = new Vec3(from.getX() + 0.5, from.getY() + 1.62, from.getZ() + 0.5);
        Vec3 end = new Vec3(to.getX() + 0.5, to.getY() + 1.5, to.getZ() + 0.5);
        double far = eye.distanceTo(end);
        for (double at = 0.0; at < far; at += 0.25) if (full(client, BlockPos.containing(eye.lerp(end, at / far)))) return false;
        return true;
    }

    /** Flies there in spectator mode and waits for the blocks around. */
    private static void visit(List<Step> steps, int x, int y, int z) {
        BlockPos to = new BlockPos(x, y, z);
        steps.add(new Step(500L, client -> tp(HOST, to, 0.0f, 30.0f)));
        until(steps, 40_000L, client -> {
            if (Math.hypot(client.player.getX() - x, client.player.getZ() - z) > 3.0) return false;
            for (int cx = (x >> 4) - 3; cx <= (x >> 4) + 3; cx++) {
                for (int cz = (z >> 4) - 3; cz <= (z >> 4) + 3; cz++) if (!client.level.hasChunk(cx, cz)) return false;
            }
            return true;
        }, client -> log("looks around " + where(client)), null);
        pause(steps, 3_000L);
    }

    private static void places(List<Step> steps) {
        visit(steps, 3178, -15, 3125);
        steps.add(new Step(200L, client -> {
            tSpawn = find(client, 3182, 3110, 30, LOW, HIGH, pos -> wide(client, pos));
            siteA = find(client, 3178, 3130, 30, LOW, HIGH, pos -> wide(client, pos));
            lane = find(client, 3178, 3130, 48, LOW, HIGH, pos -> open(client, pos) != null);
            laneEnd = lane == null ? null : open(client, lane);
            wall = find(client, 3178, 3130, 48, LOW, HIGH, pos -> behind(client, pos) != null);
            wallEnd = wall == null ? null : behind(client, wall);
            // Far enough to survive the C4 with 300 health; the high roof does when there is no such place
            view = siteA == null ? null : find(client, siteA.getX(), siteA.getZ(), 70, LOW, HIGH,
                    pos -> flat(pos, siteA) >= 55.0 && sees(client, pos, siteA));
        }));
        steps.add(new Step(200L, client -> {
            // The highest roof near the middle looks over the map
            for (int y = 8; lookout == null && y >= -30; y -= 4) lookout = find(client, 3165, 3135, 45, y, y + 3, pos -> true);
        }));
        visit(steps, 3317, -15, 3216);
        steps.add(new Step(200L, client -> ctSpawn = find(client, 3317, 3216, 30, LOW, HIGH, pos -> wide(client, pos) && flat(pos, tSpawn) >= 40.0)));
        visit(steps, 3285, -15, 3195);
        steps.add(new Step(200L, client -> {
            siteB = find(client, 3285, 3195, 40, LOW, HIGH, pos -> wide(client, pos) && flat(pos, siteA) >= 40.0);
            if (view == null) view = lookout;
            String all = "T " + text(tSpawn) + ", CT " + text(ctSpawn) + ", A " + text(siteA) + ", B " + text(siteB) + ", lane " + text(lane) + " - " + text(laneEnd)
                    + ", wall " + text(wall) + " - " + text(wallEnd) + ", lookout " + text(lookout) + ", view " + text(view);
            check("big-places-found", tSpawn != null && ctSpawn != null && siteA != null && siteB != null && lane != null && wall != null && lookout != null, all);
            // The known places stand in for what was not found, so that the rest still runs
            if (tSpawn == null) tSpawn = new BlockPos(3182, -35, 3110);
            if (ctSpawn == null) ctSpawn = new BlockPos(3317, -35, 3216);
            if (siteA == null) siteA = new BlockPos(3178, -35, 3130);
            if (siteB == null) siteB = new BlockPos(3305, -35, 3200);
            if (lookout == null) lookout = tSpawn;
            if (view == null) view = lookout;
            tell("big-ct", text(ctSpawn));
        }));
    }

    /** One step of the draft: the admin flies to the place, waits until he is there, then types. */
    private static void draftAt(List<Step> steps, Supplier<Vec3> place, String command) {
        steps.add(new Step(400L, client -> {
            Vec3 to = place.get();
            client.player.connection.sendCommand(String.format(Locale.ROOT, "tp @s %.1f %.1f %.1f 0 0", to.x, to.y, to.z));
        }));
        until(steps, 20_000L, client -> client.player.position().distanceTo(place.get()) < 0.5, client -> { }, null);
        command(steps, 700L, command);
    }

    private static Vec3 middle(BlockPos pos) { return new Vec3(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5); }

    private static void publish(List<Step> steps) {
        command(steps, 700L, "csgo admin draft begin " + MAP);
        draftAt(steps, () -> new Vec3(3000.0, -62.0, 3000.0), "csgo admin draft bounds min");
        draftAt(steps, () -> new Vec3(3329.0, 13.0, 3270.0), "csgo admin draft bounds max");
        draftAt(steps, () -> middle(tSpawn), "csgo admin draft spawn T");
        draftAt(steps, () -> middle(ctSpawn), "csgo admin draft spawn CT");
        draftAt(steps, () -> middle(siteA), "csgo admin draft point A");
        draftAt(steps, () -> middle(siteB), "csgo admin draft point B");
        draftAt(steps, () -> middle(siteA), "csgo admin draft point BOMB_RESET");
        draftAt(steps, () -> middle(lookout).add(0.0, 4.0, 0.0), "csgo admin draft point SPECTATOR");
        command(steps, 700L, "csgo admin draft timings 15 300 35");
        command(steps, 700L, "csgo admin draft limits 2 10 4");
        command(steps, 700L, "csgo admin draft status");
        command(steps, 1_000L, "csgo admin draft publish");
        until(steps, 40_000L, client -> published(), client -> check("big-map-published", published(),
                String.valueOf(CsgoBuyClientState.rooms().stream().map(room -> room.id() + " " + room.state()).toList())), client -> arenaAction("refresh", ""));
    }

    private static boolean published() {
        return CsgoBuyClientState.rooms().stream().anyMatch(room -> MAP.equalsIgnoreCase(room.id()) && "MAP_TEMPLATE".equals(room.state()));
    }

    // ── checks ──

    private static void onSpawn(Minecraft client, String name, BlockPos spawn, boolean counterTerrorist) {
        int pistol = 1;
        check(name, at(client, spawn, 2.6) && client.player.onGround() && !client.player.isSpectator()
                        && CsgoMatchHudState.isCounterTerrorist(client.player.getUUID()) == counterTerrorist
                        && !gunIdAt(client, pistol).isEmpty() && !gunIdAt(client, 2).isEmpty(),
                where(client) + ", spawn " + text(spawn) + ", on ground " + client.player.onGround() + ", pistol " + gunIdAt(client, pistol) + ", knife " + gunIdAt(client, 2));
    }

    private static CsgoRadar.State radar() { return (CsgoRadar.State) secret(CsgoRadar.class, null, "state"); }

    private static RadarPlan plan() {
        Object painted = secret(CsgoRadarMap.class, null, "painted");
        return painted == null ? null : (RadarPlan) secret(painted.getClass(), painted, "plan");
    }

    private static boolean marked(RadarPlan plan, String name, BlockPos pos) {
        return plan.sites.stream().anyMatch(site -> site.name().equalsIgnoreCase(name) && Math.hypot(site.x() - pos.getX() - 0.5, site.z() - pos.getZ() - 0.5) < 2.0);
    }

    private static Object cloud() {
        var all = (java.util.Map<?, ?>) secret(SmokeVisualStore.class, null, "ACTIVE");
        Object last = null;
        for (Object shown : all.values()) last = secret(shown.getClass(), shown, "cloud");
        return last;
    }

    private static void smoke(Minecraft client) {
        Object cloud = cloud();
        if (cloud == null) {
            check("big-smoke-makes-a-cloud", false, "no cloud");
            return;
        }
        Object cells = secret(cloud.getClass(), cloud, "cells");
        int[] xs = (int[]) secret(cells.getClass(), cells, "cells");
        int walls = 0;
        for (int i = 0; i + 2 < xs.length; i += 3) if (full(client, new BlockPos(xs[i], xs[i + 1], xs[i + 2]))) walls++;
        int count = SmokeVisualStore.largest();
        check("big-smoke-makes-a-cloud", count > 90 && count < 170 && walls == 0, count + " cells, " + walls + " in full blocks");
    }

    /** The first flame of the last fire. */
    private static double[] flame() {
        List<?> fires = (List<?>) secret(FireVisualStore.class, null, "FIRES");
        if (fires.isEmpty()) return null;
        Object shown = fires.getLast();
        Object fire = secret(shown.getClass(), shown, "fire");
        return new double[]{((float[]) secret(fire.getClass(), fire, "x"))[0], ((float[]) secret(fire.getClass(), fire, "y"))[0], ((float[]) secret(fire.getClass(), fire, "z"))[0]};
    }

    /** Takes the grenade, aims at the other one with this pitch and throws. */
    private static void hurl(List<Step> steps, String id, float pitch) {
        steps.add(new Step(400L, client -> {
            arenaSelect(client, throwableSlot(client, id));
            aim(client, laneEnd, 0.0);
            client.player.setXRot(pitch);
        }));
        steps.add(new Step(1_400L, client -> {
            aim(client, laneEnd, 0.0);
            client.player.setXRot(pitch);
            log("throw " + id + " -> " + throwHeld(client));
        }));
    }

    private static void shoot(List<Step> steps, long delay, double height, Supplier<BlockPos> target) {
        steps.add(new Step(delay, client -> aim(client, target.get(), height)));
        steps.add(new Step(150L, client -> {
            aim(client, target.get(), height);
            log("shoot -> " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot() + " from " + where(client));
        }));
    }

    private static void both(List<Step> steps, Supplier<BlockPos> self, Supplier<BlockPos> other) {
        put(steps, HOST, self, 0.0f);
        put(steps, ENEMY, other, 180.0f);
        until(steps, 10_000L, client -> at(client, self.get(), 0.8), client -> { }, null);
        pause(steps, 2_000L);
    }

    private static void noted(List<Step> steps, String what) {
        mark(steps, "big-" + what);
        waitMark(steps, "botbig-" + what + "-noted", 40_000L);
    }

    // ── frames ──

    private static void startFrames(Minecraft client) {
        if (!hooked) {
            hooked = true;
            LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
                long now = System.nanoTime();
                if (measuring && lastFrame != 0L) FRAMES.add((now - lastFrame) / 1.0e6);
                lastFrame = measuring ? now : 0L;
            });
        }
        vsync = client.options.enableVsync().get();
        limit = client.options.framerateLimit().get();
        client.options.enableVsync().set(false);
        client.options.framerateLimit().set(260);
        FRAMES.clear();
        lastFrame = 0L;
        measureFrom = System.currentTimeMillis();
        measuring = true;
    }

    private static void frames(List<Step> steps) {
        steps.add(new Step(200L, TaczDevBig::startFrames));
        // Once around in 20 seconds
        until(steps, 25_000L, client -> {
            long took = System.currentTimeMillis() - measureFrom;
            client.player.setYRot(took * 360.0f / 20_000.0f);
            client.player.setXRot(15.0f);
            return took >= 20_000L;
        }, client -> {
            measuring = false;
            client.options.enableVsync().set(vsync);
            client.options.framerateLimit().set(limit);
            List<Double> slow = new ArrayList<>(FRAMES);
            slow.sort(Collections.reverseOrder());
            double all = mean(slow, 1.0);
            double tenth = mean(slow, 0.1);
            double hundredth = mean(slow, 0.01);
            String text = String.format(Locale.ROOT, "%d frames: average %.1f ms (%.0f fps), slowest tenth %.1f ms (%.0f fps), slowest hundredth %.1f ms (%.0f fps), %s",
                    slow.size(), all, 1000.0 / all, tenth, 1000.0 / tenth, hundredth, 1000.0 / hundredth, where(client));
            log("big frames: " + text);
            check("big-frames-over-the-map", slow.size() > 0 && 1000.0 / all >= 20.0, text);
        }, null);
    }

    private static double mean(List<Double> slowestFirst, double share) {
        if (slowestFirst.isEmpty()) return Double.NaN;
        int count = Math.max(1, (int) (slowestFirst.size() * share));
        return slowestFirst.subList(0, count).stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN);
    }

    // ══ the two roles ══

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        command(steps, 700L, "csgo admin draft discard");
        command(steps, 700L, "csgo admin delete " + ROOM);
        command(steps, 700L, "csgo admin delete " + MAP);
        command(steps, 500L, "difficulty peaceful");
        waitMark(steps, "botbig-online", 400_000L);
        console(steps, 200L, "time set noon");
        command(steps, 500L, "gamemode spectator");
        places(steps);
        publish(steps);

        // The platform outside of the map, and the things both must have again afterwards
        steps.add(new Step(500L, client -> client.player.connection.sendCommand(String.format(Locale.ROOT, "tp @s %d %d %d", HOME.getX(), HOME.getY() + 5, HOME.getZ()))));
        until(steps, 30_000L, client -> Math.abs(client.player.getX() - HOME.getX()) < 2.0 && client.level.hasChunk(HOME.getX() >> 4, HOME.getZ() >> 4), client -> { }, null);
        command(steps, 2_000L, String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone",
                HOME.getX() - 4, HOME.getY() - 1, HOME.getZ() - 4, HOME.getX() + 4, HOME.getY() - 1, HOME.getZ() + 4));
        command(steps, 500L, String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air",
                HOME.getX() - 4, HOME.getY(), HOME.getZ() - 4, HOME.getX() + 4, HOME.getY() + 3, HOME.getZ() + 4));
        for (String who : new String[]{HOST, ENEMY}) {
            console(steps, 500L, "gamemode survival " + who);
            console(steps, 300L, "clear " + who);
            put(steps, who, () -> who.equals(HOST) ? HOME.west(2) : HOME.east(2), 0.0f);
            console(steps, 1_500L, "give " + who + " minecraft:diamond 7");
        }
        until(steps, 15_000L, client -> at(client, HOME.west(2), 1.0) && diamonds(client) == 7, client -> { }, null);
        steps.add(new Step(0L, client -> snapAt = System.currentTimeMillis()));
        console(steps, 0L, "maptest snap big " + BOX);
        mark(steps, "big-home");

        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|4|0|false|true|true|" + MAP);
        act(steps, 1_500L, "team_t", "");
        openRules(steps);
        // 4800 buys rifles in the first round; 300 health lives through all of the tests
        ruleClicks(steps, "起始金钱", true, true, 4);
        ruleClicks(steps, "起始生命", true, true, 2);
        steps.add(new Step(1_700L, client -> client.player.closeContainer()));
        mark(steps, "big-room");
        waitMark(steps, "botbig-ready", 90_000L);
        until(steps, 70_000L, client -> System.currentTimeMillis() - snapAt >= 60_000L, client -> { }, null);
        until(steps, 60_000L, client -> matchActive(), client -> { }, client -> arenaAction(matchActive() ? "refresh" : "start", ""));

        // Freeze time: spawn, buying, radar
        phase(steps, 1, "FREEZE", 60_000L);
        steps.add(new Step(2_000L, client -> {
            onSpawn(client, "big-t-stands-on-the-spawn", tSpawn, false);
            shot(client, "t_spawn");
        }));
        for (String id : new String[]{AK, SMOKE, MOLOTOV, HE}) buyStep(steps, id);
        until(steps, 6_000L, client -> slotOf(client, AK) >= 0 && has(client, SMOKE) && has(client, MOLOTOV) && has(client, HE));
        steps.add(new Step(300L, client -> check("big-buy-ak-at-the-spawn", slotOf(client, AK) >= 0 && has(client, SMOKE) && has(client, MOLOTOV) && has(client, HE),
                "AK in slot " + slotOf(client, AK) + ", smoke " + has(client, SMOKE) + ", molotov " + has(client, MOLOTOV) + ", HE " + has(client, HE)
                        + ", money left " + CsgoBuyClientState.balance() + " " + CsgoBuyClientState.message())));
        until(steps, 60_000L, client -> radar() != null && radar().plan() != 0 && plan() != null);
        steps.add(new Step(500L, client -> {
            RadarPlan plan = plan();
            check("big-radar-has-the-plan", radar() != null && radar().plan() != 0 && plan != null && plan.wide == 330 && plan.deep == 271 && !plan.layers.isEmpty(),
                    plan == null ? "no plan, state " + radar() : "at " + plan.x + " " + plan.z + ", " + plan.wide + " x " + plan.deep + ", " + plan.layers.size() + " floors");
            check("big-radar-knows-both-sites", plan != null && marked(plan, "A", siteA) && marked(plan, "B", siteB),
                    plan == null ? "no plan" : plan.sites + ", published A " + text(siteA) + " B " + text(siteB));
        }));
        phase(steps, 1, "LIVE", 60_000L);
        awake(steps);

        // A shot in the open
        both(steps, () -> lane, () -> laneEnd);
        steps.add(new Step(200L, client -> arenaSelect(client, Math.max(0, slotOf(client, AK)))));
        noted(steps, "shot");
        shoot(steps, 1_500L, 1.2, () -> laneEnd);
        mark(steps, "big-shot-fired");
        waitMark(steps, "botbig-shot-done", 30_000L);

        // A shot at somebody behind a house
        both(steps, () -> wall, () -> wallEnd);
        steps.add(new Step(200L, client -> arenaSelect(client, Math.max(0, slotOf(client, AK)))));
        noted(steps, "wall");
        for (int i = 0; i < 3; i++) shoot(steps, i == 0 ? 1_500L : 600L, 1.2, () -> wallEnd);
        steps.add(new Step(100L, client -> shot(client, "shot_at_the_wall")));
        mark(steps, "big-wall-fired");
        waitMark(steps, "botbig-wall-done", 30_000L);

        // Molotov: the other one is put into the flames, wherever they are
        both(steps, () -> lane, () -> laneEnd);
        noted(steps, "molotov");
        hurl(steps, MOLOTOV, 25.0f);
        until(steps, 6_000L, client -> FireVisualStore.fires() > 0 && flame() != null, client -> {
            double[] at = flame();
            boolean ground = false;
            if (at != null) {
                BlockPos under = BlockPos.containing(at[0], at[1] - 0.2, at[2]);
                ground = !client.level.getBlockState(under).isAir() && Math.abs(at[1] - lane.getY()) < 1.5;
                consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f 180 0", ENEMY, at[0], at[1], at[2]));
            }
            check("big-molotov-burns-on-the-ground", ground, at == null ? "no fire"
                    : String.format(Locale.ROOT, "first flame %.1f %.1f %.1f, floor %d", at[0], at[1], at[2], lane.getY()));
        }, null);
        steps.add(new Step(300L, client -> shot(client, "molotov")));
        waitMark(steps, "botbig-molotov-done", 30_000L);
        put(steps, ENEMY, () -> laneEnd, 180.0f);
        // Its fire is out after seven seconds
        pause(steps, 7_500L);

        noted(steps, "he");
        hurl(steps, HE, 25.0f);
        waitMark(steps, "botbig-he-done", 30_000L);

        hurl(steps, SMOKE, 30.0f);
        until(steps, 9_000L, client -> cloud() != null, client -> { }, null);
        steps.add(new Step(1_500L, client -> {
            smoke(client);
            shot(client, "smoke");
        }));

        // Frames from a high place
        put(steps, ENEMY, () -> ctSpawn, 0.0f);
        put(steps, HOST, () -> lookout, 0.0f);
        until(steps, 10_000L, client -> at(client, lookout, 1.0), client -> { }, null);
        steps.add(new Step(4_000L, client -> shot(client, "over_the_map")));
        frames(steps);

        // The C4
        put(steps, HOST, () -> siteA, 0.0f);
        until(steps, 10_000L, client -> at(client, siteA, 0.8), client -> { }, null);
        steps.add(new Step(1_500L, client -> {
            int slot = throwableSlot(client, C4);
            arenaSelect(client, slot);
            client.player.setXRot(0.0f);
        }));
        steps.add(new Step(1_600L, client -> com.tacz.guns.network.NetworkHandler.sendToServer(new com.tacz.guns.compat.lrtactical.ClientMessageBombPlant(0))));
        until(steps, 12_000L, client -> CsgoMatchHudState.bombPlanted(), client -> {
            plantedAt = System.currentTimeMillis();
            check("big-c4-planted-at-a", CsgoMatchHudState.bombPlanted(), where(client) + ", site " + text(siteA));
            client.player.setXRot(60.0f);
        }, client -> arenaAction("refresh", ""));
        steps.add(new Step(1_000L, client -> shot(client, "planted")));
        put(steps, HOST, () -> view, 0.0f);
        until(steps, 10_000L, client -> at(client, view, 1.0), client -> { }, null);
        steps.add(new Step(500L, client -> aim(client, siteA, 2.0)));
        // Turned to it all the time, so the picture is right whenever it goes off
        until(steps, 45_000L, client -> {
            if (!client.player.isSpectator()) aim(client, siteA, 4.0);
            return CsgoMatchHudState.tScore() + CsgoMatchHudState.ctScore() > 0;
        }, client -> {
            long took = System.currentTimeMillis() - plantedAt;
            check("big-c4-explodes-and-t-wins", CsgoMatchHudState.tScore() == 1 && CsgoMatchHudState.ctScore() == 0 && took > 30_000L && took < 42_000L,
                    "score " + CsgoMatchHudState.tScore() + ":" + CsgoMatchHudState.ctScore() + " " + took + " ms after the plant");
            shot(client, "explosion_0");
        }, null);
        steps.add(new Step(400L, client -> shot(client, "explosion_1")));
        steps.add(new Step(900L, client -> shot(client, "explosion_2")));

        // The second round starts at the spawns again, then the room is closed
        phase(steps, 2, "FREEZE", 45_000L);
        steps.add(new Step(2_500L, client -> onSpawn(client, "big-t-is-back-on-the-spawn-in-round-2", tSpawn, false)));
        mark(steps, "big-round2");
        waitMark(steps, "botbig-round2", 30_000L);
        command(steps, 500L, "csgo admin close " + ROOM);
        until(steps, 30_000L, client -> !matchActive());
        until(steps, 25_000L, client -> diamonds(client) == 7 && at(client, HOME.west(2), 2.0) && !client.player.isSpectator(), client -> { }, null);
        steps.add(new Step(500L, client -> check("big-host-has-things-and-place-back",
                !matchActive() && diamonds(client) == 7 && at(client, HOME.west(2), 2.0) && !client.player.isSpectator(),
                "match " + matchActive() + ", diamonds " + diamonds(client) + ", " + where(client) + ", spectator " + client.player.isSpectator())));
        mark(steps, "big-closed");
        waitMark(steps, "botbig-out", 60_000L);
        console(steps, 2_000L, "maptest diff big " + BOX);
        pause(steps, 60_000L);
        return steps;
    }

    /** Notes the health when the host says so, and answers. */
    private static void note(List<Step> steps, String what) {
        waitMark(steps, "big-" + what, 200_000L);
        steps.add(new Step(300L, client -> health = client.player.getHealth()));
        mark(steps, "botbig-" + what + "-noted");
    }

    private static void hurt(List<Step> steps, String name, String what) {
        note(steps, what);
        until(steps, 15_000L, client -> client.player.getHealth() < health, client -> check(name, client.player.getHealth() < health,
                health + " -> " + client.player.getHealth() + " " + where(client)), null);
        mark(steps, "botbig-" + what + "-done");
    }

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "botbig-online");
        waitMark(steps, "big-home", 500_000L);
        waitMark(steps, "big-room", 90_000L);
        act(steps, 1_000L, "join_ct", ROOM);
        act(steps, 3_000L, "ready", "");
        mark(steps, "botbig-ready");

        until(steps, 150_000L, client -> in(1, "FREEZE"));
        steps.add(new Step(2_000L, client -> {
            String told = told("big-ct");
            int[] at = told.isEmpty() ? new int[3] : Arrays.stream(told.split(" ")).mapToInt(Integer::parseInt).toArray();
            ctSpawn = new BlockPos(at[0], at[1], at[2]);
            onSpawn(client, "big-ct-stands-on-the-spawn", ctSpawn, true);
        }));
        buyStep(steps, M4);
        until(steps, 6_000L, client -> slotOf(client, M4) >= 0);
        steps.add(new Step(300L, client -> check("big-buy-m4-at-the-spawn", slotOf(client, M4) >= 0,
                "M4 in slot " + slotOf(client, M4) + ", money left " + CsgoBuyClientState.balance() + " " + CsgoBuyClientState.message())));

        note(steps, "shot");
        waitMark(steps, "big-shot-fired", 30_000L);
        until(steps, 3_000L, client -> client.player.getHealth() < health, client -> check("big-shot-hits-in-the-open",
                client.player.getHealth() < health, health + " -> " + client.player.getHealth() + " " + where(client)), null);
        mark(steps, "botbig-shot-done");

        note(steps, "wall");
        waitMark(steps, "big-wall-fired", 30_000L);
        steps.add(new Step(2_000L, client -> check("big-no-shot-through-a-house", client.player.getHealth() >= health,
                health + " -> " + client.player.getHealth() + " " + where(client))));
        mark(steps, "botbig-wall-done");

        hurt(steps, "big-molotov-hurts", "molotov");
        hurt(steps, "big-he-hurts", "he");

        waitMark(steps, "big-round2", 300_000L);
        steps.add(new Step(1_000L, client -> onSpawn(client, "big-ct-is-back-on-the-spawn-in-round-2", ctSpawn, true)));
        mark(steps, "botbig-round2");
        waitMark(steps, "big-closed", 90_000L);
        until(steps, 25_000L, client -> !matchActive() && diamonds(client) == 7 && at(client, HOME.east(2), 2.0) && !client.player.isSpectator());
        steps.add(new Step(500L, client -> check("big-bot-has-things-and-place-back",
                !matchActive() && diamonds(client) == 7 && at(client, HOME.east(2), 2.0) && !client.player.isSpectator(),
                "match " + matchActive() + ", diamonds " + diamonds(client) + ", " + where(client) + ", spectator " + client.player.isSpectator())));
        mark(steps, "botbig-out");
        return steps;
    }
}
