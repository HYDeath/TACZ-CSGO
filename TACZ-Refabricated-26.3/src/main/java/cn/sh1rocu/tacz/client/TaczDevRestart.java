package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static cn.sh1rocu.tacz.client.TaczDevRounds.*;
import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * One restart of the server: roles restart (host, operator), materestart1 and botrestart. The server needs MapTest, and the
 * runner stops and starts it when the mark "shutdown-ready" is there.
 * Before: a match with stakes between host and bot runs, the mate waits in a room of his own (C-460, C-476, C-018).
 * After: the rooms are gone and the map is there (C-018), the first match gives pistol and knife in time (C-134), a team
 * deathmatch with a late joiner who then drops and comes back (C-576).
 */
final class TaczDevRestart {
    private static final String MATE = TaczDevSelfCheck.mate("materestart1");
    private static final String STAKE_ROOM = "restartstake";
    private static final String IDLE_ROOM = "restartidle";
    private static final String FIRST_ROOM = "restartfirst";
    private static final String TDM_ROOM = "restartdm";
    /** No other script stakes this much, so the ledger tells these stakes apart. */
    private static final int STAKE = 143;
    private static final double[] MATE_HOME = {28.5, 0, 0.5};
    private static final double[] BOT_HOME = {30.5, 0, 3.5};

    private static boolean met;
    private static long until;
    private static long freezeAt;
    private static long itemsAt;
    private static String stakes = "";

    private TaczDevRestart() {}

    // ══ helpers ══

    private static long now() { return System.currentTimeMillis(); }

    private static void lobby(Minecraft client) { arenaAction("lobby", ""); }

    private static void refresh(Minecraft client) { arenaAction("refresh", ""); }

    /** Waits at most so long and goes on either way; {@link #met} says whether it came. */
    private static void waits(List<Step> steps, String label, long most, Predicate<Minecraft> cond, Consumer<Minecraft> meanwhile) {
        step(steps, 0L, client -> { met = false; until = now() + most; });
        steps.add(new Step(0L, client -> log("restart " + label + ": " + met), "restart-wait-" + label,
                client -> (met = cond.test(client)) || now() > until, most + 60_000L, meanwhile));
    }

    /** As waits, with a check that fails when the condition has not come in time. */
    private static void soon(List<Step> steps, String name, long most, Predicate<Minecraft> cond, Consumer<Minecraft> meanwhile,
                             Function<Minecraft, String> detail) {
        waits(steps, name, most, cond, meanwhile);
        step(steps, 0L, client -> check(name, met, detail.apply(client)));
    }

    private static int diamonds(Minecraft client) {
        int count = 0;
        for (int i = 0; i < client.player.getInventory().getContainerSize(); i++) {
            var stack = client.player.getInventory().getItem(i);
            if (stack.is(Items.DIAMOND)) count += stack.getCount();
        }
        return count;
    }

    private static String state(Minecraft client) {
        return "match " + matchActive() + ", " + (CsgoMatchHudState.tdm() ? "deathmatch" : "defusal") + " round " + CsgoMatchHudState.roundNumber() + " "
                + CsgoMatchHudState.phase() + ", T " + names(CsgoMatchHudState.terrorists()) + ", CT " + names(CsgoMatchHudState.counterTerrorists())
                + ", " + where(client) + ", health " + client.player.getHealth() + ", " + hotbar(client);
    }

    private static List<String> names(List<CsgoMatchHudState.Face> faces) { return faces.stream().map(CsgoMatchHudState.Face::name).toList(); }

    private static String hotbar(Minecraft client) {
        StringBuilder all = new StringBuilder("hotbar");
        for (int i = 0; i < 9; i++) {
            if (!client.player.getInventory().getItem(i).isEmpty()) all.append(' ').append(i).append('=').append(gunIdAt(client, i));
        }
        return all.toString();
    }

    private static boolean knife(Minecraft client) { return gunIdAt(client, 2).contains("knife"); }

