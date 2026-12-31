package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.csgo.client.CsgoRoomState;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static cn.sh1rocu.tacz.client.TaczDevRounds.*;
import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * Seats and saving. The server needs MapTest.
 * seats, mateseats1, mateseats2, botseats: a room of four in one defusal match. mateseats1 leaves while the start still saves
 * him (C-670), then he and mateseats2 ask for the seat he left (C-671). The close of the room shows when the host is stored (C-667).
 * barred, botbarred: the things of TaczBot cannot be saved. He joins a deathmatch (C-674), then a start with a stake (C-669).
 */
final class TaczDevSeats {
    private static final String MATE1 = TaczDevSelfCheck.mate("mateseats1");
    private static final String MATE2 = TaczDevSelfCheck.mate("mateseats2");
    private static final String STAKE_ROOM = "barredstake";
    /** No other script stakes this much, so the ledger tells these stakes apart. */
    private static final int STAKE = 137;
    private static final String NEXT_ROUND = "将从下一回合以";
    private static final String SIDE_FULL = "该队伍已满";
    /** On the floor beside the map. */
    private static final double[] MATE1_HOME = {26.5, 0, -4.5};
    private static final double[] MATE2_HOME = {32.5, 0, -4.5};
    private static final double[] BOT_HOME = {30.5, 0, 3.5};
    private static final long MOST = 285_000L;

    private static long started;
    private static boolean met;
    private static long until;
    private static long asked;
    private static long answered;
    private static boolean before;
    private static boolean in;
    private static String stored = "";
    private static String stakes = "";

    private TaczDevSeats() {}

    // ══ helpers ══

    private static long now() { return System.currentTimeMillis(); }

    /** Ends the script when it has taken too long; an error in a step does that and counts as a failure. */
    private static List<Step> limited(List<Step> steps) {
        List<Step> all = new ArrayList<>();
        for (Step step : steps) {
            if (step.gate() == null) {
                all.add(new Step(step.delayMs(), client -> { late("a step"); step.action().accept(client); }));
            } else {
                all.add(new Step(step.delayMs(), step.action(), step.label(), client -> { late(step.label()); return step.gate().test(client); }, step.timeoutMs(), step.whileWaiting()));
            }
        }
        return all;
    }

    private static void late(String where) {
        if (started == 0L) started = now();
        if (now() - started > MOST) throw new IllegalStateException("seats: not at the end after " + MOST / 1_000L + " s, at " + where);
    }

    /**
     * Only "lobby" brings the room as well. Whoever joins a running match is not told of it by himself,
     * and whoever has left one is not told that he is out.
     */
    private static void ask(Minecraft client) { arenaAction("lobby", ""); }

    /** The time limit counts from here, where all clients are in. */
    private static void allIn(List<Step> steps) { step(steps, 0L, client -> started = now()); }

    /** Waits, at most so long, and goes on either way. */
    private static void waits(List<Step> steps, String label, long most, Predicate<Minecraft> cond, Consumer<Minecraft> meanwhile) {
        step(steps, 0L, client -> { met = false; until = now() + most; });
        steps.add(new Step(0L, client -> log("seats " + label + ": " + met), "seats-wait-" + label, client -> (met = cond.test(client)) || now() > until, most + 60_000L, meanwhile));
    }

    private static void waits(List<Step> steps, String label, long most, Predicate<Minecraft> cond) {
        waits(steps, label, most, cond, TaczDevSeats::ask);
    }

    /** As waits, with a check: it fails when the condition has not come in time. */
    private static void soon(List<Step> steps, Supplier<String> name, long most, Predicate<Minecraft> cond, Function<Minecraft, String> detail) {
        step(steps, 0L, client -> { met = false; until = now() + most; });
        steps.add(new Step(0L, client -> check(name.get(), met, detail.apply(client)), "seats-soon-" + steps.size(), client -> (met = cond.test(client)) || now() > until, most + 60_000L,
                TaczDevSeats::ask));
    }

