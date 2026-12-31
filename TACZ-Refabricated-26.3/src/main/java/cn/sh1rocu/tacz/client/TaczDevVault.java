package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.csgo.client.CsgoMatchEndScreen;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.LongConsumer;
import java.util.function.Predicate;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * Stakes with an economy behind Vault that keeps accounts (a plugin of the tests, "tvault"). The host wins four times because
 * the other one leaves: all is well; the economy says no and an admin has the win paid; it breaks down after it has paid;
 * the server dies after it has paid. Nobody gets more or less than the stake of the other.
 */
final class TaczDevVault {
    private static final String HOST = "TaczSelfCheck";
    private static final String[] MOODS = {"ok", "fail", "throw", "die"};
    private static final int STAKE = 137;

    private static long had;
    private static boolean came;
    private static long until;
    private static String room = "";

    private TaczDevVault() {}

    private static void step(List<Step> steps, long delay, java.util.function.Consumer<Minecraft> action) { steps.add(new Step(delay, action)); }

    /** Waits, but never ends the script; {@link #came} says whether it came. */
    private static void upTo(List<Step> steps, String label, long most, Predicate<Minecraft> gate) {
        step(steps, 0L, client -> { came = false; until = System.currentTimeMillis() + most; });
        steps.add(new Step(0L, client -> log(label + ": " + came), "vault-wait-" + label,
                client -> (came = gate.test(client)) || System.currentTimeMillis() > until, most + 60_000L, null));
    }

    private static void forget(List<Step> steps) {
        step(steps, 0L, client -> {
            ((Set<?>) secret(TaczDevSelfCheck.class, null, "heard")).clear();
            CsgoMatchEndScreen.clear();
        });
    }

    private static CsgoMatchEndScreen.Result result() { return (CsgoMatchEndScreen.Result) secret(CsgoMatchEndScreen.class, null, "last"); }

    /** What the account of the host says; each tag is used once. */
    private static void account(List<Step> steps, String tag, LongConsumer then) {
        step(steps, 300L, client -> consoleNow("tvault balance " + HOST + " " + tag));
        upTo(steps, "account-" + tag, 15_000L, client -> heard("[TV] " + tag + " "));
        step(steps, 0L, client -> then.accept(heard.stream().filter(line -> line.startsWith("[TV] " + tag + " ")).findFirst()
                .map(line -> Long.parseLong(line.substring(line.lastIndexOf(' ') + 1))).orElse(-1L)));
    }

    private static void accountIs(List<Step> steps, String tag, String name, long more) {
        account(steps, tag, now -> check(name, now == had + more, "had " + had + ", wanted " + (had + more) + ", has " + now));
    }

    private static void approve(List<Step> steps, String... words) {
        step(steps, 0L, client -> heard.removeIf(line -> line.startsWith("[Arena]")));
        step(steps, 500L, client -> client.player.connection.sendCommand("csgo admin stake " + room + " approve"));
        upTo(steps, "approve", 8_000L, client -> List.of(words).stream().allMatch(TaczDevSelfCheck::heard));
        step(steps, 0L, client -> check("vault-approve-says-" + words[0].hashCode(), came, List.of(words) + ", heard " + heard));
    }

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        for (String mood : MOODS) command(steps, 150L, "csgo admin close vault" + mood);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        waitMark(steps, "botvault-online", 400_000L);
        for (String mood : MOODS) {
            String name = "vault" + mood;
            forget(steps);
            console(steps, 100L, "tvault ok");
            account(steps, mood + "0", now -> had = now);
            act(steps, 1_500L, "create_room", name + "|" + name + "|DEFUSAL|2|10|3|" + STAKE + "|false|false|true|selftest");
            act(steps, 1_500L, "team_t", "");
            mark(steps, name + "-room");
            waitMark(steps, name + "-bot-ready", 120_000L);
            act(steps, 500L, "stake_confirm", "");
            steps.add(waitPhase(1, "LIVE", 90_000L));
            step(steps, 0L, client -> room = name);
            step(steps, 300L, client -> client.player.setYRot(client.player.getYRot() + 20.0f));
            accountIs(steps, mood + "1", "vault-" + mood + "-the-stake-is-taken", -STAKE);
            console(steps, 300L, "tvault " + mood);
            mark(steps, name + "-leave");
            if (mood.equals("die")) break;
            upTo(steps, name + "-result", 60_000L, client -> result() != null);
            step(steps, 2_000L, client -> {
                shot(client, name);
                check("vault-" + mood + "-the-room-is-told-the-truth", mood.equals("ok") ? heard("押注已自动结算到账") && !heard("没能到账")
                        : heard(mood.equals("fail") ? "有押注没能到账" : "有押注不知道到账没有") && !heard("押注已自动结算到账"), "heard " + heard);
            });
            accountIs(steps, mood + "2", "vault-" + mood + "-after-the-match", mood.equals("fail") ? -STAKE : STAKE);
            console(steps, 300L, "tvault ok");
            if (mood.equals("fail")) approve(steps, "已补发 1 笔押注");
            if (mood.equals("throw")) approve(steps, "没有自动付", HOST, String.valueOf(2 * STAKE));
            approve(steps, "没有等待审核的押注");
            accountIs(steps, mood + "3", "vault-" + mood + "-in-the-end-he-has-the-stake-of-the-other", STAKE);
            command(steps, 1_500L, "csgo leave");
            command(steps, 2_500L, "csgo admin close " + name);
        }
        // The server is gone; the script outside starts it again.
        step(steps, 6_000L, client -> { });
        mark(steps, "shutdown-ready");
        goOffline(steps, false, 30_000L);
        forget(steps);
        step(steps, 6_000L, client -> { });
        accountIs(steps, "die2", "vault-die-not-paid-again-at-the-start", STAKE);
        // The room is gone: the admin finds it in the list of the stakes that wait.
        command(steps, 500L, "csgo admin stake");
        upTo(steps, "list", 8_000L, client -> heard("- 房间 "));
        step(steps, 0L, client -> {
            String line = heard.stream().filter(one -> one.startsWith("- 房间 ")).findFirst().orElse("- 房间 none：");
            room = line.substring(5, line.indexOf('：'));
            check("vault-die-the-list-shows-it", room.length() == 8 && line.contains(HOST) && line.contains(String.valueOf(2 * STAKE)), line);
        });
        approve(steps, "没有自动付", HOST, String.valueOf(2 * STAKE));
        approve(steps, "没有等待审核的押注");
        accountIs(steps, "die3", "vault-die-in-the-end-he-has-the-stake-of-the-other", STAKE);
        return steps;
    }

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "botvault-online");
        for (String mood : MOODS) {
            String name = "vault" + mood;
            waitMark(steps, name + "-room", 300_000L);
            act(steps, 1_000L, "join_ct", name);
            act(steps, 4_000L, "stake_confirm", "");
            act(steps, 1_000L, "ready", "");
            mark(steps, name + "-bot-ready");
            waitMark(steps, name + "-leave", 200_000L);
            command(steps, 700L, "csgo leave");
            if (mood.equals("die")) break;
            steps.add(new Step(0L, client -> { }, name + "-out", client -> !matchActive(), 20_000L, null));
        }
        return steps;
    }
}
