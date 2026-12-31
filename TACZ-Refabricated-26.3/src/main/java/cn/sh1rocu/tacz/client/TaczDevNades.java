package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.bridge.Cs2FlashDeafen;
import com.tacz.guns.client.bridge.Cs2FlashOverlay;
import com.tacz.guns.client.bridge.FireVisualStore;
import com.tacz.guns.client.bridge.SmokeVisualStore;
import com.tacz.guns.client.sound.GunSoundInstance;
import com.tacz.guns.compat.lrtactical.ThrowForce;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import com.tacz.guns.compat.lrtactical.ThrowableCompatRuntime;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoKillFeed;
import com.tacz.guns.entity.ThrowableCompatEntity;
import com.tacz.guns.resource.CommonAssetsManager;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * Grenades and fire in real matches, three runs. Flashes, the limit of four, dead men on the way, the right button: roles nades, matenades1 and botnades.
 * Damage, smoke time, decoy, a thrower who is gone: nades2, matenades2 and botnades2. How grenades fly: nades3 and botnades3.
 */
final class TaczDevNades {
    private static final String ROOM = "nadesroom";
    private static final String HOST = "TaczSelfCheck";
    private static final String ENEMY = "TaczBot";
    private static final String MATE_A = TaczDevSelfCheck.mate("matenades1");
    private static final String MATE_B = TaczDevSelfCheck.mate("matenades2");
    private static final String HE = "lrtactical:m67";
    private static final String FLASH = "lrtactical:flash_grenade";
    private static final String SMOKE = "lrtactical:smoke_grenade";
    private static final String MOLOTOV = "lrtactical:molotov";
    private static final String DECOY = "lrtactical:decoy_grenade";
    private static final String DEAGLE = "cs2_wt:deagle";

    // What one tick after the other has shown
    private static long watchFrom;
    private static int tick;
    private static float health;
    private static final List<Float> drops = new ArrayList<>();
    private static final Set<Integer> old = new HashSet<>();
    private static ThrowableCompatEntity flying;
    private static final List<Vec3> path = new ArrayList<>();
    private static long flewFrom;
    private static long flewUntil;
    // The flash that was seen last
    private static float peak;
    private static double lasted;
    private static boolean rang;
    private static float quietest;
    private static float nearPeak;
    private static double nearTime;
    private static float farPeak;
    private static double farTime;
    // Sounds
    private record Sounded(String name, double x, double z, long at) {}
    private static final List<Sounded> shots = new ArrayList<>();
    private static final List<Sounded> bangs = new ArrayList<>();
    private static boolean listening;
    // Single values
    private static int money;
    private static Vec3 rest;
    private static final List<Vec3> landings = new ArrayList<>();
    private static long smokeFrom;
    private static long smokeUntil;
    private static long hiddenAt;
    private static long seenAgain;
    private static boolean seenWithoutThrower;
    private static boolean inTheOpen;
    private static boolean burnedEarly;
    private static int vestBefore;

    private TaczDevNades() {}

    // ── Small helpers ──

    private static String at(double x, double y, double z) { return String.format(Locale.ROOT, "%.2f %.2f %.2f", baseX + x, baseY + y, baseZ + z); }

    private static void put(List<Step> steps, String who, double x, double z, float yaw, float pitch) {
        steps.add(new Step(200L, client -> consoleNow(String.format(Locale.ROOT, "tp %s %s %.1f %.1f", who, at(x, 0, z), yaw, pitch))));
    }

    /** A block of blocks, from the base of the map. */
    private static void fill(List<Step> steps, int x1, int y1, int z1, int x2, int y2, int z2, String block) {
        steps.add(new Step(150L, client -> consoleNow("fill " + (baseX + x1) + " " + (baseY + y1) + " " + (baseZ + z1) + " " + (baseX + x2) + " " + (baseY + y2) + " " + (baseZ + z2) + " " + block)));
    }

    private static int slot(Minecraft client, String id) {
        for (int i = 0; i < 9; i++) if (gunIdAt(client, i).equals(id) || isThrowable(client.player.getInventory().getItem(i), id)) return i;
        return -1;
    }

    private static void bought(List<Step> steps, String id) {
        buyStep(steps, id);
        steps.add(new Step(0L, client -> { }, "bought-" + id + "-" + steps.size(), client -> slot(client, id) >= 0, 6_000L, null));
    }

    private static void take(List<Step> steps, String id) {
        steps.add(new Step(200L, client -> { int slot = slot(client, id); if (slot >= 0) arenaSelect(client, slot); }));
    }

    private static void aim(List<Step> steps, float yaw, float pitch) {
        steps.add(new Step(100L, client -> { client.player.setYRot(yaw); client.player.setXRot(pitch); }));
    }

    /** Remembers what is in the air already, so that the next new grenade can be followed. */
    private static void follow(Minecraft client) {
        old.clear();
        for (var entity : client.level.entitiesForRendering()) if (entity instanceof ThrowableCompatEntity) old.add(entity.getId());
        flying = null;
        path.clear();
        flewFrom = 0L;
        flewUntil = 0L;
    }

    private static void sample(Minecraft client) {
        if (flying == null) {
            for (var entity : client.level.entitiesForRendering()) {
                if (entity instanceof ThrowableCompatEntity nade && !nade.isRemoved() && !old.contains(nade.getId())) flying = nade;
            }
            if (flying == null) return;
            flewFrom = System.currentTimeMillis();
        }
        if (flying.isRemoved()) return;
        flewUntil = System.currentTimeMillis();
        if (path.isEmpty() || path.getLast().distanceToSqr(flying.position()) > 1.0e-4) path.add(flying.position());
    }

    /** Throws what is in the hand with this force and starts to follow it. */
    private static void hurl(List<Step> steps, long delay, float force, String name) {
        steps.add(new Step(delay, client -> {
            follow(client);
            var held = client.player.getMainHandItem();
            var data = held.getItem() instanceof ThrowableCompatItem item ? CommonAssetsManager.get().getThrowableIndex(item.getThrowableId(held)) : null;
            if (data == null) {
                check("nades-thrown-" + name, false, "in the hand: " + held);
                return;
            }
            ThrowableCompatRuntime.throwItemClient(client.player, held, data, force);
        }));
    }

    /** Every tick for this long. */
    private static void watch(List<Step> steps, long ms, Consumer<Minecraft> every) {
        steps.add(new Step(0L, client -> watchFrom = 0L, "nades-watch-" + steps.size(), client -> {
            if (watchFrom == 0L) {
                watchFrom = System.currentTimeMillis();
                tick = 0;
            }
            every.accept(client);
            tick++;
            return System.currentTimeMillis() - watchFrom >= ms;
        }, ms + 15_000L, null));
    }

    private static void hurtFrom(List<Step> steps) {
        steps.add(new Step(0L, client -> { health = client.player.getHealth(); drops.clear(); }));
    }

    private static void hurt(Minecraft client) {
        float now = client.player.getHealth();
        if (now < health) drops.add(health - now);
        health = now;
    }

    private static float biggest() { return drops.stream().max(Float::compare).orElse(0.0f); }

