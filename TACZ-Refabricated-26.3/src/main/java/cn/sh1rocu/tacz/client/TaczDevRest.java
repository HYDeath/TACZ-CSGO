package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.mojang.blaze3d.platform.InputConstants;
import com.tacz.guns.client.bridge.BridgeBombClient;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundSpectatorActionPacket;
import net.minecraft.network.protocol.game.ServerboundTeleportToEntityPacket;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalInt;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/** Three against one: watching, a pulled pin, names, idle players, short of players. Roles rest, mate31, mate32 and botrest. */
final class TaczDevRest {
    private static final String ROOM = "restroom";
    private static final String HOST = "TaczSelfCheck";
    private static final String MATE = TaczDevSelfCheck.mate("mate31");
    private static final String OTHER_MATE = TaczDevSelfCheck.mate("mate32");
    private static final String ENEMY = "TaczBot";

    private static long liveAt;
    private static int balance;

    private TaczDevRest() {}

    private static void click(String key) { KeyMapping.click(InputConstants.getKey(key)); }

    private static Player player(Minecraft client, String name) {
        for (Player other : client.level.players()) if (other.getScoreboardName().equals(name)) return other;
        return null;
    }

    private static String watched(Minecraft client) {
        return client.getCameraEntity() == client.player || client.getCameraEntity() == null ? "" : client.getCameraEntity().getScoreboardName();
    }

    /** What the game would write over the head of this player. */
    private static String nameOver(Minecraft client, Player other) {
        return String.valueOf(client.getEntityRenderDispatcher().getRenderer(other).createRenderState(other, 1.0f).nameTag);
    }

