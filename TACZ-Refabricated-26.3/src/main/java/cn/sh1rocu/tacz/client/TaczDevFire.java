package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.client.bridge.FireVisualStore;
import com.tacz.guns.csgo.client.CsgoRadar;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/** Molotov, incendiary grenade and decoy in a real match, one against one. Roles fire and botfire. */
final class TaczDevFire {
    private static final String ROOM = "fireroom";
    private static final String MOLOTOV = "lrtactical:molotov";
    private static final String INCENDIARY = "lrtactical:incendiary_grenade";
    private static final String DECOY = "lrtactical:decoy_grenade";
    private static final String SMOKE = "lrtactical:smoke_grenade";
    private static long litAt;
    private static float health;

    private TaczDevFire() {}

    private static int slotOf(Minecraft client, String id) {
        for (int i = 0; i < 9; i++) if (isThrowable(client.player.getInventory().getItem(i), id)) return i;
        return -1;
    }

    private static String slots(Minecraft client) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 9; i++) {
            ItemStack stack = client.player.getInventory().getItem(i);
            if (!stack.isEmpty()) text.append(i + 1).append('=').append(stack.getHoverName().getString()).append(' ');
        }
        return text.toString();
    }

    private static void tp(String who, double x, double y, double z, int yaw, int pitch) {
        List<Step> one = new ArrayList<>();
        console(one, 0L, String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f %d %d", who, x, y, z, yaw, pitch));
        one.getFirst().action().accept(Minecraft.getInstance());
    }

    private static void put(List<Step> steps, String who, double x, double y, double z, int yaw, int pitch) {
        steps.add(new Step(300L, client -> tp(who, baseX + x, baseY + y, baseZ + z, yaw, pitch)));
    }

    /** The first flame of the last fire. */
    private static double[] flame() {
        List<?> fires = (List<?>) secret(FireVisualStore.class, null, "FIRES");
        if (fires.isEmpty()) return null;
        Object shown = fires.getLast();
        Object fire = secret(shown.getClass(), shown, "fire");
        return new double[]{((float[]) secret(fire.getClass(), fire, "x"))[0], ((float[]) secret(fire.getClass(), fire, "y"))[0], ((float[]) secret(fire.getClass(), fire, "z"))[0]};
    }

    private static void buy(List<Step> steps, String id, int slot) {
        buyStep(steps, id);
        steps.add(new Step(0L, client -> check("fire-bought-" + id.substring(11), slotOf(client, id) == slot, "wanted key " + (slot + 1) + ": " + slots(client)),
                "bought " + id, client -> slotOf(client, id) >= 0, 6_000L, null));
    }

    private static void show(List<Step> steps, String id, String name) {
        steps.add(new Step(200L, client -> arenaSelect(client, slotOf(client, id))));
        steps.add(new Step(1_600L, client -> shot(client, name)));
    }

    /** A press of a number key as the system tells it, 10 for the 0; and what is in the hand then, empty for a gun. */
    private static void key(List<Step> steps, int number, String id) {
        steps.add(new Step(250L, client -> net.minecraft.client.KeyMapping.click(net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.getBoundKeyOf(
                number > 9 ? com.tacz.guns.csgo.client.CsgoWeaponKeys.FIRE_KEY : client.options.keyHotbarSlots[number - 1]))));
        held(steps, "key-" + number % 10, id);
    }

    /** As the system tells it, all within one tick: down, again and again, up. */
    private static void taps(List<Step> steps, int number, int times, int repeats, String id) {
        steps.add(new Step(300L, client -> {
            for (int i = 0; i < times; i++) {
                system(client, number, 1);
                for (int k = 0; k < repeats; k++) system(client, number, -1);
                system(client, number, 0);
            }
        }));
        held(steps, "key-" + number + "-" + times + "-times-" + repeats + "-repeats", id);
    }

    static void system(net.minecraft.client.Minecraft client, int number, int action) {
        system(client, net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.getBoundKeyOf(client.options.keyHotbarSlots[number - 1]).getValue(), action, 0);
    }

    static void system(net.minecraft.client.Minecraft client, int key, int action, int modifiers) {
        TaczDevInputLock.scripted = true;
        try {
            var press = net.minecraft.client.KeyboardHandler.class.getDeclaredMethod("keyPress", long.class, int.class, net.minecraft.client.input.KeyEvent.class);
            press.setAccessible(true);
            press.invoke(client.keyboardHandler, client.getWindow().handle(), action, new net.minecraft.client.input.KeyEvent(key, key, modifiers));
        } catch (ReflectiveOperationException error) {
            check("press", false, String.valueOf(error.getCause()));
        } finally {
            TaczDevInputLock.scripted = false;
        }
    }

    private static void wheel(List<Step> steps, int turned, String id) {
        steps.add(new Step(150L, client -> client.player.getInventory().setSelectedSlot(com.tacz.guns.csgo.client.CsgoWeaponKeys.wheel(-turned))));
        held(steps, "wheel", id);
    }

    private static void held(List<Step> steps, String what, String id) {
        steps.add(new Step(200L, client -> {
            ItemStack held = client.player.getMainHandItem();
            check("fire-" + what + "-brings-" + (id.isEmpty() ? "a gun" : id.substring(11)), id.isEmpty() ? com.tacz.guns.api.item.IGun.getIGunOrNull(held) != null : isThrowable(held, id),
                    held.getHoverName().getString() + " of " + slots(client));
        }));
    }

    private static void hurl(List<Step> steps, String id, long delay, float pitch) {
        steps.add(new Step(delay, client -> {
            int slot = slotOf(client, id);
            if (slot >= 0) arenaSelect(client, slot);
            client.player.setXRot(pitch);
        }));
        steps.add(new Step(1_300L, client -> { client.player.setXRot(pitch); check("fire-thrown-" + id.substring(11), throwHeld(client), slots(client)); }));
    }

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        steps.add(new Step(500L, client -> client.player.connection.sendCommand("fill " + (baseX - 8) + " " + baseY + " " + (baseZ + 1) + " " + (baseX + 8) + " " + (baseY + 3) + " " + (baseZ + 1) + " minecraft:stone_bricks")));
        waitMark(steps, "botfire-online", 400_000L);
        console(steps, 200L, "time set midnight");
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|4|0|false|true|true|selftest");
        act(steps, 1_500L, "team_t", "");
        openRules(steps);
        ruleClicks(steps, "回合时间", true, true, 5);
        steps.add(new Step(1_700L, client -> client.player.closeContainer()));
        mark(steps, "fire-room");
        waitMark(steps, "botfire-ready", 90_000L);
        steps.add(waitPhase(1, "FREEZE", 90_000L));
        steps.add(new Step(1_000L, client -> TaczClientAccessScreen.open(client)));
        steps.add(new Step(1_500L, client -> { shot(client, "shop"); TaczClientAccessScreen.close(client); }));
        buy(steps, DECOY, 8);
        buy(steps, MOLOTOV, 3);
        buy(steps, SMOKE, 5);
        key(steps, 10, MOLOTOV);
        key(steps, 9, DECOY);
        key(steps, 8, SMOKE);
        key(steps, 7, SMOKE);
        key(steps, 2, "");
        key(steps, 4, SMOKE);
        key(steps, 4, DECOY);
        key(steps, 4, MOLOTOV);
        key(steps, 4, SMOKE);
        taps(steps, 4, 2, 0, MOLOTOV);
        taps(steps, 4, 1, 6, SMOKE);
        taps(steps, 4, 3, 2, SMOKE);
        key(steps, 5, "lrtactical:c4");
        key(steps, 3, "");
        wheel(steps, 1, SMOKE);
        wheel(steps, 1, DECOY);
        wheel(steps, -1, SMOKE);
        show(steps, MOLOTOV, "hand_molotov");
        show(steps, DECOY, "hand_decoy");
        steps.add(waitPhase(1, "LIVE", 60_000L));

        put(steps, "TaczBot", 9.5, 0, -11.5, 180, 0);
        put(steps, "TaczSelfCheck", 0.5, 0, -11.5, 0, 0);
        hurl(steps, MOLOTOV, 800L, 25.0f);
        steps.add(new Step(0L, client -> {
            litAt = System.currentTimeMillis();
            double[] at = flame();
            log("lit at " + (at[0] - baseX) + " " + (at[1] - baseY) + " " + (at[2] - baseZ));
            tp("TaczBot", at[0], at[1], at[2], 180, 0);
            // His own fire hurts the thrower too.
            tp("TaczSelfCheck", at[0], at[1], at[2] - 5.0, 0, 0);
        }, "fire-burns", client -> FireVisualStore.fires() > 0, 4_000L, null));
        mark(steps, "fire-in-it");
        console(steps, 0L, "tps");
        steps.add(new Step(1_000L, client -> { check("fire-spreads", FireVisualStore.flames() >= 5, FireVisualStore.flames() + " flames after 1 s"); shot(client, "burning"); }));
        steps.add(new Step(0L, client -> { arenaSelect(client, slotOf(client, SMOKE)); tp("TaczBot", baseX + 9.5, baseY, baseZ - 11.5, 180, 0); }));
        steps.add(new Step(1_300L, client -> { client.player.setXRot(8.0f); check("fire-thrown-smoke", throwHeld(client), slots(client)); }));
        steps.add(new Step(0L, client -> {
            long took = System.currentTimeMillis() - litAt;
            check("fire-smoke-puts-it-out", took < 6_500L, took + " ms after it was lit, " + FireVisualStore.burning() + " flames");
            shot(client, "smothered");
        }, "fire-out", client -> FireVisualStore.burning() <= 5, 8_000L, null));
        steps.add(new Step(1_500L, client -> shot(client, "smoke")));
        console(steps, 0L, "tps");
        mark(steps, "fire-smothered");

        // The decoy: the other side sees an enemy where none is
        put(steps, "TaczSelfCheck", -12.5, 0, -11.5, 0, 0);
        hurl(steps, DECOY, 500L, 20.0f);
        mark(steps, "fire-decoy");
        waitMark(steps, "fire-decoy-seen", 20_000L);
        steps.add(new Step(100L, client -> {
            var state = (CsgoRadar.State) secret(CsgoRadar.class, null, "state");
            check("fire-decoy-does-not-fool-its-own-side", state != null && state.enemies().stream().noneMatch(enemy -> enemy.age() == 0), String.valueOf(state));
            shot(client, "decoy");
        }));
        waitMark(steps, "fire-bot-burned", 30_000L);
        console(steps, 300L, "kill TaczBot");

        // Round 2: until somebody dies of it
        steps.add(waitPhase(2, "FREEZE", 60_000L));
        steps.add(new Step(300L, client -> check("fire-nothing-left-of-round-1", FireVisualStore.fires() == 0, FireVisualStore.fires() + " fires")));
        buy(steps, MOLOTOV, 8);
        steps.add(waitPhase(2, "LIVE", 60_000L));
        put(steps, "TaczBot", 9.5, 0, -11.5, 180, 0);
        put(steps, "TaczSelfCheck", 0.5, 0, -11.5, 0, 0);
        hurl(steps, MOLOTOV, 800L, 25.0f);
        steps.add(new Step(0L, client -> { double[] at = flame(); tp("TaczBot", at[0], at[1], at[2], 180, 0); }, "fire-burns-again", client -> FireVisualStore.fires() > 0, 4_000L, null));
        steps.add(new Step(600L, client -> check("fire-kills", CsgoKillFeedText.last().contains("molotov"), CsgoKillFeedText.last()), "fire-killed", client -> CsgoKillFeedText.last().contains("molotov"), 8_000L, null));
        steps.add(new Step(0L, client -> shot(client, "killed")));
        steps.add(new Step(3_000L, client -> { }));
        mark(steps, "fire-end");
        command(steps, 1_000L, "csgo admin close " + ROOM);
        steps.add(new Step(2_000L, client -> check("fire-is-out-after-the-match", FireVisualStore.fires() == 0, FireVisualStore.fires() + " fires")));
        return steps;
    }

    static List<Step> guestSteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "botfire-online");
        waitMark(steps, "fire-room", 400_000L);
        act(steps, 1_000L, "join_ct", ROOM);
        act(steps, 2_000L, "ready", "");
        mark(steps, "botfire-ready");
        steps.add(waitPhase(1, "FREEZE", 90_000L));
        steps.add(new Step(1_000L, client -> { }));
        buy(steps, INCENDIARY, 8);
        show(steps, INCENDIARY, "hand_incendiary");
        waitMark(steps, "fire-in-it", 90_000L);
        steps.add(new Step(0L, client -> health = client.player.getHealth(), "burned", client -> client.player.getHealth() < 100.0f, 4_000L, null));
        steps.add(new Step(790L, client -> {
            float lost = 100.0f - client.player.getHealth();
            check("fire-hurts-8-each-fifth-of-a-second", lost >= 24.0f && lost <= 48.0f && lost % 8.0f == 0.0f, "lost " + lost + " in about 0.8 s");
            shot(client, "in_the_fire");
        }));
        waitMark(steps, "fire-decoy", 60_000L);
        steps.add(new Step(300L, client -> {
            check("fire-decoy-is-an-enemy-dot", true, String.valueOf(secret(CsgoRadar.class, null, "state")));
            shot(client, "decoy");
        }, "decoy-on-the-radar", client -> {
            var state = (CsgoRadar.State) secret(CsgoRadar.class, null, "state");
            return state != null && state.enemies().stream().anyMatch(enemy -> enemy.age() == 0);
        }, 9_000L, null));
        mark(steps, "fire-decoy-seen");
        // Their own fire hurts in full
        steps.add(new Step(500L, client -> health = client.player.getHealth()));
        hurl(steps, INCENDIARY, 200L, 88.0f);
        steps.add(new Step(400L, client -> check("fire-incendiary-is-there-at-once", FireVisualStore.flames() >= 5, FireVisualStore.flames() + " flames"), "incendiary-burns", client -> FireVisualStore.fires() > 0, 4_000L, null));
        steps.add(new Step(300L, client -> { check("fire-own-fire-hurts", client.player.getHealth() < health, health + " -> " + client.player.getHealth()); shot(client, "own_fire"); }));
        mark(steps, "fire-bot-burned");
        waitMark(steps, "fire-end", 120_000L);
        return steps;
    }

    private static final class TaczClientAccessScreen {
        static void open(Minecraft client) { com.tacz.guns.client.compat.TaczClientAccess.setScreen(client, new com.tacz.guns.csgo.client.CsgoBuyScreen()); }

        static void close(Minecraft client) { com.tacz.guns.client.compat.TaczClientAccess.setScreen(client, null); }
    }

    private static final class CsgoKillFeedText {
        /** The weapons of all lines, empty without one. */
        static String last() {
            var lines = (java.util.Collection<?>) secret(com.tacz.guns.csgo.client.CsgoKillFeed.class, null, "LINES");
            StringBuilder weapons = new StringBuilder();
            for (Object line : lines) weapons.append(secret(line.getClass(), line, "weapon")).append(' ');
            return weapons.toString();
        }
    }
}
