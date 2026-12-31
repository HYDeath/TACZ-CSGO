package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.client.bridge.SmokeVisualStore;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * What a match may do to a decorated map: nothing. Uses, hits and steps on one of everything with everything in the
 * hand, shoots and throws through invisible blocks, blows the C4 up; the plugin MapTest compares the blocks before and
 * after. Roles map and botmap.
 */
final class TaczDevMap {
    private static final String ROOM = "maproom";
    /** As the plugin lays them out: this many in a row, two blocks apart, the rows three apart. */
    private static final int ROW = 14;
    private static final int THINGS = 36;
    private static float health;
    private static int uses;
    private static final List<String> opened = new ArrayList<>();

    private TaczDevMap() {}

    private static void put(List<Step> steps, long delay, String who, double x, double y, double z, int yaw, int pitch) {
        steps.add(new Step(delay, client -> {
            List<Step> one = new ArrayList<>();
            console(one, 0L, String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f %d %d", who, baseX + x, baseY + y, baseZ + z, yaw, pitch));
            one.getFirst().action().accept(client);
        }));
    }

    private static void ground(List<Step> steps, long delay, String what) {
        steps.add(new Step(delay, client -> {
            List<Step> one = new ArrayList<>();
            console(one, 0L, String.format(Locale.ROOT, what, baseX - 16, baseY - 2, baseZ - 16, baseX + 16, baseY + 30, baseZ + 16));
            one.getFirst().action().accept(client);
        }));
    }

    /** Right hand, left hand and the use key, as the game does it and as a client without our mod would. */
    private static void use(Minecraft client, BlockPos at) {
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(at).add(0.0, 0.0, -0.45), Direction.NORTH, at, false);
        client.hitResult = hit;
        client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND, hit);
        client.player.connection.send(new ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND, hit, 0));
        client.player.connection.send(new ServerboundUseItemOnPacket(InteractionHand.OFF_HAND, hit, 0));
        client.player.connection.send(new ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(at).add(0.0, 0.45, 0.0), Direction.UP, at, false), 0));
        client.player.connection.send(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, at, Direction.NORTH));
        client.player.connection.send(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, at, Direction.NORTH));
        uses++;
    }

    private static void use(Minecraft client, Entity entity) {
        client.gameMode.interact(client.player, entity, new net.minecraft.world.phys.EntityHitResult(entity), InteractionHand.MAIN_HAND);
        client.gameMode.attack(client.player, entity);
        raw(client, entity);
        uses++;
    }

    /** One of everything that hangs or stands there. */
    private static List<Entity> hung(Minecraft client) {
        List<Entity> all = new ArrayList<>();
        for (Entity entity : client.level.entitiesForRendering()) if ((entity instanceof ItemFrame || entity instanceof ArmorStand) && entity.distanceTo(client.player) < 4.5f) all.add(entity);
        return all;
    }

    /** Without what our mod keeps back. */
    private static void raw(Minecraft client, Entity entity) {
        client.player.connection.send(new net.minecraft.network.protocol.game.ServerboundInteractPacket(entity.getId(), InteractionHand.MAIN_HAND, new Vec3(0.0, 0.2, 0.0), false));
        client.player.connection.send(new net.minecraft.network.protocol.game.ServerboundAttackPacket(entity.getId()));
    }

    private static void useAll(List<Step> steps, String who, int[] slots) {
        for (int i = 0; i < THINGS; i++) {
            int x = -14 + 2 * (i % ROW), z = 5 + 3 * (i / ROW);
            put(steps, 60L, who, x + 0.5, 0, z - 1.2, 0, 40);
            boolean first = i == 0;
            for (int slot : slots) {
                steps.add(new Step(slot == slots[0] ? first ? 900L : 260L : 70L, client -> {
                    var open = com.tacz.guns.client.compat.TaczClientAccess.screen(client);
                    if (open != null) opened.add(open.getClass().getSimpleName() + " at " + x + " " + z);
                    arenaSelect(client, slot);
                }));
                steps.add(new Step(70L, client -> {
                    use(client, new BlockPos(baseX + x, baseY, baseZ + z));
                    use(client, new BlockPos(baseX + x, baseY + 1, baseZ + z));
                    for (Entity entity : hung(client)) use(client, entity);
                    com.mojang.blaze3d.platform.InputConstants.Key key = net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.getBoundKeyOf(client.options.keyInventory);
                    net.minecraft.client.KeyMapping.click(key);
                }));
            }
        }
    }

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        waitMark(steps, "botmap-online", 400_000L);
        console(steps, 200L, "time set noon");
        // The map is published by now, so this is also what an admin does who builds on.
        steps.add(new Step(300L, client -> client.player.connection.sendCommand("csgo admin edit selftest")));
        steps.add(new Step(800L, client -> {
            List<Step> one = new ArrayList<>();
            console(one, 0L, "maptest props " + (baseX - 14) + " " + baseY + " " + (baseZ + 5));
            one.getFirst().action().accept(client);
            // Two walls that nobody sees: one across the way, one lying in the air.
            client.player.connection.sendCommand("fill " + (baseX - 4) + " " + baseY + " " + (baseZ - 6) + " " + (baseX + 4) + " " + (baseY + 3) + " " + (baseZ - 6) + " minecraft:barrier");
        }));
        steps.add(new Step(2_500L, client -> client.player.connection.sendCommand("csgo admin edit confirm")));
        act(steps, 2_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|4|0|false|true|true|selftest");
        act(steps, 1_500L, "team_t", "");
        openRules(steps);
        ruleClicks(steps, "回合时间", true, true, 6);
        ruleClicks(steps, "C4 爆炸倒计时", false, true, 3);
        steps.add(new Step(1_700L, client -> client.player.closeContainer()));
        mark(steps, "map-room");
        waitMark(steps, "botmap-ready", 90_000L);
        steps.add(waitPhase(1, "FREEZE", 90_000L));
        ground(steps, 500L, "maptest snap selftest %d %d %d %d %d %d");
        buyStep(steps, "lrtactical:smoke_grenade");
        buyStep(steps, "lrtactical:m67");
        steps.add(waitPhase(1, "LIVE", 60_000L));

        // Through the wall that nobody sees
        put(steps, 200L, "TaczSelfCheck", 0.5, 0, -11.5, 0, 0);
        put(steps, 50L, "TaczBot", 0.5, 0, -2.5, 180, 0);
        steps.add(new Step(1_600L, client -> { arenaSelect(client, 1); mapLog(client); }));
        steps.add(new Step(900L, client -> { shot(client, "barrier"); }));
        for (int i = 0; i < 3; i++) steps.add(new Step(500L, client -> { aimAtOther(client, 0.95); log("shoot -> " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot()); }));
        mark(steps, "map-shot");
        waitMark(steps, "map-hit", 20_000L);
        put(steps, 100L, "TaczBot", 12.5, 0, -14.5, 90, 0);
        // Thrown from below it flies about six blocks.
        put(steps, 100L, "TaczSelfCheck", 0.5, 0, -8.5, 0, 0);
        steps.add(new Step(300L, client -> { arenaSelect(client, throwableSlot(client, "lrtactical:smoke_grenade")); client.player.setYRot(0.0f); client.player.setXRot(4.0f); }));
        steps.add(new Step(1_300L, client -> { client.player.setYRot(0.0f); client.player.setXRot(4.0f); check("map-smoke-thrown", throwHeld(client), ""); }));
        steps.add(new Step(1_200L, client -> {
            double[] at = smokeAt();
            check("map-smoke-flies-through-invisible-blocks", at != null && at[2] - baseZ > -5.0, at == null ? "no smoke" : String.format(Locale.ROOT, "at %.1f %.1f %.1f", at[0] - baseX, at[1] - baseY, at[2] - baseZ));
            shot(client, "smoke");
        }, "smoke", client -> SmokeVisualStore.activeCount() > 0, 9_000L, null));

        // Everything with everything in the hand
        useAll(steps, "TaczSelfCheck", new int[]{1, 2, 3, 4, 6});
        steps.add(new Step(300L, client -> { log("used " + uses + " times"); check("map-nothing-opens", opened.isEmpty(), String.valueOf(opened)); shot(client, "used"); }));
        ground(steps, 600L, "maptest diff selftest %d %d %d %d %d %d");
        // Plates and wires, a gun thrown on them, water and sand beside them
        for (int k = 0; k < 2; k++) for (int x = 0; x <= 6; x++) put(steps, 200L, "TaczSelfCheck", -14 + x + 0.5, x % 2 == 0 ? 0.1 : 0.0, 14.5, 0, 0);
        put(steps, 200L, "TaczSelfCheck", -13.5, 0, 12.5, 0, 60);
        steps.add(new Step(400L, client -> arenaSelect(client, 1)));
        steps.add(new Step(300L, client -> net.minecraft.client.KeyMapping.click(net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.getBoundKeyOf(client.options.keyDrop))));
        steps.add(new Step(1_500L, client -> shot(client, "plates")));
        // Everything that lives there has its turn now.
        ground(steps, 100L, "maptest touch %d %d %d %d %d %d");
        ground(steps, 2_500L, "maptest diff selftest %d %d %d %d %d %d");
        put(steps, 300L, "TaczSelfCheck", -14.5, 0, 8.5, 180, 0);
        steps.add(new Step(400L, client -> arenaSelect(client, throwableSlot(client, "lrtactical:m67"))));
        steps.add(new Step(1_300L, client -> { client.player.setXRot(80.0f); log("he " + throwHeld(client)); }));
        put(steps, 300L, "TaczSelfCheck", 13.5, 0, 0.5, 0, 0);
        steps.add(new Step(3_000L, client -> arenaSelect(client, 6)));
        steps.add(new Step(1_500L, client -> com.tacz.guns.network.NetworkHandler.sendToServer(new com.tacz.guns.compat.lrtactical.ClientMessageBombPlant(0))));
        steps.add(new Step(0L, client -> check("map-c4-planted", true, ""), "planted", client -> com.tacz.guns.csgo.client.CsgoMatchHudState.bombPlanted(), 12_000L, null));
        put(steps, 200L, "TaczSelfCheck", -14.5, 0, -14.5, 0, 0);
        mark(steps, "map-planted");
        steps.add(waitPhase(2, "FREEZE", 90_000L));
        ground(steps, 500L, "maptest diff selftest %d %d %d %d %d %d");
        steps.add(new Step(1_500L, client -> shot(client, "after_c4")));
        mark(steps, "map-end");
        command(steps, 1_500L, "csgo admin close " + ROOM);
        steps.add(new Step(2_500L, client -> { }));
        ground(steps, 100L, "maptest diff selftest %d %d %d %d %d %d");
        steps.add(new Step(2_500L, client -> { }));
        return steps;
    }

    static List<Step> guestSteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "botmap-online");
        waitMark(steps, "map-room", 400_000L);
        act(steps, 1_000L, "join_ct", ROOM);
        act(steps, 2_000L, "ready", "");
        mark(steps, "botmap-ready");
        steps.add(waitPhase(1, "LIVE", 120_000L));
        steps.add(new Step(0L, client -> health = client.player.getHealth()));
        waitMark(steps, "map-shot", 60_000L);
        // A busy machine needs a while until the hit is known.
        steps.add(new Step(0L, client -> check("map-shot-through-invisible-blocks", true, health + " -> " + client.player.getHealth()), "shot-through-invisible-blocks",
                client -> client.player.getHealth() < health || client.player.isDeadOrDying(), 12_000L, null));
        mark(steps, "map-hit");
        waitMark(steps, "map-end", 240_000L);
        return steps;
    }

    private static void mapLog(Minecraft client) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 9; i++) if (!client.player.getInventory().getItem(i).isEmpty()) text.append(i + 1).append('=').append(client.player.getInventory().getItem(i).getHoverName().getString()).append(' ');
        log("hotbar " + text);
    }

    /** The middle of the last smoke. */
    private static double[] smokeAt() {
        java.util.Map<?, ?> all = (java.util.Map<?, ?>) secret(SmokeVisualStore.class, null, "ACTIVE");
        if (all.isEmpty()) return null;
        Object shown = all.values().iterator().next();
        Object cloud = secret(shown.getClass(), shown, "cloud");
        return new double[]{((Number) secret(cloud.getClass(), cloud, "x")).doubleValue(), ((Number) secret(cloud.getClass(), cloud, "y")).doubleValue(), ((Number) secret(cloud.getClass(), cloud, "z")).doubleValue()};
    }
}
