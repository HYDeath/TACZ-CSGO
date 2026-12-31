package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.csgo.client.CsgoRadar;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/** The radar in a real match: two against one, with a wall in the middle. Roles radar, mateeyes and botradar. */
final class TaczDevSpots {
    private static final String ROOM = "radarroom";
    private static final String[] OTHERS = {"mateeyes", "botradar"};
    private static CsgoRadar.Place last;

    private TaczDevSpots() {}

    private static CsgoRadar.State now() { return (CsgoRadar.State) secret(CsgoRadar.class, null, "state"); }

    private static String told() {
        CsgoRadar.State state = now();
        if (state == null) return "nothing";
        StringBuilder text = new StringBuilder("plan " + (state.plan() != 0) + ", " + state.friends().size() + " friends");
        for (CsgoRadar.Friend friend : state.friends()) text.append(friend.bomb() ? " (C4)" : " ()").append(at(friend.place()));
        text.append(", ").append(state.enemies().size()).append(" enemies");
        for (CsgoRadar.Enemy enemy : state.enemies()) text.append(" #").append(enemy.key()).append(" age ").append(enemy.age()).append(at(enemy.place()));
        return text + ", C4 " + (state.bomb() == null ? "unknown" : (state.planted() ? "planted" : "dropped") + at(state.bomb()));
    }

    private static String at(CsgoRadar.Place place) {
        return String.format(Locale.ROOT, " %.1f %.1f %.1f", place.x() - baseX, place.y() - baseY, place.z() - baseZ);
    }

    private static boolean none() { return now() != null && now().enemies().isEmpty(); }

    private static void when(List<Step> steps, String label, Predicate<Minecraft> gate, long most, java.util.function.Consumer<Minecraft> then) {
        steps.add(new Step(0L, then, label, gate, most, null));
    }

