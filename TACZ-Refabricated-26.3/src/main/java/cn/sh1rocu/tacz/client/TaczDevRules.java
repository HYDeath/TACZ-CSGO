package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.client.bridge.FireVisualStore;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.client.input.BombDefuseClient;
import com.tacz.guns.client.input.TaczKeys;
import com.tacz.guns.client.bridge.SmokeVisualStore;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoCalls;
import com.tacz.guns.csgo.client.CsgoLobbyKey;
import com.tacz.guns.csgo.client.CsgoMatchEndScreen;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.csgo.client.CsgoPage;
import com.tacz.guns.csgo.client.CsgoRoomState;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundTeleportToEntityPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * Room rules that need a longer match, and money and stakes. Ten sets of roles:
 * rules (official reward, joining and coming back), rules2 (loss bonus, changed rules), rules3 (kill rewards, money limit),
 * rules4 (C4 times, buy time, money rules), rules5 (C4 blast through walls), rules6 (friendly fire, watching, vote kick),
 * rules7 (stakes, breaks), rules8 (kills to win), rules9 (pistols only, snipers only, fall damage),
 * rules10 (the two rules of a map: invisible blocks stop shots, doors open).
 */
final class TaczDevRules {
    private static final String ROOM = "rulesroom";
    private static final String HOST = "TaczSelfCheck";
    private static final String ENEMY = "TaczBot";
    private static final String MATE1 = TaczDevSelfCheck.mate("materules1");
    private static final String MATE6 = TaczDevSelfCheck.mate("materules6");
    private static final String DEAGLE = "cs2_wt:deagle";
    private static final String AK = "cs2_wt:ak47";
    private static final String AWP = "cs2_wt:awp";
    private static final String SSG = "cs2_wt:ssg08";
    private static final String ZEUS = "x27:zeusx27";
    private static final String C4 = "lrtactical:c4";
    private static final String HE = "lrtactical:m67";
    private static final String FLASH = "lrtactical:flash_grenade";
    private static final String MOLOTOV = "lrtactical:molotov";

    private static long since;
    private static long nextShot;
    private static long deadline;
    private static int money;
    private static int scored;
    private static float health;
    private static float lowest;
    private static boolean halfSeen;

    private TaczDevRules() {}

    // ── Small helpers ──

    private static void when(List<Step> steps, String label, Predicate<Minecraft> gate, long most, Consumer<Minecraft> then) {
        steps.add(new Step(0L, then, label, gate, most, null));
    }

    private static void pause(List<Step> steps, long millis) { steps.add(new Step(millis, client -> { })); }

    private static void tpNow(String who, double x, double y, double z, int yaw, int pitch) {
        consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f %d %d", who, baseX + x, baseY + y, baseZ + z, yaw, pitch));
    }

    private static void put(List<Step> steps, String who, double x, double y, double z, int yaw, int pitch) {
        steps.add(new Step(250L, client -> tpNow(who, x, y, z, yaw, pitch)));
    }

    /** A turn of the head: the server sees that this player is at the keyboard. */
    private static void stir(List<Step> steps) {
        steps.add(new Step(300L, client -> client.player.setYRot(client.player.getYRot() + 20.0f)));
        steps.add(new Step(200L, client -> client.player.setYRot(client.player.getYRot() - 20.0f)));
    }

    private static boolean has(Minecraft client, String gun) { return slot(client, gun) >= 0; }

    private static int slot(Minecraft client, String id) {
        for (int i = 0; i < 9; i++) if (id.equals(gunIdAt(client, i)) || isThrowable(client.player.getInventory().getItem(i), id)) return i;
        return -1;
    }

    private static boolean kitted(Minecraft client) {
        for (int i = 0; i < 36; i++) if (client.player.getInventory().getItem(i).is(Items.SHEARS)) return true;
        return false;
    }

    private static CsgoMatchEndScreen.Result result() { return (CsgoMatchEndScreen.Result) secret(CsgoMatchEndScreen.class, null, "last"); }

    private static int score() { return CsgoMatchHudState.tScore() + CsgoMatchHudState.ctScore(); }

    private static String hud() {
        return "round " + CsgoMatchHudState.roundNumber() + " " + CsgoMatchHudState.phase() + " " + CsgoMatchHudState.tScore() + ":" + CsgoMatchHudState.ctScore()
                + ", money " + CsgoBuyClientState.balance();
    }

    /** What was heard and the last result belong to the match before. */
    private static void forget(List<Step> steps) {
        steps.add(new Step(0L, client -> {
            ((Set<?>) secret(TaczDevSelfCheck.class, null, "heard")).clear();
            CsgoMatchEndScreen.clear();
        }));
    }

    /** Closes the rooms of an earlier run, builds the map and waits for the others. */
    private static void prologue(List<Step> steps, List<String> rooms, String... others) {
        for (String room : rooms) command(steps, 150L, "csgo admin close " + room);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        forget(steps);
        for (String who : others) waitMark(steps, who + "-online", 400_000L);
    }

    private static void create(List<Step> steps, String room, String mode, int target, int stake, boolean midJoin) {
        act(steps, 1_500L, "create_room", room + "|" + room + "|" + mode + "|2|10|" + target + "|" + stake + "|false|" + midJoin + "|true|selftest");
        act(steps, 1_500L, "team_t", "");
    }

    /** Each entry is a label of the rules page and what it has to read. */
    private static void rulesAre(List<Step> steps, String name, String... wanted) {
        steps.add(new Step(1_700L, client -> {
            boolean ok = true;
            StringBuilder told = new StringBuilder();
            for (int i = 0; i < wanted.length; i += 2) {
                ok &= wanted[i + 1].equals(ruleText(wanted[i]));
                told.append(wanted[i]).append('=').append(ruleText(wanted[i])).append("; ");
            }
            check(name, ok, told.toString());
        }));
        steps.add(new Step(300L, client -> client.player.closeContainer()));
    }

    private static void join(List<Step> steps, String role, String mark, String side, String room, boolean stake) {
        waitMark(steps, mark, 500_000L);
        act(steps, 1_000L, side, room);
        if (stake) act(steps, 4_000L, "stake_confirm", "");
        act(steps, stake ? 1_000L : 4_000L, "ready", "");
        mark(steps, role);
    }

    /** Buys and checks that the thing has come. */
    private static void buy(List<Step> steps, String id) {
        buyStep(steps, id);
        pause(steps, 900L);
    }

    private static void balanceNow(List<Step> steps) {
        act(steps, 300L, "refresh", "");
        pause(steps, 1_200L);
    }

    /** The round is over when the score has changed. */
    private static void ends(List<Step> steps, String label, Consumer<List<Step>> how) {
        steps.add(new Step(0L, client -> scored = score()));
        how.accept(steps);
        when(steps, label, client -> score() > scored || result() != null, 90_000L, client -> log(hud()));
    }

    private static void killRound(List<Step> steps, String label, String who) { ends(steps, label, then -> console(then, 500L, "kill " + who)); }

    private static void over(List<Step> steps, String label) {
        steps.add(new Step(0L, client -> log(label), label, client -> !matchActive(), 60_000L, client -> arenaAction("refresh", "")));
    }

    private static Player named(Minecraft client, String name) {
        for (Player other : client.level.players()) if (other.getScoreboardName().equals(name)) return other;
        return null;
    }

    private static void aimAt(Minecraft client, Player other, double height) {
        double dx = other.getX() - client.player.getX();
        double dy = other.getY() + height - client.player.getEyeY();
        double dz = other.getZ() - client.player.getZ();
        client.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
        client.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
    }

    /** One shot every so often; reloads an empty gun. */
    private static void fireAt(Minecraft client, Player other, long every) {
        if (other == null || !other.isAlive() || other.isSpectator() || System.currentTimeMillis() < nextShot) return;
        nextShot = System.currentTimeMillis() + every;
        aimAt(client, other, 1.55);
        var gun = IClientPlayerGunOperator.fromLocalPlayer(client.player);
        if (heldRounds(client) == 0) gun.reload();
        else gun.shoot();
    }