    private static void soon(List<Step> steps, String name, long most, Predicate<Minecraft> cond, Function<Minecraft, String> detail) {
        soon(steps, () -> name, most, cond, detail);
    }

    private static void signal(List<Step> steps, String name) { step(steps, 0L, client -> tell(name, "1")); }

    private static void hear(List<Step> steps, String name, long most) { waits(steps, name, most, client -> !told(name).isEmpty()); }

    private static void forget(List<Step> steps) { step(steps, 0L, client -> heard.clear()); }

    private static int diamondCount(Minecraft client) {
        int count = 0;
        for (int i = 0; i < client.player.getInventory().getContainerSize(); i++) {
            var stack = client.player.getInventory().getItem(i);
            if (stack.is(Items.DIAMOND)) count += stack.getCount();
        }
        return count;
    }

    private static boolean wears(Minecraft client) {
        return client.player.getItemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET) && client.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.IRON_CHESTPLATE)
                && client.player.getItemBySlot(EquipmentSlot.LEGS).is(Items.IRON_LEGGINGS) && client.player.getItemBySlot(EquipmentSlot.FEET).is(Items.IRON_BOOTS);
    }

    private static double fromHome(Minecraft client, double[] home) {
        return Math.hypot(client.player.getX() - baseX - home[0], client.player.getZ() - baseZ - home[2]);
    }

    private static CsgoBuyClientState.RoomEntry entry(String id) {
        return CsgoBuyClientState.rooms().stream().filter(room -> !room.isTemplate() && room.id().equals(id)).findFirst().orElse(null);
    }

    private static List<String> members() {
        var room = CsgoRoomState.room();
        return room == null ? List.of() : room.members().stream().map(CsgoRoomState.Member::name).toList();
    }

    private static List<String> terrorists() { return CsgoMatchHudState.terrorists().stream().map(CsgoMatchHudState.Face::name).toList(); }

    private static List<String> counters() { return CsgoMatchHudState.counterTerrorists().stream().map(CsgoMatchHudState.Face::name).toList(); }

    private static String state(Minecraft client) {
        return "match " + matchActive() + ", round " + CsgoMatchHudState.roundNumber() + " " + CsgoMatchHudState.phase() + ", T " + terrorists() + ", CT " + counters()
                + ", room " + members() + ", " + where(client);
    }

    private static boolean phaseIs(int round, String phase) { return matchActive() && CsgoMatchHudState.roundNumber() == round && phase.equals(CsgoMatchHudState.phase()); }

    /** The newest answer of the test plugin that begins so, or empty. */
    private static String answer(String start) { return heard.stream().filter(line -> line.startsWith(start)).findFirst().orElse(""); }

    private static long value(String line, String key) {
        Matcher found = Pattern.compile(" " + key + "=(\\d+)").matcher(line);
        return found.find() ? Long.parseLong(found.group(1)) : -1L;
    }

    /** Each tag is used once, so the line with it is the answer to this question. */
    private static void askStakes(List<Step> steps, String who, String tag, Consumer<String> keep) {
        step(steps, 300L, client -> consoleNow("maptest stakes " + who + " " + tag + " " + STAKE));
        waits(steps, "stakes-" + tag, 8_000L, client -> !answer("[MT] STAKES " + tag + " ").isEmpty());
        step(steps, 0L, client -> keep.accept(answer("[MT] STAKES " + tag + " ")));
    }

    /** Both stakes of this start were frozen and given back. */
    private static boolean givenBack(String was, String is) {
        return value(was, "open") == 1 && value(is, "open") == 0 && value(is, "refunded") == value(was, "refunded") + 1 && value(is, "frozen") == value(was, "frozen") + 1;
    }

    // ══ seats: T, owner of the room ══

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        prepare(steps, "seats", new String[]{"mateseats1", "mateseats2", "botseats"}, new String[]{MATE1, MATE2, ENEMY}, new double[][]{MATE1_HOME, MATE2_HOME, BOT_HOME});
        allIn(steps);
        // Four players, so a side holds two
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|4|13|0|false|true|true|selftest");
        act(steps, 1_500L, "team_t", "");
        TaczDevRooms.rules(steps, "seats-rules", new Object[][]{{"warmup", 0}, {"freeze-time", 5}, {"round-time", 180}, {"round-end-time", 3}, {"killer-view", 0}});
        act(steps, 500L, "ready", "");
        signal(steps, "seats-room");
        hear(steps, "seats-mate1-ready", 60_000L);
        hear(steps, "seats-bot-ready", 30_000L);
        soon(steps, "seats-three-of-four-are-in-the-room", 6_000L, client -> members().size() == 3 && entry(ROOM) != null && entry(ROOM).maxPlayers() == 4,
                client -> "room " + members() + ", most " + (entry(ROOM) == null ? "?" : entry(ROOM).maxPlayers()));

        // C-670: the thread that saves stands still, then the start. The console needs up to a second
        forget(steps);
        console(steps, 0L, "maptest slow 10000");
        act(steps, 1_500L, "start", "");
        hear(steps, "seats-mate1-out", 40_000L);
        waits(steps, "round-1-live", 30_000L, client -> phaseIs(1, "LIVE"));

        // C-671
        soon(steps, "seats-c671-one-seat-is-free-on-the-t-side", 8_000L, client -> phaseIs(1, "LIVE") && terrorists().equals(List.of(HOST)) && counters().equals(List.of(ENEMY)), TaczDevSeats::state);
        forget(steps);
        console(steps, 0L, "maptest slow 6000");
        step(steps, 1_500L, client -> tell("seats-ask", "1"));
        waits(steps, "both-answered", 25_000L, client -> !told("seats-result-1").isEmpty() && !told("seats-result-2").isEmpty());
        step(steps, 1_500L, client -> {
            String[] one = told("seats-result-1").split(" ");
            String[] two = told("seats-result-2").split(" ");
            long promised = heard.stream().filter(line -> line.contains(NEXT_ROUND) && (line.contains(MATE1) || line.contains(MATE2))).count();
            boolean ok = one.length == 3 && two.length == 3 && (one[0].equals("in") && two[0].equals("out") || one[0].equals("out") && two[0].equals("in"))
                    // Both asked in one moment, and neither was answered before the saving went on
                    && Math.abs(Long.parseLong(one[1]) - Long.parseLong(two[1])) < 1_500L && Long.parseLong(one[2]) > 2_000L && Long.parseLong(two[2]) > 2_000L
                    && promised == 1;
            check("seats-c671-exactly-one-gets-the-last-seat", ok, "answer, asked at, after ms: " + String.join(" ", one) + " | " + String.join(" ", two) + ", told of " + promised + " for the next round");
        });
        step(steps, 500L, client -> consoleNow("kill " + ENEMY));
        waits(steps, "round-2", 30_000L, client -> phaseIs(2, "FREEZE"));
        step(steps, 2_000L, client -> {
            String winner = told("seats-result-1").startsWith("in") ? MATE1 : MATE2;
            check("seats-c671-the-side-plays-with-two", matchActive() && CsgoMatchHudState.roundNumber() == 2 && terrorists().size() == 2
                    && terrorists().contains(HOST) && terrorists().contains(winner), "the seat went to " + winner + ", " + state(client));
        });

        // C-667
        step(steps, 500L, client -> {
            before = matchActive() && diamondCount(client) == 0;
            consoleNow("maptest stored " + HOST + " before");
        });
        waits(steps, "stored-before", 8_000L, client -> !answer("[MT] STORED before ").isEmpty());
        step(steps, 0L, client -> stored = answer("[MT] STORED before "));
        command(steps, 1_000L, "csgo admin close " + ROOM);
        waits(steps, "host-has-his-things", 20_000L, TaczDevRounds::own);
        step(steps, 3_000L, client -> consoleNow("maptest stored " + HOST + " after"));
        waits(steps, "stored-after", 8_000L, client -> !answer("[MT] STORED after ").isEmpty());
        step(steps, 0L, client -> {
            String is = answer("[MT] STORED after ");
            long saved = value(is, "player");
            long record = value(is, "record");
            check("seats-c667-the-player-is-stored-before-the-record-goes", before && own(client) && saved > value(stored, "player") && record > value(stored, "record")
                            && saved <= record && record - saved < 5_000L && value(is, "diamonds") == 7,
                    "in the match without his things " + before + ", before '" + stored + "', after '" + is + "'");
        });
        signal(steps, "seats-closed");
        hear(steps, "seats-done-1", 30_000L);
        hear(steps, "seats-done-2", 15_000L);
        hear(steps, "seats-done-bot", 15_000L);
        return limited(steps);
    }

    // ══ mateseats1: T, leaves during the start, then asks for the seat again ══

    static List<Step> mateOneSteps() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "mateseats1", "seats");
        allIn(steps);
        hear(steps, "seats-room", 120_000L);
        act(steps, 500L, "join_t", ROOM);
        act(steps, 1_500L, "ready", "");
        forget(steps);
        signal(steps, "seats-mate1-ready");
        waits(steps, "the-start-saves", 60_000L, client -> heard("正在进入比赛现场"));
        step(steps, 500L, client -> {
            before = heard("正在进入比赛现场") && members().contains(MATE1) && diamondCount(client) == 7;
            heard.clear();
            answered = 0L;
            asked = now();
            client.player.connection.sendCommand("csgo leave");
        });
        steps.add(new Step(0L, client -> check("seats-c670-who-leaves-while-he-is-saved-is-out-with-his-things",
                // An answer after more than four seconds: he was still being saved when he asked
                before && answered != 0L && answered - asked > 4_000L && !matchActive() && !members().contains(MATE1) && !client.player.isSpectator()
                        && fromHome(client, MATE1_HOME) < 3.0 && diamondCount(client) == 7,
                "in the room at the start " + before + ", told he is out after " + (answered == 0L ? "never" : (answered - asked) + " ms") + ", from home "
                        + String.format(Locale.ROOT, "%.1f", fromHome(client, MATE1_HOME)) + ", " + state(client)), "seats-wait-twelve-seconds", client -> {
            if (answered == 0L && heard("已恢复原背包并离开房间")) answered = now();
            return now() - asked > 12_000L;
        }, 60_000L, TaczDevSeats::ask));
        signal(steps, "seats-mate1-out");
        askForTheSeat(steps, "1", MATE1);
        return limited(steps);
    }

    // ══ mateseats2: comes to the running match only ══

    static List<Step> mateTwoSteps() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "mateseats2", "seats");
        allIn(steps);
        askForTheSeat(steps, "2", MATE2);
        return limited(steps);
    }

    private static void askForTheSeat(List<Step> steps, String number, String name) {
        // Nothing to do but to look for the sign: the two must ask together
        waits(steps, "ask", 180_000L, client -> !told("seats-ask").isEmpty(), null);
        step(steps, 0L, client -> {
            before = !matchActive() && !members().contains(name) && diamondCount(client) == 7;
            heard.clear();
            asked = now();
            arenaAction("join_t", ROOM);
        });
        waits(steps, "answer", 20_000L, client -> heard.stream().anyMatch(line -> line.contains(SIDE_FULL) || line.contains(name) && line.contains(NEXT_ROUND)), null);
        step(steps, 0L, client -> {
            in = heard.stream().anyMatch(line -> line.contains(name) && line.contains(NEXT_ROUND));
            String what = in ? "in" : heard(SIDE_FULL) ? "out" : "nothing";
            tell("seats-result-" + number, what + " " + asked + " " + (now() - asked));
        });
        soon(steps, () -> in ? "seats-c671-who-got-the-seat-keeps-his-things" : "seats-c671-who-came-too-late-has-his-things", 10_000L,
                client -> before && diamondCount(client) == 7 && (in ? matchActive() && members().contains(name)
                        : heard(SIDE_FULL) && own(client) && !members().contains(name)),
                client -> "outside with seven before " + before + ", got the seat " + in + ", " + state(client));
        hear(steps, "seats-closed", 90_000L);
        soon(steps, "seats-c671-mateseats" + number + "-has-his-things-at-the-end", 20_000L, client -> own(client) && diamondCount(client) == 7, TaczDevSeats::state);
        signal(steps, "seats-done-" + number);
    }

    // ══ botseats: CT ══

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "botseats", "seats");
        allIn(steps);
        hear(steps, "seats-room", 120_000L);
        act(steps, 500L, "join_ct", ROOM);
        act(steps, 1_500L, "ready", "");
        signal(steps, "seats-bot-ready");
        hear(steps, "seats-closed", 180_000L);
        soon(steps, "seats-bot-has-his-things-at-the-end", 20_000L, client -> own(client) && diamondCount(client) == 7, TaczDevSeats::state);
        signal(steps, "seats-done-bot");
        return limited(steps);
    }

    // ══ barred: the host of the second run ══

    static List<Step> barredHostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + STAKE_ROOM);
        prepare(steps, "barred", new String[]{"botbarred"}, new String[]{ENEMY}, new double[][]{BOT_HOME});
        allIn(steps);
        // A server that started with the folder of BLOCK has put it aside as a broken record
        console(steps, 300L, "maptest block " + ENEMY);
        console(steps, 300L, "maptest put " + HOST + " armour IRON 1");
        console(steps, 300L, "maptest put " + ENEMY + " armour IRON 1");
        signal(steps, "barred-ready");

        // C-674
        create(steps, "TEAM_DEATHMATCH", 100, 0);
        TaczDevRooms.rules(steps, "seats-c674-rules", new Object[][]{{"freeze-time", 1}});
        act(steps, 500L, "ready", "");
        waits(steps, "deathmatch-live", 30_000L, client -> matchActive() && "LIVE".equals(CsgoMatchHudState.phase()),
                client -> arenaAction(matchActive() ? "refresh" : "start", ""));
        soon(steps, "seats-c674-the-deathmatch-runs", 3_000L, client -> matchActive() && CsgoMatchHudState.tdm() && "LIVE".equals(CsgoMatchHudState.phase()), TaczDevSeats::state);
        forget(steps);
        signal(steps, "barred-join");
        hear(steps, "barred-refused", 40_000L);
        step(steps, 500L, TaczDevSeats::ask);
        step(steps, 1_500L, client -> {
            boolean askedIn = heard.stream().anyMatch(line -> line.contains(ENEMY) && line.contains("中途加入了"));
            check("seats-c674-he-is-no-fighter", askedIn && matchActive() && terrorists().contains(HOST) && !counters().contains(ENEMY)
                    && !terrorists().contains(ENEMY) && !members().contains(ENEMY), "was let in at first " + askedIn + ", " + state(client));
        });
        command(steps, 300L, "csgo admin close " + ROOM);
        waits(steps, "host-has-his-things", 20_000L, client -> own(client) && wears(client));

        // C-669
        act(steps, 1_500L, "create_room", STAKE_ROOM + "|" + STAKE_ROOM + "|DEFUSAL|2|10|13|" + STAKE + "|false|false|true|selftest");
        act(steps, 1_500L, "team_t", "");
        signal(steps, "barred-stake-room");
        hear(steps, "barred-stake-in", 40_000L);
        act(steps, 500L, "stake_confirm", "");
        act(steps, 1_000L, "ready", "");
        askStakes(steps, HOST, "h0", line -> stakes = line);
        soon(steps, "seats-c669-the-room-is-listed-with-both", 8_000L, client -> entry(STAKE_ROOM) != null && entry(STAKE_ROOM).players() == 2 && value(stakes, "open") == 1
                        && own(client) && wears(client),
                client -> "listed " + entry(STAKE_ROOM) + ", stakes '" + stakes + "', " + state(client));
        step(steps, 0L, client -> {
            before = entry(STAKE_ROOM) != null;
            heard.clear();
            tell("barred-start", "1");
        });
        act(steps, 500L, "start", "");
        soon(steps, "seats-c669-the-start-is-off-and-the-owner-has-all", 15_000L, client -> heard("背包安全保存失败") && own(client) && wears(client) && CsgoRoomState.room() == null,
                client -> "called off " + heard("背包安全保存失败") + ", wears " + wears(client) + ", " + state(client));
        soon(steps, "seats-c669-the-empty-room-is-gone", 12_000L, client -> before && heard("背包安全保存失败") && entry(STAKE_ROOM) == null,
                client -> "listed before " + before + ", now " + entry(STAKE_ROOM));
        step(steps, 500L, client -> { });
        askStakes(steps, HOST, "h1", line -> check("seats-c669-the-owner-has-his-stake-back", givenBack(stakes, line), "before '" + stakes + "', after '" + line + "'"));
        hear(steps, "barred-done", 30_000L);
        command(steps, 100L, "csgo admin close " + STAKE_ROOM);
        console(steps, 500L, "maptest block " + ENEMY + " off");
        console(steps, 300L, "clear " + HOST);
        console(steps, 300L, "clear " + ENEMY);
        signal(steps, "barred-cleaned");
        step(steps, 1_500L, client -> { });
        return limited(steps);
    }

    // ══ botbarred: cannot be saved ══

    static List<Step> barredBotSteps() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "botbarred", "barred");
        allIn(steps);
        hear(steps, "barred-ready", 60_000L);

        // C-674
        hear(steps, "barred-join", 90_000L);
        step(steps, 500L, client -> {
            before = diamondCount(client) == 7 && wears(client) && fromHome(client, BOT_HOME) < 3.0;
            heard.clear();
            arenaAction("join_ct", ROOM);
        });
        waits(steps, "refused", 15_000L, client -> heard("背包保存失败"), null);
        // Time to be taken out; whoever stays is still there after it
        step(steps, 3_000L, client -> arenaAction("lobby", ""));
        step(steps, 1_500L, client -> {
            var room = entry(ROOM);
            check("seats-c674-who-cannot-be-saved-is-in-no-room", heard("背包保存失败") && CsgoRoomState.room() == null && room != null && !room.member() && room.players() == 1 && !matchActive(),
                    "refused " + heard("背包保存失败") + ", listed " + room + ", " + state(client));
            check("seats-c674-he-is-off-the-map-with-all-he-had", before && heard("背包保存失败") && !client.player.isSpectator() && fromHome(client, BOT_HOME) < 3.0
                    && diamondCount(client) == 7 && wears(client), "had all before " + before + ", wears " + wears(client) + ", " + state(client));
        });
        signal(steps, "barred-refused");

        // C-669
        hear(steps, "barred-stake-room", 60_000L);
        act(steps, 1_000L, "join_ct", STAKE_ROOM);
        act(steps, 3_000L, "stake_confirm", "");
        act(steps, 1_000L, "ready", "");
        askStakes(steps, ENEMY, "b0", line -> stakes = line);
        forget(steps);
        step(steps, 0L, client -> before = diamondCount(client) == 7 && wears(client) && members().contains(ENEMY));
        signal(steps, "barred-stake-in");
        hear(steps, "barred-start", 40_000L);
        soon(steps, "seats-c669-who-cannot-be-saved-keeps-all", 15_000L, client -> before && heard("背包安全保存失败") && !matchActive() && !client.player.isSpectator()
                        && CsgoRoomState.room() == null && fromHome(client, BOT_HOME) < 3.0 && diamondCount(client) == 7 && wears(client),
                client -> "in the room with all before " + before + ", called off " + heard("背包安全保存失败") + ", wears " + wears(client) + ", " + state(client));
        step(steps, 2_000L, client -> { });
        askStakes(steps, ENEMY, "b1", line -> check("seats-c669-who-cannot-be-saved-has-his-stake-back", givenBack(stakes, line), "before '" + stakes + "', after '" + line + "'"));
        signal(steps, "barred-done");
        hear(steps, "barred-cleaned", 20_000L);
        step(steps, 1_000L, client -> { });
        return limited(steps);
    }
}
