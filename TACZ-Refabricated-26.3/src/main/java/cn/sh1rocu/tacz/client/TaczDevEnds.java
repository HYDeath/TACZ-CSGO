package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.bridge.BridgeBombClient;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/** Two T against one CT: what can spoil a match. Everybody dead at once, with and without a planted C4, a death after the end of the round, the last of a side offline, the C4 in lava and outside the map, a carrier who leaves. Roles ends, mateends1 and botends. */
final class TaczDevEnds {
    private static final String ROOM = "endsroom";
    private static final String HOST = "TaczSelfCheck";
    private static final String MATE = TaczDevSelfCheck.mate("mateends1");
    private static final String ENEMY = "TaczBot";
    private static final String[] OTHERS = {"mateends1", "botends"};
    private static final String C4 = "lrtactical:c4";
    private static final String DEAGLE = "cs2_wt:deagle";
    private static final int C4_SLOT = 6;

    /** The round that was live last. */
    private static int played;
    private static int t;
    private static int ct;
    private static long since;

    private TaczDevEnds() {}

    private static void when(List<Step> steps, String label, Predicate<Minecraft> gate, long most, Consumer<Minecraft> then) {
        steps.add(new Step(0L, then, label, gate, most, null));
    }

    private static void put(List<Step> steps, String who, double x, double y, double z) {
        steps.add(new Step(250L, client -> consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f 0 0", who, baseX + x, baseY + y, baseZ + z))));
    }

    /** The next round, whichever number it has: somebody who is offline may cost one. */
    private static void next(List<Step> steps, String phase) {
        steps.add(new Step(0L, client -> {
            if (phase.equals("LIVE")) played = CsgoMatchHudState.roundNumber();
            t = CsgoMatchHudState.tScore();
            ct = CsgoMatchHudState.ctScore();
            log("round " + CsgoMatchHudState.roundNumber() + " " + phase + ", " + t + " : " + ct);
        }, "ends-" + phase + "-" + steps.size(), client -> matchActive() && CsgoMatchHudState.roundNumber() > played && phase.equals(CsgoMatchHudState.phase()),
                120_000L, client -> arenaAction(matchActive() ? "refresh" : "start", "")));
    }

    private static boolean carries(Minecraft client) { return isThrowable(client.player.getInventory().getItem(C4_SLOT), C4); }

    private static boolean over() { return CsgoMatchHudState.tScore() + CsgoMatchHudState.ctScore() > t + ct; }

    private static String score() { return t + " : " + ct + " -> " + CsgoMatchHudState.tScore() + " : " + CsgoMatchHudState.ctScore() + " after " + (System.currentTimeMillis() - since) + " ms"; }

    /** Where the C4 lies, from the base of the map. */
    private static Vector3d lies() {
        Vector3d at = new Vector3d();
        return BridgeBombClient.isDropped() && BridgeBombClient.lying(at) ? at.sub(baseX, baseY, baseZ) : null;
    }

    /** The console needs up to some seconds to move somebody, and who steps before that steps somewhere else. */
    private static boolean stands(Minecraft client, String who, double x, double z) {
        for (var one : client.level.players()) if (who.equals(one.getScoreboardName())) return Math.hypot(one.getX() - baseX - x, one.getZ() - baseZ - z) < 0.8;
        return false;
    }

    private static String place(Vector3d at) { return at == null ? "nowhere" : String.format(Locale.ROOT, "%.1f %.1f %.1f", at.x, at.y, at.z); }

    private static boolean near(Vector3d at, double x, double z) { return at != null && Math.hypot(at.x - x, at.z - z) < 2.5 && at.y > -1.0 && at.y < 3.0; }

    /** Whoever has the C4 lets go of it, in the direction he looks. */
    private static void letGo(List<Step> steps, float yaw, float pitch) {
        steps.add(new Step(300L, client -> {
            if (!carries(client)) return;
            arenaSelect(client, C4_SLOT);
            client.player.setYRot(yaw);
            client.player.setXRot(pitch);
        }));
        steps.add(new Step(1_300L, client -> {
            if (carries(client)) client.player.connection.send(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS,
                    net.minecraft.core.BlockPos.ZERO, net.minecraft.core.Direction.DOWN));
        }));
        // As the key does it: the server takes for granted that the client has already emptied the slot
        steps.add(new Step(0L, client -> client.player.getInventory().setItem(C4_SLOT, net.minecraft.world.item.ItemStack.EMPTY)));
    }

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        for (String who : OTHERS) waitMark(steps, who + "-online", 400_000L);
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|13|0|false|true|true|selftest");
        act(steps, 1_500L, "team_t", "");
        mark(steps, "ends-room");
        for (String who : OTHERS) waitMark(steps, who + "-ready", 90_000L);

        // Everybody dead in the same tick, no C4 planted: one point for one side, and the match goes on
        next(steps, "LIVE");
        steps.add(new Step(1_500L, client -> since = System.currentTimeMillis()));
        console(steps, 0L, "kill @a");
        when(steps, "ends-all-dead", client -> over(), 15_000L, client -> check("ends-all-dead-is-one-point", CsgoMatchHudState.tScore() + CsgoMatchHudState.ctScore() == t + ct + 1, score()));
        steps.add(new Step(3_000L, client -> check("ends-only-one-point", CsgoMatchHudState.tScore() + CsgoMatchHudState.ctScore() == t + ct + 1, score())));

        // The same with a planted C4: the T have it
        next(steps, "LIVE");
        steps.add(new Step(300L, client -> check("ends-the-match-goes-on", client.player.isAlive() && !client.player.isSpectator(), "round " + played)));
        put(steps, HOST, 13.5, 0, 0.5);
        put(steps, MATE, 11.5, 0, 0.5);
        mark(steps, "ends-plant");
        plant(steps);
        when(steps, "ends-planted", client -> CsgoMatchHudState.bombPlanted(), 20_000L, client -> since = System.currentTimeMillis());
        console(steps, 1_500L, "kill @a");
        when(steps, "ends-planted-and-all-dead", client -> over(), 60_000L, client -> check("ends-planted-and-all-dead-is-for-the-t", CsgoMatchHudState.tScore() == t + 1 && CsgoMatchHudState.ctScore() == ct, score()));

        // Dead after the end of the round: the gun is gone, whoever lived keeps his
        next(steps, "FREEZE");
        steps.add(new Step(2_000L, client -> arenaAction("buy_item", DEAGLE)));
        mark(steps, "ends-buy");
        waitMark(steps, "ends-bought", 20_000L);
        next(steps, "LIVE");
        steps.add(new Step(1_000L, client -> { check("ends-the-host-has-a-deagle", has(client, DEAGLE), ""); since = System.currentTimeMillis(); }));
        console(steps, 0L, "kill " + ENEMY);
        when(steps, "ends-won", client -> over(), 10_000L, client -> check("ends-a-dead-side-loses", CsgoMatchHudState.tScore() == t + 1, score()));
        console(steps, 1_500L, "kill " + MATE);
        steps.add(new Step(2_000L, client -> check("ends-a-death-after-the-end-changes-nothing", CsgoMatchHudState.tScore() == t + 1 && CsgoMatchHudState.ctScore() == ct, score())));
        next(steps, "FREEZE");
        steps.add(new Step(2_000L, client -> check("ends-whoever-lived-keeps-the-gun", has(client, DEAGLE), "")));
        mark(steps, "ends-look");
        waitMark(steps, "ends-looked", 20_000L);

        // The last CT loses the line: the round is over at once, and he is back for the next one
        next(steps, "LIVE");
        steps.add(new Step(1_500L, client -> since = System.currentTimeMillis()));
        mark(steps, "ends-go-offline");
        when(steps, "ends-nobody-left", client -> over(), 20_000L, client -> check("ends-the-round-ends-without-the-last-one", CsgoMatchHudState.tScore() == t + 1 && System.currentTimeMillis() - since < 6_000L, score()));
        waitMark(steps, "botends-back", 120_000L);

        // The C4 falls into lava: it comes back to where the carrier stood last
        next(steps, "FREEZE");
        next(steps, "LIVE");
        steps.add(new Step(200L, client -> log("carrier: " + (carries(client) ? HOST : MATE))));
        lava(steps, true);
        put(steps, HOST, 8.0, 0, -12.0);
        put(steps, MATE, 6.0, 0, -12.0);
        when(steps, "ends-both-stand-there", client -> stands(client, HOST, 8.0, -12.0) && stands(client, MATE, 6.0, -12.0), 10_000L, client -> { });
        mark(steps, "ends-step");
        step(steps);
        mark(steps, "ends-into-the-lava");
        steps.add(new Step(300L, client -> { if (carries(client)) intoTheLava(HOST); }));
        steps.add(new Step(6_000L, client -> log("the C4 lies at " + place(lies()) + ", dropped " + BridgeBombClient.isDropped())));
        when(steps, "ends-c4-out-of-the-lava", client -> near(lies(), 7.0, -12.0), 20_000L, client -> check("ends-the-c4-comes-out-of-the-lava", true, place(lies())));
        steps.add(new Step(1_500L, client -> { check("ends-and-stays-there", near(lies(), 7.0, -12.0), place(lies())); shot(client, "c4_out_of_the_lava"); }));
        lava(steps, false);

        // Whoever is left takes it and throws it over the border of the map
        mark(steps, "ends-take-it");
        take(steps);
        when(steps, "ends-taken", client -> !BridgeBombClient.isDropped(), 15_000L, client -> check("ends-it-can-be-taken-again", true, ""));
        steps.add(new Step(300L, client -> { if (carries(client)) toTheBorder(HOST); }));
        letGo(steps, 180.0f, -25.0f);
        when(steps, "ends-c4-thrown-out", client -> BridgeBombClient.isDropped(), 15_000L, client -> { });
        steps.add(new Step(3_000L, client -> { Vector3d at = lies(); check("ends-the-c4-stays-in-the-map", at != null && at.z >= -16.5 && at.y > -2.0, place(at)); }));
        console(steps, 300L, "kill " + ENEMY);
        when(steps, "ends-lava-round-over", client -> over(), 15_000L, client -> { });

        // The mate gets the C4 and leaves the match with it
        next(steps, "FREEZE");
        next(steps, "LIVE");
        put(steps, HOST, -8.0, 0, -12.0);
        put(steps, MATE, -3.0, 0, -12.0);
        letGo(steps, 0.0f, 90.0f);
        put(steps, HOST, -8.0, 0, -4.0);
        put(steps, MATE, -8.0, 0, -12.0);
        waitMark(steps, "ends-mate-carries", 20_000L);
        steps.add(new Step(300L, client -> check("ends-the-host-has-no-c4", !carries(client), "")));
        mark(steps, "ends-leave");
        when(steps, "ends-left-behind", client -> near(lies(), -8.0, -12.0), 15_000L, client -> check("ends-the-c4-of-a-leaver-lies-there", !over(), place(lies()) + ", " + score()));
        // Who has not moved in this round gets no C4
        // It flies a little before it lies still
        steps.add(new Step(1_500L, client -> {
            Vector3d at = lies();
            log("the C4 lies at " + place(at));
            if (at != null) consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f 0 0", HOST, baseX + at.x, baseY + at.y, baseZ + at.z - 1.2));
        }));
        steps.add(new Step(700L, client -> { }));
        step(steps); // one step onto it
        when(steps, "ends-host-took-it", TaczDevEnds::carries, 10_000L, client -> check("ends-a-mate-can-take-it", CsgoMatchHudState.terrorists().stream().anyMatch(face -> face.hasBomb() && face.id().equals(client.player.getUUID())), ""));
        waitMark(steps, "ends-mate-is-out", 30_000L);

        // The last T leaves: lost at once
        mark(steps, "ends-last-one");
        command(steps, 700L, "csgo leave");
        when(steps, "ends-out", client -> !matchActive(), 20_000L, client -> check("ends-the-host-is-out", true, ""));
        waitMark(steps, "ends-enemy-won", 40_000L);
        command(steps, 1_000L, "csgo admin close " + ROOM);
        mark(steps, "ends-over");
        return steps;
    }