    // ── rules: the official reward, somebody who joins late, leaves and comes back ──

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        prologue(steps, List.of(ROOM), "materules1", "botrules");
        forget(steps);
        create(steps, ROOM, "DEFUSAL", 5, 0, true);
        mark(steps, "rules-room");
        waitMark(steps, "botrules-ready", 90_000L);
        steps.add(waitPhase(1, "LIVE", 120_000L));
        mark(steps, "rules-join");
        waitMark(steps, "rules-joined", 40_000L);
        stir(steps);
        killRound(steps, "rules-r1-over", ENEMY);
        steps.add(waitPhase(2, "FREEZE", 60_000L));
        balanceNow(steps);
        steps.add(new Step(0L, client -> money = CsgoBuyClientState.balance()));
        mark(steps, "rules-r2");
        waitMark(steps, "rules-r2-seen", 30_000L);
        steps.add(new Step(0L, client -> check("rules-mid-joiner-has-800-and-the-round-money", money == 800 + 3250 && told("rules-mate-r2").equals(String.valueOf(money)),
                "host " + money + ", joiner " + told("rules-mate-r2") + ", 800 at the start and 3250 for the round won")));
        steps.add(waitPhase(2, "LIVE", 60_000L));
        stir(steps);
        killRound(steps, "rules-r2-over", ENEMY);
        steps.add(waitPhase(3, "LIVE", 60_000L));
        stir(steps);
        mark(steps, "rules-leave");
        waitMark(steps, "rules-left", 30_000L);
        killRound(steps, "rules-r3-over", ENEMY);
        steps.add(waitPhase(4, "LIVE", 60_000L));
        stir(steps);
        killRound(steps, "rules-r4-over", ENEMY);
        // Half of a match to five is four rounds: the sides change, the host is CT now.
        steps.add(waitPhase(5, "FREEZE", 60_000L));
        mark(steps, "rules-swapped");
        waitMark(steps, "rules-back", 40_000L);
        steps.add(waitPhase(5, "LIVE", 60_000L));
        stir(steps);
        killRound(steps, "rules-r5-over", HOST);
        steps.add(waitPhase(6, "LIVE", 60_000L));
        stir(steps);
        killRound(steps, "rules-r6-over", ENEMY);
        when(steps, "rules-result", client -> result() != null, 20_000L, client -> { });
        steps.add(new Step(4_000L, client -> {
            var result = result();
            check("rules-official-reward-is-paid", result.own() != null && result.own().reward() > 0 && heard("官方奖励") && heard("已到账") && !heard("本房间改过规则"),
                    String.valueOf(result.own()));
            shot(client, "reward");
        }));
        mark(steps, "rules-end");
        waitMark(steps, "rules-mate-done", 40_000L);
        over(steps, "rules-over");
        command(steps, 3_000L, "csgo admin close " + ROOM);
        mark(steps, "rules-closed");
        return steps;
    }

    static List<Step> mateSteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "materules1-online");
        forget(steps);
        waitMark(steps, "rules-join", 500_000L);
        act(steps, 500L, "join_t", ROOM);
        pause(steps, 1_500L);
        mark(steps, "rules-joined");
        waitMark(steps, "rules-r2", 90_000L);
        balanceNow(steps);
        steps.add(new Step(0L, client -> tell("rules-mate-r2", String.valueOf(CsgoBuyClientState.balance()))));
        mark(steps, "rules-r2-seen");
        waitMark(steps, "rules-leave", 120_000L);
        balanceNow(steps);
        steps.add(new Step(0L, client -> money = CsgoBuyClientState.balance()));
        command(steps, 200L, "csgo leave");
        when(steps, "rules-mate-out", client -> !matchActive(), 20_000L, client -> { });
        mark(steps, "rules-left");
        waitMark(steps, "rules-swapped", 200_000L);
        act(steps, 500L, "join_ct", ROOM);
        pause(steps, 3_000L);
        balanceNow(steps);
        steps.add(new Step(0L, client -> check("rules-money-of-a-leaver-is-reset-at-half-time", money > 800 && CsgoBuyClientState.balance() == 800,
                "left with " + money + ", back after the change of sides with " + CsgoBuyClientState.balance())));
        mark(steps, "rules-back");
        waitMark(steps, "rules-end", 200_000L);
        steps.add(new Step(0L, client -> {
            var result = result();
            check("rules-joiner-gets-the-reward", result != null && result.own() != null && result.own().reward() > 0 && heard("已到账"),
                    result == null ? "no result" : String.valueOf(result.own()));
        }));
        mark(steps, "rules-mate-done");
        waitMark(steps, "rules-closed", 60_000L);
        return steps;
    }

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "botrules-online");
        forget(steps);
        join(steps, "botrules-ready", "rules-room", "join_ct", ROOM, false);
        waitMark(steps, "rules-closed", 500_000L);
        return steps;
    }

    // ── rules2: the loss bonus, and a room with a changed rule pays nothing ──

    private static final String ROOM2 = ROOM + "2";

    static List<Step> lossHostSteps() {
        List<Step> steps = new ArrayList<>();
        prologue(steps, List.of(ROOM2), "botrules2");
        forget(steps);
        create(steps, ROOM2, "DEFUSAL", 7, 0, false);
        openRules(steps);
        ruleClicks(steps, "回合时间", true, false, 1);
        rulesAre(steps, "rules-changed-round-time", "回合时间", "75 秒");
        mark(steps, "rules2-room");
        waitMark(steps, "botrules2-ready", 90_000L);
        for (int round = 1; round <= 7; round++) {
            steps.add(waitPhase(round, "LIVE", 120_000L));
            stir(steps);
            killRound(steps, "rules2-r" + round + "-over", ENEMY);
        }
        when(steps, "rules2-result", client -> result() != null, 20_000L, client -> { });
        steps.add(new Step(4_000L, client -> {
            var result = result();
            check("rules-changed-rules-pay-no-reward", heard("本房间改过规则") && result.own() != null && result.own().reward() == 0 && !heard("已到账"),
                    String.valueOf(result.own()));
        }));
        mark(steps, "rules2-end");
        waitMark(steps, "rules2-enemy-done", 30_000L);
        over(steps, "rules2-over");
        command(steps, 3_000L, "csgo admin close " + ROOM2);
        mark(steps, "rules2-closed");
        return steps;
    }

    static List<Step> lossEnemySteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "botrules2-online");
        forget(steps);
        join(steps, "botrules2-ready", "rules2-room", "join_ct", ROOM2, false);
        int[] wanted = {800 + 1900, 800 + 1900 + 2400, 800 + 1900 + 2400 + 2900, 800 + 1900 + 2400 + 2900 + 3400, 800 + 1900 + 2400 + 2900 + 3400 + 3400};
        String[] names = {"1900", "2400", "2900", "3400", "stays-3400"};
        for (int i = 0; i < wanted.length; i++) {
            int index = i;
            steps.add(waitPhase(i + 2, "FREEZE", 120_000L));
            balanceNow(steps);
            steps.add(new Step(0L, client -> check("rules-loss-bonus-" + names[index], CsgoBuyClientState.balance() == wanted[index],
                    "money " + CsgoBuyClientState.balance() + ", wanted " + wanted[index])));
        }
        waitMark(steps, "rules2-end", 300_000L);
        steps.add(new Step(0L, client -> check("rules-changed-rules-pay-the-loser-nothing", result() != null && result().own() != null && result().own().reward() == 0,
                String.valueOf(result()))));
        mark(steps, "rules2-enemy-done");
        waitMark(steps, "rules2-closed", 60_000L);
        return steps;
    }

    // ── rules3: the money limit and what a kill pays ──

    private static final String ROOM3 = ROOM + "3";

    /** A round in which the host buys this gun and kills the one enemy with it. */
    private static void reward(List<Step> steps, int round, String gun, String name, int wanted) {
        steps.add(waitPhase(round, "FREEZE", 90_000L));
        if (gun != null) buy(steps, gun);
        steps.add(waitPhase(round, "LIVE", 60_000L));
        put(steps, HOST, 0.5, 0, -10.0, 0, 0);
        put(steps, ENEMY, 0.5, 0, -7.0, 180, 0);
        steps.add(new Step(500L, client -> {
            int at = gun == null ? 1 : slot(client, gun);
            if (at >= 0) arenaSelect(client, at);
        }));
        balanceNow(steps);
        steps.add(new Step(800L, client -> {
            money = CsgoBuyClientState.balance();
            scored = score();
            deadline = System.currentTimeMillis() + 12_000L;
        }));
        when(steps, "rules3-r" + round + "-shot", client -> {
            if (score() > scored || System.currentTimeMillis() > deadline) return true;
            fireAt(client, named(client, ENEMY), 500L);
            return false;
        }, 20_000L, client -> { });
        balanceNow(steps);
        steps.add(new Step(0L, client -> {
            boolean killed = score() > scored;
            boolean right = gun == null || has(client, gun);
            check("rules-" + name, killed && right && CsgoBuyClientState.balance() == wanted + (wanted == 16_000 ? 0 : money),
                    "money " + money + " -> " + CsgoBuyClientState.balance() + ", killed " + killed + ", holds " + gunIdAt(client, client.player.getInventory().getSelectedSlot()));
            if (!killed) consoleNow("kill " + ENEMY);
        }));
        when(steps, "rules3-r" + round + "-over", client -> score() > scored, 15_000L, client -> { });
    }

    static List<Step> gunHostSteps() {
        List<Step> steps = new ArrayList<>();
        prologue(steps, List.of(ROOM3), "botrules3");
        create(steps, ROOM3, "DEFUSAL", 13, 0, false);
        openRules(steps);
        ruleClicks(steps, "起始金钱", true, true, 15);
        ruleClicks(steps, "起始金钱", true, false, 2);
        rulesAre(steps, "rules-kill-money-room", "起始金钱", "$16000");
        mark(steps, "rules3-room");
        waitMark(steps, "botrules3-ready", 90_000L);
        // 16000 is the value the reward rows do not add to: the kill and the won round may not go above it.
        reward(steps, 1, null, "money-stops-at-16000", 16_000);
        steps.add(waitPhase(2, "FREEZE", 60_000L));
        balanceNow(steps);
        steps.add(new Step(0L, client -> check("rules-money-stops-at-16000-after-the-win", CsgoBuyClientState.balance() == 16_000, hud())));
        reward(steps, 2, AWP, "awp-kill-pays-100", 100);
        reward(steps, 3, "cs2_wt:xm1014", "xm1014-kill-pays-600", 600);
        reward(steps, 4, "cs2_wt:mac10", "smg-kill-pays-600", 600);
        reward(steps, 5, "lradd:p90", "p90-kill-pays-300", 300);
        reward(steps, 6, "tacz:m249", "m249-kill-pays-300", 300);
        reward(steps, 7, SSG, "ssg08-kill-pays-300", 300);
        reward(steps, 8, "cs2_wt:g3sg1", "auto-sniper-kill-pays-300", 300);
        reward(steps, 9, ZEUS, "zeus-kill-pays-100", 100);
        command(steps, 2_000L, "csgo admin close " + ROOM3);
        mark(steps, "rules3-closed");
        return steps;
    }

    static List<Step> gunEnemySteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "botrules3-online");
        join(steps, "botrules3-ready", "rules3-room", "join_ct", ROOM3, false);
        waitMark(steps, "rules3-closed", 600_000L);
        return steps;
    }

    // ── rules4: times of the C4, the buy time, start money, money limit, the pause after a round ──

    private static final String ROOM4 = ROOM + "4";

    private static void plant(List<Step> steps, String name) {
        put(steps, HOST, 13.5, 0, 0.5, -90, 30);
        steps.add(new Step(1_500L, client -> {
            int at = slot(client, C4);
            if (at >= 0) arenaSelect(client, at);
            since = System.currentTimeMillis();
            client.options.keyInventory.setDown(true);
        }));
        steps.add(new Step(0L, client -> {
            client.options.keyInventory.setDown(false);
            long took = System.currentTimeMillis() - since;
            check(name, took > 6_600L && took < 8_800L, took + " ms with 1.2 s in the hand and 6 s of planting");
        }, "rules4-planted", client -> CsgoMatchHudState.bombPlanted(), 20_000L, null));
    }

    private static void defuse(List<Step> steps, String name, long least, long most) {
        put(steps, ENEMY, 12.2, 0, 0.5, -90, 50);
        steps.add(new Step(1_500L, client -> {
            scored = CsgoMatchHudState.ctScore();
            since = System.currentTimeMillis();
            client.options.keyInventory.setDown(true);
        }));
        steps.add(new Step(600L, client -> check(name + "-begins", BombDefuseClient.isHolding(), "holding " + BombDefuseClient.isHolding())));
        steps.add(new Step(0L, client -> {
            client.options.keyInventory.setDown(false);
            long took = System.currentTimeMillis() - since;
            check(name, took > least && took < most, took + " ms");
        }, "rules4-defused", client -> !BombDefuseClient.isHolding(), 15_000L, null));
        steps.add(new Step(1_500L, client -> check(name + "-wins-the-round", CsgoMatchHudState.ctScore() > scored, hud())));
    }

    static List<Step> bombHostSteps() {
        List<Step> steps = new ArrayList<>();
        prologue(steps, List.of(ROOM4), "botrules4");
        create(steps, ROOM4, "DEFUSAL", 4, 0, false);
        openRules(steps);
        ruleClicks(steps, "下包时间", true, true, 2);
        ruleClicks(steps, "下包时间", true, false, 8);
        ruleClicks(steps, "拆包时间", false, false, 6);
        ruleClicks(steps, "有钳子的拆包时间", false, false, 4);
        ruleClicks(steps, "开打后可购买", false, false, 3);
        ruleClicks(steps, "起始金钱", true, false, 7);
        ruleClicks(steps, "金钱上限", false, true, 1);
        ruleClicks(steps, "金钱上限", false, false, 4);
        ruleClicks(steps, "回合结束后停顿", false, false, 4);
        ruleClicks(steps, "中场休息", false, false, 3);
        rulesAre(steps, "rules-bomb-room", "下包时间", "6 秒", "拆包时间", "7 秒", "有钳子的拆包时间", "3 秒", "开打后可购买", "5 秒",
                "起始金钱", "$1500", "金钱上限", "$2000", "回合结束后停顿", "3 秒", "中场休息", "不休息");
        mark(steps, "rules4-room");
        waitMark(steps, "botrules4-ready", 90_000L);
        steps.add(waitPhase(1, "FREEZE", 120_000L));
        balanceNow(steps);
        steps.add(new Step(0L, client -> check("rules-start-money-1500", CsgoBuyClientState.balance() == 1500, hud())));

        steps.add(waitPhase(1, "LIVE", 60_000L));
        steps.add(new Step(0L, client -> since = System.currentTimeMillis()));
        stir(steps);
        steps.add(new Step(1_000L, client -> money = CsgoBuyClientState.balance()));
        buyStep(steps, HE);
        steps.add(new Step(1_200L, client -> check("rules-can-buy-within-the-buy-time", money - CsgoBuyClientState.balance() == 300 && has(client, HE),
                money + " -> " + CsgoBuyClientState.balance() + ", " + CsgoBuyClientState.message())));
        steps.add(new Step(0L, client -> money = CsgoBuyClientState.balance(), "rules4-bought-late", client -> System.currentTimeMillis() - since > 8_000L, 12_000L, null));
        buyStep(steps, FLASH);
        steps.add(new Step(1_500L, client -> check("rules-no-buying-after-the-buy-time", CsgoBuyClientState.balance() == money && !has(client, FLASH),
                money + " -> " + CsgoBuyClientState.balance() + ", " + CsgoBuyClientState.message())));
        steps.add(new Step(100L, client -> TaczClientAccess.setScreen(client, null)));
        plant(steps, "rules-plant-time-6-s");
        mark(steps, "rules4-planted1");
        waitMark(steps, "rules4-defused1", 40_000L);

        steps.add(waitPhase(2, "FREEZE", 60_000L));
        balanceNow(steps);
        steps.add(new Step(0L, client -> check("rules-money-stops-at-the-limit-of-the-room", CsgoBuyClientState.balance() == 2000, hud())));
        waitMark(steps, "rules4-money2", 20_000L);
        steps.add(waitPhase(2, "LIVE", 60_000L));
        stir(steps);
        console(steps, 500L, "kill " + ENEMY);
        steps.add(waitPhase(2, "ENDED", 20_000L));
        steps.add(new Step(0L, client -> since = System.currentTimeMillis()));
        steps.add(waitPhase(3, "FREEZE", 20_000L));
        steps.add(new Step(0L, client -> {
            long took = System.currentTimeMillis() - since;
            check("rules-pause-after-a-round-3-s", took > 2_200L && took < 4_500L, took + " ms, 7 s without the change");
        }));
        waitMark(steps, "rules4-kit", 30_000L);

        steps.add(waitPhase(3, "LIVE", 60_000L));
        stir(steps);
        plant(steps, "rules-plant-time-6-s-again");
        mark(steps, "rules4-planted3");
        waitMark(steps, "rules4-defused3", 40_000L);

        // Three rounds are half of a match to four: without a break the fourth has the sides changed.
        steps.add(waitPhase(4, "FREEZE", 60_000L));
        balanceNow(steps);
        steps.add(new Step(0L, client -> check("rules-start-money-again-after-the-change-of-sides", CsgoBuyClientState.balance() == 1500
                && CsgoMatchHudState.isCounterTerrorist(client.player.getUUID()), hud())));
        mark(steps, "rules4-half");
        waitMark(steps, "rules4-enemy-done", 30_000L);
        command(steps, 1_000L, "csgo admin close " + ROOM4);
        mark(steps, "rules4-closed");
        return steps;
    }

    static List<Step> bombEnemySteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "botrules4-online");
        join(steps, "botrules4-ready", "rules4-room", "join_ct", ROOM4, false);
        sameBase(steps);
        waitMark(steps, "rules4-planted1", 200_000L);
        defuse(steps, "rules-defuse-time-7-s", 6_500L, 7_900L);
        mark(steps, "rules4-defused1");
        steps.add(waitPhase(2, "FREEZE", 60_000L));
        balanceNow(steps);
        steps.add(new Step(0L, client -> check("rules-the-other-side-stops-at-the-limit-too", CsgoBuyClientState.balance() == 2000, hud())));
        mark(steps, "rules4-money2");
        steps.add(waitPhase(3, "FREEZE", 90_000L));
        buy(steps, "DEFUSE_KIT");
        steps.add(new Step(300L, client -> check("rules-kit-bought", kitted(client) && CsgoBuyClientState.balance() == 1600, hud())));
        mark(steps, "rules4-kit");
        waitMark(steps, "rules4-planted3", 120_000L);
        defuse(steps, "rules-defuse-time-with-a-kit-3-s", 2_800L, 4_000L);
        mark(steps, "rules4-defused3");
        waitMark(steps, "rules4-half", 90_000L);
        mark(steps, "rules4-enemy-done");
        waitMark(steps, "rules4-closed", 30_000L);
        return steps;
    }

    // ── rules5: the blast of the C4 in a closed box, once by the wave and once straight ──

    private static void blastRoom(List<Step> steps, String id, boolean straight) {
        create(steps, ROOM + id, "DEFUSAL", 5, 0, false);
        openRules(steps);
        ruleClicks(steps, "C4 爆炸倒计时", false, false, 6);
        if (straight) ruleClicks(steps, "C4 爆炸方式", true, false, 1);
        rulesAre(steps, "rules-blast-room-" + id, "C4 爆炸倒计时", "10 秒", "C4 爆炸方式", straight ? "直线，能穿墙" : "冲击波，不穿墙");
        mark(steps, "rules" + id + "-room");
        waitMark(steps, "botrules" + id + "-ready", 90_000L);
        steps.add(waitPhase(1, "LIVE", 120_000L));
        stir(steps);
        put(steps, HOST, 13.5, 0, 0.5, -90, 30);
        steps.add(new Step(1_500L, client -> {
            int at = slot(client, C4);
            if (at >= 0) arenaSelect(client, at);
            client.options.keyInventory.setDown(true);
        }));
        steps.add(new Step(0L, client -> client.options.keyInventory.setDown(false), "rules" + id + "-planted", client -> CsgoMatchHudState.bombPlanted(), 20_000L, null));
        // Bedrock all around two blocks of air, eight blocks from the C4: no open way leads in.
        steps.add(new Step(100L, client -> {
            consoleNow("fill " + (baseX + 4) + " " + (baseY - 1) + " " + (baseZ - 1) + " " + (baseX + 6) + " " + (baseY + 2) + " " + (baseZ + 1) + " minecraft:bedrock");
            consoleNow("fill " + (baseX + 5) + " " + baseY + " " + baseZ + " " + (baseX + 5) + " " + (baseY + 1) + " " + baseZ + " minecraft:air");
        }));
        put(steps, ENEMY, 5.5, 0, 0.5, 0, 0);
        mark(steps, "rules" + id + "-boxed");
        waitMark(steps, "rules" + id + "-measured", 90_000L);
        steps.add(new Step(500L, client -> {
            consoleNow("fill " + (baseX + 4) + " " + baseY + " " + (baseZ - 1) + " " + (baseX + 6) + " " + (baseY + 2) + " " + (baseZ + 1) + " minecraft:air");
            consoleNow("fill " + (baseX + 4) + " " + (baseY - 1) + " " + (baseZ - 1) + " " + (baseX + 6) + " " + (baseY - 1) + " " + (baseZ + 1) + " minecraft:stone");
        }));
        command(steps, 1_000L, "csgo admin close " + ROOM + id);
        mark(steps, "rules" + id + "-closed");
        over(steps, "rules" + id + "-over");
    }

    static List<Step> blastHostSteps() {
        List<Step> steps = new ArrayList<>();
        prologue(steps, List.of(ROOM + "5a", ROOM + "5b"), "botrules5");
        blastRoom(steps, "5a", false);
        blastRoom(steps, "5b", true);
        return steps;
    }

    static List<Step> blastEnemySteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "botrules5-online");
        for (String id : new String[]{"5a", "5b"}) {
            boolean straight = id.equals("5b");
            join(steps, "botrules" + id + "-ready", "rules" + id + "-room", "join_ct", ROOM + id, false);
            sameBase(steps);
            waitMark(steps, "rules" + id + "-boxed", 200_000L);
            steps.add(new Step(1_500L, client -> {
                lowest = client.player.getHealth();
                check("rules-blast-" + id + "-in-the-box", Math.hypot(client.player.getX() - baseX - 5.5, client.player.getZ() - baseZ - 0.5) < 0.6 && lowest == 100.0f,
                        client.player.position() + " health " + lowest);
            }));
            // The next freeze time heals everybody, so the lowest value on the way there counts.
            steps.add(new Step(0L, client -> check(straight ? "rules-blast-straight-goes-through-walls" : "rules-blast-wave-does-not-go-through-walls",
                    straight ? lowest < 90.0f : lowest == 100.0f, "lowest health in the box " + lowest), "rules" + id + "-exploded", client -> {
                lowest = Math.min(lowest, client.player.getHealth());
                return CsgoMatchHudState.roundNumber() >= 2 && "FREEZE".equals(CsgoMatchHudState.phase());
            }, 60_000L, null));
            mark(steps, "rules" + id + "-measured");
            waitMark(steps, "rules" + id + "-closed", 60_000L);
            over(steps, "rules" + id + "-enemy-over");
        }
        return steps;
    }

    // ── rules6: friendly fire, hurting the own side without being put out, watching everybody, vote kick off ──

    private static final String ROOM6 = ROOM + "6";

    /** Host, mate and enemy stand in one line along x, the host in the middle. */
    private static void together(List<Step> steps, double mate, double enemy) {
        put(steps, HOST, 0.5, 0, -10.0, 0, 0);
        put(steps, MATE6, 0.5 + mate, 0, -10.0, 0, 0);
        put(steps, ENEMY, 0.5 + enemy, 0, -10.0, 0, 0);
    }

    private static void throwDown(List<Step> steps, String id, String name) {
        steps.add(new Step(500L, client -> {
            int at = slot(client, id);
            if (at >= 0) arenaSelect(client, at);
            client.player.setXRot(90.0f);
        }));
        steps.add(new Step(1_400L, client -> {
            client.player.setXRot(90.0f);
            health = client.player.getHealth();
            check(name, throwHeld(client), "held " + client.player.getMainHandItem());
        }));
    }

    private static float number(String told) { return told.isEmpty() ? -1.0f : Float.parseFloat(told); }

    static List<Step> fireHostSteps() {
        List<Step> steps = new ArrayList<>();
        prologue(steps, List.of(ROOM6), "materules6", "botrules6");
        forget(steps);
        create(steps, ROOM6, "DEFUSAL", 13, 0, false);
        openRules(steps);
        ruleClicks(steps, "队友枪伤", true, true, 6);
        ruleClicks(steps, "队友枪伤", true, false, 7);
        ruleClicks(steps, "队友手雷伤害", false, false, 13);
        ruleClicks(steps, "自己手雷伤自己", false, true, 2);
        ruleClicks(steps, "踢出打队友的人", false, false, 1);
        ruleClicks(steps, "可以投票踢人", false, false, 1);
        ruleClicks(steps, "起始金钱", true, true, 15);
        ruleClicks(steps, "起始金钱", true, false, 2);
        ruleClicks(steps, "起始生命", true, true, 1);
        ruleClicks(steps, "回合时间", true, true, 1);
        ruleClicks(steps, "阵亡后观战", true, false, 1);
        rulesAre(steps, "rules-friendly-room", "队友枪伤", "100%", "队友手雷伤害", "20%", "自己手雷伤自己", "关", "踢出打队友的人", "关",
                "可以投票踢人", "关", "起始金钱", "$16000", "起始生命", "200", "回合时间", "120 秒", "阵亡后观战", "看所有人");
        mark(steps, "rules6-room");
        waitMark(steps, "materules6-ready", 90_000L);
        waitMark(steps, "botrules6-ready", 90_000L);

        // Round 1: far more than 50 of a team mate right at the start, and it kills him
        steps.add(waitPhase(1, "FREEZE", 120_000L));
        buy(steps, DEAGLE);
        balanceNow(steps);
        steps.add(new Step(0L, client -> money = CsgoBuyClientState.balance()));
        steps.add(waitPhase(1, "LIVE", 60_000L));
        steps.add(new Step(0L, client -> since = System.currentTimeMillis()));
        put(steps, HOST, 0.5, 0, -10.0, 0, 0);
        put(steps, MATE6, 0.5, 0, -7.0, 180, 0);
        steps.add(new Step(300L, client -> arenaSelect(client, 1)));
        steps.add(new Step(1_100L, client -> deadline = 0L));
        when(steps, "rules6-mate-shot", client -> {
            if (CsgoMatchHudState.terrorists().stream().anyMatch(face -> !face.id().equals(client.player.getUUID()) && !face.alive())) return true;
            if (deadline == 0L) deadline = System.currentTimeMillis() - since;
            fireAt(client, named(client, MATE6), 500L);
            return false;
        }, 20_000L, client -> { });
        pause(steps, 2_000L);
        balanceNow(steps);
        steps.add(new Step(0L, client -> {
            check("rules-team-damage-kick-off-keeps-him", deadline < 4_500L && matchActive() && client.player.isAlive() && !client.player.isSpectator() && !heard("因为伤害队友被请出比赛"),
                    "first shot " + deadline + " ms after the start, match " + matchActive());
            check("rules-team-kill-costs-300", money - CsgoBuyClientState.balance() == 300 && heard("误伤队友"), money + " -> " + CsgoBuyClientState.balance());
        }));
        killRound(steps, "rules6-r1-over", ENEMY);

        // Round 2: a grenade between the thrower, a mate and an enemy
        steps.add(waitPhase(2, "FREEZE", 60_000L));
        command(steps, 500L, "csgo votekick " + MATE6);
        steps.add(new Step(1_500L, client -> check("rules-vote-kick-off", heard("这个房间不能投票踢人") && CsgoCalls.state().vote() == null && !CsgoCalls.state().mayKick(),
                "vote " + CsgoCalls.state().vote() + ", may kick " + CsgoCalls.state().mayKick())));
        buy(steps, HE);
        steps.add(waitPhase(2, "LIVE", 60_000L));
        together(steps, -3.0, 3.0);
        steps.add(new Step(1_500L, client -> { }));
        mark(steps, "rules6-he-set");
        pause(steps, 500L);
        throwDown(steps, HE, "rules6-grenade-thrown");
        mark(steps, "rules6-he-thrown");
        waitMark(steps, "rules6-mate-he", 30_000L);
        waitMark(steps, "rules6-enemy-he", 30_000L);
        steps.add(new Step(200L, client -> {
            float mate = number(told("rules6-mate-lost-he"));
            float enemy = number(told("rules6-enemy-lost-he"));
            check("rules-own-grenade-damage-off", client.player.getHealth() == health && enemy > 10.0f, "thrower " + health + " -> " + client.player.getHealth() + ", enemy lost " + enemy);
            check("rules-team-grenade-damage-20", enemy > 10.0f && mate > enemy * 0.08f && mate < enemy * 0.4f, "mate lost " + mate + ", enemy " + enemy + " at the same distance, 85% without the change");
        }));
        killRound(steps, "rules6-r2-over", ENEMY);

        // Round 3: fire under a mate and an enemy
        steps.add(waitPhase(3, "FREEZE", 60_000L));
        buy(steps, MOLOTOV);
        steps.add(waitPhase(3, "LIVE", 60_000L));
        together(steps, -1.0, 1.0);
        steps.add(new Step(1_000L, client -> { }));
        mark(steps, "rules6-fire-set");
        pause(steps, 500L);
        throwDown(steps, MOLOTOV, "rules6-molotov-thrown");
        when(steps, "rules6-burns", client -> FireVisualStore.fires() > 0, 6_000L, client -> shot(client, "team_fire"));
        steps.add(new Step(2_500L, client -> {
            tpNow(HOST, -10.0, 0, -2.0, 0, 0);
            tpNow(MATE6, -10.0, 0, 3.0, 0, 0);
            tpNow(ENEMY, 10.0, 0, 3.0, 0, 0);
        }));
        pause(steps, 1_500L);
        mark(steps, "rules6-fire-over");
        waitMark(steps, "rules6-mate-fire", 30_000L);
        waitMark(steps, "rules6-enemy-fire", 30_000L);
        steps.add(new Step(200L, client -> {
            float mate = number(told("rules6-mate-lost-fire"));
            float enemy = number(told("rules6-enemy-lost-fire"));
            check("rules-fire-hurts-a-teammate-less", enemy > 10.0f && mate > 0.0f && mate < enemy * 0.7f, "mate lost " + mate + ", enemy " + enemy + ", 40% for the own side");
        }));
        killRound(steps, "rules6-r3-over", ENEMY);

        // Round 4: dead, the host may watch the enemy
        steps.add(waitPhase(4, "LIVE", 90_000L));
        stir(steps);
        console(steps, 500L, "kill " + HOST);
        steps.add(new Step(4_000L, client -> {
            for (var info : client.player.connection.getOnlinePlayers()) {
                if (info.getProfile().name().equals(ENEMY)) client.player.connection.send(new ServerboundTeleportToEntityPacket(info.getProfile().id()));
            }
        }));
        steps.add(new Step(1_500L, client -> {
            String watched = client.getCameraEntity() == null ? "nothing" : client.getCameraEntity().getScoreboardName();
            check("rules-watch-everybody", client.player.isSpectator() && watched.equals(ENEMY), "watches " + watched);
            shot(client, "watch_enemy");
        }));
        command(steps, 1_000L, "csgo admin close " + ROOM6);
        mark(steps, "rules6-closed");
        return steps;
    }

    private static void victim(List<Step> steps, String who, String kind, String set, String over, long wait) {
        waitMark(steps, set, 200_000L);
        steps.add(new Step(100L, client -> health = client.player.getHealth()));
        waitMark(steps, over, 60_000L);
        steps.add(new Step(wait, client -> tell("rules6-" + who + "-lost-" + kind, String.valueOf(health - client.player.getHealth()))));
        mark(steps, "rules6-" + who + "-" + kind);
    }

    static List<Step> fireMateSteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "materules6-online");
        join(steps, "materules6-ready", "rules6-room", "join_t", ROOM6, false);
        victim(steps, "mate", "he", "rules6-he-set", "rules6-he-thrown", 6_500L);
        victim(steps, "mate", "fire", "rules6-fire-set", "rules6-fire-over", 500L);
        waitMark(steps, "rules6-closed", 200_000L);
        return steps;
    }

    static List<Step> fireEnemySteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "botrules6-online");
        join(steps, "botrules6-ready", "rules6-room", "join_ct", ROOM6, false);
        victim(steps, "enemy", "he", "rules6-he-set", "rules6-he-thrown", 6_500L);
        victim(steps, "enemy", "fire", "rules6-fire-set", "rules6-fire-over", 500L);
        waitMark(steps, "rules6-closed", 200_000L);
        return steps;
    }

    // ── rules7: stakes. A draw with everything switched off, and a side that leaves in a break ──

    private static final String DRAW = ROOM + "7a";
    private static final String HALF = ROOM + "7b";
    private static final String TIMEOUT = ROOM + "7c";

    private static boolean staked(Minecraft client) {
        var room = CsgoRoomState.room();
        return room != null && room.members().stream().anyMatch(member -> member.id().equals(client.player.getUUID()) && member.staked());
    }

    private static boolean press(Minecraft client, String button) {
        return TaczClientAccess.screen(client) instanceof CsgoPage page && page.press(button, false);
    }

    /** The button of the room page changes as soon as it is pressed. */
    private static void stakeButton(List<Step> steps) {
        steps.add(new Step(1_000L, client -> TaczDevFire.system(client, net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.getBoundKeyOf(CsgoLobbyKey.OPEN_KEY).getValue(), TaczKeys.PRESS, 0)));
        steps.add(new Step(100L, client -> TaczDevFire.system(client, net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.getBoundKeyOf(CsgoLobbyKey.OPEN_KEY).getValue(), TaczKeys.RELEASE, 0)));
        steps.add(new Step(2_000L, client -> check("rules-stake-button-is-there", !staked(client) && press(client, "确认押注"), String.valueOf(TaczClientAccess.screen(client)))));
        steps.add(new Step(700L, client -> {
            check("rules-stake-confirm-shows-at-once", staked(client), "staked " + staked(client));
            shot(client, "staked");
        }));
        steps.add(new Step(100L, client -> check("rules-stake-button-turns-to-cancel", press(client, "撤销押注"), "")));
        steps.add(new Step(700L, client -> {
            check("rules-stake-cancel-shows-at-once", !staked(client), "staked " + staked(client));
            shot(client, "stake_taken_back");
        }));
        steps.add(new Step(100L, client -> check("rules-stake-button-turns-to-confirm", press(client, "确认押注"), "")));
        steps.add(new Step(1_000L, client -> TaczClientAccess.setScreen(client, null)));
    }

    /** The other side has left: the match is the host's, and so are the stakes. */
    private static void stakesWon(List<Step> steps, String name) {
        when(steps, name + "-result", client -> result() != null, 150_000L, client -> { });
        steps.add(new Step(1_000L, client -> {
            var result = result();
            check(name, result.winner() == result.viewer() && result.own() != null && result.own().stake() > 0 && heard("已全部离开"), String.valueOf(result));
        }));
        over(steps, name + "-over");
    }

    static List<Step> stakeHostSteps() {
        List<Step> steps = new ArrayList<>();
        prologue(steps, List.of(DRAW, HALF, TIMEOUT), "botrules7");

        forget(steps);
        create(steps, DRAW, "DEFUSAL", 3, 100, false);
        openRules(steps);
        ruleClicks(steps, "半场换边", false, false, 1);
        ruleClicks(steps, "平分后打加时", false, false, 1);
        ruleClicks(steps, "可以投降", false, false, 1);
        ruleClicks(steps, "每队暂停次数", false, false, 3);
        rulesAre(steps, "rules-switches-off", "半场换边", "关", "平分后打加时", "关", "可以投降", "关", "每队暂停次数", "不能暂停");
        mark(steps, "rules7a-room");
        waitMark(steps, "botrules7a-ready", 90_000L);
        stakeButton(steps);
        steps.add(waitPhase(1, "LIVE", 90_000L));
        command(steps, 500L, "csgo surrender");
        steps.add(new Step(1_500L, client -> check("rules-surrender-off", heard("这个房间不能投降") && CsgoCalls.state().vote() == null && !CsgoCalls.state().maySurrender(),
                "may give up " + CsgoCalls.state().maySurrender())));
        command(steps, 200L, "csgo timeout");
        steps.add(new Step(1_500L, client -> {
            var calls = CsgoCalls.state();
            check("rules-no-timeouts", heard("这个房间不能暂停") && !calls.mayCall() && calls.timeouts()[0] == 0 && calls.timeouts()[1] == 0 && calls.vote() == null
                    && calls.now() == CsgoCalls.Break.NONE && calls.next() == 2, "may call " + calls.mayCall() + ", left " + calls.timeouts()[0]);
        }));
        killRound(steps, "rules7a-r1-over", ENEMY);
        steps.add(waitPhase(2, "LIVE", 60_000L));
        stir(steps);
        // Two rounds are half of a match to three.
        steps.add(new Step(0L, client -> halfSeen = false));
        console(steps, 500L, "kill " + HOST);
        steps.add(new Step(0L, client -> { }, "rules7a-r3", client -> {
            halfSeen |= CsgoCalls.state().now() == CsgoCalls.Break.HALF_TIME;
            return CsgoMatchHudState.roundNumber() == 3 && "FREEZE".equals(CsgoMatchHudState.phase());
        }, 40_000L, null));
        balanceNow(steps);
        steps.add(new Step(0L, client -> check("rules-half-time-off", !halfSeen && !CsgoMatchHudState.isCounterTerrorist(client.player.getUUID()) && CsgoBuyClientState.balance() > 800,
                "half time seen " + halfSeen + ", " + hud())));
        steps.add(waitPhase(3, "LIVE", 60_000L));
        stir(steps);
        killRound(steps, "rules7a-r3-over", ENEMY);
        steps.add(waitPhase(4, "LIVE", 60_000L));
        stir(steps);
        console(steps, 500L, "kill " + HOST);
        when(steps, "rules7a-result", client -> result() != null, 30_000L, client -> { });
        steps.add(new Step(1_000L, client -> {
            var result = result();
            check("rules-no-overtime-is-a-draw", result.winner() >= 2 && result.terrorists() == 2 && result.counterTerrorists() == 2 && heard("平局"), String.valueOf(result));
            check("rules-draw-gives-the-stakes-back", result.own() != null && result.own().stake() == 0 && heard("押注已退还"), String.valueOf(result.own()));
            shot(client, "draw");
        }));
        mark(steps, "rules7a-end");
        over(steps, "rules7a-over");
        waitMark(steps, "botrules7a-done", 60_000L);
        command(steps, 1_000L, "csgo admin close " + DRAW);

        forget(steps);
        create(steps, HALF, "DEFUSAL", 3, 100, false);
        mark(steps, "rules7b-room");
        waitMark(steps, "botrules7b-ready", 90_000L);
        act(steps, 500L, "stake_confirm", "");
        steps.add(waitPhase(1, "LIVE", 90_000L));
        stir(steps);
        killRound(steps, "rules7b-r1-over", ENEMY);
        steps.add(waitPhase(2, "LIVE", 90_000L));
        stir(steps);
        killRound(steps, "rules7b-r2-over", ENEMY);
        when(steps, "rules7b-half-time", client -> CsgoCalls.state().now() == CsgoCalls.Break.HALF_TIME, 30_000L, client -> { });
        mark(steps, "rules7b-leave");
        stakesWon(steps, "rules-leaving-at-half-time-loses-the-stakes");
        command(steps, 3_000L, "csgo admin close " + HALF);

        forget(steps);
        create(steps, TIMEOUT, "DEFUSAL", 3, 100, false);
        mark(steps, "rules7c-room");
        waitMark(steps, "botrules7c-ready", 90_000L);
        act(steps, 500L, "stake_confirm", "");
        steps.add(waitPhase(1, "LIVE", 90_000L));
        stir(steps);
        mark(steps, "rules7c-call");
        waitMark(steps, "rules7c-called", 30_000L);
        killRound(steps, "rules7c-r1-over", ENEMY);
        when(steps, "rules7c-timeout", client -> CsgoCalls.state().now() == CsgoCalls.Break.TIMEOUT, 40_000L, client -> { });
        mark(steps, "rules7c-leave");
        stakesWon(steps, "rules-leaving-in-a-timeout-loses-the-stakes");
        command(steps, 3_000L, "csgo admin close " + TIMEOUT);
        mark(steps, "rules7-closed");
        return steps;
    }

    static List<Step> stakeEnemySteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "botrules7-online");

        forget(steps);
        join(steps, "botrules7a-ready", "rules7a-room", "join_ct", DRAW, true);
        waitMark(steps, "rules7a-end", 300_000L);
        steps.add(new Step(0L, client -> {
            var result = result();
            check("rules-draw-gives-the-other-stake-back", result != null && result.own() != null && result.own().stake() == 0 && heard("押注已退还"), String.valueOf(result));
        }));
        over(steps, "rules7a-enemy-over");
        mark(steps, "botrules7a-done");

        for (String id : new String[]{"7b", "7c"}) {
            forget(steps);
            join(steps, "botrules" + id + "-ready", "rules" + id + "-room", "join_ct", ROOM + id, true);
            if (id.equals("7c")) {
                waitMark(steps, "rules7c-call", 120_000L);
                act(steps, 300L, "timeout", "");
                when(steps, "rules7c-waits", client -> CsgoCalls.state().next() != 2, 10_000L, client -> { });
                mark(steps, "rules7c-called");
            }
            waitMark(steps, "rules" + id + "-leave", 200_000L);
            command(steps, 700L, "csgo leave");
            when(steps, "rules" + id + "-enemy-out", client -> !matchActive(), 20_000L, client -> { });
        }
        waitMark(steps, "rules7-closed", 300_000L);
        return steps;
    }

    // ── rules8: a deathmatch ends at the number of kills ──

    private static final String ROOM8 = ROOM + "8";
    private static long seenAt;

    static List<Step> killsHostSteps() {
        List<Step> steps = new ArrayList<>();
        prologue(steps, List.of(ROOM8), "botrules8");
        forget(steps);
        create(steps, ROOM8, "TEAM_DEATHMATCH", 50, 0, false);
        openRules(steps);
        ruleClicks(steps, "回合时间", false, true, 12);
        ruleClicks(steps, "回合时间", true, true, 9);
        ruleClicks(steps, "起始生命", false, true, 1);
        rulesAre(steps, "rules-deathmatch-room", "获胜击杀数", "50", "回合时间", "470 秒", "起始生命", "10");
        mark(steps, "rules8-room");
        waitMark(steps, "botrules8-ready", 90_000L);
        steps.add(new Step(0L, client -> log("deathmatch runs"), "rules8-runs", client -> matchActive(), 90_000L, client -> arenaAction("start", "")));
        buy(steps, AK);
        steps.add(new Step(0L, client -> since = System.currentTimeMillis(), "rules8-live", client -> "LIVE".equals(CsgoMatchHudState.phase()), 60_000L, null));
        steps.add(new Step(300L, client -> {
            int at = slot(client, AK);
            arenaSelect(client, at >= 0 ? at : 1);
        }));
        steps.add(new Step(0L, client -> { }, "rules8-fifty", client -> {
            if (result() != null) return true;
            Player enemy = named(client, ENEMY);
            // The new life cannot be hurt for two seconds.
            if (enemy == null || !enemy.isAlive() || enemy.isSpectator() || Math.hypot(enemy.getX() - baseX - 0.5, enemy.getZ() - baseZ + 3.5) > 1.5 || enemy.getY() > baseY + 2) seenAt = 0L;
            else if (seenAt == 0L) seenAt = System.currentTimeMillis();
            else if (System.currentTimeMillis() - seenAt > 1_500L) fireAt(client, enemy, 500L);
            return false;
        }, 440_000L, null));
        steps.add(new Step(500L, client -> {
            var result = result();
            long took = System.currentTimeMillis() - since;
            check("rules-deathmatch-ends-at-50-kills", result.winner() == 0 && result.terrorists() == 50 && took < 460_000L,
                    result.terrorists() + ":" + result.counterTerrorists() + " after " + took / 1000 + " s of 470");
            shot(client, "fifty");
        }));
        over(steps, "rules8-over");
        command(steps, 2_000L, "csgo admin close " + ROOM8);
        mark(steps, "rules8-closed");
        return steps;
    }

    static List<Step> killsEnemySteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "botrules8-online");
        forget(steps);
        join(steps, "botrules8-ready", "rules8-room", "join_ct", ROOM8, false);
        sameBase(steps);
        steps.add(new Step(0L, client -> nextShot = 0L, "rules8-enemy-runs", client -> matchActive(), 120_000L, null));
        // Every new life goes to the same place in front of the gun.
        steps.add(new Step(0L, client -> { }, "rules8-enemy-over", client -> {
            if (result() != null) return true;
            boolean away = Math.hypot(client.player.getX() - baseX - 0.5, client.player.getZ() - baseZ + 3.5) > 1.5 || client.player.getY() > baseY + 2;
            if (away && client.player.isAlive() && !client.player.isSpectator() && System.currentTimeMillis() >= nextShot && "LIVE".equals(CsgoMatchHudState.phase())) {
                nextShot = System.currentTimeMillis() + 1_200L;
                tpNow(ENEMY, 0.5, 0, -3.5, 180, 0);
            }
            return false;
        }, 480_000L, null));
        waitMark(steps, "rules8-closed", 90_000L);
        return steps;
    }

    // ── rules9: rooms with pistols only and with sniper rifles only, and two values of the fall damage ──

    private static final String PISTOLS = ROOM + "9a";
    private static final String SNIPERS = ROOM + "9b";

    private static void weaponsRoom(List<Step> steps, String id, String room, boolean snipers) {
        create(steps, room, "DEFUSAL", 5, 0, false);
        openRules(steps);
        ruleClicks(steps, "可用武器", true, false, snipers ? 2 : 1);
        ruleClicks(steps, "起始金钱", true, true, 15);
        ruleClicks(steps, "起始金钱", true, false, 2);
        ruleClicks(steps, "摔落伤害", false, snipers, snipers ? 1 : 5);
        rulesAre(steps, "rules-weapons-room-" + id, "可用武器", snipers ? "只用狙击枪" : "只用手枪", "起始金钱", "$16000", "摔落伤害", snipers ? "关" : "50%");
        mark(steps, "rules" + id + "-room");
        waitMark(steps, "botrules" + id + "-ready", 90_000L);
        steps.add(waitPhase(1, "FREEZE", 120_000L));
    }

    private static void refused(List<Step> steps, String name, String id) {
        balanceNow(steps);
        steps.add(new Step(0L, client -> money = CsgoBuyClientState.balance()));
        buyStep(steps, id);
        steps.add(new Step(900L, client -> check(name, CsgoBuyClientState.balance() == money && !has(client, id),
                money + " -> " + CsgoBuyClientState.balance() + ", " + CsgoBuyClientState.message())));
    }

    private static void allowed(List<Step> steps, String name, String id, int price) {
        balanceNow(steps);
        steps.add(new Step(0L, client -> money = CsgoBuyClientState.balance()));
        buyStep(steps, id);
        steps.add(new Step(900L, client -> check(name, money - CsgoBuyClientState.balance() == price && has(client, id),
                money + " -> " + CsgoBuyClientState.balance() + ", " + CsgoBuyClientState.message())));
    }

    static List<Step> weaponHostSteps() {
        List<Step> steps = new ArrayList<>();
        prologue(steps, List.of(PISTOLS, SNIPERS), "botrules9");

        weaponsRoom(steps, "9a", PISTOLS, false);
        steps.add(new Step(1_000L, client -> check("rules-pistols-only-start", client.player.getInventory().getItem(0).isEmpty() && !client.player.getInventory().getItem(1).isEmpty(),
                gunIdAt(client, 0) + ", " + gunIdAt(client, 1))));
        refused(steps, "rules-pistols-only-no-rifle", AK);
        refused(steps, "rules-pistols-only-no-sniper", AWP);
        allowed(steps, "rules-pistols-only-sells-pistols", DEAGLE, 700);
        mark(steps, "rules9a-bought");
        waitMark(steps, "rules9a-fallen", 90_000L);
        command(steps, 500L, "csgo admin close " + PISTOLS);
        mark(steps, "rules9a-closed");
        over(steps, "rules9a-over");

        weaponsRoom(steps, "9b", SNIPERS, true);
        steps.add(new Step(1_000L, client -> check("rules-snipers-only-start-without-a-pistol", client.player.getInventory().getItem(0).isEmpty() && client.player.getInventory().getItem(1).isEmpty(),
                gunIdAt(client, 0) + ", " + gunIdAt(client, 1))));
        steps.add(new Step(300L, client -> arenaAction("buy", "refresh")));
        steps.add(new Step(1_200L, client -> {
            var ids = CsgoBuyClientState.entries().stream().map(CsgoBuyClientState.Entry::id).toList();
            check("rules-snipers-only-shop-list", ids.containsAll(List.of(AWP, SSG, "KEVLAR", HE)) && ids.stream().noneMatch(id -> List.of(AK, DEAGLE, ZEUS, "cs2_wt:mac10", "cs2_wt:xm1014", "tacz:m249").contains(id)),
                    ids.size() + " entries " + ids);
        }));
        allowed(steps, "rules-snipers-only-sells-the-awp", AWP, 4750);
        allowed(steps, "rules-snipers-only-sells-the-ssg08", SSG, 1700);
        refused(steps, "rules-snipers-only-no-rifle", AK);
        refused(steps, "rules-snipers-only-no-pistol", DEAGLE);
        refused(steps, "rules-snipers-only-no-zeus", ZEUS);
        mark(steps, "rules9b-bought");
        waitMark(steps, "rules9b-fallen", 90_000L);
        command(steps, 500L, "csgo admin close " + SNIPERS);
        mark(steps, "rules9b-closed");
        return steps;
    }

    static List<Step> weaponEnemySteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "botrules9-online");
        for (String id : new String[]{"9a", "9b"}) {
            boolean none = id.equals("9b");
            join(steps, "botrules" + id + "-ready", "rules" + id + "-room", "join_ct", ROOM + id, false);
            sameBase(steps);
            waitMark(steps, "rules" + id + "-bought", 200_000L);
            steps.add(waitPhase(1, "LIVE", 60_000L));
            steps.add(new Step(500L, client -> health = client.player.getHealth()));
            walkOffPlatformSteps(steps);
            steps.add(new Step(0L, client -> client.options.keyUp.setDown(false), "rules" + id + "-landed", landedGate(), 10_000L, null));
            steps.add(new Step(1_000L, client -> {
                float lost = health - client.player.getHealth();
                check(none ? "rules-fall-damage-off" : "rules-fall-damage-half", health == 100.0f && (none ? lost == 0.0f : lost >= 12.0f && lost <= 17.0f),
                        "lost " + lost + " on 8 blocks, 29 at 100%");
            }));
            mark(steps, "rules" + id + "-fallen");
            waitMark(steps, "rules" + id + "-closed", 60_000L);
            over(steps, "rules" + id + "-enemy-over");
        }
        return steps;
    }

    // ── rules10: the two rules of a map, switched on ──

    private static final String ROOM10 = ROOM + "10";
    private static int rounds;

    private static boolean open(Minecraft client, int x, int z) {
        var state = client.level.getBlockState(new BlockPos(baseX + x, baseY, baseZ + z));
        return state.hasProperty(BlockStateProperties.OPEN) && state.getValue(BlockStateProperties.OPEN);
    }

    private static boolean door(Minecraft client) { return client.level.getBlockState(new BlockPos(baseX + 6, baseY, baseZ - 9)).hasProperty(BlockStateProperties.OPEN); }

    /** The middle of the smoke, or null. */
    private static double[] smokeAt() {
        java.util.Map<?, ?> all = (java.util.Map<?, ?>) secret(SmokeVisualStore.class, null, "ACTIVE");
        if (all.isEmpty()) return null;
        Object shown = all.values().iterator().next();
        Object cloud = secret(shown.getClass(), shown, "cloud");
        return new double[]{((Number) secret(cloud.getClass(), cloud, "x")).doubleValue(), ((Number) secret(cloud.getClass(), cloud, "z")).doubleValue()};
    }

    private static void admin(List<Step> steps, long delay, String text) { command(steps, delay, "csgo admin " + text); }

    static List<Step> mapRuleHostSteps() {
        List<Step> steps = new ArrayList<>();
        prologue(steps, List.of(ROOM10), "botrules10");
        admin(steps, 300L, "edit selftest");
        // A wall that nobody sees across the way, and a door beside the T spawn.
        steps.add(new Step(800L, client -> {
            client.player.connection.sendCommand("fill " + (baseX - 4) + " " + baseY + " " + (baseZ - 6) + " " + (baseX + 4) + " " + (baseY + 3) + " " + (baseZ - 6) + " minecraft:barrier");
            client.player.connection.sendCommand("setblock " + (baseX + 6) + " " + baseY + " " + (baseZ - 9) + " minecraft:oak_door[half=lower,facing=south]");
            client.player.connection.sendCommand("setblock " + (baseX + 6) + " " + (baseY + 1) + " " + (baseZ - 9) + " minecraft:oak_door[half=upper,facing=south]");
        }));
        admin(steps, 2_500L, "edit confirm");
        admin(steps, 2_500L, "rules selftest");
        pause(steps, 1_500L);
        ruleClicks(steps, "隐形方块挡子弹和手雷", true, false, 1);
        ruleClicks(steps, "可以开门", true, false, 1);
        rulesAre(steps, "rules-map-rules-set", "隐形方块挡子弹和手雷", "开", "可以开门", "开");
        create(steps, ROOM10, "DEFUSAL", 5, 0, false);
        mark(steps, "rules10-room");
        waitMark(steps, "botrules10-ready", 90_000L);
        steps.add(waitPhase(1, "FREEZE", 120_000L));
        buy(steps, "lrtactical:smoke_grenade");
        steps.add(waitPhase(1, "LIVE", 60_000L));
        stir(steps);
        put(steps, HOST, 0.5, 0, -11.5, 0, 0);
        put(steps, ENEMY, 0.5, 0, -2.5, 180, 0);
        steps.add(new Step(1_600L, client -> arenaSelect(client, 1)));
        steps.add(new Step(1_200L, client -> rounds = heldRounds(client)));
        for (int i = 0; i < 3; i++) steps.add(new Step(600L, client -> { aimAtOther(client, 0.95); log("shoot -> " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot()); }));
        steps.add(new Step(800L, client -> check("rules-shots-are-fired-at-the-invisible-wall", rounds - heldRounds(client) >= 2, rounds + " -> " + heldRounds(client) + " rounds")));
        mark(steps, "rules10-shot");
        waitMark(steps, "rules10-shot-seen", 30_000L);
        put(steps, ENEMY, 12.5, 0, -14.5, 90, 0);
        put(steps, HOST, 0.5, 0, -8.5, 0, 0);
        steps.add(new Step(300L, client -> { arenaSelect(client, throwableSlot(client, "lrtactical:smoke_grenade")); client.player.setYRot(0.0f); client.player.setXRot(4.0f); }));
        steps.add(new Step(1_300L, client -> { client.player.setYRot(0.0f); client.player.setXRot(4.0f); check("rules-smoke-thrown-at-the-invisible-wall", throwHeld(client), ""); }));
        steps.add(new Step(5_000L, client -> {
            double[] at = smokeAt();
            check("rules-invisible-blocks-stop-the-smoke", at != null && at[1] - baseZ < -5.9, at == null ? "no smoke" : String.format(Locale.ROOT, "at %.1f %.1f", at[0] - baseX, at[1] - baseZ));
            shot(client, "smoke_wall");
        }));
        put(steps, HOST, 6.5, 0, -10.5, 0, 30);
        steps.add(new Step(1_200L, client -> {
            check("rules-door-is-closed-at-the-start", door(client) && !open(client, 6, -9), "open " + open(client, 6, -9));
            BlockPos at = new BlockPos(baseX + 6, baseY, baseZ - 9);
            client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(at).add(0.0, 0.0, -0.45), Direction.NORTH, at, false));
        }));
        steps.add(new Step(1_500L, client -> {
            check("rules-door-opens", open(client, 6, -9), "open " + open(client, 6, -9));
            shot(client, "door_open");
        }));
        killRound(steps, "rules10-r1-over", ENEMY);
        steps.add(waitPhase(2, "FREEZE", 60_000L));
        steps.add(new Step(2_000L, client -> check("rules-door-is-closed-again-in-the-next-round", door(client) && !open(client, 6, -9), "door " + door(client) + ", open " + open(client, 6, -9))));
        admin(steps, 500L, "close " + ROOM10);
        // Back to off: the map keeps what was set.
        admin(steps, 1_500L, "rules selftest");
        pause(steps, 1_500L);
        ruleClicks(steps, "隐形方块挡子弹和手雷", false, false, 1);
        ruleClicks(steps, "可以开门", false, false, 1);
        rulesAre(steps, "rules-map-rules-off-again", "隐形方块挡子弹和手雷", "关", "可以开门", "关");
        mark(steps, "rules10-closed");
        return steps;
    }

    static List<Step> mapRuleEnemySteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "botrules10-online");
        join(steps, "botrules10-ready", "rules10-room", "join_ct", ROOM10, false);
        waitMark(steps, "rules10-shot", 200_000L);
        steps.add(new Step(1_000L, client -> check("rules-invisible-blocks-stop-shots", client.player.getHealth() == 100.0f && client.player.isAlive(), "health " + client.player.getHealth())));
        mark(steps, "rules10-shot-seen");
        waitMark(steps, "rules10-closed", 120_000L);
        return steps;
    }
}
