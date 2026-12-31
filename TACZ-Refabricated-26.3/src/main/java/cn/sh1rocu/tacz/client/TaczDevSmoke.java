package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.client.bridge.SmokeVisualStore;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/** Smoke in a real match, one against one: who is hidden, what an HE and the C4 do to it, shots through it, a doorway. Roles smoke and botsmoke. */
final class TaczDevSmoke {
    private static final String ROOM = "smokeroom";
    private static final String SMOKE = "lrtactical:smoke_grenade";
    private static final String HE = "lrtactical:m67";
    private static long apartAt;

    private TaczDevSmoke() {}

    private static int plantAgain;

    private static Object cloud() {
        var all = (java.util.Map<?, ?>) secret(SmokeVisualStore.class, null, "ACTIVE");
        Object last = null;
        for (Object shown : all.values()) last = secret(shown.getClass(), shown, "cloud");
        return last;
    }

    private static double number(String field) {
        Object cloud = cloud();
        return cloud == null ? Double.NaN : ((Number) secret(cloud.getClass(), cloud, field)).doubleValue();
    }

    private static boolean apart() { return cloud() != null && number("apart") >= 0 && number("age") >= number("apart") && number("age") < number("back"); }

    private static void tp(String who, double x, double y, double z, int yaw, int pitch) {
        List<Step> one = new ArrayList<>();
        console(one, 0L, String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f %d %d", who, x, y, z, yaw, pitch));
        one.getFirst().action().accept(Minecraft.getInstance());
    }

    private static void put(List<Step> steps, String who, double x, double y, double z, int yaw, int pitch) {
        steps.add(new Step(300L, client -> tp(who, baseX + x, baseY + y, baseZ + z, yaw, pitch)));
    }

    /** One on each side of the smoke, along z. */
    private static void beside(List<Step> steps, double self, double other) {
        steps.add(new Step(100L, client -> {
            tp("TaczSelfCheck", number("x"), baseY, number("z") + self, self < 0 ? 0 : 180, 0);
            tp("TaczBot", number("x"), baseY, number("z") + other, other < 0 ? 0 : 180, 0);
        }));
    }

    private static void hurl(List<Step> steps, String id, long delay, float yaw, float pitch) {
        steps.add(new Step(delay, client -> { arenaSelect(client, throwableSlot(client, id)); client.player.setYRot(yaw); client.player.setXRot(pitch); }));
        steps.add(new Step(1_300L, client -> { client.player.setYRot(yaw); client.player.setXRot(pitch); check("smoke-thrown-" + id.substring(11), throwHeld(client), "slot " + client.player.getInventory().getSelectedSlot()); }));
    }

    private static void smokeIs(List<Step> steps, String name) {
        steps.add(new Step(0L, client -> log("smoke " + name + " at " + (number("x") - baseX) + " " + (number("y") - baseY) + " " + (number("z") - baseZ)), "smoke-" + name, client -> cloud() != null, 8_000L, null));
        steps.add(new Step(0L, client -> {
            Object cells = secret(cloud().getClass(), cloud(), "cells");
            int count = SmokeVisualStore.largest();
            int inWalls = 0;
            int[] sides = new int[2];
            int[] xs = (int[]) secret(cells.getClass(), cells, "cells");
            for (int i = 0; i + 2 < xs.length; i += 3) {
                BlockPos at = new BlockPos(xs[i], xs[i + 1], xs[i + 2]);
                if (client.level.getBlockState(at).isCollisionShapeFullBlock(client.level, at)) inWalls++;
                if (xs[i + 2] != baseZ + 10) sides[xs[i + 2] > baseZ + 10 ? 1 : 0]++;
            }
            check("smoke-" + name + "-fills-cells", count > 90 && count < 170 && inWalls == 0, count + " cells, " + inWalls + " in walls, before and behind the wall " + sides[0] + " and " + sides[1]);
            check("smoke-" + name + "-has-the-side", number("side") == 1, "side " + number("side"));
        }));
    }

    private static boolean heardInPlace() {
        var all = (java.util.Map<?, ?>) secret(com.tacz.guns.client.sound.SoundPlayManager.class, null, "TRACKED_GUN_SOUNDS");
        for (Object sounds : all.values()) for (Object sound : (Iterable<?>) sounds) if (secret(sound.getClass(), sound, "entityUuid") == null) return true;
        return false;
    }

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        waitMark(steps, "botsmoke-online", 400_000L);
        steps.add(new Step(300L, client -> {
            client.player.connection.sendCommand("fill " + (baseX - 8) + " " + baseY + " " + (baseZ + 10) + " " + (baseX + 8) + " " + (baseY + 3) + " " + (baseZ + 10) + " minecraft:stone_bricks");
            client.player.connection.sendCommand("fill " + baseX + " " + baseY + " " + (baseZ + 10) + " " + baseX + " " + (baseY + 1) + " " + (baseZ + 10) + " minecraft:air");
        }));
        console(steps, 200L, "time set noon");
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|4|0|false|true|true|selftest");
        act(steps, 1_500L, "team_t", "");
        openRules(steps);
        ruleClicks(steps, "回合时间", true, true, 6);
        ruleClicks(steps, "C4 爆炸倒计时", false, false, 3);
        steps.add(new Step(1_700L, client -> client.player.closeContainer()));
        mark(steps, "smoke-room");
        waitMark(steps, "botsmoke-ready", 90_000L);

        // Round 1: hidden, shot at, driven apart by an HE, hidden again
        steps.add(waitPhase(1, "FREEZE", 90_000L));
        steps.add(new Step(1_000L, client -> { }));
        buyStep(steps, SMOKE);
        buyStep(steps, HE);
        steps.add(waitPhase(1, "LIVE", 60_000L));
        put(steps, "TaczBot", 12.5, 0, -12.5, 90, 0);
        put(steps, "TaczSelfCheck", 0.5, 0, -8.5, 0, 0);
        hurl(steps, SMOKE, 900L, 0.0f, 30.0f);
        smokeIs(steps, "open");
        steps.add(new Step(150L, client -> shot(client, "bursting")));
        beside(steps, -8.0, 8.0);
        steps.add(new Step(1_300L, client -> { check("smoke-hides", otherPlayer(client) == null, String.valueOf(otherPlayer(client))); shot(client, "whole"); }));
        mark(steps, "smoke-whole");
        // Whoever stands behind it is no entity here, and is heard all the same
        steps.add(new Step(0L, client -> check("smoke-a-shot-is-heard-through-it", otherPlayer(client) == null, "from a place"), "heard-through-it", client -> heardInPlace(), 15_000L, null));
        waitMark(steps, "smoke-shot", 15_000L);
        steps.add(new Step(150L, client -> shot(client, "shot_through")));
        steps.add(new Step(500L, client -> tp("TaczSelfCheck", number("x"), baseY, number("z") - 5.0, 0, 0)));
        hurl(steps, HE, 300L, 0.0f, 25.0f);
        steps.add(new Step(250L, client -> tp("TaczSelfCheck", number("x"), baseY, number("z") - 9.0, 0, 0)));
        steps.add(new Step(0L, client -> { apartAt = System.currentTimeMillis(); shot(client, "he_now"); log("apart for " + (number("back") - number("apart")) + " ticks"); }, "driven-apart", client -> apart(), 9_000L, null));
        mark(steps, "smoke-apart");
        steps.add(new Step(0L, client -> { check("smoke-he-shows-the-enemy", true, (System.currentTimeMillis() - apartAt) + " ms after the blast"); shot(client, "he_open"); }, "seen", client -> otherPlayer(client) != null, 1_200L, null));
        steps.add(new Step(0L, client -> {
            long took = System.currentTimeMillis() - apartAt;
            check("smoke-he-hides-again", took > 1_400L && took < 3_000L, took + " ms after the blast");
            shot(client, "he_back");
        }, "hidden-again", client -> otherPlayer(client) == null, 5_000L, null));
        steps.add(new Step(900L, client -> { check("smoke-he-stays-hidden", otherPlayer(client) == null, String.valueOf(otherPlayer(client))); shot(client, "he_whole"); }));
        console(steps, 500L, "kill TaczBot");

        // Round 2: a doorway
        steps.add(waitPhase(2, "FREEZE", 60_000L));
        steps.add(new Step(1_300L, client -> check("smoke-gone-with-the-round", cloud() == null, "")));
        buyStep(steps, SMOKE);
        steps.add(waitPhase(2, "LIVE", 60_000L));
        put(steps, "TaczBot", 0.5, 0, 15.5, 180, 0);
        put(steps, "TaczSelfCheck", 0.5, 0, 5.5, 0, 0);
        hurl(steps, SMOKE, 900L, 0.0f, 45.0f);
        smokeIs(steps, "doorway");
        put(steps, "TaczSelfCheck", 0.5, 0, 0.5, 0, 0);
        steps.add(new Step(1_400L, client -> { check("smoke-hides-behind-the-door", otherPlayer(client) == null, String.valueOf(otherPlayer(client))); shot(client, "doorway"); }));
        put(steps, "TaczSelfCheck", 6.5, 0, 15.5, 130, 0);
        steps.add(new Step(1_400L, client -> shot(client, "doorway_behind")));
        console(steps, 500L, "kill TaczBot");

        // Round 3: the C4
        steps.add(waitPhase(3, "FREEZE", 60_000L));
        steps.add(new Step(500L, client -> { }));
        buyStep(steps, SMOKE);
        steps.add(waitPhase(3, "LIVE", 60_000L));
        put(steps, "TaczBot", -14.5, 0, -14.5, 0, 0);
        put(steps, "TaczSelfCheck", 13.5, 0, 0.5, 0, 0);
        steps.add(new Step(900L, client -> arenaSelect(client, 6)));
        steps.add(new Step(1_500L, client -> com.tacz.guns.network.NetworkHandler.sendToServer(new com.tacz.guns.compat.lrtactical.ClientMessageBombPlant(0))));
        steps.add(new Step(16_000L, client -> check("smoke-c4-planted", true, ""), "planted", client -> com.tacz.guns.csgo.client.CsgoMatchHudState.bombPlanted(), 30_000L, client -> {
            // On a busy machine the first one may come before he stands on the site
            if (++plantAgain % 4 == 0) com.tacz.guns.network.NetworkHandler.sendToServer(new com.tacz.guns.compat.lrtactical.ClientMessageBombPlant(0));
        }));
        put(steps, "TaczSelfCheck", 2.5, 0, -10.5, 0, 0);
        hurl(steps, SMOKE, 600L, 0.0f, 30.0f);
        smokeIs(steps, "beside-the-c4");
        put(steps, "TaczSelfCheck", -13.5, 0, -13.5, 315, 0);
        steps.add(new Step(0L, client -> { apartAt = System.currentTimeMillis(); check("smoke-c4-drives-it-apart", number("back") - number("apart") == 60.0, "for " + (number("back") - number("apart")) + " ticks"); shot(client, "c4_now"); }, "c4", client -> apart(), 25_000L, null));
        steps.add(new Step(400L, client -> shot(client, "c4_open")));
        mark(steps, "smoke-end");
        command(steps, 4_000L, "csgo admin close " + ROOM);
        steps.add(new Step(2_000L, client -> { }));
        return steps;
    }

    static List<Step> guestSteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "botsmoke-online");
        waitMark(steps, "smoke-room", 400_000L);
        act(steps, 1_000L, "join_ct", ROOM);
        act(steps, 2_000L, "ready", "");
        mark(steps, "botsmoke-ready");
        waitMark(steps, "smoke-whole", 150_000L);
        steps.add(new Step(300L, client -> { check("smoke-hides-both-ways", otherPlayer(client) == null, String.valueOf(otherPlayer(client))); arenaSelect(client, 1); }));
        for (int i = 0; i < 4; i++) steps.add(new Step(i == 0 ? 1_200L : 300L, client -> { client.player.setYRot(180.0f + 3.0f); client.player.setXRot(1.0f); log("shoot -> " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot()); }));
        mark(steps, "smoke-shot");
        steps.add(new Step(100L, client -> shot(client, "own_shot")));
        waitMark(steps, "smoke-end", 240_000L);
        return steps;
    }
}
