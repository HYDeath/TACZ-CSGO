package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.entity.ShootResult;
import com.tacz.guns.csgo.client.MatchShotGap;
import com.tacz.guns.cs2data.Cs2Match;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * Shot, knife, back, shot: putting a gun away must not make its next shot come sooner. Free guns of a deathmatch, both
 * players at once, everybody fires into the sky. Roles swap and botswap.
 */
final class TaczDevSwap {
    private static final String ROOM = "swaproom";
    private static final String HOST = "TaczSelfCheck";
    private static final String ENEMY = "TaczBot";
    private static final String ZEUS = "x27:zeusx27";
    private static final String SCOUT = "cs2_wt:ssg08";
    private static final int KNIFE = 2;

    private static int stage;
    private static int ticks;
    private static int gunSlot;
    private static int before;
    private static int tries;
    private static long since;
    private static long firstAt;
    private static long backAt;
    private static long secondAt;

    private TaczDevSwap() {}

    private static int slotOf(Minecraft client, String id) {
        for (int i = 0; i < 9; i++) if (gunIdAt(client, i).equals(id)) return i;
        return -1;
    }

    private static boolean shoots(Minecraft client) {
        return IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot() == ShootResult.SUCCESS;
    }

    /** Once per tick. @return true when the second shot is out or the time is over */
    private static boolean run(Minecraft client, boolean oldClient, long most) {
        long now = System.currentTimeMillis();
        client.player.setXRot(-80.0f);
        switch (stage) {
            case 0 -> {
                if (shoots(client)) { firstAt = now; stage = 1; ticks = 0; }
            }
            case 1 -> {
                if (++ticks >= 1) { arenaSelect(client, KNIFE); stage = 2; ticks = 0; }
            }
            case 2 -> {
                arenaSelect(client, gunSlot); backAt = now; stage = 3; ticks = 0;
            }
            case 3 -> {
                if (++ticks < 2) break; // the hand has to notice the switch first
                if (oldClient) ((Map<?, ?>) secret(MatchShotGap.class, null, "NEXT")).clear();
                if (!shoots(client)) break;
                secondAt = now;
                // A slow tick can bring the shot of the old client so late that it is right: once more
                stage = oldClient && secondAt - firstAt >= 1_190L && ++tries < 4 ? 5 : 4;
                ticks = 0;
            }
            case 5 -> {
                if (++ticks >= 50) { before = heldRounds(client); stage = 0; }
            }
            default -> { }
        }
        return stage == 4 || now - since > most;
    }

    private static void swap(List<Step> steps, String id, String me, double x, boolean oldClient) {
        String name = "swap-" + id.substring(id.indexOf(':') + 1).replace('_', '-') + (oldClient ? "-old-client" : "");
        boolean zeus = id.equals(ZEUS);
        steps.add(new Step(300L, client -> arenaAction("buy_item", id)));
        steps.add(new Step(200L, client -> consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f 0 -80", me, baseX + x, (double) baseY, baseZ - 13.0))));
        steps.add(new Step(300L, client -> {
            gunSlot = slotOf(client, id);
            check(name + "-is-there", gunSlot >= 0 && slotOf(client, gunIdAt(client, KNIFE)) == KNIFE, "slot " + gunSlot + ", knife " + gunIdAt(client, KNIFE));
            if (gunSlot >= 0) arenaSelect(client, gunSlot);
        }, name + "-bought", client -> slotOf(client, id) >= 0, 8_000L, null));
        steps.add(new Step(2_500L, client -> {
            before = heldRounds(client);
            stage = 0;
            tries = 0;
            firstAt = backAt = secondAt = 0L;
            since = System.currentTimeMillis();
        }));
        steps.add(new Step(0L, client -> { }, name + "-fires-twice", client -> run(client, oldClient, zeus ? 4_000L : 18_000L), 30_000L, null));
        // The server has the last word about the rounds
        steps.add(new Step(1_500L, client -> {
            int fired = before - heldRounds(client);
            String text = "from shot to shot " + (secondAt - firstAt) + " ms, back in the hand after " + (backAt - firstAt) + " ms, " + fired + " rounds gone, stage " + stage + ", too late " + tries;
            if (zeus) {
                check(name + "-stays-empty", stage == 3 && fired == 1, text);
                return;
            }
            var weapon = Cs2Match.weapon(Identifier.parse(id));
            if (weapon == null || stage != 4) {
                check(name + "-fires-twice", false, text);
                return;
            }
            long cycle = weapon.cycleTimeMillis();
            long drawn = backAt - firstAt + Math.round(weapon.deploySeconds * 1000.0);
            text += ", cycle " + cycle + " ms, drawn after " + drawn + " ms";
            if (oldClient) {
                check(name + "-gains-nothing", secondAt - firstAt < cycle - 60L && fired == 1, text);
            } else {
                check(name + "-gains-nothing", secondAt - firstAt >= cycle - 60L, text);
                check(name + "-loses-nothing", secondAt - firstAt <= Math.max(cycle, drawn) + 250L, text);
                check(name + "-both-shots-count", fired == 2, text);
            }
        }));
    }

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        command(steps, 500L, "gamemode survival");
        waitMark(steps, "botswap-online", 400_000L);
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|TEAM_DEATHMATCH|2|10|50|0|false|false|true|selftest");
        act(steps, 1_500L, "team_t", "");
        mark(steps, "swap-room");
        waitMark(steps, "botswap-ready", 90_000L);
        hostStart(steps, "swap-runs");
        steps.add(new Step(3_500L, client -> { }, "swap-live", tdmGate("LIVE"), 90_000L, client -> arenaAction("refresh", "")));
        for (String id : new String[]{"cs2_wt:awp", SCOUT, "cs2_wt:nova", "cs2_wt:xm1014", "cs2_wt:sawedoff", "cs2_wt:deagle", ZEUS}) swap(steps, id, HOST, -4.0, false);
        swap(steps, SCOUT, HOST, -4.0, true);
        waitMark(steps, "botswap-done", 120_000L);
        command(steps, 500L, "csgo admin close " + ROOM);
        mark(steps, "swap-end");
        return steps;
    }

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "botswap-online");
        waitMark(steps, "swap-room", 400_000L);
        sameBase(steps);
        act(steps, 1_000L, "join_ct", ROOM);
        act(steps, 3_000L, "ready", "");
        mark(steps, "botswap-ready");
        steps.add(new Step(3_500L, client -> { }, "swap-live", tdmGate("LIVE"), 200_000L, client -> arenaAction("refresh", "")));
        for (String id : new String[]{"cs2_wt:mag7", "cs2_wt:awp", SCOUT, "cs2_wt:nova"}) swap(steps, id, ENEMY, 4.0, false);
        swap(steps, SCOUT, ENEMY, 4.0, true);
        mark(steps, "botswap-done");
        waitMark(steps, "swap-end", 200_000L);
        return steps;
    }
}