    private static void lookAt(Minecraft client, Player other) {
        var way = other.getEyePosition().subtract(client.player.getEyePosition());
        client.player.setYRot((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
        client.player.setXRot((float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance())));
    }

    private static void watches(List<Step> steps, String name, Runnable ask, String who) {
        steps.add(new Step(700L, client -> ask.run()));
        steps.add(new Step(1_000L, client -> check(name, watched(client).equals(who), "watches '" + watched(client) + "', wanted " + who)));
    }

    /** The round is live, and this player is at the keyboard. */
    private static void plays(List<Step> steps, int round) {
        steps.add(waitPhase(round, "LIVE", 120_000L));
        steps.add(new Step(700L, client -> client.player.setYRot(client.player.getYRot() + 20.0f)));
        steps.add(new Step(200L, client -> client.player.setYRot(client.player.getYRot() - 20.0f)));
    }

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        for (String who : new String[]{"mate31", "mate32", "botrest"}) waitMark(steps, who + "-online", 400_000L);
        for (String who : new String[]{HOST, MATE, OTHER_MATE, ENEMY}) {
            command(steps, 200L, "gamemode survival " + who);
            command(steps, 200L, "clear " + who);
            command(steps, 200L, "tp " + who + " @s");
        }
        mark(steps, "rest-together");
        waitMark(steps, "rest-names-before", 30_000L);
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|8|100|false|true|true|selftest");
        act(steps, 1_500L, "team_t", "");
        openRules(steps);
        ruleClicks(steps, "踢出挂机的人", true, false, 2);
        steps.add(new Step(1_700L, client -> check("rest-rule-idle", "2 回合后".equals(ruleText("踢出挂机的人")), ruleText("踢出挂机的人"))));
        ruleClicks(steps, "热身时间", true, false, 9);
        steps.add(new Step(1_700L, client -> check("rest-rule-warmup", "60 秒".equals(ruleText("热身时间")), ruleText("热身时间"))));
        steps.add(new Step(300L, client -> client.player.closeContainer()));
        mark(steps, "rest-room");
        for (String who : new String[]{"mate31", "mate32", "botrest"}) waitMark(steps, who + "-ready", 90_000L);
        act(steps, 500L, "stake_confirm", "");
        steps.add(new Step(0L, client -> { TaczDevMatchPages.keepsWarmup = true; arenaAction("start", ""); }));
        // 62: the warm-up
        steps.add(new Step(2_500L, client -> {
            var calls = com.tacz.guns.csgo.client.CsgoCalls.state();
            check("rest-warmup", calls.now() == com.tacz.guns.csgo.client.CsgoCalls.Break.WARMUP && calls.mayBegin() && calls.secondsLeft() > 45 && calls.secondsLeft() <= 60
                    && CsgoMatchHudState.roundNumber() == 0, calls.now() + " " + calls.secondsLeft() + "s, may begin " + calls.mayBegin());
            check("rest-warmup-money", CsgoBuyClientState.balance() == 16_000, "money " + CsgoBuyClientState.balance());
            check("rest-warmup-no-c4", noC4(client), "a C4 in the inventory");
            shot(client, "warmup");
        }, "rest-warms-up", client -> "WARMUP".equals(CsgoMatchHudState.phase()), 60_000L, client -> arenaAction(matchActive() ? "refresh" : "start", "")));
        buyStep(steps, "cs2_wt:ak47");
        steps.add(new Step(1_500L, client -> check("rest-warmup-shop", has(client, "cs2_wt:ak47"), "money " + CsgoBuyClientState.balance())));
        mark(steps, "rest-warm");
        waitMark(steps, "rest-enemy-warm", 60_000L);
        console(steps, 300L, "kill " + ENEMY);
        console(steps, 1_500L, "damage " + ENEMY + " 30");
        steps.add(new Step(700L, client -> { }));
        mark(steps, "rest-enemy-hit-early");
        console(steps, 4_500L, "damage " + ENEMY + " 30");
        steps.add(new Step(700L, client -> { }));
        mark(steps, "rest-enemy-hit-late");
        waitMark(steps, "rest-enemy-warm-done", 30_000L);
        console(steps, 300L, "kill " + HOST);
        steps.add(new Step(2_500L, client -> {
            check("rest-warmup-respawn", client.player.isAlive() && !client.player.isSpectator() && !has(client, "cs2_wt:ak47") && CsgoBuyClientState.balance() == 16_000,
                    "spectator " + client.player.isSpectator() + ", money " + CsgoBuyClientState.balance() + ", AK " + has(client, "cs2_wt:ak47"));
            shot(client, "warmup_again");
        }));
        buyStep(steps, "cs2_wt:ak47");
        act(steps, 1_000L, "warmup_end", "");
        steps.add(new Step(0L, client -> liveAt = System.currentTimeMillis()));
        steps.add(new Step(700L, client -> { check("rest-warmup-cut", com.tacz.guns.csgo.client.CsgoCalls.state().secondsLeft() <= 4, com.tacz.guns.csgo.client.CsgoCalls.state().secondsLeft() + "s"); shot(client, "warmup_ends"); }));
        steps.add(waitPhase(1, "FREEZE", 60_000L));
        steps.add(new Step(1_500L, client -> {
            check("rest-after-the-warmup", CsgoBuyClientState.balance() == 800 && !has(client, "cs2_wt:ak47") && CsgoMatchHudState.tScore() + CsgoMatchHudState.ctScore() == 0
                    && com.tacz.guns.csgo.client.CsgoCalls.state().now() == com.tacz.guns.csgo.client.CsgoCalls.Break.NONE,
                    "money " + CsgoBuyClientState.balance() + ", AK " + has(client, "cs2_wt:ak47") + ", " + (System.currentTimeMillis() - liveAt) + " ms after it was cut");
            check("rest-a-c4-in-round-1", CsgoMatchHudState.terrorists().stream().anyMatch(CsgoMatchHudState.Face::hasBomb), "no carrier");
        }));
        buyStep(steps, "lrtactical:m67");

        // 56: nobody of the T does anything
        steps.add(waitPhase(1, "LIVE", 60_000L));
        steps.add(new Step(0L, client -> liveAt = System.currentTimeMillis()));
        steps.add(new Step(0L, client -> {
            long after = System.currentTimeMillis() - liveAt;
            check("rest-idle-carrier-drops-the-c4", after > 13_500L && after < 17_000L && heard("C4 掉在"), after + " ms after the round went live");
        }, "rest-c4-lies", client -> BridgeBombClient.isDropped(), 20_000L, null));
        steps.add(new Step(2_500L, client -> {
            check("rest-the-idle-carrier-does-not-take-it-back", BridgeBombClient.isDropped(), "dropped=" + BridgeBombClient.isDropped());
            shot(client, "c4_of_idle");
        }));

        // 59: a pulled pin
        steps.add(new Step(0L, client -> { for (int i = 0; i < 9; i++) if (isThrowable(client.player.getInventory().getItem(i), "lrtactical:m67")) arenaSelect(client, i); }));
        steps.add(new Step(1_200L, client -> client.options.keyAttack.setDown(true)));
        steps.add(new Step(1_200L, client -> { }));
        mark(steps, "rest-pin-out");
        waitMark(steps, "rest-pin-seen", 20_000L);
        steps.add(new Step(0L, client -> arenaSelect(client, 2)));
        steps.add(new Step(300L, client -> client.options.keyAttack.setDown(false)));
        mark(steps, "rest-pin-in");
        waitMark(steps, "rest-pin-gone", 20_000L);

        // 55: watching
        console(steps, 300L, "kill " + HOST);
        steps.add(new Step(1_500L, client -> { log("watches first " + watched(client)); shot(client, "watch_eyes"); }, "rest-watching", client -> client.player.isSpectator() && !watched(client).isEmpty(), 15_000L, null));
        steps.add(new Step(300L, client -> { if (!watched(client).equals(MATE)) click("key.mouse.left"); }));
        steps.add(new Step(1_000L, client -> check("rest-watches-a-mate", watched(client).equals(MATE), watched(client))));
        watches(steps, "rest-next", () -> click("key.mouse.left"), OTHER_MATE);
        watches(steps, "rest-next-goes-around", () -> click("key.mouse.left"), MATE);
        watches(steps, "rest-before", () -> click("key.mouse.right"), OTHER_MATE);
        steps.add(new Step(500L, client -> click("key.keyboard.space")));
        steps.add(new Step(1_000L, client -> { check("rest-from-behind", client.options.getCameraType() == CameraType.THIRD_PERSON_BACK && watched(client).equals(OTHER_MATE), client.options.getCameraType() + " " + watched(client)); shot(client, "watch_behind"); }));
        watches(steps, "rest-next-from-behind", () -> click("key.mouse.left"), MATE);
        steps.add(new Step(0L, client -> check("rest-stays-behind", client.options.getCameraType() == CameraType.THIRD_PERSON_BACK, String.valueOf(client.options.getCameraType()))));
        steps.add(new Step(300L, client -> click("key.keyboard.space")));
        steps.add(new Step(700L, client -> check("rest-eyes-again", client.options.getCameraType() == CameraType.FIRST_PERSON, String.valueOf(client.options.getCameraType()))));
        // The menu with the names, and a click on somebody in the sight
        steps.add(new Step(500L, client -> client.player.connection.send(new ServerboundTeleportToEntityPacket(id(client, OTHER_MATE)))));
        steps.add(new Step(1_000L, client -> check("rest-menu-goes-to-a-mate", watched(client).equals(OTHER_MATE), watched(client))));
        steps.add(new Step(500L, client -> client.player.connection.send(new ServerboundTeleportToEntityPacket(id(client, ENEMY)))));
        steps.add(new Step(1_000L, client -> check("rest-menu-does-not-go-to-an-enemy", watched(client).equals(OTHER_MATE), watched(client))));
        steps.add(new Step(500L, client -> {
            Player enemy = player(client, ENEMY);
            log("the enemy is " + (enemy == null ? "not sent" : "there"));
            if (enemy != null) client.player.connection.send(new ServerboundSpectatorActionPacket(OptionalInt.of(enemy.getId())));
        }));
        steps.add(new Step(1_000L, client -> check("rest-a-click-on-an-enemy-does-nothing", watched(client).equals(OTHER_MATE), watched(client))));

        // 57 and 56: three rounds of three against one, then two in which the one does nothing
        for (int round = 1; round <= 5; round++) {
            if (round > 1) plays(steps, round);
            mark(steps, "rest-round" + round);
            waitMark(steps, "rest-enemy" + round, 60_000L);
            console(steps, 500L, "kill " + ENEMY);
        }
        steps.add(new Step(0L, client -> check("rest-match-over", heard("连续 2 回合没有操作"), "told who has left"), "rest-over", client -> !matchActive(), 60_000L, client -> arenaAction("refresh", "")));
        steps.add(new Step(1_000L, client -> shot(client, "over")));
        command(steps, 3_000L, "csgo admin close " + ROOM);
        for (String who : new String[]{"mate31", "mate32", "botrest"}) waitMark(steps, who + "-done", 60_000L);
        return steps;
    }

