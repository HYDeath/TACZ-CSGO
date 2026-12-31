package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import cn.sh1rocu.tacz.mixin.accessor.HudAccessor;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.entity.ShootResult;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.client.gameplay.KnifeGunClient;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoCalls;
import com.tacz.guns.csgo.client.CsgoMatchEndScreen;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.csgo.client.CsgoPage;
import com.tacz.guns.csgo.client.CsgoRoomState;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * The course of a match and leaving it. Five runs:
 * rounds, materounds1, botrounds: lost line in the lobby, a closed room, what a match takes off somebody, freeze time, the pause after a round, three minutes without a line.
 * rounds2, materounds2, botrounds2: joining in the middle, leaving dead, being put out, watchers, trespassers, the buttons of the match page.
 * rounds3, botrounds3: a draw, two overtimes, the timeouts of an overtime, the words at the start of a round.
 * rounds4, materounds4, botrounds4: team deathmatch with guns and grenades, joining it in the middle.
 * rounds5, materounds5, botrounds5: a dropped gun, a pause and a lost line while the warm-up ends.
 */
final class TaczDevRounds {
    static final String ROOM = "roundsroom";
    static final String HOST = "TaczSelfCheck";
    static final String ENEMY = "TaczBot";
    private static final String MATE1 = TaczDevSelfCheck.mate("materounds1");
    private static final String MATE2 = TaczDevSelfCheck.mate("materounds2");
    private static final String MATE4 = TaczDevSelfCheck.mate("materounds4");
    private static final String HE = "lrtactical:m67";
    private static final String AK = "cs2_wt:ak47";
    /** Outside of the map, on a floor of its own: where the others come from. */
    private static final double[] MATE_HOME = {28.5, 0, 0.5};
    private static final double[] BOT_HOME = {30.5, 0, 3.5};

    private static int played;
    private static int score;
    private static long since;
    private static long botGone;
    private static float before;
    private static int rounds;
    private static Vec3 spot;
    private static Object lastResult;

    private TaczDevRounds() {}

    // ══ helpers ══

    static void when(List<Step> steps, String label, Predicate<Minecraft> gate, long most, Consumer<Minecraft> then) {
        steps.add(new Step(0L, then, label, gate, most, client -> arenaAction("refresh", "")));
    }

    static void step(List<Step> steps, long delay, Consumer<Minecraft> action) { steps.add(new Step(delay, action)); }

    private static void tpNow(String who, double x, double y, double z, float yaw, float pitch) {
        consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f %.1f %.1f", who, baseX + x, baseY + y, baseZ + z, yaw, pitch));
    }

    static void put(List<Step> steps, String who, double x, double y, double z, float yaw, float pitch) {
        step(steps, 300L, client -> tpNow(who, x, y, z, yaw, pitch));
    }

    private static double from(Minecraft client, double[] at) {
        return Math.hypot(client.player.getX() - baseX - at[0], client.player.getZ() - baseZ - at[2]);
    }

    static String where(Minecraft client) {
        return String.format(Locale.ROOT, "%.1f %.1f %.1f, spectator %s, %d diamonds", client.player.getX() - baseX, client.player.getY() - baseY,
                client.player.getZ() - baseZ, client.player.isSpectator(), diamonds(client));
    }

    private static int diamonds(Minecraft client) {
        int count = 0;
        for (int i = 0; i < client.player.getInventory().getContainerSize(); i++) {
            var stack = client.player.getInventory().getItem(i);
            if (stack.is(Items.DIAMOND)) count += stack.getCount();
        }
        return count;
    }

    /** Out of the match, in survival, with what he came with and nothing of the match. */
    static boolean own(Minecraft client) {
        return !matchActive() && !client.player.isSpectator() && diamonds(client) == 7 && IGun.getIGunOrNull(client.player.getInventory().getItem(1)) == null;
    }

    static Player player(Minecraft client, String name) {
        for (Player other : client.level.players()) if (other.getScoreboardName().equals(name)) return other;
        return null;
    }

    private static void aimAt(Minecraft client, String name, double height) {
        Player other = player(client, name);
        if (other == null) return;
        double dx = other.getX() - client.player.getX();
        double dy = other.getY() + height - client.player.getEyeY();
        double dz = other.getZ() - client.player.getZ();
        client.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
        client.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
    }

    private static int side(Minecraft client) { return CsgoMatchHudState.isCounterTerrorist(client.player.getUUID()) ? 1 : 0; }

    private static int total() { return CsgoMatchHudState.tScore() + CsgoMatchHudState.ctScore(); }

    private static String calls() {
        var state = CsgoCalls.state();
        return state.now() + " of " + state.side() + ", left T " + state.timeouts()[0] + " CT " + state.timeouts()[1] + ", next " + state.next();
    }

    private static CsgoMatchEndScreen.Result result() { return (CsgoMatchEndScreen.Result) secret(CsgoMatchEndScreen.class, null, "last"); }

    static int slot(Minecraft client, String id) {
        for (int i = 0; i < 9; i++) if (isThrowable(client.player.getInventory().getItem(i), id) || id.equals(gunIdAt(client, i))) return i;
        return -1;
    }

    /** The host builds the map and a floor beside it, and gives everybody seven diamonds to lose. */
    static void prepare(List<Step> steps, String prefix, String[] roles, String[] names, double[][] homes) {
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        step(steps, 500L, client -> client.player.connection.sendCommand("fill " + (baseX + 24) + " " + (baseY - 1) + " " + (baseZ - 6) + " "
                + (baseX + 34) + " " + (baseY - 1) + " " + (baseZ + 6) + " minecraft:stone"));
        step(steps, 500L, client -> client.player.connection.sendCommand("fill " + (baseX + 24) + " " + baseY + " " + (baseZ - 6) + " "
                + (baseX + 34) + " " + (baseY + 4) + " " + (baseZ + 6) + " minecraft:air"));
        for (String who : roles) waitMark(steps, who + "-online", 400_000L);
        console(steps, 300L, "gamemode survival " + HOST);
        console(steps, 100L, "clear " + HOST);
        console(steps, 300L, "give " + HOST + " minecraft:diamond 7");
        put(steps, HOST, 0.5, 0, 0.5, 0, 0);
        for (int i = 0; i < names.length; i++) {
            String name = names[i];
            double[] home = homes[i];
            console(steps, 200L, "gamemode survival " + name);
            console(steps, 100L, "clear " + name);
            console(steps, 300L, "give " + name + " minecraft:diamond 7");
            put(steps, name, home[0], home[1], home[2], 0, 0);
        }
        mark(steps, prefix + "-set");
    }

    static void arrive(List<Step> steps, String role, String prefix) {
        mark(steps, role + "-online");
        waitMark(steps, prefix + "-set", 500_000L);
        sameBase(steps);
    }

    static void sit(List<Step> steps, String side) {
        act(steps, 1_000L, side, ROOM);
        act(steps, 3_000L, "ready", "");
    }

    static void create(List<Step> steps, String mode, int target, int stake) {
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|" + mode + "|2|10|" + target + "|" + stake + "|false|true|true|selftest");
        act(steps, 1_500L, "team_t", "");
    }