    private static double seconds(long ms) { return ms / 1000.0; }

    private static Player player(Minecraft client, String name) {
        for (Player other : client.level.players()) if (other.getScoreboardName().equals(name)) return other;
        return null;
    }

    private static Vec3 end() { return path.isEmpty() ? null : path.getLast(); }

    private static String rel(Vec3 at) { return at == null ? "nowhere" : String.format(Locale.ROOT, "%.2f %.2f %.2f", at.x - baseX, at.y - baseY, at.z - baseZ); }

    /** The room, and the rules of all three runs. */
    private static List<Step> open(String... others) {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        for (String who : others) waitMark(steps, who + "-online", 400_000L);
        console(steps, 200L, "time set noon");
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|13|0|false|true|true|selftest");
        act(steps, 1_500L, "team_t", "");
        openRules(steps);
        ruleClicks(steps, "回合时间", true, true, 6);
        ruleClicks(steps, "起始金钱", true, true, 16);
        ruleClicks(steps, "踢出打队友的人", false, false, 1);
        steps.add(new Step(1_700L, client -> client.player.closeContainer()));
        mark(steps, "nades-room");
        for (String who : others) waitMark(steps, who + "-ready", 90_000L);
        return steps;
    }

    private static List<Step> join(String role, String side) {
        List<Step> steps = new ArrayList<>();
        mark(steps, role + "-online");
        waitMark(steps, "nades-room", 400_000L);
        sameBase(steps);
        act(steps, 1_000L, side, ROOM);
        act(steps, 4_000L, "ready", "");
        mark(steps, role + "-ready");
        return steps;
    }

    private static void freeze(List<Step> steps, int round) {
        steps.add(waitPhase(round, "FREEZE", 300_000L));
        steps.add(new Step(1_200L, client -> { }));
    }

    private static void live(List<Step> steps, int round) { steps.add(waitPhase(round, "LIVE", 60_000L)); }

    private static void close(List<Step> steps, String... others) {
        mark(steps, "nades-end");
        for (String who : others) waitMark(steps, who + "-done", 60_000L);
        command(steps, 500L, "csgo admin close " + ROOM);
        steps.add(new Step(2_000L, client -> { }));
    }

    private static void leaveScript(List<Step> steps, String role) {
        waitMark(steps, "nades-end", 400_000L);
        mark(steps, role + "-done");
    }

    // ── Run 1: flashes, four grenades, the dead on the way, the right button ──

    private static void newFlash(Minecraft client) {
        Cs2FlashOverlay.clear();
        Cs2FlashDeafen.clear();
        peak = 0.0f;
        lasted = 0.0;
        rang = false;
        quietest = 1.0f;
    }

    private static void flashed(Minecraft client) {
        if ((long) secret(Cs2FlashOverlay.class, null, "startNs") != 0L) {
            peak = Math.max(peak, (float) secret(Cs2FlashOverlay.class, null, "maxAlpha"));
            lasted = Math.max(lasted, ((long) secret(Cs2FlashOverlay.class, null, "holdNs") + (long) secret(Cs2FlashOverlay.class, null, "fadeNs")) / 1.0e9);
        }
        quietest = Math.min(quietest, Cs2FlashDeafen.getVolumeFactor(SoundSource.PLAYERS));
        var ringing = (net.minecraft.client.resources.sounds.SoundInstance) secret(Cs2FlashDeafen.class, null, "ringing");
        rang |= ringing != null && client.getSoundManager().isActive(ringing);
    }

    private static String flash() { return String.format(Locale.ROOT, "alpha %.2f for %.2f s", peak, lasted); }

    /** The host's part of one flash: it bursts at his own feet, at -7.5 -7.5. */
    private static void flashCase(List<Step> steps, int number, String... watchers) {
        take(steps, FLASH);
        aim(steps, -90.0f, 90.0f);
        mark(steps, "a-flash-" + number);
        for (String who : watchers) waitMark(steps, "a-flash-" + number + "-" + who, 30_000L);
        steps.add(new Step(1_200L, client -> { client.player.setXRot(90.0f); check("nades-flash-" + number + "-thrown", throwHeld(client), "held " + client.player.getMainHandItem()); }));
        steps.add(new Step(5_000L, client -> { }));
    }

    private static void seeFlash(List<Step> steps, int number, String role) {
        waitMark(steps, "a-flash-" + number, 200_000L);
        steps.add(new Step(400L, TaczDevNades::newFlash));
        mark(steps, "a-flash-" + number + "-" + role);
        watch(steps, 4_500L, TaczDevNades::flashed);
    }

