package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.client.input.AimKey;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/** The guns of points 67 and 68, bought in the warm-up: in the hand, through the sight, after a shot, while reloading. Roles arms and botarms. */
final class TaczDevArms {
    private static final String ROOM = "armsroom";
    private static int rounds;

    private TaczDevArms() {}

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        waitMark(steps, "botarms-online", 400_000L);
        for (String who : new String[]{"TaczSelfCheck", "TaczBot"}) {
            command(steps, 200L, "gamemode survival " + who);
            command(steps, 200L, "clear " + who);
        }
        console(steps, 200L, "time set noon");
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|8|0|false|true|true|selftest");
        act(steps, 1_500L, "team_t", "");
        openRules(steps);
        ruleClicks(steps, "热身时间", true, true, 6);
        steps.add(new Step(1_700L, client -> log("warm-up " + ruleText("热身时间"))));
        steps.add(new Step(300L, client -> client.player.closeContainer()));
        mark(steps, "arms-room");
        waitMark(steps, "botarms-ready", 90_000L);
        steps.add(new Step(0L, client -> { TaczDevMatchPages.keepsWarmup = true; arenaAction("start", ""); }));
        tryOut(steps, "ssg08", "cs2_wt:ssg08", 0, 2);
        tryOut(steps, "g3sg1", "cs2_wt:g3sg1", 0, 2);
        tryOut(steps, "sg553", "lradd:sg553", 0, 1);
        tryOut(steps, "bizon", "lradd:pp19", 0, 0);
        tryOut(steps, "cz75", "cs2_wt:cz75", 1, 0);
        page(steps);
        mark(steps, "arms-done");
        waitMark(steps, "botarms-done", 120_000L);
        command(steps, 1_000L, "csgo admin close " + ROOM);
        steps.add(new Step(2_000L, client -> { }));
        return steps;
    }

    static List<Step> guestSteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "botarms-online");
        waitMark(steps, "arms-room", 400_000L);
        act(steps, 1_000L, "join_ct", ROOM);
        act(steps, 2_000L, "ready", "");
        mark(steps, "botarms-ready");
        steps.add(new Step(0L, client -> TaczDevMatchPages.keepsWarmup = true));
        tryOut(steps, "aug", "lradd:aug", 0, 1);
        tryOut(steps, "scar20", "cs2_wt:scar_20", 0, 2);
        tryOut(steps, "m249", "tacz:m249", 0, 0);
        page(steps);
        // Whoever leaves ends the match for the other one
        waitMark(steps, "arms-done", 120_000L);
        mark(steps, "botarms-done");
        return steps;
    }

    private static void page(List<Step> steps) {
        steps.add(new Step(500L, client -> TaczClientAccess.setScreen(client, new com.tacz.guns.csgo.client.CsgoBuyScreen())));
        steps.add(new Step(1_500L, client -> shot(client, "page")));
        steps.add(new Step(300L, client -> TaczClientAccess.setScreen(client, null)));
    }

    /** @param zooms how many steps the scope has, 0 without one */
    private static void tryOut(List<Step> steps, String name, String gun, int place, int zooms) {
        steps.add(new Step(300L, client -> arenaAction("buy_item", gun), name + "-warm-up", client -> "WARMUP".equals(CsgoMatchHudState.phase()), 60_000L,
                client -> arenaAction(matchActive() ? "refresh" : "start", "")));
        steps.add(new Step(300L, client -> arenaSelect(client, place), name + "-bought", client -> gun.equals(gunIdAt(client, place)), 8_000L, null));
        steps.add(new Step(150L, client -> shot(client, name + "_draw")));
        steps.add(new Step(2_000L, client -> {
            var weapon = held(client);
            check("arms-" + name + "-is-a-cs2-gun", weapon != null && heldRounds(client) == weapon.magazine, weapon == null ? "none" : weapon.id + ", " + heldRounds(client) + " rounds of " + weapon.magazine);
            shot(client, name + "_hip");
        }));
        for (int step = 0; step < zooms; step++) {
            int now = step;
            steps.add(new Step(300L, client -> AimKey.onAimControllerPress(true)));
            steps.add(new Step(700L, client -> {
                ItemStack stack = client.player.getMainHandItem();
                float zoom = IGun.getIGunOrNull(stack).getAimingZoom(stack);
                float wanted = held(client).zooms[now];
                check("arms-" + name + "-zoom-" + (now + 1), IClientPlayerGunOperator.fromLocalPlayer(client.player).isAim() && Math.abs(zoom - wanted) < 0.01f,
                        String.format(Locale.ROOT, "%.2f times, CS2 %.2f", zoom, wanted));
                shot(client, name + "_zoom" + (now + 1));
            }));
        }
        steps.add(new Step(200L, client -> { rounds = heldRounds(client); log(name + " shoot -> " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot()); }));
        steps.add(new Step(60L, client -> shot(client, name + "_shot")));
        steps.add(new Step(740L, client -> {
            check("arms-" + name + "-shoots", heldRounds(client) == rounds - 1, rounds + " -> " + heldRounds(client));
            shot(client, name + "_after");
        }));
        steps.add(new Step(700L, client -> { if (IClientPlayerGunOperator.fromLocalPlayer(client.player).isAim()) IClientPlayerGunOperator.fromLocalPlayer(client.player).aim(false); }));
        steps.add(new Step(200L, client -> IClientPlayerGunOperator.fromLocalPlayer(client.player).reload()));
        steps.add(new Step(900L, client -> shot(client, name + "_reload")));
        steps.add(new Step(0L, client -> { }, name + "-reloaded", client -> held(client) != null && heldRounds(client) >= held(client).magazine, 7_000L, null));
    }

    private static com.tacz.guns.cs2data.Cs2WeaponDefinition held(Minecraft client) {
        IGun gun = IGun.getIGunOrNull(client.player.getMainHandItem());
        return gun == null ? null : com.tacz.guns.cs2data.Cs2Match.weapon(gun.getGunId(client.player.getMainHandItem()));
    }
}