    /** The round of this number is in this phase; the number is kept for the next one. */
    static void phase(List<Step> steps, int round, String phase) {
        steps.add(waitPhase(round, phase, 150_000L));
    }

    /** One side dies, and the round counts. */
    private static void end(List<Step> steps, String label, String victim) {
        step(steps, 800L, client -> score = total());
        console(steps, 0L, "kill " + victim);
        when(steps, label, client -> total() > score, 15_000L, client -> log(label + " " + CsgoMatchHudState.tScore() + " : " + CsgoMatchHudState.ctScore()));
    }

    private static void walk(List<Step> steps, String name, boolean frozen) {
        step(steps, 800L, client -> client.player.setYRot(0.0f));
        step(steps, 500L, client -> { spot = client.player.position(); client.options.keyUp.setDown(true); });
        step(steps, frozen ? 2_000L : 1_200L, client -> {
            client.options.keyUp.setDown(false);
            double went = Math.hypot(client.player.getX() - spot.x, client.player.getZ() - spot.z);
            String wanted = frozen ? "FREEZE" : "LIVE";
            check(name, wanted.equals(CsgoMatchHudState.phase()) && (frozen ? went < 0.3 : went > 3.0), String.format(Locale.ROOT, "went %.2f in %s", went, CsgoMatchHudState.phase()));
        });
    }

    // ══ run 1: rounds, materounds1, botrounds ══

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        prepare(steps, "rounds", new String[]{"materounds1", "botrounds"}, new String[]{MATE1, ENEMY}, new double[][]{MATE_HOME, BOT_HOME});
        create(steps, "DEFUSAL", 13, 0);
        mark(steps, "rounds-room");

        // A lost line in the lobby
        waitMark(steps, "rounds-lobby-gone", 90_000L);
        step(steps, 3_000L, client -> arenaAction("refresh", ""));
        step(steps, 800L, client -> {
            var room = CsgoRoomState.room();
            check("rounds-the-lobby-lets-him-go", room != null && room.members().stream().noneMatch(member -> member.name().equals(ENEMY)), room == null ? "no room" : String.valueOf(room.members()));
        });
        waitMark(steps, "rounds-ready1", 90_000L);
        hostStart(steps, "rounds-first-runs");
        phase(steps, 1, "LIVE");
        mark(steps, "rounds-first-live");
        waitMark(steps, "rounds-first-gone", 30_000L);
        command(steps, 3_000L, "csgo admin close " + ROOM);
        waitMark(steps, "rounds-bot-back", 120_000L);

        // The second match: what was left of the first one must not touch it
        console(steps, 300L, "attribute " + ENEMY + " minecraft:scale base set 2");
        console(steps, 100L, "attribute " + ENEMY + " minecraft:max_health base set 30");
        console(steps, 100L, "effect give " + ENEMY + " minecraft:speed infinite 1");
        create(steps, "DEFUSAL", 13, 0);
        mark(steps, "rounds-room2");
        waitMark(steps, "rounds-ready-materounds1", 90_000L);
        waitMark(steps, "rounds-ready-botrounds", 90_000L);
        hostStart(steps, "rounds-second-runs");

        phase(steps, 1, "FREEZE");
        step(steps, 1_500L, client -> {
            Player mate = player(client, MATE1);
            double[] spawn = {0.5, 0, -10.0};
            double own = from(client, spawn);
            double his = mate == null ? 99 : Math.hypot(mate.getX() - baseX - spawn[0], mate.getZ() - baseZ - spawn[2]);
            double apart = mate == null ? 0 : mate.distanceTo(client.player);
            check("rounds-spawns-are-spread", own <= 2.2 && his <= 2.2 && apart >= 0.8, String.format(Locale.ROOT, "%.2f and %.2f from the spawn, %.2f apart", own, his, apart));
        });
        walk(steps, "rounds-no-walking-in-the-freeze-time", true);
        phase(steps, 1, "LIVE");
        walk(steps, "rounds-walking-in-the-round", false);

        // Shooting after the end, and how long the end lasts
        put(steps, HOST, 0.5, 0, -12.0, 0, 0);
        put(steps, MATE1, 0.5, 0, -8.0, 180, 0);
        step(steps, 500L, client -> { arenaSelect(client, 1); score = total(); rounds = CsgoMatchHudState.roundNumber(); });
        step(steps, 1_300L, client -> aimAt(client, MATE1, 1.0));
        console(steps, 200L, "kill " + ENEMY);
        when(steps, "rounds-won", client -> total() > score, 10_000L, client -> { since = System.currentTimeMillis(); aimAt(client, MATE1, 1.0); });
        step(steps, 300L, client -> {
            int loaded = heldRounds(client);
            ShootResult shot = IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot();
            before = loaded;
            check("rounds-a-shot-after-the-end", shot == ShootResult.SUCCESS && !"FREEZE".equals(CsgoMatchHudState.phase()), shot + " in " + CsgoMatchHudState.phase());
        });
        step(steps, 600L, client -> check("rounds-the-shot-takes-a-round", heldRounds(client) == before - 1, before + " -> " + heldRounds(client)));
        mark(steps, "rounds-shot");
        when(steps, "rounds-next-freeze", client -> CsgoMatchHudState.roundNumber() > rounds && "FREEZE".equals(CsgoMatchHudState.phase()), 20_000L, client -> {
            long took = System.currentTimeMillis() - since;
            check("rounds-the-pause-after-a-round", took > 6_200L && took < 7_800L, took + " ms");
        });