    static List<Step> hostSteps() {
        List<Step> steps = open("matenades1", "botnades");

        // Round 1: one enemy near and one mate far, then the other way round
        freeze(steps, 1);
        bought(steps, FLASH);
        bought(steps, FLASH);
        live(steps, 1);
        put(steps, HOST, -7.5, -7.5, -90, 90);
        put(steps, ENEMY, -4.5, -7.5, 90, 22);
        put(steps, MATE_A, 12.5, -7.5, 90, 4);
        steps.add(new Step(800L, client -> { }));
        flashCase(steps, 1, "matenades1", "botnades");
        steps.add(new Step(2_000L, client -> { }));
        put(steps, MATE_A, -4.5, -7.5, 90, 22);
        put(steps, ENEMY, 12.5, -7.5, 90, 4);
        steps.add(new Step(800L, client -> { }));
        flashCase(steps, 2, "matenades1", "botnades");
        waitMark(steps, "a-flashes-1-seen", 30_000L);
        console(steps, 500L, "kill " + ENEMY);

        // Round 2: looking away, and behind a wall
        freeze(steps, 2);
        bought(steps, FLASH);
        bought(steps, FLASH);
        live(steps, 2);
        put(steps, HOST, -7.5, -7.5, -90, 90);
        put(steps, MATE_A, 12.5, 12.5, 0, 0);
        put(steps, ENEMY, -4.5, -7.5, -90, 0);
        steps.add(new Step(800L, client -> { }));
        flashCase(steps, 3, "botnades");
        fill(steps, -6, 0, -11, -6, 2, -5, "minecraft:stone");
        put(steps, ENEMY, -4.5, -7.5, 90, 22);
        steps.add(new Step(800L, client -> { }));
        flashCase(steps, 4, "botnades");
        fill(steps, -6, 0, -11, -6, 2, -5, "minecraft:air");
        waitMark(steps, "a-flashes-2-seen", 30_000L);
        console(steps, 500L, "kill " + ENEMY);

        // Round 3: four grenades and no fifth; a throw with a man in the way, alive and then dead
        freeze(steps, 3);
        bought(steps, DECOY);
        bought(steps, FLASH);
        bought(steps, FLASH);
        bought(steps, SMOKE);
        act(steps, 500L, "refresh", "");
        steps.add(new Step(1_500L, client -> money = CsgoBuyClientState.balance()));
        buyStep(steps, HE);
        act(steps, 800L, "refresh", "");
        steps.add(new Step(1_500L, client -> check("nades-no-fifth-grenade", slot(client, HE) < 0 && CsgoBuyClientState.balance() == money,
                "HE in slot " + slot(client, HE) + ", money " + money + " -> " + CsgoBuyClientState.balance())));
        live(steps, 3);
        put(steps, MATE_A, 12.5, 12.5, 0, 0);
        put(steps, ENEMY, 12.5, -12.5, 0, 0);
        put(steps, HOST, -10.5, -14.5, 0, 30);
        take(steps, FLASH);
        aim(steps, 0.0f, 30.0f);
        hurl(steps, 1_400L, ThrowForce.RIGHT, "reference");
        watch(steps, 2_500L, TaczDevNades::sample);
        steps.add(new Step(0L, client -> { rest = end(); log("a free throw ends at " + rel(rest)); }));
        put(steps, MATE_A, -10.5, -11.7, 0, 0);
        put(steps, HOST, -10.5, -14.5, 0, 30);
        take(steps, FLASH);
        aim(steps, 0.0f, 30.0f);
        hurl(steps, 1_400L, ThrowForce.RIGHT, "at-the-living");
        watch(steps, 2_500L, TaczDevNades::sample);
        steps.add(new Step(0L, client -> check("nades-a-living-man-stops-the-grenade", rest != null && end() != null && end().distanceTo(rest) > 0.5,
                "free " + rel(rest) + ", with him " + rel(end()))));
        console(steps, 300L, "kill " + MATE_A);
        put(steps, HOST, -10.5, -14.5, 0, 30);
        steps.add(new Step(2_500L, client -> { }));
        take(steps, DECOY);
        aim(steps, 0.0f, 30.0f);
        hurl(steps, 1_400L, ThrowForce.RIGHT, "over-the-dead");
        watch(steps, 3_000L, TaczDevNades::sample);
        steps.add(new Step(0L, client -> {
            int guns = 0;
            for (var entity : client.level.entitiesForRendering()) {
                if (entity instanceof ItemEntity item && item.position().distanceTo(new Vec3(baseX - 10.5, baseY, baseZ - 11.7)) < 3.0) guns++;
            }
            Player mate = player(client, MATE_A);
            check("nades-the-dead-and-dropped-guns-turn-nothing", guns > 0 && (mate == null || mate.isSpectator()) && rest != null && end() != null && end().distanceTo(rest) < 0.3,
                    guns + " things lie there, free " + rel(rest) + ", over them " + rel(end()));
        }));
        console(steps, 500L, "kill " + ENEMY);

        // Round 4: the right button alone against the left one
        freeze(steps, 4);
        bought(steps, FLASH);
        bought(steps, FLASH);
        live(steps, 4);
        put(steps, MATE_A, 12.5, 12.5, 0, 0);
        put(steps, ENEMY, 12.5, -12.5, 0, 0);
        put(steps, HOST, -10.5, -14.5, 0, 0);
        take(steps, FLASH);
        aim(steps, 0.0f, 0.0f);
        steps.add(new Step(1_400L, client -> { follow(client); client.options.keyAttack.setDown(true); }));
        steps.add(new Step(400L, client -> client.options.keyAttack.setDown(false)));
        watch(steps, 2_500L, TaczDevNades::sample);
        steps.add(new Step(0L, client -> rest = end()));
        take(steps, FLASH);
        aim(steps, 0.0f, 0.0f);
        steps.add(new Step(1_400L, client -> { follow(client); client.options.keyUse.setDown(true); }));
        steps.add(new Step(400L, client -> client.options.keyUse.setDown(false)));
        watch(steps, 2_500L, TaczDevNades::sample);
        steps.add(new Step(0L, client -> {
            double far = rest == null ? 0.0 : rest.z - (baseZ - 14.5);
            double near = end() == null ? 0.0 : end().z - (baseZ - 14.5);
            check("nades-the-right-button-alone-is-a-short-toss", far > 10.0 && near > 1.0 && near < far * 0.45, String.format(Locale.ROOT, "left %.1f blocks, right %.1f", far, near));
        }));
        console(steps, 500L, "kill " + ENEMY);
        close(steps, "matenades1", "botnades");
        return steps;
    }

    private static void blindAgain(List<Step> steps) {
        steps.add(new Step(4_000L, client -> {
            var ringing = (net.minecraft.client.resources.sounds.SoundInstance) secret(Cs2FlashDeafen.class, null, "ringing");
            check("nades-the-ringing-ends", Cs2FlashDeafen.getVolumeFactor(SoundSource.PLAYERS) == 1.0f && (ringing == null || !client.getSoundManager().isActive(ringing)),
                    "volume " + Cs2FlashDeafen.getVolumeFactor(SoundSource.PLAYERS) + ", ringing " + ringing);
        }));
    }

    static List<Step> mateSteps() {
        List<Step> steps = join("matenades1", "join_t");
        seeFlash(steps, 1, "matenades1");
        steps.add(new Step(0L, client -> { farPeak = peak; farTime = lasted; log("far: " + flash()); }));
        seeFlash(steps, 2, "matenades1");
        steps.add(new Step(0L, client -> {
            check("nades-a-flash-blinds-a-teammate", peak > 0.9f && lasted > 3.0, flash() + " at 3 blocks from the flash of a mate");
            check("nades-a-teammate-far-off-is-blinded-less", farPeak > 0.0f && farPeak < peak - 0.1f && farTime < lasted * 0.6,
                    String.format(Locale.ROOT, "20 blocks %.2f for %.2f s, 3 blocks %s", farPeak, farTime, flash()));
        }));
        leaveScript(steps, "matenades1");
        return steps;
    }

    static List<Step> enemySteps() {
        List<Step> steps = join("botnades", "join_ct");
        seeFlash(steps, 1, "botnades");
        steps.add(new Step(0L, client -> {
            nearPeak = peak;
            nearTime = lasted;
            check("nades-the-ears-ring-after-a-flash", rang && quietest < 0.1f, "ringing " + rang + ", other sounds at " + quietest + ", " + flash());
        }));
        blindAgain(steps);
        seeFlash(steps, 2, "botnades");
        steps.add(new Step(0L, client -> check("nades-a-flash-is-weaker-far-off", nearPeak > 0.9f && peak > 0.0f && peak < nearPeak - 0.1f && lasted < nearTime * 0.6,
                String.format(Locale.ROOT, "3 blocks %.2f for %.2f s, 20 blocks %s", nearPeak, nearTime, flash()))));
        mark(steps, "a-flashes-1-seen");
        seeFlash(steps, 3, "botnades");
        steps.add(new Step(0L, client -> check("nades-a-flash-behind-the-back-is-short", peak > 0.0f && peak < nearPeak && lasted > 0.0 && lasted < nearTime * 0.4,
                String.format(Locale.ROOT, "facing %.2f for %.2f s, turned away %s", nearPeak, nearTime, flash()))));
        seeFlash(steps, 4, "botnades");
        steps.add(new Step(0L, client -> check("nades-a-wall-stops-a-flash", nearPeak > 0.9f && peak == 0.0f && !rang, "without the wall " + nearPeak + ", with it " + flash())));
        mark(steps, "a-flashes-2-seen");
        leaveScript(steps, "botnades");
        return steps;
    }