    /** From the console, because nobody may type it in a match. Only the host knows where the map is. */
    private static void put(List<Step> steps, String who, double x, double y, double z, int yaw) {
        steps.add(new Step(300L, client -> {
            List<Step> one = new ArrayList<>();
            console(one, 0L, String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f %d 4", who, baseX + x, baseY + y, baseZ + z, yaw));
            one.getFirst().action().accept(client);
        }));
    }

    private static void ask(List<Step> steps, String what) {
        mark(steps, "radar-" + what);
        for (String who : OTHERS) waitMark(steps, "radar-" + what + "-" + who, 30_000L);
    }

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        steps.add(new Step(500L, client -> client.player.connection.sendCommand("fill " + (baseX - 8) + " " + baseY + " " + (baseZ - 4) + " " + (baseX + 8) + " " + (baseY + 3) + " " + (baseZ - 4) + " minecraft:stone_bricks")));
        steps.add(new Step(500L, client -> client.player.connection.sendCommand("fill " + (baseX - 14) + " " + baseY + " " + (baseZ + 8) + " " + (baseX - 11) + " " + (baseY + 1) + " " + (baseZ + 10) + " minecraft:barrel")));
        for (String who : OTHERS) waitMark(steps, who + "-online", 400_000L);
        console(steps, 200L, "time set noon");
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|3|0|false|true|true|selftest");
        act(steps, 1_500L, "team_t", "");
        openRules(steps);
        ruleClicks(steps, "准备时间", false, false, 2);
        ruleClicks(steps, "回合时间", true, true, 5);
        steps.add(new Step(1_700L, client -> client.player.closeContainer()));
        mark(steps, "radar-room");
        for (String who : OTHERS) waitMark(steps, who + "-ready", 90_000L);
        steps.add(waitPhase(1, "LIVE", 90_000L));

        put(steps, "TaczSelfCheck", 0.5, 0, -11.5, 180);
        put(steps, TaczDevSelfCheck.mate("mateeyes"), 0.5, 0, 6.5, 0);
        put(steps, "TaczBot", 6.5, 0, 4.5, 0);
        steps.add(new Step(6_500L, client -> {
            check("radar-map-is-there", now() != null && now().plan() != 0, told());
            check("radar-only-friends", now().friends().size() == 2 && none(), told());
            check("radar-c4-is-with-one", now().friends().stream().filter(CsgoRadar.Friend::bomb).count() == 1 && now().bomb() == null, told());
            shot(client, "away");
        }));
        ask(steps, "nobody");
        put(steps, "TaczSelfCheck", 0.5, 0, -11.5, 0);
        steps.add(new Step(1_500L, client -> { check("radar-not-through-the-wall", none(), told()); shot(client, "wall"); }));
        // From here one sees past the end of the wall
        put(steps, "TaczSelfCheck", 8.5, 0, -11.5, 0);
        put(steps, "TaczBot", 11.5, 0, 6.5, 0);
        when(steps, "radar-spotted", client -> now().enemies().size() == 1 && now().enemies().getFirst().age() == 0, 6_000L, client -> {
            log(told());
            last = now().enemies().getFirst().place();
        });
        steps.add(new Step(700L, client -> { check("radar-red-dot", Math.abs(last.x() - baseX - 11.5) < 0.6 && Math.abs(last.z() - baseZ - 6.5) < 0.6, told()); shot(client, "spotted"); }));
        ask(steps, "spotted");
        // Behind the wall and behind the back of the mate
        put(steps, "TaczBot", 3.5, 0, 0.5, 180);
        steps.add(new Step(1_500L, client -> {
            check("radar-last-place", now().enemies().size() == 1 && now().enemies().getFirst().age() > 0 && Math.abs(now().enemies().getFirst().place().x() - baseX - 11.5) < 0.6, told());
            shot(client, "question");
        }));
        ask(steps, "lost");
        steps.add(new Step(5_000L, client -> check("radar-forgotten", none(), told())));
        // Over the wall and down from the platform.
        put(steps, TaczDevSelfCheck.mate("mateeyes"), 0.5, 8, 3.5, 180);
        steps.add(new Step(1_500L, client -> shot(client, "platform")));
        ask(steps, "platform");
        console(steps, 300L, "kill " + TaczDevSelfCheck.mate("mateeyes"));
        steps.add(new Step(1_200L, client -> {
            check("radar-cross", now().friends().size() == 1 && ((List<?>) secret(CsgoRadar.class, null, "CROSSES")).size() == 1, told());
            shot(client, "cross");
        }));
        mark(steps, "radar-dead");
        for (String who : OTHERS) waitMark(steps, who + "-done", 60_000L);
        command(steps, 1_000L, "csgo admin close " + ROOM);
        steps.add(new Step(2_500L, client -> check("radar-is-gone-after-the-match", now() == null, told())));
        return steps;
    }

    private static void answer(List<Step> steps, String role, String what, long wait, java.util.function.Consumer<Minecraft> then) {
        waitMark(steps, "radar-" + what, 400_000L);
        steps.add(new Step(wait, then));
        mark(steps, "radar-" + what + "-" + role);
    }

    static List<Step> otherSteps(String role) {
        boolean enemy = role.startsWith("bot");
        List<Step> steps = new ArrayList<>();
        steps.add(new Step(0L, client -> { }));
        mark(steps, role + "-online");
        waitMark(steps, "radar-room", 400_000L);
        act(steps, 1_000L, enemy ? "join_ct" : "join_t", ROOM);
        act(steps, 4_000L, "ready", "");
        mark(steps, role + "-ready");
        answer(steps, role, "nobody", 200L, client -> check("radar-" + role + "-alone", now() != null && now().friends().size() == (enemy ? 1 : 2) && none()
                && (!enemy || now().bomb() == null && now().friends().stream().noneMatch(CsgoRadar.Friend::bomb)), told()));
        answer(steps, role, "spotted", 200L, client -> { check("radar-" + role + "-spotted", none() == enemy, told()); shot(client, "spotted"); });
        answer(steps, role, "lost", 100L, client -> check("radar-" + role + "-lost", none() == enemy, told()));
        answer(steps, role, "platform", 100L, client -> shot(client, "platform"));
        waitMark(steps, "radar-dead", 60_000L);
        steps.add(new Step(2_500L, client -> { log(told()); shot(client, "after"); }));
        mark(steps, role + "-done");
        return steps;
    }
}
