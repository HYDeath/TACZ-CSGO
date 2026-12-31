package cn.sh1rocu.tacz.client;

import com.tacz.guns.csgo.client.CsgoMatchHudState;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/** Whoever dies in a match stands up where they fell, and the own bed stays theirs. Roles bed and botbed. */
final class TaczDevBed {
    private static final String ROOM = "bedroom";
    static final String BED = "120 -40 75";
    private static final double X = 0.5, Z = -11.5;
    private static boolean diedOutside;

    private TaczDevBed() {}

    /** After the match: a death outside of one leads to the own bed. */
    static void sleepsThere(List<Step> steps, String part) {
        steps.add(new Step(1_000L, client -> diedOutside = false, part + "-is-out", client -> !CsgoMatchHudState.matchActive(), 20_000L, null));
        console(steps, 3_000L, "kill TaczSelfCheck");
        steps.add(new Step(0L, client -> { }, part + "-died-outside", client -> diedOutside |= client.player.getHealth() <= 0 || atBed(client), 15_000L, null));
        long[] since = new long[1];
        steps.add(new Step(0L, client -> check(part + "-the-own-bed-is-as-before-the-match", atBed(client), String.valueOf(client.player.position())), part + "-bed",
                client -> { if (since[0] == 0L) since[0] = System.currentTimeMillis(); return atBed(client) || System.currentTimeMillis() - since[0] > 10_000L; }, 15_000L, null));
    }

    private static boolean atBed(Minecraft client) {
        return client.player.getHealth() > 0 && Math.hypot(client.player.getX() - 120.5, client.player.getZ() - 75.5) < 3.0 && Math.abs(client.player.getY() + 40.0) < 3.0;
    }

    private static void put(List<Step> steps, String who, double x, double z, int yaw) {
        steps.add(new Step(200L, client -> consoleNow(String.format(java.util.Locale.ROOT, "tp %s %.2f %d %.2f %d 0", who, baseX + x, baseY, baseZ + z, yaw))));
    }

    private static void fallen(List<Step> steps, int round) {
        steps.add(new Step(0L, client -> {
            Vec3 at = client.player.position();
            double off = Math.hypot(at.x - baseX - X, at.z - baseZ - Z);
            check("bed-he-stands-up-where-he-fell-" + round, off < 1.5, at + ", " + off + " blocks off");
        }, "bed-dead-" + round, client -> client.player.isSpectator(), 40_000L, null));
    }

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        waitMark(steps, "botbed-online", 400_000L);
        command(steps, 300L, "spawnpoint @s " + BED);
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|3|0|false|true|true|selftest");
        act(steps, 1_500L, "team_t", "");
        mark(steps, "bed-room");
        waitMark(steps, "botbed-ready", 90_000L);
        steps.add(waitPhase(1, "LIVE", 120_000L));
        put(steps, "TaczSelfCheck", X, Z, 0);
        put(steps, "TaczBot", X, -5.5, 180);
        mark(steps, "bed-shoot");
        fallen(steps, 1);
        steps.add(waitPhase(2, "LIVE", 120_000L));
        steps.add(new Step(300L, client -> check("bed-he-plays-on-in-round-2", !client.player.isSpectator() && client.player.getHealth() > 0, client.player.position() + ", spectator " + client.player.isSpectator())));
        put(steps, "TaczSelfCheck", X, Z, 0);
        console(steps, 1_500L, "kill TaczSelfCheck");
        fallen(steps, 2);
        mark(steps, "bed-end");
        command(steps, 1_500L, "csgo admin close " + ROOM);
        sleepsThere(steps, "bed");
        waitMark(steps, "botbed-done", 30_000L);
        return steps;
    }

    static List<Step> guestSteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "botbed-online");
        waitMark(steps, "bed-room", 400_000L);
        act(steps, 1_000L, "join_ct", ROOM);
        act(steps, 4_000L, "ready", "");
        mark(steps, "botbed-ready");
        waitMark(steps, "bed-shoot", 200_000L);
        steps.add(new Step(300L, client -> arenaSelect(client, 1)));
        for (int shot = 0; shot < 6; shot++) steps.add(new Step(shot == 0 ? 1_600L : 700L, client -> {
            if (otherPlayer(client) == null || !"LIVE".equals(CsgoMatchHudState.phase())) return;
            aimAtOther(client);
            log("shoot -> " + com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot());
        }));
        waitMark(steps, "bed-end", 200_000L);
        mark(steps, "botbed-done");
        return steps;
    }
}