    private static boolean has(Minecraft client, String gun) {
        for (int i = 0; i < 9; i++) if (gun.equals(gunIdAt(client, i))) return true;
        return false;
    }

    private static void plant(List<Step> steps) {
        steps.add(new Step(800L, client -> { if (carries(client)) arenaSelect(client, C4_SLOT); }));
        steps.add(new Step(1_600L, client -> {
            if (carries(client)) com.tacz.guns.network.NetworkHandler.sendToServer(new com.tacz.guns.compat.lrtactical.ClientMessageBombPlant(0));
        }));
    }

    /** One block of the floor, with stone on all sides of it. */
    private static void lava(List<Step> steps, boolean there) {
        steps.add(new Step(300L, client -> consoleNow("setblock " + (baseX + 10) + " " + (baseY - 1) + " " + (baseZ - 12) + " minecraft:" + (there ? "lava" : "stone"))));
    }

    /** The server remembers where the carrier walked, not where the console put him. */
    private static void step(List<Step> steps) {
        steps.add(new Step(500L, client -> client.options.keyUp.setDown(true)));
        steps.add(new Step(200L, client -> client.options.keyUp.setDown(false)));
        steps.add(new Step(500L, client -> { }));
    }

    private static void intoTheLava(String who) {
        consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f 0 90", who, baseX + 10.5, baseY - 0.6, baseZ - 11.5));
        consoleNow("kill " + who);
    }

