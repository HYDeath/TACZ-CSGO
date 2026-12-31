package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.mojang.blaze3d.platform.InputConstants;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoCalls;
import com.tacz.guns.csgo.client.CsgoCalls.Break;
import com.tacz.guns.csgo.client.CsgoMatchEndScreen;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.csgo.client.CsgoVoteKeys;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/** 三打一：暂停、投票、中场休息、管理员暂停和投降。角色 calls、matecalls1、matecalls2、botcalls。 */
final class TaczDevCalls {
    private static final String ROOM = "callsroom";
    private static final String ENEMY = "TaczBot";
    private static final String[] OTHERS = {"matecalls1", "matecalls2", "botcalls"};
    private static long since;
    private static int left;

    private TaczDevCalls() {}

    private static CsgoCalls.State now() { return CsgoCalls.state(); }

    private static String told() {
        CsgoCalls.State state = now();
        return state.now() + " of " + state.side() + ", " + state.secondsLeft() + "s, clock " + CsgoMatchHudState.secondsLeft() + ", left T " + state.timeouts()[0]
                + " CT " + state.timeouts()[1] + ", next " + state.next() + ", vote " + state.vote();
    }

    /** The freeze time of the room: where the clicks of the rules page end depends on what the server starts with. */
    private static int freeze;

    private static int seconds(String text) {
        try {
            return Integer.parseInt(text.replaceAll("[^0-9]", ""));
        } catch (NumberFormatException none) {
            return -1;
        }
    }

    private static void when(List<Step> steps, String label, Predicate<Minecraft> gate, long most, java.util.function.Consumer<Minecraft> then) {
        steps.add(new Step(0L, then, label, gate, most, null));
    }

    private static void refused(List<Step> steps, String name, String action, String why) {
        act(steps, 500L, action, "");
        steps.add(new Step(1_000L, client -> check(name, heard(why), "wanted: " + why)));
    }

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        for (String who : OTHERS) waitMark(steps, who + "-online", 400_000L);
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|3|100|false|true|true|selftest");
        act(steps, 1_500L, "team_t", "");
        openRules(steps);
        ruleClicks(steps, "准备时间", false, false, 2);
        ruleClicks(steps, "回合时间", true, true, 5);
        ruleClicks(steps, "中场休息", false, false, 1);
        ruleClicks(steps, "每次暂停多久", false, true, 2);
        steps.add(new Step(1_700L, client -> freeze = seconds(ruleText("准备时间"))));
        steps.add(new Step(0L, client -> check("calls-rules", freeze >= 5 && freeze <= 15 && "10 秒".equals(ruleText("中场休息")) && "11 秒".equals(ruleText("每次暂停多久")),
                ruleText("准备时间") + ", " + ruleText("中场休息") + ", " + ruleText("每次暂停多久"))));
        steps.add(new Step(300L, client -> client.player.closeContainer()));
        mark(steps, "calls-room");
        for (String who : OTHERS) waitMark(steps, who + "-ready", 90_000L);
        act(steps, 500L, "stake_confirm", "");
        steps.add(waitPhase(1, "LIVE", 90_000L));

        // 64: a vote in the round, a timeout in the next freeze time
        refused(steps, "calls-nobody-has-left", "surrender", "有队友离开比赛后才能投降");
        steps.add(new Step(500L, client -> check("calls-three-each", now().mayCall() && !now().maySurrender() && now().timeouts()[0] == 3 && now().timeouts()[1] == 3, told())));
        act(steps, 500L, "timeout", "");
        when(steps, "calls-vote", client -> now().vote() != null, 5_000L, client -> check("calls-the-caller-is-for-it", now().vote().own() == 1 && now().vote().yes() == 1 && now().vote().needed() == 2, told()));
        mark(steps, "calls-asked");
        when(steps, "calls-passed", client -> now().next() == 0, 20_000L, client -> check("calls-waits-for-the-freeze-time", now().now() == Break.NONE && now().vote() == null && now().timeouts()[0] == 2 && !now().mayCall(), told()));
        waitMark(steps, "calls-votes-seen", 30_000L);
        refused(steps, "calls-one-at-a-time", "timeout", "已经有一个暂停在等");
        console(steps, 500L, "kill " + ENEMY);
        steps.add(waitPhase(2, "FREEZE", 60_000L));
        steps.add(new Step(0L, client -> since = System.currentTimeMillis()));
        steps.add(new Step(1_500L, client -> {
            check("calls-timeout", now().now() == Break.TIMEOUT && now().side() == 0 && now().secondsLeft() >= 8 && now().secondsLeft() <= 10
                    && Math.abs(CsgoMatchHudState.secondsLeft() - now().secondsLeft() - freeze) <= 1 && now().next() == 2, told());
            shot(client, "timeout");
        }));
        mark(steps, "calls-timeout-runs");
        when(steps, "calls-the-other-one", client -> now().now() == Break.TIMEOUT && now().side() == 1, 20_000L, client -> { check("calls-one-after-the-other", now().timeouts()[1] == 2, told()); shot(client, "timeout_ct"); });
        steps.add(waitPhase(2, "LIVE", 60_000L));
        steps.add(new Step(0L, client -> {
            long took = System.currentTimeMillis() - since;
            check("calls-freeze-is-longer", Math.abs(took - 1000L * (freeze + 22)) < 1_500L && now().now() == Break.NONE, took + " ms with " + freeze + " s and two timeouts of 11 s");
        }));