    // ── Run 2: damage, a smoke from beginning to end, the decoy, a thrower who is gone ──

    private static int vest(Minecraft client) {
        var chest = client.player.getItemBySlot(EquipmentSlot.CHEST);
        String digits = chest.isEmpty() ? "" : chest.getHoverName().getString().replaceAll(".*?(\\d+)$", "$1");
        return digits.matches("\\d+") ? Integer.parseInt(digits) : chest.isEmpty() ? 0 : 100;
    }

    /** The places of the flames of the last fire. */
    private static List<Vec3> flames() {
        List<Vec3> all = new ArrayList<>();
        List<?> fires = (List<?>) secret(FireVisualStore.class, null, "FIRES");
        if (fires.isEmpty()) return all;
        Object shown = fires.getLast();
        Object fire = secret(shown.getClass(), shown, "fire");
        float[] x = (float[]) secret(fire.getClass(), fire, "x");
        float[] y = (float[]) secret(fire.getClass(), fire, "y");
        float[] z = (float[]) secret(fire.getClass(), fire, "z");
        double[] born = (double[]) secret(fire.getClass(), fire, "born");
        for (int i = 0; i < born.length; i++) if (!Double.isNaN(born[i])) all.add(new Vec3(x[i], y[i], z[i]));
        return all;
    }

    private static void intoTheFire(List<Step> steps, String... who) {
        steps.add(new Step(100L, client -> {
            List<Vec3> all = flames();
            if (all.isEmpty()) {
                log("no flame to stand in");
                return;
            }
            Vec3 first = all.getFirst();
            for (String name : who) consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f 0 0", name, first.x, first.y, first.z));
        }));
    }

    /** The thrower drops an HE at his own feet, at -7.5 -8.5, and is gone before it goes off. */
    private static void blast(List<Step> steps, String name) {
        take(steps, HE);
        aim(steps, -90.0f, 90.0f);
        steps.add(new Step(1_400L, client -> { client.player.setXRot(90.0f); check("nades-thrown-" + name, throwHeld(client), "held " + client.player.getMainHandItem()); }));
        steps.add(new Step(200L, client -> consoleNow("tp " + client.player.getScoreboardName() + " " + at(12.5, 0, -14.5) + " 0 0")));
        steps.add(new Step(3_000L, client -> { }));
    }

    private static void feelBlast(List<Step> steps, String mark, Consumer<Minecraft> then) {
        waitMark(steps, mark, 300_000L);
        hurtFrom(steps);
        mark(steps, mark + "-ready");
        watch(steps, 5_000L, TaczDevNades::hurt);
        steps.add(new Step(0L, then));
    }

    private static void hostBlast(List<Step> steps, double victim, String mark) {
        put(steps, HOST, -7.5, -8.5, -90, 90);
        put(steps, ENEMY, -7.5 + victim, -8.5, 90, 0);
        steps.add(new Step(800L, client -> { }));
        mark(steps, mark);
        waitMark(steps, mark + "-ready", 30_000L);
        blast(steps, mark);
    }

    private static void mateBlast(List<Step> steps, double victim, String mark) {
        put(steps, MATE_B, -7.5, -8.5, -90, 90);
        put(steps, ENEMY, -7.5 + victim, -8.5, 90, 0);
        steps.add(new Step(800L, client -> { }));
        mark(steps, mark);
        waitMark(steps, mark + "-ready", 30_000L);
        mark(steps, mark + "-go");
        waitMark(steps, mark + "-thrown", 30_000L);
    }

    private static void beyondNothing(List<Step> steps, double x, double z) {
        put(steps, ENEMY, x, z, 0, 0);
        steps.add(new Step(900L, client -> { }));
    }

    private static int lineOf(Object victimName) {
        var lines = new ArrayList<>((java.util.Collection<?>) secret(CsgoKillFeed.class, null, "LINES"));
        for (int i = lines.size() - 1; i >= 0; i--) if (named(lines.get(i), "victim").contains(String.valueOf(victimName))) return i;
        return -1;
    }

    private static String named(Object line, String field) {
        Object person = secret(line.getClass(), line, field);
        if (person == null) return "";
        Object text = secret(person.getClass(), person, "source");
        return text instanceof net.minecraft.network.chat.Component component ? component.getString() : String.valueOf(text);
    }