    private static void toTheBorder(String who) { consoleNow(String.format(Locale.ROOT, "tp %s %.2f %d %.2f 180 -25", who, baseX + 0.5, baseY, baseZ - 14.5)); }

    /** Walks onto the C4, if he is still alive. */
    private static void take(List<Step> steps) {
        steps.add(new Step(500L, client -> {
            Vector3d at = lies();
            if (at != null && !client.player.isSpectator()) consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f 0 0", client.player.getScoreboardName(), baseX + at.x, baseY + 0.0, baseZ + at.z));
        }));
    }

    private static void join(List<Step> steps, String role, String side) {
        mark(steps, role + "-online");
        waitMark(steps, "ends-room", 400_000L);
        sameBase(steps);
        act(steps, 1_000L, side, ROOM);
        act(steps, 4_000L, "ready", "");
        mark(steps, role + "-ready");
    }

    static List<Step> mateSteps() {
        List<Step> steps = new ArrayList<>();
        join(steps, "mateends1", "join_t");
        waitMark(steps, "ends-plant", 200_000L);
        plant(steps);
        waitMark(steps, "ends-buy", 200_000L);
        act(steps, 100L, "buy_item", DEAGLE);
        steps.add(new Step(1_500L, client -> check("ends-the-mate-has-a-deagle", has(client, DEAGLE), "")));
        mark(steps, "ends-bought");
        waitMark(steps, "ends-look", 200_000L);
        steps.add(new Step(100L, client -> check("ends-dead-after-the-end-costs-the-gun", !has(client, DEAGLE) && !client.player.isSpectator() && client.player.getHealth() == client.player.getMaxHealth(),
                "health " + client.player.getHealth())));
        mark(steps, "ends-looked");
        waitMark(steps, "ends-step", 300_000L);
        step(steps);
        waitMark(steps, "ends-into-the-lava", 30_000L);
        steps.add(new Step(0L, client -> { if (carries(client)) intoTheLava(MATE); }));
        waitMark(steps, "ends-take-it", 60_000L);
        take(steps);
        when(steps, "ends-mate-taken", client -> !BridgeBombClient.isDropped(), 15_000L, client -> { if (carries(client)) toTheBorder(MATE); });
        letGo(steps, 180.0f, -25.0f);
        when(steps, "ends-mate-is-there", client -> CsgoMatchHudState.roundNumber() > 5 && "LIVE".equals(CsgoMatchHudState.phase()) && client.player.getZ() < baseZ - 11.0
                && client.player.getX() < baseX - 7.0, 200_000L, client -> { });
        step(steps);
        when(steps, "ends-mate-carries-it", client -> carries(client), 12_000L, client -> { });
        steps.add(new Step(1_000L, client -> { }));
        mark(steps, "ends-mate-carries");
        waitMark(steps, "ends-leave", 60_000L);
        command(steps, 200L, "csgo leave");
        when(steps, "ends-mate-out", client -> !matchActive(), 20_000L, client -> { });
        steps.add(new Step(1_500L, client -> check("ends-the-leaver-has-nothing-of-the-match", !carries(client) && !has(client, DEAGLE) && !client.player.isSpectator() && IGun.getIGunOrNull(client.player.getInventory().getItem(1)) == null, "pistol '" + gunIdAt(client, 1) + "'")));
        mark(steps, "ends-mate-is-out");
        waitMark(steps, "ends-over", 120_000L);
        return steps;
    }

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        join(steps, "botends", "join_ct");
        waitMark(steps, "ends-go-offline", 500_000L);
        goOffline(steps, true, 7_000L);
        steps.add(new Step(500L, client -> check("ends-he-is-back", matchActive(), "round " + CsgoMatchHudState.roundNumber() + " " + CsgoMatchHudState.phase())));
        mark(steps, "botends-back");
        waitMark(steps, "ends-last-one", 500_000L);
        when(steps, "ends-the-last-t-left", client -> {
            var result = (com.tacz.guns.csgo.client.CsgoMatchEndScreen.Result) secret(com.tacz.guns.csgo.client.CsgoMatchEndScreen.class, null, "last");
            return result != null && result.winner() == 1;
        }, 30_000L, client -> check("ends-an-empty-side-has-lost", true, ""));
        mark(steps, "ends-enemy-won");
        waitMark(steps, "ends-over", 60_000L);
        steps.add(new Step(3_000L, client -> check("ends-the-winner-is-out-too", !matchActive(), "")));
        return steps;
    }
}