        // 63: two rounds are half of a match to three
        console(steps, 1_000L, "kill " + ENEMY);
        when(steps, "calls-half-time", client -> now().now() == Break.HALF_TIME, 30_000L, client -> since = System.currentTimeMillis());
        steps.add(new Step(1_000L, client -> { check("calls-half-time-told", now().secondsLeft() >= 7 && now().secondsLeft() == CsgoMatchHudState.secondsLeft(), told()); shot(client, "half_time"); }));
        console(steps, 200L, "damage " + "TaczSelfCheck" + " 30");
        steps.add(new Step(800L, client -> check("calls-nobody-is-hurt", client.player.getHealth() == 100.0f, "health " + client.player.getHealth())));
        steps.add(waitPhase(3, "FREEZE", 30_000L));
        steps.add(new Step(0L, client -> {
            long took = System.currentTimeMillis() - since;
            check("calls-half-time-over", took > 9_000L && took < 11_500L && now().now() == Break.NONE, took + " ms, " + told());
        }));

        // 64: called in the freeze time it begins at once, and an admin gives it back
        refused(steps, "calls-the-caller-waits", "timeout", "秒再发起");
        mark(steps, "calls-second");
        when(steps, "calls-at-once", client -> now().vote() != null || now().now() == Break.TIMEOUT, 15_000L, client -> { if (now().vote() != null) CsgoVoteKeys.takes(client, InputConstants.KEY_F1, InputConstants.PRESS); });
        when(steps, "calls-second-runs", client -> now().now() == Break.TIMEOUT, 5_000L, client -> check("calls-the-side-has-changed", now().side() == 1 && now().timeouts()[1] == 1 && now().timeouts()[0] == 2, told()));
        steps.add(new Step(3_000L, client -> left = now().secondsLeft()));
        command(steps, 0L, "csgo admin pause " + ROOM);
        command(steps, 3_000L, "csgo admin resume " + ROOM);
        when(steps, "calls-rest", client -> matchActive() && now().now() == Break.TIMEOUT, 30_000L, client -> {
            check("calls-the-rest-of-it", now().side() == 1 && now().timeouts()[1] == 1 && now().secondsLeft() <= left && now().secondsLeft() >= left - 2, "had " + left + "s: " + told());
        });
        // The round that the admin has stopped had the number 3.
        steps.add(waitPhase(4, "LIVE", 60_000L));