    private static boolean pistol(Minecraft client) {
        return IGun.getIGunOrNull(client.player.getInventory().getItem(1)) != null && !gunIdAt(client, 1).contains("knife");
    }

    private static boolean hasGun(Minecraft client) {
        for (int i = 0; i < 2; i++) if (IGun.getIGunOrNull(client.player.getInventory().getItem(i)) != null) return true;
        return false;
    }

    private static CsgoBuyClientState.RoomEntry playerRoom(String id) {
        return CsgoBuyClientState.rooms().stream().filter(room -> !room.isTemplate() && (room.id().equals(id) || room.name().equals(id)))
                .findFirst().orElse(null);
    }

    private static boolean mapListed() {
        return CsgoBuyClientState.rooms().stream().anyMatch(room -> room.isTemplate() && room.id().equals("selftest"));
    }

    private static String listed() {
        return String.valueOf(CsgoBuyClientState.rooms().stream()
                .map(room -> (room.isTemplate() ? "map " : "room ") + room.id() + " " + room.state() + " " + room.players()).toList());
    }

    // ── stakes: the ledger is the account of the test server, its money plugin keeps no balances ──

    private static String answer(String start) { return heard.stream().filter(line -> line.startsWith(start)).findFirst().orElse(""); }

    private static long value(String line, String key) {
        Matcher found = Pattern.compile(" " + key + "=(\\d+)").matcher(line);
        return found.find() ? Long.parseLong(found.group(1)) : -1L;
    }

    /** The test plugin answers the player who is asked about, so each asks for himself. Each tag is used once. */
    private static void askStakes(List<Step> steps, String who, String tag, Consumer<String> keep) {
        step(steps, 300L, client -> consoleNow("maptest stakes " + who + " " + tag + " " + STAKE));
        waits(steps, "stakes-" + tag, 15_000L, client -> !answer("[MT] STAKES " + tag + " ").isEmpty(), null);
        step(steps, 0L, client -> keep.accept(answer("[MT] STAKES " + tag + " ")));
    }

    private static void stakeBefore(List<Step> steps, String who, String tag, String name) {
        askStakes(steps, who, tag, line -> {
            stakes = line;
            check(name, value(line, "open") == 1, "'" + line + "'");
        });
    }

    /** Held before the stop, frozen for the match, and given back. */
    private static void stakeAfter(List<Step> steps, String who, String tag, String name) {
        askStakes(steps, who, tag, line -> check(name, value(stakes, "open") == 1 && value(line, "open") == 0
                && value(line, "refunded") == value(stakes, "refunded") + 1 && value(line, "frozen") == value(stakes, "frozen") + 1,
                "stake " + STAKE + ", before the stop '" + stakes + "', after '" + line + "'"));
    }

    // ── the stop ──

    /** Waits for the word of the host, goes away with the server, comes back and forgets what it was told before. */
    private static void throughTheRestart(List<Step> steps) {
        goOffline(steps, false, 30_000L);
        step(steps, 0L, client -> CsgoBuyClientState.clear());
    }

    private static void thingsBack(List<Step> steps, String name) {
        soon(steps, name, 30_000L, TaczDevRounds::own, TaczDevRestart::refresh,
                client -> "7 diamonds wanted, no gun, no match: match " + matchActive() + ", " + where(client) + ", " + hotbar(client));
    }

    // ── the first match after the start ──

    private static void forgetTimes(List<Step> steps) { step(steps, 0L, client -> { freezeAt = 0L; itemsAt = 0L; }); }

    /** Looks every tick for the first freeze time and for pistol and knife. */
    private static void pistolAndKnife(List<Step> steps, String name, Consumer<Minecraft> meanwhile) {
        waits(steps, name, 90_000L, client -> {
            long now = now();
            if (freezeAt == 0L && matchActive() && !CsgoMatchHudState.tdm() && CsgoMatchHudState.roundNumber() == 1
                    && "FREEZE".equals(CsgoMatchHudState.phase())) freezeAt = now;
            if (itemsAt == 0L && pistol(client) && knife(client)) itemsAt = now;
            return freezeAt != 0L && (itemsAt != 0L || now - freezeAt > 10_000L);
        }, meanwhile);
        step(steps, 0L, client -> check(name, freezeAt != 0L && itemsAt != 0L && itemsAt - freezeAt <= 3_000L,
                (freezeAt == 0L ? "no freeze time seen" : itemsAt == 0L ? "not there after 10 s of the freeze time"
                        : "there " + (itemsAt - freezeAt) + " ms after the freeze time was seen") + ", " + state(client)));
    }

