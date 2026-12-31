package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/** The Zeus in a real match, one against one: buying, keys, reach, recharging, kill, money, death and the change of sides. Roles zeus and botzeus. */
final class TaczDevZeus {
    private static final String ROOM = "zeusroom";
    private static final String ZEUS = "x27:zeusx27";
    private static long firedAt;
    private static int money;

    private TaczDevZeus() {}

    private static int slotOf(Minecraft client) {
        for (int i = 0; i < 9; i++) if (gunIdAt(client, i).equals(ZEUS)) return i;
        return -1;
    }

    private static void put(List<Step> steps, String who, double x, double y, double z, int yaw, int pitch) {
        steps.add(new Step(300L, client -> {
            List<Step> one = new ArrayList<>();
            console(one, 0L, String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f %d %d", who, baseX + x, baseY + y, baseZ + z, yaw, pitch));
            one.getFirst().action().accept(client);
        }));
    }

    private static void key(List<Step> steps, int number, boolean zeus) {
        steps.add(new Step(250L, client -> KeyMapping.click(net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.getBoundKeyOf(client.options.keyHotbarSlots[number - 1]))));
        steps.add(new Step(200L, client -> check("zeus-key-" + number + (zeus ? "-brings-the-zeus" : "-brings-something-else"), client.player.getInventory().getSelectedSlot() == slotOf(client) == zeus,
                client.player.getMainHandItem().getHoverName().getString())));
    }

    private static void fire(List<Step> steps, String name, boolean aims) {
        steps.add(new Step(300L, client -> arenaSelect(client, slotOf(client))));
        steps.add(new Step(1_600L, client -> {
            money = CsgoBuyClientState.balance();
            if (aims) aimAtOther(client, 1.0);
            check("zeus-" + name + "-is-loaded", heldRounds(client) == 1, "rounds " + heldRounds(client));
            log("shoot -> " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot());
            firedAt = System.currentTimeMillis();
        }));
    }

    private static void recharged(List<Step> steps, String name) {
        steps.add(new Step(700L, client -> { check("zeus-" + name + "-is-empty-and-still-there", slotOf(client) >= 0 && heldRounds(client) == 0, "rounds " + heldRounds(client) + ", slot " + slotOf(client)); shot(client, name); }));
        steps.add(new Step(400L, client -> log("shoot while empty -> " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot())));
        steps.add(new Step(14_000L, client -> shot(client, name + "_halfway")));
        steps.add(new Step(0L, client -> {
            long took = System.currentTimeMillis() - firedAt;
            check("zeus-" + name + "-recharges-in-30-s", Math.abs(took - 30_000L) < 1_200L, took + " ms");
            shot(client, name + "_ready");
        }, name + "-ready", client -> heldRounds(client) == 1, 25_000L, null));
        // The gun has a display of its own: a picture of the tick in which the round comes still shows the old one.
        steps.add(new Step(1_000L, client -> shot(client, name + "_ready_later")));
    }

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        waitMark(steps, "botzeus-online", 400_000L);
        console(steps, 200L, "time set noon");
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|4|0|false|true|true|selftest");
        act(steps, 1_500L, "team_t", "");
        openRules(steps);
        ruleClicks(steps, "回合时间", true, true, 6);
        steps.add(new Step(1_700L, client -> client.player.closeContainer()));
        mark(steps, "zeus-room");
        waitMark(steps, "botzeus-ready", 90_000L);

        // Round 1: bought, too far away, beside, then within reach
        steps.add(waitPhase(1, "FREEZE", 90_000L));
        steps.add(new Step(1_000L, client -> money = CsgoBuyClientState.balance()));
        buyStep(steps, ZEUS);
        steps.add(new Step(400L, client -> check("zeus-costs-200", money - CsgoBuyClientState.balance() == 200, money + " -> " + CsgoBuyClientState.balance()), "bought", client -> slotOf(client) >= 0, 6_000L, null));
        buyStep(steps, ZEUS);
        steps.add(new Step(900L, client -> check("zeus-only-one-at-a-time", money - CsgoBuyClientState.balance() == 200, money + " -> " + CsgoBuyClientState.balance())));
        key(steps, 2, false);
        key(steps, 3, false);
        key(steps, 3, true);
        steps.add(new Step(900L, client -> shot(client, "in_hand")));
        key(steps, 3, false);
        key(steps, 3, true);
        key(steps, 2, false);
        steps.add(waitPhase(1, "LIVE", 60_000L));
        put(steps, "TaczSelfCheck", 0.5, 0, -11.5, 0, 0);
        put(steps, "TaczBot", 0.5, 0, -7.0, 180, 0);
        fire(steps, "too-far", true);
        mark(steps, "zeus-far");
        recharged(steps, "too-far");
        put(steps, "TaczBot", 0.5, 0, -9.0, 180, 0);
        steps.add(new Step(300L, client -> { client.player.setYRot(120.0f); client.player.setXRot(0.0f); }));
        fire(steps, "missed", false);
        mark(steps, "zeus-missed");
        recharged(steps, "missed");
        put(steps, "TaczBot", 0.5, 0, -8.9, 180, 0);
        fire(steps, "hit", true);
        steps.add(new Step(200L, client -> {
            check("zeus-kill-feed", feed().contains("zeus"), feed());
            shot(client, "killed");
        }, "killed", client -> feed().contains("zeus"), 5_000L, null));
        steps.add(new Step(700L, client -> log("money " + money + " -> " + CsgoBuyClientState.balance())));

        // Round 2: who lives keeps it, and it is loaded
        steps.add(waitPhase(2, "FREEZE", 60_000L));
        steps.add(new Step(1_000L, client -> check("zeus-stays-with-who-lives", slotOf(client) >= 0, "slot " + slotOf(client) + ", money " + CsgoBuyClientState.balance())));
        steps.add(new Step(300L, client -> arenaSelect(client, slotOf(client))));
        steps.add(new Step(900L, client -> { log("rounds in the new round: " + heldRounds(client)); shot(client, "round_2"); }));
        steps.add(waitPhase(2, "LIVE", 60_000L));
        console(steps, 1_500L, "kill TaczSelfCheck");

        // Round 3: who died does not
        steps.add(waitPhase(3, "FREEZE", 60_000L));
        steps.add(new Step(1_000L, client -> check("zeus-is-lost-with-death", slotOf(client) < 0, "slot " + slotOf(client))));
        buyStep(steps, ZEUS);
        steps.add(new Step(400L, client -> check("zeus-bought-again", true, ""), "bought-again", client -> slotOf(client) >= 0, 6_000L, null));
        steps.add(waitPhase(3, "LIVE", 60_000L));
        console(steps, 1_500L, "kill TaczBot");

        // Round 4: the other side, everybody starts with a pistol
        steps.add(waitPhase(4, "FREEZE", 90_000L));
        steps.add(new Step(1_000L, client -> { check("zeus-is-gone-after-the-change-of-sides", slotOf(client) < 0, "slot " + slotOf(client) + ", " + CsgoMatchHudState.tScore() + ":" + CsgoMatchHudState.ctScore()); shot(client, "other_side"); }));
        mark(steps, "zeus-end");
        command(steps, 1_000L, "csgo admin close " + ROOM);
        steps.add(new Step(2_000L, client -> { }));
        return steps;
    }

    static List<Step> guestSteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "botzeus-online");
        waitMark(steps, "zeus-room", 400_000L);
        act(steps, 1_000L, "join_ct", ROOM);
        act(steps, 2_000L, "ready", "");
        mark(steps, "botzeus-ready");
        waitMark(steps, "zeus-far", 150_000L);
        steps.add(new Step(600L, client -> { check("zeus-4-blocks-are-too-far", client.player.getHealth() == 100.0f, "health " + client.player.getHealth()); shot(client, "seen_from_the_front"); }));
        waitMark(steps, "zeus-missed", 90_000L);
        steps.add(new Step(600L, client -> check("zeus-beside-is-beside", client.player.getHealth() == 100.0f, "health " + client.player.getHealth())));
        waitMark(steps, "zeus-end", 240_000L);
        return steps;
    }

    private static String feed() {
        var lines = (java.util.Collection<?>) secret(com.tacz.guns.csgo.client.CsgoKillFeed.class, null, "LINES");
        StringBuilder weapons = new StringBuilder();
        for (Object line : lines) weapons.append(secret(line.getClass(), line, "weapon")).append(' ');
        return weapons.toString();
    }
}