    private static boolean has(Minecraft client, String gun) {
        for (int i = 0; i < 9; i++) if (gun.equals(gunIdAt(client, i))) return true;
        return false;
    }

    private static boolean noC4(Minecraft client) {
        for (int i = 0; i < 36; i++) if (isThrowable(client.player.getInventory().getItem(i), "lrtactical:c4")) return false;
        return CsgoMatchHudState.terrorists().stream().noneMatch(CsgoMatchHudState.Face::hasBomb);
    }

    private static java.util.UUID id(Minecraft client, String name) {
        for (var info : client.player.connection.getOnlinePlayers()) if (info.getProfile().name().equals(name)) return info.getProfile().id();
        return new java.util.UUID(0L, 0L);
    }

    private static void join(List<Step> steps, String role, String side) {
        waitMark(steps, "rest-room", 400_000L);
        act(steps, 1_000L, side, ROOM);
        act(steps, 4_000L, "stake_confirm", "");
        act(steps, 1_000L, "ready", "");
        mark(steps, role + "-ready");
        steps.add(new Step(0L, client -> { }, "rest-runs", client -> matchActive(), 120_000L, client -> arenaAction("refresh", "")));
    }

    static List<Step> mateSteps(String role, boolean looks) {
        List<Step> steps = new ArrayList<>();
        mark(steps, role + "-online");
        if (looks) {
            waitMark(steps, "rest-together", 400_000L);
            // 61: the control, outside of a match a name is there
            steps.add(new Step(2_000L, client -> check("rest-a-name-outside-of-a-match", nameOver(client, player(client, HOST)).contains(HOST), nameOver(client, player(client, HOST)))));
            mark(steps, "rest-names-before");
        }
        join(steps, role, "join_t");
        if (looks) {
            waitMark(steps, "rest-pin-out", 400_000L);
            steps.add(new Step(300L, client -> {
                Player host = player(client, HOST);
                lookAt(client, host);
                check("rest-others-see-the-pulled-pin", host.isUsingItem() && host.getUseItemRemainingTicks() > 0, "using=" + host.isUsingItem() + " with " + host.getMainHandItem());
                check("rest-no-name-in-a-match", nameOver(client, host).equals("null") && nameOver(client, player(client, OTHER_MATE)).equals("null"), nameOver(client, host));
            }));
            steps.add(new Step(700L, client -> shot(client, "pin_out")));
            mark(steps, "rest-pin-seen");
            waitMark(steps, "rest-pin-in", 20_000L);
            steps.add(new Step(900L, client -> { check("rest-others-see-it-put-away", !player(client, HOST).isUsingItem(), "using=" + player(client, HOST).isUsingItem()); shot(client, "pin_in"); }));
            mark(steps, "rest-pin-gone");
        }
        for (int round = 2; round <= 5; round++) plays(steps, round);
        steps.add(new Step(0L, client -> { }, "rest-over", client -> !matchActive(), 120_000L, client -> arenaAction("refresh", "")));
        mark(steps, role + "-done");
        return steps;
    }

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "botrest-online");
        join(steps, "botrest", "join_ct");
        waitMark(steps, "rest-warm", 120_000L);
        mark(steps, "rest-enemy-warm");
        waitMark(steps, "rest-enemy-hit-early", 30_000L);
        steps.add(new Step(0L, client -> check("rest-warmup-back-and-safe", client.player.getHealth() == 100.0f && !client.player.isSpectator() && Math.abs(client.player.getY() + 44.0) < 1.0,
                "health " + client.player.getHealth() + ", spectator " + client.player.isSpectator() + " at " + client.player.position())));
        waitMark(steps, "rest-enemy-hit-late", 30_000L);
        steps.add(new Step(0L, client -> check("rest-warmup-safe-only-at-first", client.player.getHealth() < 100.0f, "health " + client.player.getHealth())));
        mark(steps, "rest-enemy-warm-done");
        for (int round = 1; round <= 5; round++) {
            int now = round;
            if (round <= 3) plays(steps, round);
            waitMark(steps, "rest-round" + round, 400_000L);
            if (round == 1) steps.add(new Step(0L, client -> check("rest-the-enemy-does-not-know-of-the-c4", !BridgeBombClient.isDropped() && !heard("C4 掉在"), "dropped=" + BridgeBombClient.isDropped())));
            steps.add(new Step(0L, client -> balance = CsgoBuyClientState.balance()));
            mark(steps, "rest-enemy" + round);
            if (round < 5) {
                steps.add(waitPhase(round + 1, "FREEZE", 60_000L));
                steps.add(new Step(1_500L, client -> {
                    log(String.format(Locale.ROOT, "money %d -> %d after round %d", balance, CsgoBuyClientState.balance(), now));
                    check("rest-short-of-players-round" + now, heard("你的队伍少人") == now >= 3, "money " + balance + " -> " + CsgoBuyClientState.balance());
                }));
            }
            if (round == 4) steps.add(new Step(0L, client -> check("rest-idle-is-warned", heard("你一直没有操作"), "after one round")));
        }
        steps.add(new Step(0L, client -> check("rest-idle-has-left", heard("连续 2 回合没有操作"), "told"), "rest-out", client -> !matchActive(), 60_000L, client -> arenaAction("refresh", "")));
        mark(steps, "botrest-done");
        return steps;
    }
}