    // ══ restart: the host ══

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        for (String room : new String[]{STAKE_ROOM, IDLE_ROOM, FIRST_ROOM, TDM_ROOM}) command(steps, 100L, "csgo admin close " + room);
        prepare(steps, "restart", new String[]{"materestart1", "botrestart"}, new String[]{MATE, ENEMY}, new double[][]{MATE_HOME, BOT_HOME});
        waitMark(steps, "restart-idle-room", 90_000L);

        // The match with stakes that the stop will end
        act(steps, 1_500L, "create_room", STAKE_ROOM + "|" + STAKE_ROOM + "|DEFUSAL|2|10|13|" + STAKE + "|false|false|true|selftest");
        act(steps, 1_500L, "team_t", "");
        mark(steps, "restart-stake-room");
        waitMark(steps, "restart-bot-staked", 90_000L);
        act(steps, 500L, "stake_confirm", "");
        act(steps, 1_000L, "ready", "");
        stakeBefore(steps, HOST, "rh0", "restart-c460-host-stake-is-held-before-the-stop");
        hostStart(steps, "restart-stake-runs");
        soon(steps, "restart-c476-host-is-in-the-match-without-his-things", 60_000L,
                client -> matchActive() && "LIVE".equals(CsgoMatchHudState.phase()) && diamonds(client) == 0, TaczDevRestart::refresh, TaczDevRestart::state);
        mark(steps, "restart-match-live");
        waitMark(steps, "restart-bot-in", 90_000L);
        waitMark(steps, "restart-mate-saw-rooms", 60_000L);
        step(steps, 2_000L, client -> { });

        mark(steps, "shutdown-ready");
        throughTheRestart(steps);
        thingsBack(steps, "restart-c476-host-has-his-things-back");
        stakeAfter(steps, HOST, "rh1", "restart-c460-host-has-his-stake-back");

        // C-018
        step(steps, 500L, TaczDevRestart::lobby);
        waits(steps, "map-listed", 20_000L, client -> mapListed(), TaczDevRestart::lobby);
        step(steps, 2_000L, client -> {
            check("restart-c018-the-map-is-still-there", mapListed(), "listed " + listed());
            check("restart-c018-the-player-rooms-are-gone", mapListed() && playerRoom(STAKE_ROOM) == null && playerRoom(IDLE_ROOM) == null,
                    "listed " + listed());
        });
        waitMark(steps, "restart-mate-back", 120_000L);
        waitMark(steps, "restart-bot-back", 120_000L);

        // C-134: the first match of this start, made from the map
        act(steps, 1_500L, "create_room", FIRST_ROOM + "|" + FIRST_ROOM + "|DEFUSAL|2|10|13|0|false|false|true|selftest");
        soon(steps, "restart-c018-a-new-room-is-made-from-the-map", 15_000L, client -> playerRoom(FIRST_ROOM) != null, TaczDevRestart::lobby,
                client -> "listed " + listed());
        act(steps, 500L, "team_t", "");
        mark(steps, "restart-first-room");
        waitMark(steps, "restart-mate-ready", 90_000L);
        waitMark(steps, "restart-bot-ready", 90_000L);
        act(steps, 500L, "ready", "");
        forgetTimes(steps);
        pistolAndKnife(steps, "restart-c134-host-has-pistol-and-knife-in-3-seconds",
                client -> arenaAction(matchActive() ? "refresh" : "start", ""));
        waitMark(steps, "restart-mate-seen", 60_000L);
        waitMark(steps, "restart-bot-seen", 60_000L);
        command(steps, 1_000L, "csgo admin close " + FIRST_ROOM);
        thingsBack(steps, "restart-c134-host-has-his-things-after-the-first-match");
        waitMark(steps, "restart-mate-out", 90_000L);
        waitMark(steps, "restart-bot-out", 90_000L);