    static List<Step> damageHostSteps() {
        List<Step> steps = open("matenades2", "botnades2");

        // Round 1: a smoke from beginning to end; an HE of a man who is dead when it goes off
        freeze(steps, 1);
        bought(steps, SMOKE);
        live(steps, 1);
        put(steps, MATE_B, 12.5, 12.5, 0, 0);
        put(steps, ENEMY, 12.5, -12.5, 0, 0);
        put(steps, HOST, -7.5, -8.5, 0, 90);
        take(steps, SMOKE);
        aim(steps, 0.0f, 90.0f);
        steps.add(new Step(1_400L, client -> { client.player.setXRot(90.0f); smokeFrom = smokeUntil = hiddenAt = seenAgain = 0L; check("nades-thrown-smoke", throwHeld(client), ""); }));
        put(steps, HOST, -7.5, -15.5, 0, 0);
        put(steps, ENEMY, -7.5, -1.5, 180, 0);
        watch(steps, 23_000L, client -> {
            long now = System.currentTimeMillis();
            boolean there = SmokeVisualStore.activeCount() > 0;
            Player enemy = player(client, ENEMY);
            boolean seen = enemy != null && !enemy.isSpectator();
            if (there && smokeFrom == 0L) smokeFrom = now;
            if (!there && smokeFrom != 0L && smokeUntil == 0L) smokeUntil = now;
            if (!there || now - smokeFrom < 3_000L) return;
            if (tick % 40 == 0) log("smoke of " + SmokeVisualStore.largest() + " cells, me " + client.player.position() + ", enemy " + (enemy == null ? "not here" : enemy.position() + (enemy.isSpectator() ? " looks on" : "")));
            if (tick % 40 == 0 && now - smokeFrom < 6_000L) shot(client, "between");
            if (!seen) {
                hiddenAt = now;
                seenAgain = 0L;
            } else if (hiddenAt != 0L && seenAgain == 0L) seenAgain = now;
        });
        steps.add(new Step(0L, client -> {
            double whole = seconds(smokeUntil - smokeFrom);
            check("nades-a-smoke-lasts-about-18-seconds", smokeFrom != 0L && smokeUntil != 0L && whole > 16.5 && whole < 19.5, whole + " s");
            check("nades-a-thinning-smoke-lets-one-see", seenAgain != 0L && smokeUntil != 0L && seenAgain - smokeFrom > 13_000L && smokeUntil - seenAgain > 100L,
                    "hidden until " + seconds(hiddenAt - smokeFrom) + " s, seen at " + seconds(seenAgain - smokeFrom) + " s, gone at " + whole + " s");
        }));
        put(steps, MATE_B, -7.5, 4.5, 0, 40);
        put(steps, ENEMY, -7.5, 7.5, 180, 0);
        put(steps, HOST, 12.5, 4.5, 0, 0);
        console(steps, 300L, "damage " + ENEMY + " 60");
        mark(steps, "b-last-he");
        waitMark(steps, "b-last-he-thrown", 30_000L);
        console(steps, 0L, "kill " + MATE_B);
        steps.add(new Step(4_000L, client -> {
            int own = lineOf(MATE_B);
            int enemy = lineOf(ENEMY);
            String told = enemy < 0 ? "no line" : named(new ArrayList<>((java.util.Collection<?>) secret(CsgoKillFeed.class, null, "LINES")).get(enemy), "killer");
            check("nades-a-dead-mans-grenade-kills", own >= 0 && enemy > own && told.contains(MATE_B), "mate's death is line " + own + ", the enemy's " + enemy + ", killer " + told);
            if (enemy < 0) consoleNow("kill " + ENEMY);
        }));

        // Round 2: an HE at 2 and at 5 blocks on a vest; a molotov in a box of stone, panes and doors
        freeze(steps, 2);
        bought(steps, HE);
        bought(steps, MOLOTOV);
        live(steps, 2);
        put(steps, HOST, 12.5, 12.5, 0, 0);
        put(steps, MATE_B, 12.5, 12.5, 0, 0);
        hostBlast(steps, 2.0, "b-near");
        put(steps, HOST, 12.5, 12.5, 0, 0);
        mateBlast(steps, 5.0, "b-middle");
        // Around the block of -8 -9: stone to +z, panes to +x, shut doors to -z, open to -x
        fill(steps, -12, 0, -7, -6, 2, -7, "minecraft:stone");
        fill(steps, -6, 0, -11, -6, 2, -11, "minecraft:stone");
        fill(steps, -6, 0, -10, -6, 2, -8, "minecraft:glass_pane");
        fill(steps, -12, 0, -11, -7, 0, -11, "minecraft:oak_door[half=lower,facing=north]");
        fill(steps, -12, 1, -11, -7, 1, -11, "minecraft:oak_door[half=upper,facing=north]");
        put(steps, ENEMY, -7.5, -5.5, 180, 0);
        put(steps, HOST, -7.5, -8.5, -90, 90);
        take(steps, MOLOTOV);
        aim(steps, -90.0f, 90.0f);
        steps.add(new Step(1_400L, client -> { client.player.setXRot(90.0f); check("nades-thrown-molotov-in-the-box", throwHeld(client), ""); }));
        steps.add(new Step(200L, client -> consoleNow("tp " + HOST + " " + at(12.5, 0, -14.5) + " 0 0")));
        mark(steps, "b-box");
        steps.add(new Step(1_500L, client -> { }));
        beyondNothing(steps, -5.12, -8.5);
        beyondNothing(steps, -7.5, -10.5);
        steps.add(new Step(0L, client -> {
            List<Vec3> all = flames();
            double sx = baseX - 7.5;
            double sz = baseZ - 8.5;
            long beyond = all.stream().filter(f -> f.z - sz > 1.55 && Math.abs(f.x - sx) <= 2.4 || sz - f.z > 1.7 && Math.abs(f.x - sx) <= 2.4 || f.x - sx > 2.05 && Math.abs(f.z - sz) <= 2.4).count();
            // Flames near enough to reach whoever stands behind the pane or the door, were nothing between
            long near = all.stream().filter(f -> Math.hypot(f.x - (baseX - 5.12), f.z - sz) < 0.83 || Math.hypot(f.x - sx, f.z - (baseZ - 10.5)) < 0.83).count();
            double open = all.stream().mapToDouble(f -> sx - f.x).max().orElse(0.0);
            check("nades-fire-goes-through-no-wall-door-or-pane", all.size() >= 5 && beyond == 0 && open > 2.4, all.size() + " flames, " + beyond + " beyond, " + near + " within reach behind pane or door, " + String.format(Locale.ROOT, "%.1f blocks to the open side", open));
            shot(client, "box");
        }));
        waitMark(steps, "b-box-felt", 30_000L);
        fill(steps, -12, 0, -11, -6, 2, -11, "minecraft:air");
        fill(steps, -6, 0, -11, -6, 2, -7, "minecraft:air");
        fill(steps, -12, 0, -7, -6, 2, -7, "minecraft:air");
        console(steps, 500L, "kill " + ENEMY);

        // Round 3: at 8 blocks and behind a wall; fire on a vest
        freeze(steps, 3);
        bought(steps, HE);
        live(steps, 3);
        put(steps, MATE_B, 12.5, 12.5, 0, 0);
        hostBlast(steps, 8.0, "b-far");
        put(steps, HOST, 12.5, 12.5, 0, 0);
        fill(steps, -6, 0, -11, -6, 2, -6, "minecraft:stone");
        mateBlast(steps, 4.0, "b-wall");
        fill(steps, -6, 0, -11, -6, 2, -6, "minecraft:air");
        put(steps, ENEMY, 12.5, -7.5, 0, 0);
        put(steps, MATE_B, -7.5, -8.5, -90, 90);
        mark(steps, "b-vest-fire");
        waitMark(steps, "b-vest-fire-thrown", 30_000L);
        steps.add(new Step(500L, client -> { }));
        mark(steps, "b-vest-stand");
        intoTheFire(steps, ENEMY);
        waitMark(steps, "b-vest-felt", 30_000L);
        console(steps, 300L, "kill " + ENEMY);

        // Round 4: the decoy with a Desert Eagle; a thrower who loses the line
        freeze(steps, 4);
        bought(steps, DEAGLE);
        bought(steps, DECOY);
        bought(steps, MOLOTOV);
        live(steps, 4);
        put(steps, MATE_B, 12.5, 12.5, 0, 0);
        put(steps, ENEMY, -2.5, -4.5, 90, 0);
        put(steps, HOST, -10.5, -12.5, 0, 30);
        take(steps, DECOY);
        aim(steps, 0.0f, 30.0f);
        mark(steps, "b-decoy");
        waitMark(steps, "b-decoy-ready", 30_000L);
        steps.add(new Step(1_400L, client -> { client.player.setXRot(30.0f); check("nades-thrown-decoy", throwHeld(client), ""); }));
        put(steps, HOST, 12.5, 12.5, 0, 0);
        waitMark(steps, "b-decoy-heard", 60_000L);
        put(steps, ENEMY, 12.5, -7.5, 0, 0);
        put(steps, MATE_B, -7.5, -8.5, -90, 90);
        mark(steps, "b-gone-fire");
        steps.add(new Step(0L, client -> heard.removeIf(line -> line.contains("joined the game"))));
        waitMark(steps, "b-gone", 30_000L);
        steps.add(new Step(800L, client -> { }));
        intoTheFire(steps, HOST, ENEMY);
        mark(steps, "b-gone-stand");
        hurtFrom(steps);
        watch(steps, 1_300L, TaczDevNades::hurt);
        steps.add(new Step(0L, client -> check("nades-the-fire-of-a-man-offline-keeps-the-team-rule", drops.size() >= 3 && biggest() <= 3.0f, "a mate of his loses " + drops + " each time")));
        put(steps, HOST, 12.5, -14.5, 0, 0);
        waitMark(steps, "b-gone-felt", 30_000L);
        put(steps, ENEMY, 12.5, 7.5, 0, 0);
        // Coming back takes longer than the first fire burns: a second one while he is on his way
        take(steps, MOLOTOV);
        aim(steps, 90.0f, 30.0f);
        steps.add(new Step(0L, client -> check("nades-a-fire-while-he-comes-back", throwHeld(client), ""), "he-is-coming", client -> heard(MATE_B + " joined the game"), 90_000L, null));
        waitMark(steps, "b-back", 90_000L);
        console(steps, 500L, "kill " + ENEMY);

        // Round 5: the decoy without any gun; a thrower who leaves the match
        freeze(steps, 5);
        bought(steps, DECOY);
        live(steps, 5);
        put(steps, MATE_B, 12.5, 12.5, 0, 0);
        put(steps, ENEMY, -2.5, -4.5, 90, 0);
        put(steps, HOST, 8.5, 8.5, 0, 0);
        for (int gun = 0; gun < 2; gun++) {
            int place = gun;
            steps.add(new Step(300L, client -> arenaSelect(client, place)));
            steps.add(new Step(1_300L, client -> {
                if (IGun.getIGunOrNull(client.player.getMainHandItem()) == null) return;
                client.player.connection.send(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS, net.minecraft.core.BlockPos.ZERO, net.minecraft.core.Direction.DOWN));
                // As the key does it: the server does not tell who drops something that it is gone
                client.player.getInventory().setItem(client.player.getInventory().getSelectedSlot(), net.minecraft.world.item.ItemStack.EMPTY);
            }));
        }
        put(steps, HOST, -10.5, -12.5, 0, 30);
        take(steps, DECOY);
        aim(steps, 0.0f, 30.0f);
        mark(steps, "b-glock");
        waitMark(steps, "b-glock-ready", 30_000L);
        steps.add(new Step(1_400L, client -> {
            client.player.setXRot(30.0f);
            check("nades-the-thrower-has-no-gun", IGun.getIGunOrNull(client.player.getInventory().getItem(0)) == null && IGun.getIGunOrNull(client.player.getInventory().getItem(1)) == null,
                    gunIdAt(client, 0) + ", " + gunIdAt(client, 1));
            check("nades-thrown-decoy-without-a-gun", throwHeld(client), "");
        }));
        put(steps, HOST, 12.5, 12.5, 0, 0);
        waitMark(steps, "b-glock-heard", 60_000L);
        put(steps, ENEMY, 12.5, -7.5, 0, 0);
        put(steps, MATE_B, -7.5, -8.5, -90, 90);
        mark(steps, "b-leave-fire");
        waitMark(steps, "b-left", 60_000L);
        steps.add(new Step(800L, client -> { }));
        intoTheFire(steps, HOST, ENEMY);
        mark(steps, "b-left-stand");
        hurtFrom(steps);
        watch(steps, 1_300L, TaczDevNades::hurt);
        steps.add(new Step(0L, client -> check("nades-the-fire-of-a-leaver-keeps-the-team-rule", drops.size() >= 3 && biggest() <= 3.0f, "a mate of his loses " + drops + " each time")));
        put(steps, HOST, 12.5, -14.5, 0, 0);
        waitMark(steps, "b-left-felt", 30_000L);
        close(steps, "matenades2", "botnades2");
        return steps;
    }

    private static void mateMolotov(List<Step> steps, String mark) {
        take(steps, MOLOTOV);
        aim(steps, -90.0f, 90.0f);
        waitMark(steps, mark, 300_000L);
        steps.add(new Step(1_400L, client -> { client.player.setXRot(90.0f); check("nades-mate-" + mark.substring(2), throwHeld(client), "held " + client.player.getMainHandItem()); }));
    }

    static List<Step> damageMateSteps() {
        List<Step> steps = join("matenades2", "join_t");
        freeze(steps, 1);
        bought(steps, HE);
        take(steps, HE);
        waitMark(steps, "b-last-he", 200_000L);
        steps.add(new Step(300L, client -> { client.player.setYRot(0.0f); client.player.setXRot(40.0f); }));
        steps.add(new Step(400L, client -> check("nades-mate-threw-he", throwHeld(client), "")));
        mark(steps, "b-last-he-thrown");
        freeze(steps, 2);
        bought(steps, HE);
        waitMark(steps, "b-middle-go", 200_000L);
        blast(steps, "b-middle");
        mark(steps, "b-middle-thrown");
        freeze(steps, 3);
        bought(steps, HE);
        bought(steps, MOLOTOV);
        waitMark(steps, "b-wall-go", 200_000L);
        blast(steps, "b-wall");
        mark(steps, "b-wall-thrown");
        mateMolotov(steps, "b-vest-fire");
        steps.add(new Step(200L, client -> consoleNow("tp " + MATE_B + " " + at(12.5, 0, 12.5) + " 0 0")));
        mark(steps, "b-vest-fire-thrown");
        freeze(steps, 4);
        bought(steps, MOLOTOV);
        mateMolotov(steps, "b-gone-fire");
        steps.add(new Step(500L, client -> backAfter(10)));
        mark(steps, "b-gone");
        goOffline(steps, true, 300L);
        long[] backAt = {0L};
        // It burns for seven seconds, and going and coming takes four or five of them
        steps.add(new Step(0L, client -> check("nades-who-comes-later-sees-the-fire", FireVisualStore.fires() > 0, FireVisualStore.fires() + " fires, " + FireVisualStore.flames() + " flames"),
                "b-sees-the-fire", client -> { if (backAt[0] == 0L) backAt[0] = System.currentTimeMillis(); return FireVisualStore.fires() > 0 || System.currentTimeMillis() - backAt[0] > 5_000L; }, 20_000L, null));
        steps.add(new Step(2_000L, client -> backAfter(60)));
        steps.add(new Step(0L, client -> check("nades-who-comes-back-sees-through-a-mate", client.getCameraEntity() instanceof Player other && other != client.player,
                String.valueOf(client.getCameraEntity()))));
        mark(steps, "b-back");
        freeze(steps, 5);
        bought(steps, MOLOTOV);
        mateMolotov(steps, "b-leave-fire");
        command(steps, 300L, "csgo leave");
        steps.add(new Step(0L, client -> { }, "nades-mate-is-out", client -> !matchActive(), 20_000L, null));
        mark(steps, "b-left");
        leaveScript(steps, "matenades2");
        return steps;
    }

    private static void listen(List<Step> steps) {
        steps.add(new Step(0L, client -> client.getSoundManager().addListener((sound, events, range) -> {
            if (!listening) return;
            if (sound instanceof GunSoundInstance gun && gun.getRegistryName() != null) {
                shots.add(new Sounded(gun.getRegistryName().toString(), sound.getX(), sound.getZ(), System.currentTimeMillis()));
            } else if (sound.getIdentifier().toString().endsWith("entity.generic.explode")) {
                bangs.add(new Sounded(sound.getIdentifier().toString(), sound.getX(), sound.getZ(), System.currentTimeMillis()));
            }
        })));
    }

    private static boolean from(Sounded sound, Vec3 spot) { return spot != null && Math.hypot(sound.x() - spot.x, sound.z() - spot.z) < 1.5; }

    private static void hearDecoy(List<Step> steps, String mark) {
        waitMark(steps, mark, 300_000L);
        steps.add(new Step(0L, client -> { follow(client); shots.clear(); bangs.clear(); listening = true; }));
        mark(steps, mark + "-ready");
        watch(steps, 20_000L, TaczDevNades::sample);
        steps.add(new Step(0L, client -> {
            listening = false;
            log("heard " + shots.size() + " shots, " + shots.stream().map(Sounded::name).distinct().toList() + ", decoy at " + rel(end()));
        }));
    }

    static List<Step> damageEnemySteps() {
        List<Step> steps = join("botnades2", "join_ct");
        listen(steps);
        freeze(steps, 2);
        buyStep(steps, "KEVLAR");
        feelBlast(steps, "b-near", client -> check("nades-he-at-2-blocks-through-a-vest", biggest() >= 40.0f && biggest() <= 50.0f, "lost " + drops + ", vest " + vest(client)));
        feelBlast(steps, "b-middle", client -> check("nades-he-hurts-less-at-5-blocks", biggest() >= 9.0f && biggest() <= 17.0f, "lost " + drops + ", vest " + vest(client)));
        waitMark(steps, "b-box", 100_000L);
        hurtFrom(steps);
        watch(steps, 4_200L, TaczDevNades::hurt);
        steps.add(new Step(0L, client -> check("nades-behind-a-wall-or-pane-nobody-burns", drops.isEmpty(), "lost " + drops)));
        intoTheFire(steps, ENEMY);
        watch(steps, 600L, TaczDevNades::hurt);
        steps.add(new Step(0L, client -> check("nades-that-fire-does-burn", !drops.isEmpty(), "lost " + drops)));
        put(steps, ENEMY, 12.5, -7.5, 0, 0);
        mark(steps, "b-box-felt");

        freeze(steps, 3);
        buyStep(steps, "KEVLAR");
        feelBlast(steps, "b-far", client -> check("nades-he-nearly-nothing-at-8-blocks", biggest() <= 4.0f, "lost " + drops));
        feelBlast(steps, "b-wall", client -> check("nades-a-wall-stops-an-he", drops.isEmpty(), "lost " + drops + " at 4 blocks behind stone"));
        steps.add(new Step(0L, client -> vestBefore = vest(client)));
        waitMark(steps, "b-vest-stand", 60_000L);
        hurtFrom(steps);
        watch(steps, 1_300L, TaczDevNades::hurt);
        steps.add(new Step(0L, client -> check("nades-a-vest-softens-fire", drops.stream().filter(d -> d == 7.0f).count() >= 3 && biggest() == 7.0f && vest(client) > 0,
                "lost " + drops + " (8 without a vest), vest " + vestBefore + " -> " + vest(client))));
        put(steps, ENEMY, 12.5, -7.5, 0, 0);
        mark(steps, "b-vest-felt");

        hearDecoy(steps, "b-decoy");
        steps.add(new Step(0L, client -> {
            Vec3 spot = end();
            var own = shots.stream().filter(s -> from(s, spot) && s.name().contains("deagle")).toList();
            check("nades-a-decoy-shoots-like-the-throwers-pistol", own.size() >= 3, own.size() + " deagle shots from the decoy, all " + shots.stream().map(Sounded::name).distinct().toList());
            var bang = bangs.stream().filter(s -> from(s, spot)).toList();
            check("nades-a-decoy-ends-with-a-bang", !bang.isEmpty() && !own.isEmpty() && bang.getLast().at() - own.getFirst().at() > 10_000L,
                    bang.size() + " bangs there" + (bang.isEmpty() || own.isEmpty() ? "" : ", " + seconds(bang.getLast().at() - own.getFirst().at()) + " s after the first shot"));
        }));
        mark(steps, "b-decoy-heard");
        waitMark(steps, "b-gone-stand", 100_000L);
        hurtFrom(steps);
        watch(steps, 1_300L, TaczDevNades::hurt);
        steps.add(new Step(0L, client -> check("nades-the-fire-of-a-man-offline-still-burns", drops.size() >= 3 && biggest() >= 7.0f, "an enemy of his loses " + drops + " each time")));
        put(steps, ENEMY, 12.5, -7.5, 0, 0);
        mark(steps, "b-gone-felt");

        hearDecoy(steps, "b-glock");
        steps.add(new Step(0L, client -> {
            Vec3 spot = end();
            long own = shots.stream().filter(s -> from(s, spot) && s.name().contains("glock")).count();
            check("nades-a-decoy-without-a-gun-is-a-glock", own >= 3, own + " glock shots from the decoy, all " + shots.stream().map(Sounded::name).distinct().toList());
        }));
        mark(steps, "b-glock-heard");
        waitMark(steps, "b-left-stand", 100_000L);
        hurtFrom(steps);
        watch(steps, 1_300L, TaczDevNades::hurt);
        steps.add(new Step(0L, client -> check("nades-the-fire-of-a-leaver-still-burns", drops.size() >= 3 && biggest() >= 7.0f, "an enemy of his loses " + drops + " each time")));
        put(steps, ENEMY, 12.5, -7.5, 0, 0);
        mark(steps, "b-left-felt");
        leaveScript(steps, "botnades2");
        return steps;
    }

    // ── Run 3: how they fly ──

    /** The first place where the grenade went down and up again. */
    private static Vec3 landing() {
        for (int i = 1; i + 1 < path.size(); i++) {
            Vec3 at = path.get(i);
            if (at.y < baseY + 1.0 && at.y <= path.get(i - 1).y && path.get(i + 1).y > at.y + 0.02) return at;
        }
        return null;
    }

    private static void running(List<Step> steps, String kind, String name, boolean jump) {
        float down = jump ? 20.0f : 0.0f;
        put(steps, HOST, -10.5, -14.5, 0, down);
        take(steps, kind);
        aim(steps, 0.0f, down);
        steps.add(new Step(1_800L, TaczDevNades::follow));
        watch(steps, 3_000L, client -> {
            if (tick == 0) (jump ? client.options.keyJump : client.options.keyUp).setDown(true);
            if (tick == (jump ? 4 : 12)) {
                var held = client.player.getMainHandItem();
                if (held.getItem() instanceof ThrowableCompatItem item) {
                    ThrowableCompatRuntime.throwItemClient(client.player, held, CommonAssetsManager.get().getThrowableIndex(item.getThrowableId(held)), ThrowForce.LEFT);
                }
            }
            if (tick == (jump ? 6 : 16)) (jump ? client.options.keyJump : client.options.keyUp).setDown(false);
            sample(client);
        });
        steps.add(new Step(0L, client -> {
            Vec3 at = landing();
            log(name + " lands at " + rel(at));
            if (at != null) landings.add(at);
        }));
    }

    private static void sameSpot(List<Step> steps, String name) {
        steps.add(new Step(0L, client -> {
            double spread = 0.0;
            for (Vec3 a : landings) for (Vec3 b : landings) spread = Math.max(spread, a.distanceTo(b));
            check(name, landings.size() == 3 && spread < 1.0, landings.stream().map(TaczDevNades::rel).toList() + ", " + String.format(Locale.ROOT, "%.2f blocks apart", spread));
        }));
    }

    static List<Step> flightHostSteps() {
        List<Step> steps = open("botnades3");

        // Round 1: off a wall, a molotov into a wall, over a wall
        freeze(steps, 1);
        bought(steps, FLASH);
        bought(steps, MOLOTOV);
        bought(steps, DECOY);
        live(steps, 1);
        put(steps, ENEMY, 12.5, 12.5, 0, 0);
        fill(steps, -14, 0, -9, -7, 3, -9, "minecraft:stone");
        put(steps, HOST, -10.5, -13.5, 0, 0);
        take(steps, FLASH);
        aim(steps, 0.0f, 0.0f);
        hurl(steps, 1_400L, ThrowForce.LEFT, "at-the-wall");
        watch(steps, 2_500L, TaczDevNades::sample);
        steps.add(new Step(0L, client -> {
            double wall = baseZ - 9;
            double far = path.stream().mapToDouble(p -> p.z).max().orElse(0.0);
            Vec3 at = end();
            check("nades-a-grenade-bounces-back-off-a-wall", at != null && far < wall && far > wall - 1.2 && at.z < far - 1.0 && Math.abs(at.x - (baseX - 10.5)) < 0.5,
                    "nearest to the wall at z " + String.format(Locale.ROOT, "%.2f", far - baseZ) + ", ends at " + rel(at));
        }));
        put(steps, HOST, -10.5, -13.5, 0, 0);
        take(steps, MOLOTOV);
        aim(steps, 0.0f, 0.0f);
        hurl(steps, 1_400L, ThrowForce.LEFT, "molotov-at-the-wall");
        burnedEarly = false;
        watch(steps, 500L, client -> {
            sample(client);
            if (tick < 5) burnedEarly |= FireVisualStore.fires() > 0;
        });
        put(steps, HOST, 12.5, -14.5, 0, 0);
        watch(steps, 1_800L, TaczDevNades::sample);
        steps.add(new Step(0L, client -> {
            double wall = baseZ - 9;
            double far = path.stream().mapToDouble(p -> p.z).max().orElse(0.0);
            List<Vec3> all = flames();
            boolean flat = all.stream().allMatch(f -> f.y > baseY - 0.2 && f.y < baseY + 0.2 && f.z < wall);
            check("nades-a-molotov-burns-only-on-the-floor-below-a-wall", !burnedEarly && !all.isEmpty() && flat && far > wall - 1.2 && end() != null && end().z < far - 0.5,
                    all.size() + " flames, all flat before the wall " + flat + ", the bottle came within " + String.format(Locale.ROOT, "%.2f", wall - far) + " and ended at " + rel(end()));
        }));
        fill(steps, -14, 0, -9, -7, 3, -9, "minecraft:air");
        fill(steps, -13, 0, -6, -2, 2, -6, "minecraft:stone");
        put(steps, ENEMY, -7.5, 0.5, 180, 0);
        put(steps, HOST, -7.5, -8.5, 0, -55);
        take(steps, DECOY);
        aim(steps, 0.0f, -55.0f);
        mark(steps, "c-over");
        waitMark(steps, "c-over-ready", 30_000L);
        hurl(steps, 1_400L, ThrowForce.BOTH, "over-the-wall");
        waitMark(steps, "c-over-seen", 30_000L);
        fill(steps, -13, 0, -6, -2, 2, -6, "minecraft:air");
        console(steps, 500L, "kill " + ENEMY);

        // Round 2: a molotov straight up; three throws out of a run
        freeze(steps, 2);
        bought(steps, MOLOTOV);
        bought(steps, FLASH);
        bought(steps, FLASH);
        bought(steps, DECOY);
        live(steps, 2);
        put(steps, ENEMY, 12.5, 12.5, 0, 0);
        put(steps, HOST, -10.5, -14.5, 0, -85);
        take(steps, MOLOTOV);
        aim(steps, 0.0f, -85.0f);
        hurl(steps, 1_400L, ThrowForce.LEFT, "straight-up");
        watch(steps, 3_500L, TaczDevNades::sample);
        steps.add(new Step(0L, client -> {
            double flew = seconds(flewUntil - flewFrom);
            Vec3 at = end();
            check("nades-a-molotov-bursts-in-the-air-after-2-seconds", at != null && flew > 1.5 && flew < 2.6 && at.y > baseY + 5 && FireVisualStore.fires() == 0,
                    flew + " s in the air, last at " + rel(at) + ", " + FireVisualStore.fires() + " fires");
        }));
        steps.add(new Step(0L, client -> landings.clear()));
        running(steps, FLASH, "run 1", false);
        running(steps, FLASH, "run 2", false);
        running(steps, DECOY, "run 3", false);
        sameSpot(steps, "nades-run-throws-land-on-one-spot");
        console(steps, 500L, "kill " + ENEMY);

        // Round 3: three jump throws
        freeze(steps, 3);
        bought(steps, FLASH);
        bought(steps, FLASH);
        bought(steps, DECOY);
        live(steps, 3);
        put(steps, ENEMY, 12.5, 12.5, 0, 0);
        steps.add(new Step(0L, client -> landings.clear()));
        running(steps, FLASH, "jump 1", true);
        running(steps, FLASH, "jump 2", true);
        running(steps, DECOY, "jump 3", true);
        sameSpot(steps, "nades-jump-throws-land-on-one-spot");
        console(steps, 500L, "kill " + ENEMY);
        close(steps, "botnades3");
        return steps;
    }

    static List<Step> flightEnemySteps() {
        List<Step> steps = join("botnades3", "join_ct");
        waitMark(steps, "c-over", 300_000L);
        // An enemy is sent for one more second after he was last seen.
        steps.add(new Step(2_500L, client -> {
            follow(client);
            seenWithoutThrower = inTheOpen = false;
            check("nades-the-thrower-behind-the-wall-is-not-sent", player(client, HOST) == null, String.valueOf(player(client, HOST)));
        }));
        mark(steps, "c-over-ready");
        watch(steps, 4_500L, client -> {
            sample(client);
            if (flying == null || flying.isRemoved() || player(client, HOST) != null) return;
            seenWithoutThrower = true;
            inTheOpen |= client.level.clip(new ClipContext(client.player.getEyePosition(), flying.position(), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, client.player)).getType() == HitResult.Type.MISS;
        });
        steps.add(new Step(0L, client -> check("nades-a-grenade-over-a-wall-is-seen-its-thrower-not", seenWithoutThrower && inTheOpen,
                "grenade without the thrower " + seenWithoutThrower + ", with a free line to it " + inTheOpen + ", " + path.size() + " places")));
        mark(steps, "c-over-seen");
        leaveScript(steps, "botnades3");
        return steps;
    }
}