        // 65
        mark(steps, "calls-one-goes");
        when(steps, "calls-alone", client -> now().maySurrender(), 15_000L, client -> check("calls-may-give-up", now().timeouts()[1] == 1, told()));
        // Two minutes after the last call of the same player.
        steps.add(new Step(0L, client -> { }, "calls-surrender-asked", client -> now().vote() != null, 130_000L, client -> arenaAction("surrender", "")));
        when(steps, "calls-surrender-shown", client -> now().vote() != null, 5_000L, client -> check("calls-surrender-vote", now().vote().issue() == com.tacz.guns.csgo.client.CsgoCalls.Issue.SURRENDER && now().vote().needed() == 2 && heard("秒再发起"), told()));
        mark(steps, "calls-give-up");
        steps.add(new Step(1_500L, client -> {
            var result = (CsgoMatchEndScreen.Result) secret(CsgoMatchEndScreen.class, null, "last");
            check("calls-given-up", heard("投降，比赛结束") && result != null && result.winner() == 0 && result.own() != null && result.own().stake() == -100, String.valueOf(result));
            shot(client, "surrendered");
        }, "calls-over", client -> secret(CsgoMatchEndScreen.class, null, "last") != null, 20_000L, null));
        steps.add(new Step(0L, client -> { }, "calls-left", client -> !matchActive(), 60_000L, client -> arenaAction("refresh", "")));
        command(steps, 3_000L, "csgo admin close " + ROOM);
        for (String who : OTHERS) waitMark(steps, who + "-done", 60_000L);
        return steps;
    }

    private static void join(List<Step> steps, String role, String side) {
        mark(steps, role + "-online");
        waitMark(steps, "calls-room", 400_000L);
        act(steps, 1_000L, side, ROOM);
        act(steps, 4_000L, "stake_confirm", "");
        act(steps, 1_000L, "ready", "");
        mark(steps, role + "-ready");
    }

    private static void over(List<Step> steps, String role) {
        steps.add(new Step(0L, client -> { }, "calls-over", client -> !matchActive(), 120_000L, client -> arenaAction("refresh", "")));
        mark(steps, role + "-done");
    }

    static List<Step> mateSteps(String role, boolean votes) {
        List<Step> steps = new ArrayList<>();
        join(steps, role, "join_t");
        waitMark(steps, "calls-asked", 200_000L);
        if (votes) {
            when(steps, "calls-asked-us", client -> now().vote() != null, 5_000L, client -> {
                check("calls-a-mate-is-asked", now().vote().own() == 0 && now().vote().issue() == com.tacz.guns.csgo.client.CsgoCalls.Issue.TIMEOUT && now().vote().caller().equals("TaczSelfCheck") && heard("请求暂停："), told());
                shot(client, "vote");
            });
            steps.add(new Step(700L, client -> check("calls-f1-votes", CsgoVoteKeys.takes(client, InputConstants.KEY_F1, InputConstants.PRESS), told())));
            steps.add(new Step(1_200L, client -> check("calls-f1-is-free-again", !CsgoVoteKeys.takes(client, InputConstants.KEY_F1, InputConstants.PRESS) && now().next() == 0, told())));
            mark(steps, "calls-votes-seen");
            waitMark(steps, "calls-second", 300_000L);
            command(steps, 0L, "csgo timeout");
            waitMark(steps, "calls-give-up", 300_000L);
            when(steps, "calls-give-up-asked", client -> now().vote() != null && now().vote().issue() == com.tacz.guns.csgo.client.CsgoCalls.Issue.SURRENDER, 5_000L, client -> shot(client, "vote_surrender"));
            command(steps, 700L, "csgo vote yes");
            over(steps, role);
        } else {
            waitMark(steps, "calls-one-goes", 400_000L);
            command(steps, 300L, "csgo leave");
            mark(steps, role + "-done");
        }
        return steps;
    }

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        join(steps, "botcalls", "join_ct");
        waitMark(steps, "calls-asked", 200_000L);
        steps.add(new Step(700L, client -> check("calls-the-enemy-is-not-asked", now().vote() == null && !heard("请求暂停："), told())));
        waitMark(steps, "calls-timeout-runs", 200_000L);
        steps.add(new Step(0L, client -> check("calls-the-enemy-sees-the-timeout", now().now() == Break.TIMEOUT && now().side() == 0, told())));
        act(steps, 300L, "timeout", "");
        steps.add(new Step(1_000L, client -> check("calls-alone-needs-no-vote", now().vote() == null && now().next() == 1, told())));
        steps.add(new Step(1_500L, client -> {
            var result = (CsgoMatchEndScreen.Result) secret(CsgoMatchEndScreen.class, null, "last");
            check("calls-the-winner-gets-the-stakes", result != null && result.winner() == 0 && result.own() != null && result.own().stake() > 0, String.valueOf(result));
        }, "calls-won", client -> secret(CsgoMatchEndScreen.class, null, "last") != null, 400_000L, null));
        over(steps, "botcalls");
        return steps;
    }

    // Roles votes, matevotes1 and botvotes: the stakes by command, a vote that fails, one that runs out, and who may not come back

    private static final String VOTES = "votesroom";

    static List<Step> votesHostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + VOTES);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        for (String who : new String[]{"matevotes1", "matevotes2", "botvotes"}) waitMark(steps, who + "-online", 400_000L);
        act(steps, 1_500L, "create_room", VOTES + "|" + VOTES + "|DEFUSAL|2|10|5|100|false|true|true|selftest");
        act(steps, 1_500L, "team_t", "");
        mark(steps, "votes-room");
        for (String who : new String[]{"matevotes1", "matevotes2", "botvotes"}) waitMark(steps, who + "-ready", 90_000L);
        command(steps, 300L, "csgo stake confirm");
        steps.add(new Step(1_500L, client -> check("votes-stake-by-command", heard("已确认押注"), "")));
        command(steps, 0L, "csgo stake cancel");
        steps.add(new Step(1_500L, client -> check("votes-stake-taken-back", heard("押注已撤销"), "")));
        command(steps, 0L, "csgo stake confirm");
        steps.add(new Step(1_500L, client -> { }));
        steps.add(waitPhase(1, "LIVE", 90_000L));

        // The mate asks: whoever has asked may not ask again for two minutes, and this one gives up later
        steps.add(new Step(1_000L, client -> { }));
        mark(steps, "votes-say-no");
        when(steps, "votes-asked", client -> now().vote() != null, 10_000L, client -> { });
        steps.add(new Step(800L, client -> check("votes-f2-says-no", CsgoVoteKeys.takes(client, InputConstants.KEY_F2, InputConstants.PRESS), told())));
        when(steps, "votes-refused", client -> now().vote() == null, 8_000L, client -> { });
        steps.add(new Step(700L, client -> check("votes-one-no-is-enough-of-two", heard("投票没有通过") && now().next() == 2 && now().timeouts()[0] == 3, told())));
        shotStep(steps, "vote_refused");
        // What the side has just refused cannot be asked again for five minutes
        command(steps, 500L, "csgo timeout");
        steps.add(new Step(1_500L, client -> check("votes-a-refused-question-waits", now().vote() == null && heard("秒再发起"), told())));

        mark(steps, "votes-ask");
        waitMark(steps, "votes-ran-out", 60_000L);

        mark(steps, "votes-leave");
        waitMark(steps, "votes-stays-out", 40_000L);
        steps.add(new Step(300L, client -> check("votes-the-match-goes-on", matchActive() && now().maySurrender(), told())));
        command(steps, 0L, "csgo surrender");
        steps.add(new Step(1_500L, client -> {
            var result = (CsgoMatchEndScreen.Result) secret(CsgoMatchEndScreen.class, null, "last");
            check("votes-given-up-by-command", result.winner() == 1 && result.own() != null && result.own().stake() == -100, String.valueOf(result));
        }, "votes-over", client -> secret(CsgoMatchEndScreen.class, null, "last") != null, 20_000L, null));
        steps.add(new Step(0L, client -> { }, "votes-left", client -> !matchActive(), 60_000L, client -> arenaAction("refresh", "")));
        command(steps, 3_000L, "csgo admin close " + VOTES);
        waitMark(steps, "botvotes-done", 60_000L);
        return steps;
    }

    private static void shotStep(List<Step> steps, String name) { steps.add(new Step(0L, client -> shot(client, name))); }

    private static void votesJoin(List<Step> steps, String role, String side) {
        mark(steps, role + "-online");
        waitMark(steps, "votes-room", 400_000L);
        act(steps, 1_000L, side, VOTES);
        act(steps, 4_000L, "stake_confirm", "");
        act(steps, 1_000L, "ready", "");
        mark(steps, role + "-ready");
    }

    static List<Step> votesMateSteps() {
        List<Step> steps = new ArrayList<>();
        votesJoin(steps, "matevotes1", "join_t");
        waitMark(steps, "votes-say-no", 200_000L);
        command(steps, 300L, "csgo timeout");
        waitMark(steps, "votes-leave", 120_000L);
        command(steps, 300L, "csgo leave");
        steps.add(new Step(0L, client -> { }, "votes-is-out", client -> !matchActive(), 20_000L, null));
        act(steps, 4_000L, "join_t", VOTES);
        steps.add(new Step(2_500L, client -> check("votes-nobody-joins-paid-stakes", !matchActive() && heard("押注房间不允许比赛中途加入"), "in the match " + matchActive())));
        mark(steps, "votes-stays-out");
        waitMark(steps, "botvotes-done", 90_000L);
        return steps;
    }

    /** On the other side, where nobody has refused anything: the question of this one runs out. */
    static List<Step> votesSecondEnemySteps() {
        List<Step> steps = new ArrayList<>();
        votesJoin(steps, "matevotes2", "join_ct");
        waitMark(steps, "votes-ask", 300_000L);
        command(steps, 300L, "csgo timeout");
        when(steps, "votes-other-side-asks", client -> now().vote() != null, 10_000L, client -> since = System.currentTimeMillis());
        when(steps, "votes-has-run-out", client -> now().vote() == null, 60_000L, client -> {
            long took = System.currentTimeMillis() - since;
            check("votes-nobody-answers", took > 13_000L && took < 17_500L && now().next() == 2 && now().timeouts()[1] == 3, took + " ms, " + told());
        });
        mark(steps, "votes-ran-out");
        waitMark(steps, "botvotes-done", 200_000L);
        return steps;
    }

    static List<Step> votesEnemySteps() {
        List<Step> steps = new ArrayList<>();
        votesJoin(steps, "botvotes", "join_ct");
        steps.add(new Step(1_500L, client -> {
            var result = (CsgoMatchEndScreen.Result) secret(CsgoMatchEndScreen.class, null, "last");
            check("votes-the-enemy-gets-the-stakes", result.winner() == 1 && result.own() != null && result.own().stake() > 0, String.valueOf(result));
        }, "votes-won", client -> secret(CsgoMatchEndScreen.class, null, "last") != null, 600_000L, null));
        over(steps, "botvotes");
        return steps;
    }
}