        // C-576
        act(steps, 1_500L, "create_room", TDM_ROOM + "|" + TDM_ROOM + "|TEAM_DEATHMATCH|2|10|50|0|false|true|true|selftest");
        act(steps, 1_500L, "team_t", "");
        mark(steps, "restart-dm-room");
        waitMark(steps, "restart-dm-bot-ready", 90_000L);
        act(steps, 500L, "ready", "");
        soon(steps, "restart-c576-a-deathmatch-runs-after-the-restart", 60_000L,
                client -> matchActive() && CsgoMatchHudState.tdm() && "LIVE".equals(CsgoMatchHudState.phase()),
                client -> arenaAction(matchActive() ? "refresh" : "start", ""), TaczDevRestart::state);
        mark(steps, "restart-dm-live");
        waitMark(steps, "restart-dm-mate-in", 90_000L);
        soon(steps, "restart-c576-the-host-sees-the-joiner-alive", 15_000L, client -> seen(client, MATE), TaczDevRestart::refresh,
                client -> "sees " + MATE + " alive " + seen(client, MATE) + ", " + state(client));
        mark(steps, "restart-dm-drop-now");
        waitMark(steps, "restart-dm-mate-back", 180_000L);
        soon(steps, "restart-c576-the-host-sees-him-alive-after-the-drop", 15_000L,
                client -> seen(client, MATE) && names(CsgoMatchHudState.counterTerrorists()).contains(MATE), TaczDevRestart::refresh,
                client -> "sees " + MATE + " alive " + seen(client, MATE) + ", " + state(client));
        command(steps, 1_000L, "csgo admin close " + TDM_ROOM);
        thingsBack(steps, "restart-c576-host-has-his-things-after-the-deathmatch");
        mark(steps, "restart-end");
        waitMark(steps, "restart-mate-done", 90_000L);
        waitMark(steps, "restart-bot-done", 90_000L);
        return steps;
    }

    private static boolean seen(Minecraft client, String name) {
        Player other = TaczDevRounds.player(client, name);
        return other != null && other.isAlive() && !other.isSpectator();
    }

    // ══ materestart1: waits in a room of his own at the stop, later joins the deathmatch late ══

    static List<Step> mateSteps() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "materestart1", "restart");
        command(steps, 300L, "csgo leave");
        act(steps, 1_500L, "create_room", IDLE_ROOM + "|" + IDLE_ROOM + "|DEFUSAL|2|10|13|0|false|false|true|selftest");
        waits(steps, "idle-room", 15_000L, client -> playerRoom(IDLE_ROOM) != null, TaczDevRestart::lobby);
        mark(steps, "restart-idle-room");
        waitMark(steps, "restart-match-live", 240_000L);
        step(steps, 500L, TaczDevRestart::lobby);
        soon(steps, "restart-c018-both-player-rooms-are-listed-before-the-stop", 15_000L,
                client -> mapListed() && playerRoom(STAKE_ROOM) != null && playerRoom(IDLE_ROOM) != null, TaczDevRestart::lobby,
                client -> "listed " + listed());
        mark(steps, "restart-mate-saw-rooms");

        waitMark(steps, "shutdown-ready", 120_000L);
        throughTheRestart(steps);
        thingsBack(steps, "restart-c476-the-one-in-a-waiting-room-has-his-things");
        mark(steps, "restart-mate-back");

        waitMark(steps, "restart-first-room", 180_000L);
        forgetTimes(steps);
        act(steps, 500L, "join_t", FIRST_ROOM);
        act(steps, 1_500L, "ready", "");
        mark(steps, "restart-mate-ready");
        pistolAndKnife(steps, "restart-c134-mate-has-pistol-and-knife-in-3-seconds", TaczDevRestart::refresh);
        mark(steps, "restart-mate-seen");
        thingsBackAfterTheClose(steps, "restart-c134-mate-has-his-things-after-the-first-match");
        mark(steps, "restart-mate-out");

        waitMark(steps, "restart-dm-live", 240_000L);
        act(steps, 1_000L, "join_ct", TDM_ROOM);
        soon(steps, "restart-c576-who-joins-in-the-middle-spawns", 30_000L, client -> fights(client), TaczDevRestart::refresh, TaczDevRestart::state);
        mark(steps, "restart-dm-mate-in");
        waitMark(steps, "restart-dm-drop-now", 90_000L);
        step(steps, 500L, client -> CsgoMatchHudState.clear());
        goOffline(steps, true, 3_000L);
        soon(steps, "restart-c576-who-drops-comes-back-alive-with-a-gun", 30_000L, client -> fights(client), TaczDevRestart::refresh, TaczDevRestart::state);
        mark(steps, "restart-dm-mate-back");
        thingsBackAfterTheClose(steps, "restart-c576-mate-has-his-things-after-the-deathmatch");
        mark(steps, "restart-mate-done");
        waitMark(steps, "restart-end", 120_000L);
        return steps;
    }

    private static boolean fights(Minecraft client) {
        return matchActive() && CsgoMatchHudState.tdm() && "LIVE".equals(CsgoMatchHudState.phase()) && client.player.isAlive()
                && !client.player.isSpectator() && diamonds(client) == 0 && hasGun(client);
    }

    /** The host closes the room in his own time: first the match has to end, then the things come. */
    private static void thingsBackAfterTheClose(List<Step> steps, String name) {
        waits(steps, name + "-closed", 180_000L, client -> !matchActive(), TaczDevRestart::refresh);
        thingsBack(steps, name);
    }

    // ══ botrestart: the other side ══

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "botrestart", "restart");

        waitMark(steps, "restart-stake-room", 180_000L);
        act(steps, 1_000L, "join_ct", STAKE_ROOM);
        act(steps, 4_000L, "stake_confirm", "");
        act(steps, 1_000L, "ready", "");
        stakeBefore(steps, ENEMY, "rb0", "restart-c460-bot-stake-is-held-before-the-stop");
        mark(steps, "restart-bot-staked");
        soon(steps, "restart-c476-bot-is-in-the-match-without-his-things", 120_000L,
                client -> matchActive() && "LIVE".equals(CsgoMatchHudState.phase()) && diamonds(client) == 0, TaczDevRestart::refresh, TaczDevRestart::state);
        mark(steps, "restart-bot-in");

        waitMark(steps, "shutdown-ready", 180_000L);
        throughTheRestart(steps);
        thingsBack(steps, "restart-c476-bot-has-his-things-back");
        stakeAfter(steps, ENEMY, "rb1", "restart-c460-bot-has-his-stake-back");
        mark(steps, "restart-bot-back");

        waitMark(steps, "restart-first-room", 180_000L);
        forgetTimes(steps);
        act(steps, 500L, "join_ct", FIRST_ROOM);
        act(steps, 1_500L, "ready", "");
        mark(steps, "restart-bot-ready");
        pistolAndKnife(steps, "restart-c134-bot-has-pistol-and-knife-in-3-seconds", TaczDevRestart::refresh);
        mark(steps, "restart-bot-seen");
        thingsBackAfterTheClose(steps, "restart-c134-bot-has-his-things-after-the-first-match");
        mark(steps, "restart-bot-out");

        waitMark(steps, "restart-dm-room", 180_000L);
        act(steps, 1_000L, "join_ct", TDM_ROOM);
        act(steps, 3_000L, "ready", "");
        mark(steps, "restart-dm-bot-ready");
        // He stays in the deathmatch until the host has closed it
        waitMark(steps, "restart-dm-mate-back", 300_000L);
        thingsBackAfterTheClose(steps, "restart-c576-bot-has-his-things-after-the-deathmatch");
        mark(steps, "restart-bot-done");
        waitMark(steps, "restart-end", 120_000L);
        return steps;
    }
}