        // Three minutes without a line
        phase(steps, 2, "LIVE");
        mark(steps, "rounds-mate-may-go");
        waitMark(steps, "rounds-mate-goes", 30_000L);
        step(steps, 0L, client -> since = System.currentTimeMillis());
        step(steps, 3_000L, client -> check("rounds-a-lost-line-has-three-minutes", matchActive() && CsgoMatchHudState.terrorists().size() == 2 && heard("3 分钟内可重连"),
                CsgoMatchHudState.terrorists().size() + " T"));
        when(steps, "rounds-mate-removed", client -> CsgoMatchHudState.terrorists().size() < 2 || System.currentTimeMillis() - since > 205_000L, 230_000L, client -> {
            long took = System.currentTimeMillis() - since;
            check("rounds-removed-after-three-minutes", took > 176_000L && took < 192_000L && heard("超时未重连"), took + " ms");
        });
        step(steps, 2_000L, client -> check("rounds-the-match-goes-on-without-him", matchActive() && CsgoMatchHudState.terrorists().size() == 1 && CsgoMatchHudState.counterTerrorists().size() == 1,
                CsgoMatchHudState.terrorists().size() + " and " + CsgoMatchHudState.counterTerrorists().size()));
        mark(steps, "rounds-timed-out");
        waitMark(steps, "rounds-bot-checked", 60_000L);
        waitMark(steps, "rounds-mate-back", 90_000L);
        command(steps, 500L, "csgo admin close " + ROOM);
        mark(steps, "rounds-over");
        waitMark(steps, "rounds-bot-done", 60_000L);
        console(steps, 200L, "attribute " + ENEMY + " minecraft:scale base set 1");
        console(steps, 100L, "attribute " + ENEMY + " minecraft:max_health base set 20");
        console(steps, 100L, "effect clear " + ENEMY);
        step(steps, 2_000L, client -> { });
        return steps;
    }

    static List<Step> mateSteps() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "materounds1", "rounds");
        waitMark(steps, "rounds-room2", 500_000L);
        sit(steps, "join_t");
        mark(steps, "rounds-ready-materounds1");
        waitMark(steps, "rounds-shot", 200_000L);
        step(steps, 400L, client -> check("rounds-after-the-end-a-shot-still-hurts", client.player.isAlive() && client.player.getHealth() < client.player.getMaxHealth(),
                "health " + client.player.getHealth()));
        waitMark(steps, "rounds-mate-may-go", 90_000L);
        mark(steps, "rounds-mate-goes");
        goOffline(steps, true, 195_000L);
        step(steps, 6_000L, client -> {
            check("rounds-back-too-late-has-his-things", own(client), where(client));
            check("rounds-back-too-late-is-home", from(client, MATE_HOME) < 3.0, where(client));
        });
        mark(steps, "rounds-mate-back");
        waitMark(steps, "rounds-over", 200_000L);
        return steps;
    }

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "botrounds", "rounds");
        waitMark(steps, "rounds-room", 90_000L);
        step(steps, 500L, client -> spot = client.player.position());
        act(steps, 500L, "join_ct", ROOM);
        step(steps, 3_000L, client -> log("in the lobby at " + where(client)));
        mark(steps, "rounds-lobby-gone");
        goOffline(steps, true, 7_000L);
        step(steps, 4_000L, client -> check("rounds-back-to-the-lobby-nothing-is-lost", own(client) && client.player.position().distanceTo(spot) < 2.0, where(client)));

        sit(steps, "join_ct");
        mark(steps, "rounds-ready1");
        waitMark(steps, "rounds-first-live", 120_000L);
        step(steps, 500L, client -> botGone = System.currentTimeMillis());
        mark(steps, "rounds-first-gone");
        goOffline(steps, true, 20_000L);
        step(steps, 8_000L, client -> check("rounds-a-room-closed-meanwhile-gives-all-back", own(client), where(client)));
        mark(steps, "rounds-bot-back");

        waitMark(steps, "rounds-room2", 90_000L);
        step(steps, 500L, client -> check("rounds-outside-values-are-set", client.player.getScale() == 2.0f && client.player.getMaxHealth() == 30.0f && !client.player.getActiveEffects().isEmpty(),
                "scale " + client.player.getScale() + ", max " + client.player.getMaxHealth() + ", effects " + client.player.getActiveEffects()));
        sit(steps, "join_ct");
        mark(steps, "rounds-ready-botrounds");
        phase(steps, 1, "FREEZE");
        step(steps, 2_000L, client -> {
            check("rounds-the-size-is-normal", client.player.getScale() == 1.0f, "scale " + client.player.getScale());
            check("rounds-health-is-100", client.player.getMaxHealth() == 100.0f && client.player.getHealth() == 100.0f, client.player.getHealth() + " of " + client.player.getMaxHealth());
            check("rounds-no-potion-comes-along", client.player.getActiveEffects().isEmpty(), String.valueOf(client.player.getActiveEffects()));
        });
        waitMark(steps, "rounds-timed-out", 400_000L);
        step(steps, 1_000L, client -> {
            long after = System.currentTimeMillis() - botGone;
            check("rounds-an-old-timer-puts-nobody-out", after > 185_000L && matchActive() && side(client) == 1 && CsgoMatchHudState.counterTerrorists().size() == 1,
                    after + " ms after the line was lost in the closed room, match " + matchActive());
        });
        mark(steps, "rounds-bot-checked");
        waitMark(steps, "rounds-over", 120_000L);
        when(steps, "rounds-bot-out", client -> !matchActive(), 30_000L, client -> { });
        step(steps, 3_000L, client -> {
            check("rounds-the-size-comes-back", client.player.getScale() == 2.0f, "scale " + client.player.getScale());
            check("rounds-the-own-health-comes-back", client.player.getMaxHealth() == 30.0f, "max " + client.player.getMaxHealth());
            check("rounds-the-potion-comes-back", !client.player.getActiveEffects().isEmpty(), String.valueOf(client.player.getActiveEffects()));
        });
        mark(steps, "rounds-bot-done");
        return steps;
    }

    // ══ run 2: rounds2, materounds2, botrounds2 ══

    static List<Step> hostSteps2() {
        List<Step> steps = new ArrayList<>();
        prepare(steps, "rounds2", new String[]{"materounds2", "botrounds2"}, new String[]{MATE2, ENEMY}, new double[][]{MATE_HOME, BOT_HOME});
        create(steps, "DEFUSAL", 13, 0);
        mark(steps, "rounds-2-room");
        waitMark(steps, "rounds-2-bot-ready", 90_000L);
        hostStart(steps, "rounds-2-runs");
        phase(steps, 1, "LIVE");
        mark(steps, "rounds-2-join");
        waitMark(steps, "rounds-2-mate-waited", 90_000L);
        end(steps, "rounds-2-r1", ENEMY);

        // Leaves while dead
        phase(steps, 2, "LIVE");
        console(steps, 1_000L, "kill " + MATE2);
        step(steps, 1_500L, client -> { });
        mark(steps, "rounds-2-mate-dead");
        waitMark(steps, "rounds-2-mate-left", 30_000L);
        end(steps, "rounds-2-r2", ENEMY);
        phase(steps, 3, "LIVE");
        mark(steps, "rounds-2-r3");
        waitMark(steps, "rounds-2-mate-again", 40_000L);
        end(steps, "rounds-2-r3-over", ENEMY);

        // A knife in the back at the start of a round
        phase(steps, 4, "LIVE");
        step(steps, 0L, client -> {
            tpNow(HOST, 0.5, 0, -10.5, 0, 0);
            tpNow(MATE2, 0.5, 0, -11.6, 0, 0);
        });
        mark(steps, "rounds-2-stab");

        // What is left: the watcher, the trespasser, the buttons of the match page
        waitMark(steps, "rounds-2-watched", 90_000L);
        step(steps, 2_000L, client -> check("rounds-2-the-match-goes-on-without-a-watcher", matchActive() && total() >= 3, "round " + CsgoMatchHudState.roundNumber()));
        mark(steps, "rounds-2-host-saw");
        waitMark(steps, "rounds-2-trespassed", 60_000L);
        mark(steps, "rounds-2-bot-pauses");
        waitMark(steps, "rounds-2-bot-paused", 30_000L);
        step(steps, 500L, client -> { lastResult = result(); client.player.connection.sendCommand("csgo gui"); });
        step(steps, 2_000L, client -> check("rounds-2-the-surrender-button", TaczClientAccess.screen(client) instanceof CsgoPage page && page.press("发起投降", false),
                "screen " + TaczClientAccess.screen(client) + ", may " + CsgoCalls.state().maySurrender()));
        step(steps, 500L, client -> TaczClientAccess.setScreen(client, null));
        step(steps, 6_000L, client -> {
            var end = result();
            check("rounds-2-the-button-gives-up", heard("投降，比赛结束") && end != null && end != lastResult && end.winner() != end.viewer(), String.valueOf(end));
        });
        when(steps, "rounds-2-left", client -> !matchActive(), 60_000L, client -> { });
        command(steps, 1_000L, "csgo admin close " + ROOM);
        mark(steps, "rounds-2-over");
        console(steps, 500L, "op " + MATE2);
        return steps;
    }

    static List<Step> mateSteps2() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "materounds2", "rounds2");

        // Joins in the middle and loses the line while waiting
        waitMark(steps, "rounds-2-join", 200_000L);
        act(steps, 500L, "join_t", ROOM);
        step(steps, 4_000L, client -> check("rounds-2-joining-in-the-middle-waits", matchActive() && client.player.isSpectator(), where(client)));
        goOffline(steps, true, 5_000L);
        step(steps, 4_000L, client -> check("rounds-2-the-waiting-one-is-back-waiting", matchActive() && client.player.isSpectator(), where(client)));
        mark(steps, "rounds-2-mate-waited");
        phase(steps, 2, "FREEZE");
        step(steps, 2_000L, client -> check("rounds-2-the-waiting-one-plays-the-next-round", !client.player.isSpectator() && client.player.isAlive()
                && IGun.getIGunOrNull(client.player.getInventory().getItem(1)) != null && from(client, MATE_HOME) > 10.0, where(client)));

        // Leaves while dead: the next round must not fetch him
        waitMark(steps, "rounds-2-mate-dead", 90_000L);
        command(steps, 500L, "csgo leave");
        step(steps, 4_000L, client -> check("rounds-2-leaving-dead-gives-all-back", own(client) && from(client, MATE_HOME) < 3.0, where(client)));
        mark(steps, "rounds-2-mate-left");
        waitMark(steps, "rounds-2-r3", 90_000L);
        step(steps, 1_000L, client -> check("rounds-2-the-dead-leaver-stays-away", own(client) && from(client, MATE_HOME) < 3.0, where(client)));
        act(steps, 500L, "join_t", ROOM);
        step(steps, 3_000L, client -> log("joined again " + where(client)));
        mark(steps, "rounds-2-mate-again");

        // The knife, and what comes after it
        phase(steps, 4, "FREEZE");
        step(steps, 2_000L, client -> arenaSelect(client, 2));
        waitMark(steps, "rounds-2-stab", 60_000L);
        step(steps, 900L, client -> { aimAt(client, HOST, 1.1); log("stab " + KnifeGunClient.swing(KnifeGunClient.HEAVY)); });
        step(steps, 8_000L, client -> check("rounds-2-the-knife-puts-him-out", !matchActive() && heard("因为伤害队友被请出比赛"), where(client)));
        act(steps, 3_000L, "join_t", ROOM);
        step(steps, 3_000L, client -> check("rounds-2-who-was-put-out-may-not-play-again", !matchActive() && !client.player.isSpectator() && heard("你被请出过这个房间"), where(client)));
        act(steps, 500L, "join_ct", ROOM);
        step(steps, 3_000L, client -> check("rounds-2-not-on-the-other-side-either", !matchActive() && !client.player.isSpectator(), where(client)));

        // Watching, losing the line while watching, leaving as the last watcher
        act(steps, 500L, "spectate", ROOM);
        step(steps, 4_000L, client -> check("rounds-2-who-was-put-out-may-watch", client.player.isSpectator(), where(client)));
        goOffline(steps, true, 6_000L);
        step(steps, 6_000L, client -> check("rounds-2-a-watcher-who-was-gone-is-home", !client.player.isSpectator() && diamonds(client) == 7 && from(client, MATE_HOME) < 3.0, where(client)));
        act(steps, 500L, "spectate", ROOM);
        step(steps, 4_000L, client -> check("rounds-2-watches-again", client.player.isSpectator(), where(client)));
        command(steps, 500L, "csgo leave");
        step(steps, 4_000L, client -> check("rounds-2-the-last-watcher-is-home", !client.player.isSpectator() && diamonds(client) == 7 && from(client, MATE_HOME) < 3.0, where(client)));
        mark(steps, "rounds-2-watched");

        // Not in the match and not an admin: inside the map he only watches
        waitMark(steps, "rounds-2-host-saw", 30_000L);
        console(steps, 200L, "deop " + MATE2);
        put(steps, MATE2, 30.5, 0, 0.5, 0, 0);
        nudge(steps);
        put(steps, MATE2, 5.5, 0, 5.5, 0, 0);
        nudge(steps);
        step(steps, 2_000L, client -> check("rounds-2-a-trespasser-only-watches", client.player.isSpectator(), where(client)));
        put(steps, MATE2, 30.5, 0, 0.5, 0, 0);
        nudge(steps);
        step(steps, 2_000L, client -> check("rounds-2-outside-he-is-himself-again", !client.player.isSpectator() && diamonds(client) == 7 && client.gameMode.getPlayerMode() == net.minecraft.world.level.GameType.SURVIVAL, where(client)));
        console(steps, 200L, "op " + MATE2);
        mark(steps, "rounds-2-trespassed");
        waitMark(steps, "rounds-2-over", 120_000L);
        return steps;
    }

    /** The server looks at somebody when he moves into another block, not when the console puts him there. */
    private static void nudge(List<Step> steps) {
        step(steps, 800L, client -> { client.player.setYRot(0.0f); client.options.keyUp.setDown(true); });
        step(steps, 500L, client -> client.options.keyUp.setDown(false));
    }

    static List<Step> enemySteps2() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "botrounds2", "rounds2");
        waitMark(steps, "rounds-2-room", 90_000L);
        sit(steps, "join_ct");
        mark(steps, "rounds-2-bot-ready");
        waitMark(steps, "rounds-2-bot-pauses", 400_000L);
        command(steps, 500L, "csgo gui");
        step(steps, 2_000L, client -> check("rounds-2-the-timeout-button", TaczClientAccess.screen(client) instanceof CsgoPage page && page.press("暂停（剩", false),
                "screen " + TaczClientAccess.screen(client) + ", " + calls()));
        step(steps, 1_500L, client -> {
            var state = CsgoCalls.state();
            int own = side(client);
            check("rounds-2-the-button-calls-a-timeout", state.timeouts()[own] == 2 && (state.next() == own || state.now() == CsgoCalls.Break.TIMEOUT && state.side() == own), calls());
            TaczClientAccess.setScreen(client, null);
        });
        mark(steps, "rounds-2-bot-paused");
        waitMark(steps, "rounds-2-over", 120_000L);
        return steps;
    }

    // ══ run 3: rounds3, botrounds3 ══

    private static void quickRules(List<Step> steps, boolean overtime) {
        openRules(steps);
        ruleClicks(steps, "热身时间", false, true, 2);
        ruleClicks(steps, "中场休息", false, true, 3);
        ruleClicks(steps, "准备时间", false, true, 3);
        ruleClicks(steps, "准备时间", true, false, 4);
        ruleClicks(steps, "回合结束后停顿", false, true, 3);
        ruleClicks(steps, "回合结束后停顿", true, false, 3);
        ruleClicks(steps, "每次暂停多久", false, true, 3);
        if (!overtime) ruleClicks(steps, "平分后打加时", false, false, 1);
        step(steps, 1_700L, client -> {
            String text = ruleText("热身时间") + ", " + ruleText("中场休息") + ", " + ruleText("准备时间") + ", " + ruleText("回合结束后停顿") + ", " + ruleText("每次暂停多久") + ", " + ruleText("平分后打加时");
            check(overtime ? "rounds-3-rules-with-overtime" : "rounds-3-rules-without-overtime",
                    "5 秒".equals(ruleText("准备时间")) && (overtime ? "开" : "关").equals(ruleText("平分后打加时")), text);
        });
        step(steps, 300L, client -> client.player.closeContainer());
    }

    private static String subtitle(Minecraft client) {
        var line = ((HudAccessor) TaczClientAccess.hud(client)).tacz$subtitle();
        return line == null ? "" : line.getString().replaceAll("§.", "");
    }

    private static void words(List<Step> steps, int round, String name, boolean point, boolean lastOfHalf) {
        phase(steps, round, "FREEZE");
        step(steps, 1_000L, client -> {
            String line = subtitle(client);
            check(name, line.contains("购买装备阶段") && line.contains("赛点") == point && line.contains("半场最后一回合") == lastOfHalf,
                    "round " + CsgoMatchHudState.roundNumber() + " " + CsgoMatchHudState.tScore() + ":" + CsgoMatchHudState.ctScore() + " '" + line + "'");
        });
    }

    private static void round(List<Step> steps, int number, String victim) {
        phase(steps, number, "LIVE");
        end(steps, "rounds-3-r" + number + "-" + steps.size(), victim);
    }

    static List<Step> hostSteps3() {
        List<Step> steps = new ArrayList<>();
        prepare(steps, "rounds3", new String[]{"botrounds3"}, new String[]{ENEMY}, new double[][]{BOT_HOME});

        // Without overtime a match can end without a winner
        create(steps, "DEFUSAL", 2, 100);
        quickRules(steps, false);
        mark(steps, "rounds-3-room");
        waitMark(steps, "rounds-3-ready", 90_000L);
        act(steps, 500L, "stake_confirm", "");
        hostStart(steps, "rounds-3-runs");
        step(steps, 0L, client -> lastResult = result());
        round(steps, 1, ENEMY);
        round(steps, 2, HOST);
        step(steps, 9_000L, client -> {
            var end = result();
            boolean told = end != null && end != lastResult;
            check("rounds-3-a-draw-has-no-winner", told && end.winner() == 2 && end.terrorists() == 1 && end.counterTerrorists() == 1, String.valueOf(end));
            check("rounds-3-a-draw-costs-nobody-the-stake", told && end.own() != null && end.own().stake() == 0 && heard("平局，押注已退还"), String.valueOf(end));
            lastResult = end;
            shot(client, "draw");
        });
        when(steps, "rounds-3-draw-left", client -> !matchActive(), 40_000L, client -> check("rounds-3-the-drawn-match-is-over", true, ""));
        command(steps, 1_000L, "csgo admin close " + ROOM);
        step(steps, 2_000L, client -> { });

        // With it: two overtimes
        create(steps, "DEFUSAL", 2, 0);
        quickRules(steps, true);
        mark(steps, "rounds-3-room2");
        waitMark(steps, "rounds-3-ready2", 90_000L);
        hostStart(steps, "rounds-3-runs2");
        words(steps, 1, "rounds-3-the-last-round-of-the-half-is-named", false, true);
        phase(steps, 1, "LIVE");
        act(steps, 300L, "timeout", "");
        step(steps, 1_000L, client -> check("rounds-3-one-timeout-is-used", CsgoCalls.state().timeouts()[0] == 2 && CsgoCalls.state().timeouts()[1] == 3, calls()));
        round(steps, 1, ENEMY);
        words(steps, 2, "rounds-3-match-point-is-named", true, false);
        round(steps, 2, HOST);
        words(steps, 3, "rounds-3-the-first-of-an-overtime-has-no-word", false, false);
        step(steps, 500L, client -> {
            check("rounds-3-overtime-begins", CsgoMatchHudState.winTarget() == 5 && total() == 2, "target " + CsgoMatchHudState.winTarget() + ", " + total() + " rounds");
            check("rounds-3-overtime-has-one-timeout-for-each", CsgoCalls.state().timeouts()[0] == 1 && CsgoCalls.state().timeouts()[1] == 1, calls());
        });
        mark(steps, "rounds-3-bot-calls");
        waitMark(steps, "rounds-3-bot-called", 20_000L);
        String[] victims = {ENEMY, HOST, ENEMY, HOST, ENEMY, HOST};
        for (int i = 0; i < victims.length; i++) {
            if (i == 2) words(steps, 5, "rounds-3-the-change-of-an-overtime-is-named", false, true);
            round(steps, 3 + i, victims[i]);
        }
        phase(steps, 9, "FREEZE");
        step(steps, 1_500L, client -> {
            check("rounds-3-a-tie-goes-to-a-second-overtime", matchActive() && CsgoMatchHudState.winTarget() == 8 && CsgoMatchHudState.tScore() == 4 && CsgoMatchHudState.ctScore() == 4,
                    "target " + CsgoMatchHudState.winTarget() + ", " + CsgoMatchHudState.tScore() + ":" + CsgoMatchHudState.ctScore());
            check("rounds-3-the-second-overtime-gives-a-timeout-again", CsgoCalls.state().timeouts()[0] == 1 && CsgoCalls.state().timeouts()[1] == 1, calls());
            check("rounds-3-overtime-money", CsgoBuyClientState.balance() == 10_000, "money " + CsgoBuyClientState.balance());
        });
        round(steps, 9, ENEMY);
        round(steps, 10, ENEMY);
        round(steps, 11, ENEMY);
        words(steps, 12, "rounds-3-match-point-of-an-overtime", true, false);
        round(steps, 12, ENEMY);
        step(steps, 9_000L, client -> {
            var end = result();
            check("rounds-3-an-overtime-is-won", end != null && end != lastResult && end.winner() == end.viewer() && end.terrorists() + end.counterTerrorists() == 12
                    && Math.max(end.terrorists(), end.counterTerrorists()) == 8, String.valueOf(end));
            shot(client, "overtime_won");
        });
        when(steps, "rounds-3-left", client -> !matchActive(), 40_000L, client -> check("rounds-3-the-won-match-is-over", true, ""));
        command(steps, 1_000L, "csgo admin close " + ROOM);
        mark(steps, "rounds-3-over");
        return steps;
    }

    static List<Step> enemySteps3() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "botrounds3", "rounds3");
        waitMark(steps, "rounds-3-room", 90_000L);
        act(steps, 1_000L, "join_ct", ROOM);
        act(steps, 3_000L, "stake_confirm", "");
        act(steps, 1_000L, "ready", "");
        mark(steps, "rounds-3-ready");
        waitMark(steps, "rounds-3-room2", 200_000L);
        sit(steps, "join_ct");
        mark(steps, "rounds-3-ready2");
        waitMark(steps, "rounds-3-bot-calls", 200_000L);
        act(steps, 100L, "timeout", "");
        step(steps, 1_500L, client -> check("rounds-3-the-timeout-of-an-overtime", CsgoCalls.state().now() == CsgoCalls.Break.TIMEOUT && CsgoCalls.state().side() == side(client)
                && CsgoCalls.state().timeouts()[side(client)] == 0 && CsgoCalls.state().timeouts()[1 - side(client)] == 1, calls()));
        mark(steps, "rounds-3-bot-called");
        waitMark(steps, "rounds-3-over", 400_000L);
        return steps;
    }

    // ══ run 4: rounds4, materounds4, botrounds4 ══

    static List<Step> hostSteps4() {
        List<Step> steps = new ArrayList<>();
        prepare(steps, "rounds4", new String[]{"materounds4", "botrounds4"}, new String[]{MATE4, ENEMY}, new double[][]{MATE_HOME, BOT_HOME});
        create(steps, "TEAM_DEATHMATCH", 100, 0);
        mark(steps, "rounds-4-room");
        waitMark(steps, "rounds-4-ready", 90_000L);
        hostStart(steps, "rounds-4-runs");
        steps.add(new Step(2_000L, client -> arenaAction("buy_item", AK), "rounds-4-freeze", tdmGate("FREEZE"), 30_000L, null));
        act(steps, 800L, "buy_item", HE);
        steps.add(new Step(0L, client -> { }, "rounds-4-live", tdmGate("LIVE"), 60_000L, client -> arenaAction("refresh", "")));
        put(steps, HOST, 0.5, 0, -11.5, 0, 0);
        put(steps, ENEMY, 0.5, 0, -5.5, 180, 0);
        step(steps, 4_000L, client -> { });
        mark(steps, "rounds-4-he");
        waitMark(steps, "rounds-4-he-ready", 20_000L);
        step(steps, 300L, client -> {
            int he = slot(client, HE);
            if (he >= 0) arenaSelect(client, he);
            aimAt(client, ENEMY, 0.4);
        });
        step(steps, 1_400L, client -> { aimAt(client, ENEMY, 0.4); check("rounds-4-the-grenade-is-thrown", throwHeld(client), "slot " + client.player.getInventory().getSelectedSlot()); });
        step(steps, 4_000L, client -> { });
        mark(steps, "rounds-4-he-over");
        waitMark(steps, "rounds-4-gun-ready", 30_000L);
        step(steps, 300L, client -> arenaSelect(client, 0));
        step(steps, 1_500L, client -> aimAt(client, ENEMY, 1.2));
        for (int i = 0; i < 2; i++) {
            step(steps, 500L, client -> {
                aimAt(client, ENEMY, 1.2);
                log("shot with " + gunIdAt(client, 0) + ": " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot());
            });
        }
        step(steps, 1_500L, client -> { });
        mark(steps, "rounds-4-shot");
        waitMark(steps, "rounds-4-gun-felt", 20_000L);

        // Somebody joins while it runs
        mark(steps, "rounds-4-join");
        waitMark(steps, "rounds-4-joined", 60_000L);
        step(steps, 500L, client -> check("rounds-4-the-side-has-two", matchActive() && CsgoMatchHudState.counterTerrorists().size() == 2, CsgoMatchHudState.counterTerrorists().size() + " CT"));
        command(steps, 1_000L, "csgo admin close " + ROOM);
        mark(steps, "rounds-4-over");
        return steps;
    }

    static List<Step> mateSteps4() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "materounds4", "rounds4");
        waitMark(steps, "rounds-4-join", 300_000L);
        act(steps, 500L, "join_ct", ROOM);
        step(steps, 6_000L, client -> check("rounds-4-joining-a-deathmatch-spawns-at-once", matchActive() && CsgoMatchHudState.tdm() && client.player.isAlive() && !client.player.isSpectator()
                && client.player.getHealth() == 100.0f && IGun.getIGunOrNull(client.player.getInventory().getItem(1)) != null && from(client, MATE_HOME) > 10.0,
                where(client) + ", health " + client.player.getHealth() + ", pistol " + gunIdAt(client, 1)));
        mark(steps, "rounds-4-joined");
        waitMark(steps, "rounds-4-over", 60_000L);
        when(steps, "rounds-4-mate-out", client -> !matchActive(), 30_000L, client -> { });
        step(steps, 3_000L, client -> check("rounds-4-the-joiner-has-his-things-back", own(client), where(client)));
        return steps;
    }

    static List<Step> enemySteps4() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "botrounds4", "rounds4");
        waitMark(steps, "rounds-4-room", 90_000L);
        sit(steps, "join_ct");
        mark(steps, "rounds-4-ready");
        waitMark(steps, "rounds-4-he", 200_000L);
        step(steps, 100L, client -> before = client.player.getHealth());
        mark(steps, "rounds-4-he-ready");
        waitMark(steps, "rounds-4-he-over", 30_000L);
        step(steps, 0L, client -> check("rounds-4-a-grenade-hurts-an-enemy", !client.player.isAlive() || client.player.getHealth() < before, before + " -> " + client.player.getHealth()));
        // Whoever the grenade has killed is back first.
        when(steps, "rounds-4-bot-lives", client -> client.player.isAlive() && !client.player.isSpectator(), 30_000L, client -> { });
        put(steps, ENEMY, 0.5, 0, -5.5, 180, 0);
        step(steps, 4_000L, client -> before = client.player.getHealth());
        mark(steps, "rounds-4-gun-ready");
        // At once, whoever the gun has killed is back in two seconds.
        when(steps, "rounds-4-a-gun-hurts-an-enemy", client -> !client.player.isAlive() || client.player.getHealth() < before, 30_000L,
                client -> check("rounds-4-a-gun-hurts-an-enemy", !client.player.isAlive() || client.player.getHealth() < before, before + " -> " + client.player.getHealth()));
        waitMark(steps, "rounds-4-shot", 30_000L);
        mark(steps, "rounds-4-gun-felt");
        waitMark(steps, "rounds-4-over", 120_000L);
        return steps;
    }

    // ══ run 5: rounds5, materounds5, botrounds5 ══

    private static final String[] WAYS = {"drop", "pause", "line", "shut"};

    private static int lyingGuns(Minecraft client) {
        int guns = 0;
        for (var entity : client.level.entitiesForRendering()) {
            if (entity instanceof ItemEntity item && IGun.getIGunOrNull(com.tacz.guns.client.util.ProxyGunRebuilder.tryRebuild(item.getItem())) != null) guns++;
        }
        return guns;
    }

    /** Round 1 after a warm-up, as it has to be whatever happened while the warm-up ended. */
    private static void clean(List<Step> steps, String way, String who) {
        phase(steps, 1, "FREEZE");
        step(steps, 3_000L, client -> {
            boolean c4 = side(client) == 1 || CsgoMatchHudState.terrorists().stream().anyMatch(CsgoMatchHudState.Face::hasBomb);
            check("rounds-5-" + way + "-money-of-round-1-" + who, CsgoBuyClientState.balance() == 800, "money " + CsgoBuyClientState.balance());
            check("rounds-5-" + way + "-no-gun-of-the-warmup-" + who, slot(client, AK) < 0 && lyingGuns(client) == 0, "AK in slot " + slot(client, AK) + ", " + lyingGuns(client) + " guns lie");
            check("rounds-5-" + way + "-round-1-is-whole-" + who, total() == 0 && CsgoMatchHudState.roundNumber() == 1 && c4 && !client.player.isSpectator(),
                    "score " + total() + ", C4 " + c4 + ", spectator " + client.player.isSpectator());
        });
    }

    private static void nothingOfTheMatch(Minecraft client, String way, String who) {
        List<String> left = new ArrayList<>();
        for (int i = 0; i < client.player.getInventory().getContainerSize(); i++) {
            var stack = client.player.getInventory().getItem(i);
            if (IGun.getIGunOrNull(stack) != null || isThrowable(stack, "lrtactical:c4")) left.add(i + " " + stack);
        }
        check("rounds-5-" + way + "-nothing-of-the-match-is-left-" + who, left.isEmpty() && !matchActive(), left + " " + where(client));
    }

    private static void warmupBuy(List<Step> steps, String way, String who) {
        steps.add(new Step(1_500L, client -> arenaAction("buy_item", AK), "rounds-5-" + way + "-warmup", client -> matchActive() && "WARMUP".equals(CsgoMatchHudState.phase()),
                90_000L, client -> arenaAction(!matchActive() && who.equals("host") ? "start" : "refresh", "")));
        step(steps, 1_500L, client -> {
            check("rounds-5-" + way + "-has-an-ak-in-the-warmup-" + who, slot(client, AK) >= 0, "money " + CsgoBuyClientState.balance());
            if (slot(client, AK) >= 0) arenaSelect(client, slot(client, AK));
        });
    }

    static List<Step> hostSteps5() {
        List<Step> steps = new ArrayList<>();
        prepare(steps, "rounds5", new String[]{"materounds5", "botrounds5"}, new String[]{TaczDevSelfCheck.mate("materounds5"), ENEMY}, new double[][]{MATE_HOME, BOT_HOME});
        step(steps, 0L, client -> TaczDevMatchPages.keepsWarmup = true);
        for (String way : WAYS) {
            create(steps, "DEFUSAL", 13, 0);
            openRules(steps);
            ruleClicks(steps, "热身时间", true, false, 9);
            step(steps, 1_700L, client -> client.player.closeContainer());
            mark(steps, "rounds-5-" + way + "-room");
            waitMark(steps, "rounds-5-" + way + "-ready-materounds5", 90_000L);
            waitMark(steps, "rounds-5-" + way + "-ready-botrounds5", 90_000L);
            step(steps, 500L, client -> arenaAction("start", ""));
            warmupBuy(steps, way, "host");
            waitMark(steps, "rounds-5-" + way + "-mate-bought", 30_000L);
            act(steps, 500L, "warmup_end", "");
            mark(steps, "rounds-5-" + way + "-cut");
            switch (way) {
                case "drop" -> step(steps, 1_000L, client -> {
                    log("drops " + client.player.getMainHandItem());
                    // As the key does it: the packet alone leaves the gun in the own inventory, and nobody corrects that.
                    client.player.connection.send(new net.minecraft.network.protocol.game.ServerboundPlayerActionPacket(
                            net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS, net.minecraft.core.BlockPos.ZERO, net.minecraft.core.Direction.DOWN));
                    client.player.getInventory().removeFromSelected(true);
                });
                case "pause" -> {
                    command(steps, 1_000L, "csgo admin pause " + ROOM);
                    command(steps, 3_000L, "csgo admin resume " + ROOM);
                }
                default -> { }
            }
            if (way.equals("shut")) {
                // Before the kit and the C4 of the round are in their hands
                phase(steps, 1, "FREEZE");
                command(steps, 0L, "csgo admin close " + ROOM);
            } else {
                clean(steps, way, "host");
                waitMark(steps, "rounds-5-" + way + "-mate-done", 90_000L);
                waitMark(steps, "rounds-5-" + way + "-bot-done", 30_000L);
                command(steps, 500L, "csgo admin close " + ROOM);
            }
            mark(steps, "rounds-5-" + way + "-closed");
            when(steps, "rounds-5-" + way + "-host-out", client -> !matchActive(), 40_000L, client -> { });
            step(steps, 3_500L, client -> nothingOfTheMatch(client, way, "host"));
        }
        step(steps, 0L, client -> TaczDevMatchPages.keepsWarmup = false);
        return steps;
    }

    static List<Step> mateSteps5() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "materounds5", "rounds5");
        for (String way : WAYS) {
            waitMark(steps, "rounds-5-" + way + "-room", 200_000L);
            sit(steps, "join_t");
            mark(steps, "rounds-5-" + way + "-ready-materounds5");
            warmupBuy(steps, way, "mate");
            mark(steps, "rounds-5-" + way + "-mate-bought");
            waitMark(steps, "rounds-5-" + way + "-cut", 40_000L);
            if (way.equals("line")) goOffline(steps, true, 4_000L);
            if (!way.equals("shut")) clean(steps, way, "mate");
            mark(steps, "rounds-5-" + way + "-mate-done");
            waitMark(steps, "rounds-5-" + way + "-closed", 90_000L);
            when(steps, "rounds-5-" + way + "-mate-out", client -> !matchActive(), 40_000L, client -> { });
            step(steps, 3_500L, client -> {
                check("rounds-5-" + way + "-own-things-are-back", own(client), where(client));
                nothingOfTheMatch(client, way, "mate");
            });
        }
        return steps;
    }

    static List<Step> enemySteps5() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "botrounds5", "rounds5");
        for (String way : WAYS) {
            waitMark(steps, "rounds-5-" + way + "-room", 200_000L);
            sit(steps, "join_ct");
            mark(steps, "rounds-5-" + way + "-ready-botrounds5");
            waitMark(steps, "rounds-5-" + way + "-cut", 120_000L);
            if (!way.equals("shut")) clean(steps, way, "bot");
            mark(steps, "rounds-5-" + way + "-bot-done");
            waitMark(steps, "rounds-5-" + way + "-closed", 90_000L);
            when(steps, "rounds-5-" + way + "-bot-out", client -> !matchActive(), 40_000L, client -> { });
            step(steps, 3_500L, client -> nothingOfTheMatch(client, way, "bot"));
        }
        return steps;
    }

    // ══ run 6: slow, mateslow, botslow. The server needs MapTest, which holds up the thread that saves the own things ══

    private static final String SLOW_MATE = TaczDevSelfCheck.mate("mateslow");
    /** Nobody joins; somebody joins the terrorists while the things are saved, twice as the C4 is dealt by chance. Whoever joins later than that plays from the next round on. */
    private static final String[] SLOW_WAYS = {"all", "late", "later"};
    private static final String C4_ITEM = "lrtactical:c4";

    private static void whole(List<Step> steps, String way, String who) {
        step(steps, 2_500L, client -> {
            var inventory = client.player.getInventory();
            var faces = side(client) == 1 ? CsgoMatchHudState.counterTerrorists() : CsgoMatchHudState.terrorists();
            boolean deals = faces.stream().anyMatch(face -> face.id().equals(client.player.getUUID()) && face.hasBomb());
            long all = CsgoMatchHudState.terrorists().stream().filter(CsgoMatchHudState.Face::hasBomb).count();
            check("rounds-6-" + way + "-has-pistol-and-knife-" + who, IGun.getIGunOrNull(inventory.getItem(1)) != null && !inventory.getItem(2).isEmpty() && diamonds(client) == 0,
                    "pistol " + gunIdAt(client, 1) + ", knife " + inventory.getItem(2) + ", " + diamonds(client) + " diamonds, " + CsgoMatchHudState.phase());
            if (side(client) == 0) check("rounds-6-" + way + "-the-c4-is-where-it-belongs-" + who, all == 1 && deals == (slot(client, C4_ITEM) >= 0),
                    all + " carriers, I am one: " + deals + ", C4 in slot " + slot(client, C4_ITEM));
        });
    }

    static List<Step> slowHostSteps() {
        List<Step> steps = new ArrayList<>();
        prepare(steps, "slow", new String[]{"mateslow", "botslow"}, new String[]{SLOW_MATE, ENEMY}, new double[][]{MATE_HOME, BOT_HOME});
        for (String way : SLOW_WAYS) {
            create(steps, "DEFUSAL", 13, 0);
            act(steps, 1_000L, "team_ct", "");
            TaczDevRooms.rules(steps, "rounds-6-" + way + "-no-warmup", new Object[][]{{"warmup", 0}});
            mark(steps, "rounds-6-" + way + "-room");
            waitMark(steps, "rounds-6-" + way + "-ready", 90_000L);
            // The console takes up to a second, and it has to come before the start
            console(steps, 500L, "maptest slow 6000");
            step(steps, 1_500L, client -> { since = System.currentTimeMillis(); arenaAction("start", ""); });
            step(steps, 700L, client -> check("rounds-6-" + way + "-waits-for-the-things", !matchActive() || !"FREEZE".equals(CsgoMatchHudState.phase()), CsgoMatchHudState.phase()));
            mark(steps, "rounds-6-" + way + "-saving");
            phase(steps, 1, "FREEZE");
            step(steps, 0L, client -> log("round 1 after " + (System.currentTimeMillis() - since) + " ms"));
            whole(steps, way, "host");
            waitMark(steps, "rounds-6-" + way + "-mate-done", 60_000L);
            waitMark(steps, "rounds-6-" + way + "-bot-done", 60_000L);
            command(steps, 500L, "csgo admin close " + ROOM);
            mark(steps, "rounds-6-" + way + "-closed");
            when(steps, "rounds-6-" + way + "-host-out", client -> !matchActive(), 40_000L, client -> { });
            step(steps, 3_500L, client -> check("rounds-6-" + way + "-own-things-are-back-host", own(client), where(client)));
        }
        return steps;
    }

    static List<Step> slowMateSteps() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "mateslow", "slow");
        for (String way : SLOW_WAYS) {
            waitMark(steps, "rounds-6-" + way + "-room", 200_000L);
            waitMark(steps, "rounds-6-" + way + "-saving", 120_000L);
            if (!way.equals("all")) {
                act(steps, 0L, "join_t", ROOM);
                when(steps, "rounds-6-" + way + "-mate-in", client -> matchActive() && CsgoMatchHudState.roundNumber() == 1 && !client.player.isSpectator() && diamonds(client) == 0,
                        40_000L, client -> log("on the field in " + CsgoMatchHudState.phase()));
                whole(steps, way, "mate");
            }
            mark(steps, "rounds-6-" + way + "-mate-done");
            waitMark(steps, "rounds-6-" + way + "-closed", 90_000L);
            when(steps, "rounds-6-" + way + "-mate-out", client -> !matchActive(), 40_000L, client -> { });
            step(steps, 3_500L, client -> check("rounds-6-" + way + "-own-things-are-back-mate", own(client), where(client)));
        }
        return steps;
    }

    static List<Step> slowEnemySteps() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "botslow", "slow");
        for (String way : SLOW_WAYS) {
            waitMark(steps, "rounds-6-" + way + "-room", 200_000L);
            sit(steps, "join_t");
            mark(steps, "rounds-6-" + way + "-ready");
            waitMark(steps, "rounds-6-" + way + "-saving", 120_000L);
            phase(steps, 1, "FREEZE");
            whole(steps, way, "bot");
            mark(steps, "rounds-6-" + way + "-bot-done");
            waitMark(steps, "rounds-6-" + way + "-closed", 90_000L);
            when(steps, "rounds-6-" + way + "-bot-out", client -> !matchActive(), 40_000L, client -> { });
            step(steps, 3_500L, client -> check("rounds-6-" + way + "-own-things-are-back-bot", own(client), where(client)));
        }
        return steps;
    }

    // ══ calm, botcalm: a match in which the first client only stands and looks at a wall, for measurements of others ══

    /** Seconds it stands there, -Dtacz.dev.calm.seconds. */
    private static final int CALM = Integer.getInteger("tacz.dev.calm.seconds", 180);

    static List<Step> calmHostSteps() {
        List<Step> steps = new ArrayList<>();
        prepare(steps, "calm", new String[]{"botcalm"}, new String[]{ENEMY}, new double[][]{BOT_HOME});
        create(steps, "DEFUSAL", 13, 0);
        act(steps, 1_000L, "team_ct", "");
        TaczDevRooms.rules(steps, "calm-rules", new Object[][]{{"warmup", 0}, {"round-time", 1800}});
        mark(steps, "calm-room");
        waitMark(steps, "calm-ready", 90_000L);
        // Eleven wide and seven high, ten blocks in front of the eyes, gone at the end
        step(steps, 300L, client -> client.player.connection.sendCommand("fill " + (baseX - 15) + " " + baseY + " " + (baseZ + 9) + " " + (baseX - 5) + " " + (baseY + 6) + " " + (baseZ + 9) + " minecraft:stone"));
        hostStart(steps, "calm-runs");
        phase(steps, 1, "LIVE");
        put(steps, HOST, -9.5, 0, -1.0, 0, 0);
        put(steps, ENEMY, 13.0, 0, -13.0, 180, 0);
        step(steps, 2_000L, client -> arenaSelect(client, 2));
        step(steps, 2_000L, client -> {
            check("calm-stands", matchActive() && "LIVE".equals(CsgoMatchHudState.phase()) && Math.hypot(client.player.getX() - baseX + 9.5, client.player.getZ() - baseZ + 1.0) < 1.0, where(client));
            log("CALM starts, " + CALM + " s");
        });
        step(steps, CALM * 1_000L, client -> {
            check("calm-still-stands", matchActive() && "LIVE".equals(CsgoMatchHudState.phase()) && Math.hypot(client.player.getX() - baseX + 9.5, client.player.getZ() - baseZ + 1.0) < 1.0, where(client));
            log("CALM ends");
        });
        command(steps, 500L, "csgo admin close " + ROOM);
        mark(steps, "calm-over");
        when(steps, "calm-host-out", client -> !matchActive(), 40_000L, client -> { });
        step(steps, 2_000L, client -> client.player.connection.sendCommand("fill " + (baseX - 15) + " " + baseY + " " + (baseZ + 9) + " " + (baseX - 5) + " " + (baseY + 6) + " " + (baseZ + 9) + " minecraft:air"));
        step(steps, 1_000L, client -> { });
        return steps;
    }

    static List<Step> calmEnemySteps() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "botcalm", "calm");
        waitMark(steps, "calm-room", 90_000L);
        sit(steps, "join_t");
        mark(steps, "calm-ready");
        waitMark(steps, "calm-over", (CALM + 240) * 1_000L);
        return steps;
    }
}
