package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.mojang.blaze3d.platform.InputConstants;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.util.ProxyGunRebuilder;
import com.tacz.guns.compat.lrtactical.ThrowableCompatItem;
import com.tacz.guns.csgo.client.CsgoUseKey;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/** Two clients drop, swap and leave guns behind: -PtaczArenaRole=drops and botdrops. */
final class TaczDevDrops {
    private static final String MATES = "mates";
    private static final String DEATH = "death";
    private static final String AK = "cs2_wt:ak47";
    private static final String AWP = "cs2_wt:awp";

    private static Vec3 from = Vec3.ZERO;
    private static ItemEntity thrown;
    private static double highest;
    private static int flight;
    private static double standing;
    private static int ammo;
    private static int reserve;
    private static long nanos;
    private static int frames;
    private static boolean drawnByTheGame;

    private TaczDevDrops() {}

    private static void key(String name) {
        KeyMapping.click(InputConstants.getKey("key.keyboard." + name));
    }

    /** The same key again, as the system tells one that stays down. */
    private static void again(String name) {
        var event = new net.minecraft.client.input.KeyEvent(0, 0, 0);
        com.tacz.guns.csgo.client.MatchKeys.event(2, event);
        key(name);
        com.tacz.guns.csgo.client.MatchKeys.event(1, event);
    }

    private static String idOf(ItemStack proxy) {
        ItemStack stack = ProxyGunRebuilder.tryRebuild(proxy);
        return stack.getItem() instanceof IGun gun ? gun.getGunId(stack).toString()
                : stack.getItem() instanceof ThrowableCompatItem item ? String.valueOf(item.getThrowableId(stack)) : stack.getItem().toString();
    }

    private static List<ItemEntity> lying(Minecraft client) {
        return client.level.getEntitiesOfClass(ItemEntity.class, client.player.getBoundingBox().inflate(48.0));
    }

    private static List<String> names(Minecraft client) {
        return lying(client).stream().filter(item -> !idOf(item.getItem()).startsWith("minecraft:") || item.getItem().is(net.minecraft.world.item.Items.SHEARS)).map(item -> idOf(item.getItem()) + "x" + item.getItem().getCount()).sorted().toList();
    }

    private static ItemEntity nearest(Minecraft client, String id) {
        ItemEntity best = null;
        for (ItemEntity item : lying(client)) {
            if (idOf(item.getItem()).contains(id) && (best == null || item.distanceTo(client.player) < best.distanceTo(client.player))) best = item;
        }
        return best;
    }

    private static void look(Minecraft client, Vec3 at) {
        Vec3 way = at.subtract(client.player.getEyePosition());
        client.player.setYRot((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
        client.player.setXRot((float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance())));
    }

    private static int slot(Minecraft client) { return client.player.getInventory().getSelectedSlot(); }

    private static int rounds(Minecraft client, int slot) {
        ItemStack stack = client.player.getInventory().getItem(slot);
        return IGun.getIGunOrNull(stack) instanceof IGun gun ? gun.getCurrentAmmoCount(stack) : -1;
    }

    private static int reserveRounds(Minecraft client) {
        int sum = 0;
        for (int i = 9; i < 36; i++) {
            ItemStack stack = client.player.getInventory().getItem(i);
            if (!stack.isEmpty() && stack.getItem().toString().contains("ammo")) sum += stack.getCount();
        }
        return sum;
    }

    private static void walkTo(List<Step> steps, String name, String id, double within) {
        steps.add(new Step(300L, client -> { client.options.keyUp.setDown(false); client.options.keyShift.setDown(false); }, "at-" + name, client -> {
            ItemEntity item = nearest(client, id);
            if (item == null) return false;
            look(client, item.position());
            double far = item.position().subtract(client.player.position()).horizontalDistance();
            client.options.keyUp.setDown(far > within);
            client.options.keyShift.setDown(far < within + 1.5); // not past it
            return far <= within;
        }, 15_000L, null));
    }

    private static void walkTo(List<Step> steps, String name, double x, double z) {
        steps.add(new Step(300L, client -> client.options.keyUp.setDown(false), "at-" + name, client -> {
            Vec3 at = new Vec3(baseX + x, client.player.getEyeY(), baseZ + z);
            look(client, at);
            boolean there = at.subtract(client.player.position()).horizontalDistance() < 0.35;
            client.options.keyUp.setDown(!there);
            return there;
        }, 15_000L, null));
    }

    /** Q with what is in the hand, and what became of it. */
    private static void drop(List<Step> steps, String name, float yaw, Consumer<Minecraft> before, long run, Consumer<Minecraft> landed) {
        steps.add(new Step(1_200L, client -> {
            client.player.setYRot(yaw);
            client.player.setXRot(0.0f);
            before.accept(client);
        }));
        steps.add(new Step(run, client -> {
            from = client.player.position();
            thrown = null;
            highest = -100.0;
            flight = 0;
            log(String.format(Locale.ROOT, "%s: from %.2f %.2f, moving %.3f", name, from.x - baseX, from.z - baseZ, from.subtract(new Vec3(client.player.xo, client.player.yo, client.player.zo)).length()));
            key("q");
        }));
        steps.add(new Step(0L, client -> {
            client.options.keyUp.setDown(false);
            client.options.keySprint.setDown(false);
            client.options.keyJump.setDown(false);
            log(String.format(Locale.ROOT, "%s: landed after %.2f blocks and %d ticks, %.2f high", name, distance(), flight, highest - from.y));
            landed.accept(client);
        }, name + "-landed", client -> {
            if (thrown == null) {
                for (ItemEntity item : lying(client)) if (item.tickCount < 5 && item.distanceTo(client.player) < 4.0f) thrown = item;
                return false;
            }
            flight++;
            highest = Math.max(highest, thrown.getY());
            // Not on over the guns that lie there already
            if (flight == 3) client.options.keyUp.setDown(false);
            if (flight == 4 || flight == 9) shot(client, name + "_air" + flight);
            return thrown.onGround();
        }, 5_000L, null));
    }

    private static double distance() { return thrown.position().subtract(from).horizontalDistance(); }

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        for (String room : new String[]{MATES, DEATH}) command(steps, 100L, "csgo admin close " + room);
        command(steps, 300L, "csgo leave");
        List<Step> map = new ArrayList<>();
        mapSteps(map);
        // Stairs, slabs and a wall on the ground beside the spawn
        map.add(1, new Step(500L, client -> {
            for (int i = 0; i < 4; i++) {
                int x = baseX + 5 + i;
                if (i > 0) client.player.connection.sendCommand("fill " + x + " " + baseY + " " + (baseZ - 12) + " " + x + " " + (baseY + i - 1) + " " + (baseZ - 8) + " minecraft:stone");
                client.player.connection.sendCommand("fill " + x + " " + (baseY + i) + " " + (baseZ - 12) + " " + x + " " + (baseY + i) + " " + (baseZ - 8) + " minecraft:stone_stairs[facing=east]");
            }
            client.player.connection.sendCommand("fill " + (baseX - 8) + " " + baseY + " " + (baseZ - 12) + " " + (baseX - 6) + " " + baseY + " " + (baseZ - 8) + " minecraft:stone_slab");
            client.player.connection.sendCommand("fill " + (baseX - 9) + " " + baseY + " " + (baseZ - 12) + " " + (baseX - 9) + " " + (baseY + 2) + " " + (baseZ - 8) + " minecraft:stone_bricks");
        }));
        steps.addAll(map);
        command(steps, 500L, "gamemode survival");
        command(steps, 100L, "time set day");
        // The key of the test does what it does outside of a match
        steps.add(new Step(500L, client -> arenaSelect(client, 0)));
        command(steps, 100L, "give @s minecraft:stick 1");
        steps.add(new Step(700L, client -> { check("drops-stick-in-hand", client.player.getMainHandItem().is(net.minecraft.world.item.Items.STICK) && !matchActive(), String.valueOf(client.player.getMainHandItem())); key("f"); }));
        steps.add(new Step(700L, client -> check("drops-f-swaps-outside-of-a-match", client.player.getOffhandItem().is(net.minecraft.world.item.Items.STICK) && client.player.getMainHandItem().isEmpty(),
                "hand " + client.player.getMainHandItem() + ", off hand " + client.player.getOffhandItem())));
        command(steps, 100L, "clear @s minecraft:stick");
        act(steps, 3_000L, "create_room", MATES + "|" + MATES + "|TEAM_DEATHMATCH|2|10|50|0|false|false|true|selftest");
        act(steps, 1_500L, "team_t", "");
        mark(steps, "drops-room1");
        waitMark(steps, "drops-ready1", 240_000L);
        hostStart(steps, "mates-run");
        steps.add(new Step(300L, client -> { }, "mates-live", tdmGate("LIVE"), 60_000L, client -> arenaAction("refresh", "")));

        // 45: standing, running, jumping; 44: the pistol comes up
        buyStep(steps, AK);
        drop(steps, "stand", 0.0f, client -> arenaSelect(client, 0), 1_200L, client -> standing = distance());
        steps.add(new Step(300L, client -> {
            check("drops-the-pistol-comes-up", slot(client) == 1 && rounds(client, 1) > 0, "slot " + (slot(client) + 1) + ", " + gunIdAt(client, 1) + " " + gunIdAt(client, 2));
            check("drops-level-throw", standing > 7.5 && standing < 10.5, standing + " blocks");
        }));
        // The key stays down: one gun goes, not the pistol after it
        buyStep(steps, AK);
        steps.add(new Step(600L, client -> client.player.setYRot(180.0f))); // out of the way of the runner
        steps.add(new Step(300L, client -> { arenaSelect(client, 0); key("q"); }));
        for (int i = 0; i < 12; i++) steps.add(new Step(i == 0 ? 0L : 60L, client -> { client.options.keyDrop.setDown(true); if (client.player.getInventory().getItem(0).isEmpty()) again("q"); }));
        steps.add(new Step(500L, client -> {
            client.options.keyDrop.setDown(false);
            check("drops-a-held-key-drops-one", client.player.getInventory().getItem(0).isEmpty() && rounds(client, 1) > 0 && slot(client) == 1,
                    "slot " + (slot(client) + 1) + ", pistol with " + rounds(client, 1));
        }));
        // A key right after the drop is not undone by the server
        buyStep(steps, AK);
        steps.add(new Step(600L, client -> client.player.setYRot(180.0f))); // out of the way of the runner
        steps.add(new Step(300L, client -> { arenaSelect(client, 0); key("q"); }));
        steps.add(new Step(60L, client -> { log("after the drop slot " + (slot(client) + 1)); arenaSelect(client, 2); }));
        steps.add(new Step(1_000L, client -> check("drops-a-key-right-after-counts", slot(client) == 2, "slot " + (slot(client) + 1))));
        for (String how : new String[]{"run", "jump"}) {
            buyStep(steps, AK);
            walkTo(steps, "start-" + how, 0.5, -13.0);
            drop(steps, how, 0.0f, client -> {
                arenaSelect(client, 0);
                client.options.keyUp.setDown(true);
                client.options.keySprint.setDown(true);
            }, 900L, client -> check("drops-further-from-a-" + how, distance() > standing + (how.equals("run") ? 2.5 : 3.5), distance() + " blocks, standing " + standing));
            if (how.equals("jump")) {
                // Run up, jump, and let go on the way up
                Step quit = steps.get(steps.size() - 2);
                steps.set(steps.size() - 2, new Step(700L, client -> client.options.keyJump.setDown(true)));
                steps.add(steps.size() - 1, new Step(120L, quit.action()));
            }
        }

        // 43: with a free slot the key takes it
        walkTo(steps, "gun", AK, 2.15);
        steps.add(new Step(400L, client -> {
            check("drops-line-take", CsgoUseKey.shown().startsWith("[E] 拾取 AK"), "'" + CsgoUseKey.shown() + "'");
            check("drops-not-taken-from-there", client.player.getInventory().getItem(0).isEmpty(), "slot 1 " + gunIdAt(client, 0));
            shot(client, "line_take");
            key("e");
        }));
        steps.add(new Step(0L, client -> check("drops-taken-with-e", gunIdAt(client, 0).equals(AK) && slot(client) == 0,
                gunIdAt(client, 0) + " slot " + (slot(client) + 1)), "taken", client -> !client.player.getInventory().getItem(0).isEmpty(), 3_000L, null));
        steps.add(new Step(300L, client -> check("drops-e-opens-no-inventory", com.tacz.guns.client.compat.TaczClientAccess.screen(client) == null, "no screen")));

        // 48: with nothing in the sight, or a gun beside it, the key does nothing; 49: neither does F
        nothingHappens(steps, "sky", client -> client.player.setXRot(-60.0f), "e");
        nothingHappens(steps, "swap-hands", client -> { }, "f");
        String[] own = {""};
        steps.add(new Step(100L, client -> {
            own[0] = instance(client);
            client.player.connection.send(new net.minecraft.network.protocol.game.ServerboundPlayerActionPacket(
                net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND,
                net.minecraft.core.BlockPos.ZERO, net.minecraft.core.Direction.DOWN));
        }));
        steps.add(new Step(600L, client -> check("drops-the-server-keeps-the-gun-in-the-hand", gunIdAt(client, 0).equals(AK)
                && instance(client).equals(own[0]) && client.player.getOffhandItem().isEmpty(), gunIdAt(client, 0) + ", off hand " + client.player.getOffhandItem())));

        // The same gun again: another one that lies there
        String[] first = {""};
        walkTo(steps, "same", AK, 1.2);
        steps.add(new Step(400L, client -> {
            first[0] = instance(client);
            arenaSelect(client, 0);
        }));
        steps.add(new Step(1_500L, client -> { log("line " + CsgoUseKey.shown()); key("e"); }));
        steps.add(new Step(0L, client -> {
            long left = com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator.fromLocalPlayer(client.player).getDataHolder().clientDeployEndTimestamp - System.currentTimeMillis();
            check("drops-the-same-gun-is-drawn-again", gunIdAt(client, 0).equals(AK) && left > 200L, left + " ms left, " + first[0] + " -> " + instance(client));
        }, "same-gun", client -> !instance(client).equals(first[0]) && !client.player.getInventory().getItem(0).isEmpty(), 3_000L, null));

        // A gun thrown to a mate, who throws theirs back
        walkTo(steps, "meeting", -3.5, -8.0);
        mark(steps, "drops-meet");
        waitMark(steps, "drops-mate-there", 30_000L);
        steps.add(new Step(300L, client -> { aimAtOther(client, 1.0); client.player.setXRot(20.0f); }));
        steps.add(new Step(300L, client -> { log("throw " + gunIdAt(client, 0) + " to the mate"); tell("drops-thrown-gun", instance(client)); key("q"); }));
        waitMark(steps, "drops-mate-has-it", 15_000L);
        // Both have a gun now and one lies there
        buyStep(steps, AK);
        // A used gun: its numbers are its own
        steps.add(new Step(800L, client -> { arenaSelect(client, 0); client.player.setYRot(180.0f); client.player.setXRot(-60.0f); }));
        steps.add(new Step(1_500L, client -> { ammo = rounds(client, 0); reserve = reserveRounds(client); log("unused: " + ammo + "+" + reserve); }));
        shoot(steps, 7);
        steps.add(new Step(700L, client -> com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator.fromLocalPlayer(client.player).reload()));
        steps.add(new Step(700L, client -> { }, "reloaded", client -> reserveRounds(client) < reserve, 8_000L, null));
        shoot(steps, 4);
        steps.add(new Step(1_200L, client -> {
            String unused = ammo + "+" + reserve;
            check("drops-the-gun-is-used", rounds(client, 0) < ammo && reserveRounds(client) < reserve, rounds(client, 0) + "+" + reserveRounds(client) + ", unused " + unused);
            ammo = rounds(client, 0);
            reserve = reserveRounds(client);
            own[0] = instance(client);
        }));
        mark(steps, "drops-throw-awp");
        waitMark(steps, "drops-awp-thrown", 15_000L);
        walkTo(steps, "awp", AWP, 1.2);
        steps.add(new Step(500L, client -> {
            check("drops-line-swap", CsgoUseKey.shown().startsWith("[E] 换成 AWP"), "'" + CsgoUseKey.shown() + "'");
            check("drops-a-full-slot-takes-nothing", gunIdAt(client, 0).equals(AK), gunIdAt(client, 0));
            shot(client, "line_swap");
        }));
        for (int[] size : new int[][]{{854, 480}, {1920, 1080}}) {
            steps.add(new Step(300L, client -> client.getWindow().setWindowed(size[0], size[1])));
            steps.add(new Step(1_500L, client -> { log("window " + client.getWindow().getWidth() + "x" + client.getWindow().getHeight()); shot(client, "line_swap_" + client.getWindow().getWidth()); }));
        }
        // Turned away from it until no other gun is in the sight either
        steps.add(new Step(200L, client -> { }, "nothing-in-the-sight", client -> {
            if (CsgoUseKey.shown().isEmpty()) return true;
            if (client.player.tickCount % 3 == 0) client.player.setYRot(client.player.getYRot() + 10.0f);
            return false;
        }, 10_000L, null));
        steps.add(new Step(0L, client -> check("drops-the-gun-is-in-reach", nearest(client, AWP).distanceTo(client.player) < 2.2f, String.valueOf(nearest(client, AWP).distanceTo(client.player)))));
        nothingHappens(steps, "beside-a-gun", client -> { }, "e");
        // Another key for the inventory: the line shows it and it does the same
        steps.add(new Step(300L, client -> { useKey(client, "i"); look(client, nearest(client, AWP).position()); }));
        steps.add(new Step(400L, client -> { check("drops-line-other-key", CsgoUseKey.shown().startsWith("[I] 换成 AWP"), "'" + CsgoUseKey.shown() + "'"); key("e"); }));
        String[] awp = {""};
        int[] swaps = {0};
        steps.add(new Step(400L, client -> {
            check("drops-the-old-key-is-free", instance(client).equals(own[0]), gunIdAt(client, 0));
            place = nearest(client, AWP).position();
            awp[0] = instance(nearest(client, AWP).getItem());
            key("i");
        }));
        // The key stays down for longer than a dropped gun cannot be taken: one swap, not back again
        String[] last = {""};
        for (int i = 0; i < 45; i++) steps.add(new Step(i == 0 ? 0L : 60L, client -> {
            if (last[0].isEmpty()) last[0] = own[0];
            client.options.keyInventory.setDown(true);
            again("i");
            if (!instance(client).isEmpty() && !instance(client).equals(last[0])) { swaps[0]++; last[0] = instance(client); }
        }));
        steps.add(new Step(400L, client -> {
            client.options.keyInventory.setDown(false);
            check("drops-swapped", instance(client).equals(awp[0]) && slot(client) == 0 && rounds(client, 0) > 0, gunIdAt(client, 0) + " with " + rounds(client, 0));
            check("drops-a-held-key-swaps-once", swaps[0] == 1 && CsgoUseKey.shown().startsWith("[I] 换成 AK"), swaps[0] + " swaps, line '" + CsgoUseKey.shown() + "'");
            ItemEntity left = lyingGun(client, own[0]);
            check("drops-own-gun-in-its-place", left != null && left.position().distanceTo(place) < 0.6, left + ", the other lay at " + place);
            shot(client, "swapped");
        }));
        steps.add(new Step(600L, client -> { useKey(client, "e"); log("line " + CsgoUseKey.shown()); key("e"); }));
        steps.add(new Step(400L, client -> {
            int left = reserveRounds(client);
            check("drops-ammo-goes-with-both", instance(client).equals(own[0]) && rounds(client, 0) == ammo && left == reserve,
                    rounds(client, 0) + "+" + left + ", before " + ammo + "+" + reserve);
        }, "swapped-back", client -> gunIdAt(client, 0).equals(AK), 3_000L, null));

        // Two at one gun
        mark(steps, "drops-both");
        waitMark(steps, "drops-both-there", 20_000L);
        for (int i = 0; i < RACES; i++) race(steps, true, i);
        // The request of the mate alone is a good one too
        steps.add(new Step(1_600L, client -> tell("drops-alone", String.valueOf(atThePlace(client).getId()))));
        steps.add(new Step(0L, client -> log("the mate alone: " + told("drops-alone-done")), "drops-alone-done", client -> !told("drops-alone-done").isEmpty(), 20_000L, null));
        mark(steps, "drops-both-done");
        waitMark(steps, "drops-both-seen", 20_000L);

        // The last grenade
        steps.add(new Step(300L, client -> arenaAction("buy_item", "lrtactical:m67")));
        steps.add(new Step(900L, client -> { arenaSelect(client, throwableSlot(client, "lrtactical:m67")); client.player.setYRot(180.0f); client.player.setXRot(10.0f); }));
        steps.add(new Step(900L, client -> { check("drops-grenade-in-hand", slot(client) == 3, "slot " + (slot(client) + 1)); key("q"); }));
        steps.add(new Step(900L, client -> {
            check("drops-primary-after-a-dropped-grenade", slot(client) == 0, "slot " + (slot(client) + 1));
            shot(client, "grenade_dropped");
        }));
        walkTo(steps, "grenade", "m67", 2.6);
        steps.add(new Step(400L, client -> { log("line " + CsgoUseKey.shown()); shot(client, "grenade_lies"); }));
        steps.add(new Step(300L, client -> { client.options.keyUp.setDown(false); arenaSelect(client, 3); }, "grenade-back", client -> {
            ItemEntity item = nearest(client, "m67");
            if (item != null) look(client, item.position());
            client.options.keyUp.setDown(true);
            return isThrowable(client.player.getInventory().getItem(3), "lrtactical:m67");
        }, 5_000L, null));
        steps.add(new Step(1_500L, client -> { client.player.setYRot(0.0f); client.player.setXRot(-20.0f); check("drops-throws", throwHeld(client), "thrown"); }));
        steps.add(new Step(1_500L, client -> check("drops-primary-after-the-last-throw", slot(client) == 0, "slot " + (slot(client) + 1))));
        steps.add(new Step(300L, client -> arenaAction("buy_item", "lrtactical:flash_grenade")));
        steps.add(new Step(400L, client -> arenaAction("buy_item", "lrtactical:flash_grenade")));
        steps.add(new Step(900L, client -> { arenaSelect(client, throwableSlot(client, "lrtactical:flash_grenade")); client.player.setYRot(180.0f); client.player.setXRot(10.0f); }));
        steps.add(new Step(900L, client -> key("q")));
        steps.add(new Step(900L, client -> check("drops-second-flash-stays-in-the-hand", slot(client) == 4 && client.player.getMainHandItem().getCount() == 1,
                "slot " + (slot(client) + 1) + " " + client.player.getMainHandItem())));

        // 42: on stairs, slabs and at a wall
        walkTo(steps, "stairs", 1.5, -10.0);
        for (int i = 0; i < 6; i++) pile(steps, i, -90.0f + (i - 2.5f) * 7.0f, 20.0f + 8.0f * (i % 3));
        steps.add(new Step(1_800L, client -> { arenaSelect(client, 2); look(client, new Vec3(baseX + 6.5, baseY + 1.0, baseZ - 10.0)); }));
        steps.add(new Step(500L, client -> shot(client, "stairs")));
        walkTo(steps, "stairs-near", 3.6, -10.0);
        steps.add(new Step(300L, client -> look(client, new Vec3(baseX + 6.0, baseY + 0.8, baseZ - 10.0))));
        steps.add(new Step(500L, client -> shot(client, "stairs_near")));
        walkTo(steps, "slabs", -3.5, -10.0);
        for (int i = 0; i < 6; i++) pile(steps, i, 90.0f + (i - 2.5f) * 7.0f, 18.0f + 9.0f * (i % 3));
        steps.add(new Step(1_800L, client -> { arenaSelect(client, 2); look(client, new Vec3(baseX - 7.5, baseY + 0.4, baseZ - 10.0)); }));
        steps.add(new Step(500L, client -> shot(client, "slabs_wall")));
        walkTo(steps, "slabs-near", -4.6, -10.0);
        steps.add(new Step(300L, client -> look(client, new Vec3(baseX - 7.5, baseY + 0.3, baseZ - 10.0))));
        steps.add(new Step(500L, client -> shot(client, "slabs_wall_near")));

        // 20 of them
        walkTo(steps, "pile", 0.5, -14.5);
        steps.add(new Step(300L, client -> look(client, new Vec3(baseX + 0.5, baseY + 1.0, baseZ - 4.0))));
        cost(steps, "before");
        for (int i = 0; i < 20; i++) pile(steps, i, (i % 7 - 3) * 9.0f, 5.0f + 5.0f * (i % 4));
        steps.add(new Step(1_500L, client -> { arenaSelect(client, 2); look(client, new Vec3(baseX + 0.5, baseY + 1.0, baseZ - 4.0)); }));
        for (int i = 0; i < 4; i++) {
            cost(steps, "after");
            drawnByTheGame = true;
            cost(steps, "as-before");
            drawnByTheGame = false;
        }
        steps.add(new Step(300L, client -> { log("on the ground: " + names(client).size()); shot(client, "twenty"); look(client, new Vec3(baseX + 0.5, baseY, baseZ - 10.0)); }));
        steps.add(new Step(500L, client -> shot(client, "twenty_near")));
        mark(steps, "drops-mates-done");
        command(steps, 1_500L, "csgo admin close " + MATES);
        steps.add(new Step(300L, client -> { }, "mates-over", client -> !matchActive(), 60_000L, null));

        // 46: what the dead leave behind, and the C4
        act(steps, 6_000L, "create_room", DEATH + "|" + DEATH + "|DEFUSAL|2|10|5|0|false|true|true|selftest");
        steps.add(new Step(2_500L, client -> { }));
        openRules(steps);
        ruleClicks(steps, "起始金钱", true, true, 16);
        steps.add(new Step(800L, client -> client.player.closeContainer()));
        act(steps, 1_500L, "ready", "");
        mark(steps, "drops-room2");
        waitMark(steps, "drops-ready2", 60_000L);
        steps.add(new Step(1_000L, client -> arenaAction("start", "")));
        for (int round = 1; round <= 2; round++) {
            int now = round;
            steps.add(waitPhase(round, "FREEZE", 90_000L));
            buyStep(steps, AWP);
            waitMark(steps, "drops-kill" + round, 90_000L);
            steps.add(new Step(200L, client -> arenaSelect(client, 0)));
            steps.add(new Step(0L, client -> lastLeft = List.of()));
            for (int i = 0; i < 6; i++) {
                // Without the scope the bullet goes anywhere
                steps.add(new Step(800L, client -> {
                    if (live(now)) com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator.fromLocalPlayer(client.player).aim(true);
                }));
                steps.add(new Step(1_200L, client -> {
                    if (!live(now) || otherPlayer(client) == null || !aimAtOther(client, 1.3)) return;
                    log("shoot -> " + com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot());
                }));
            }
            steps.add(new Step(0L, client -> {
                List<String> left = lastLeft;
                check("drops-death-" + now + "-nothing-old", left.stream().filter((AK + "x1")::equals).count() == 1, left.toString());
                long grenades = left.stream().filter(id -> id.startsWith("lrtactical:") && !id.contains("c4")).count();
                // gamemode_competitive.cfg: mp_death_drop_grenade 3, all of them
                check("drops-death-" + now + "-all-grenades", grenades == 4 && left.contains("lrtactical:m67x1") && left.contains("lrtactical:smoke_grenadex1"), left.toString());
                check("drops-death-" + now + "-gun-and-c4", left.contains(AK + "x1") && left.contains("lrtactical:c4x1"), left.toString());
            }));
        }
        mark(steps, "drops-plant-now");
        steps.add(waitPhase(3, "LIVE", 90_000L));
        waitMark(steps, "drops-planted", 90_000L);
        // The planted C4 goes before the gun beside it
        walkOffPlatformSteps(steps);
        steps.add(new Step(300L, client -> client.options.keyUp.setDown(false), "down", landedGate(), 10_000L, null));
        walkTo(steps, "c4-with-a-gun", 13.5, 0.0);
        steps.add(new Step(500L, client -> {
            ItemEntity gun = nearest(client, AK);
            log("gun beside the C4: " + gun);
            if (gun != null) look(client, gun.position());
        }));
        steps.add(new Step(400L, client -> {
            ItemEntity gun = nearest(client, AK);
            check("drops-gun-in-reach-of-the-c4", gun != null && gun.distanceTo(client.player) < 2.2f, String.valueOf(gun));
            check("drops-no-line-at-the-planted-c4", CsgoUseKey.shown().isEmpty(), "'" + CsgoUseKey.shown() + "'");
            client.options.keyInventory.setDown(true);
            key("e");
        }));
        steps.add(new Step(900L, client -> {
            check("drops-e-defuses-first", com.tacz.guns.client.input.BombDefuseClient.isHolding() && gunIdAt(client, 0).equals(AWP)
                    && com.tacz.guns.client.compat.TaczClientAccess.screen(client) == null, "holding " + com.tacz.guns.client.input.BombDefuseClient.isHolding() + ", " + gunIdAt(client, 0));
            shot(client, "defuse_beside_gun");
            client.options.keyInventory.setDown(false);
        }));
        command(steps, 1_500L, "csgo admin close " + DEATH);
        steps.add(new Step(1_500L, client -> key("e"), "match-over", client -> !matchActive(), 30_000L, null));
        steps.add(new Step(500L, client -> {
            var screen = com.tacz.guns.client.compat.TaczClientAccess.screen(client);
            check("drops-after-the-match-e-opens-the-backpack", screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>, String.valueOf(screen));
            com.tacz.guns.client.compat.TaczClientAccess.setScreen(client, null);
        }));
        steps.add(new Step(1_000L, client -> { }));
        return steps;
    }

    private static String instance(Minecraft client) { return instance(client.player.getInventory().getItem(0)); }

    /** Which gun it is, not only which kind; empty for anything else. */
    private static String instance(ItemStack proxy) {
        String id = com.tacz.guns.client.gameplay.LocalPlayerDataHolder.readGunInstanceId(ProxyGunRebuilder.tryRebuild(proxy));
        return id == null ? "" : id;
    }

    private static String which(ItemStack stack) { return idOf(stack) + "#" + instance(stack) + "x" + stack.getCount(); }

    private static ItemEntity lyingGun(Minecraft client, String instance) {
        return lying(client).stream().filter(item -> instance(item.getItem()).equals(instance)).findFirst().orElse(null);
    }

    private static final int RACES = 4;
    private static Vec3 place = Vec3.ZERO;
    private static List<String> guns = List.of();
    private static String[] before = {"", "", ""};

    /** Every gun on the ground and in the first slot of both, by its number. */
    private static List<String> guns(Minecraft client, String mate) {
        List<String> all = new ArrayList<>(lying(client).stream().map(item -> instance(item.getItem())).filter(id -> !id.isEmpty()).toList());
        all.add(instance(client));
        all.add(mate);
        all.sort(null);
        return all;
    }

    private static ItemEntity atThePlace(Minecraft client) {
        return lying(client).stream().filter(item -> !instance(item.getItem()).isEmpty())
                .min(java.util.Comparator.comparingDouble(item -> item.position().distanceTo(place))).orElse(null);
    }

    /** Both ask for the same thing in the same millisecond; without the key, which only looks once per tick. */
    private static void race(List<Step> steps, boolean host, int number) {
        String target = "drops-race" + number;
        if (host) {
            steps.add(new Step(1_600L, client -> {
                if (number == 0) place = nearest(client, AWP).position();
                ItemEntity gun = atThePlace(client);
                before = new String[]{instance(client), told(number == 0 ? "drops-race-start" : "drops-race" + (number - 1) + "-mate"), instance(gun.getItem())};
                guns = guns(client, before[1]);
                tell(target, gun.getId() + " " + (System.currentTimeMillis() + 1_000L));
            }));
        }
        steps.add(new Step(0L, client -> {
            String[] what = told(target).split(" ");
            long at = Long.parseLong(what[1]);
            while (System.currentTimeMillis() < at) Thread.onSpinWait();
            com.tacz.guns.network.NetworkHandler.sendToServer(new com.tacz.guns.network.message.ClientMessageCsgoUse(Integer.parseInt(what[0])));
            log("race " + number + ": asked for " + what[0] + ", " + (System.currentTimeMillis() - at) + " ms after the time, with " + instance(client));
        }, target, client -> {
            String what = told(target);
            return !what.isEmpty() && System.currentTimeMillis() > Long.parseLong(what.split(" ")[1]) - 60L;
        }, 30_000L, null));
        steps.add(new Step(1_500L, client -> tell(target + (host ? "-host" : "-mate"), instance(client))));
        if (!host) return;
        steps.add(new Step(0L, client -> {
            String mate = told(target + "-mate");
            boolean mine = instance(client).equals(before[2]);
            boolean theirs = mate.equals(before[2]);
            String lies = instance(atThePlace(client).getItem());
            List<String> now = guns(client, mate);
            check("drops-race-" + number + "-one-gets-it", mine != theirs && (mine ? mate.equals(before[1]) && lies.equals(before[0]) : instance(client).equals(before[0]) && lies.equals(before[1])),
                    (mine ? "host" : theirs ? "mate" : "nobody") + (mine && theirs ? " and mate" : "") + " has it, the old one in its place " + lies);
            check("drops-race-" + number + "-as-many-guns", now.equals(guns) && now.stream().distinct().count() == now.size(), guns.size() + " -> " + now.size() + (now.equals(guns) ? ", the same" : ", " + guns + " -> " + now));
        }, target + "-seen", client -> !told(target + "-mate").isEmpty(), 20_000L, null));
    }

    private static void shoot(List<Step> steps, int times) {
        for (int i = 0; i < times; i++) steps.add(new Step(150L, client -> com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot()));
    }

    private static void useKey(Minecraft client, String name) {
        client.options.keyInventory.setKey(InputConstants.getKey("key.keyboard." + name));
        KeyMapping.resetMapping();
    }

    /** No screen opens, and both hands keep what they have. */
    private static void nothingHappens(List<Step> steps, String name, Consumer<Minecraft> look, String key) {
        String[] held = {"", ""};
        steps.add(new Step(300L, look));
        steps.add(new Step(300L, client -> {
            held[0] = which(client.player.getMainHandItem());
            held[1] = which(client.player.getInventory().getItem(0));
            if (key.equals("e")) check("drops-nothing-in-the-sight-" + name, CsgoUseKey.shown().isEmpty(), "'" + CsgoUseKey.shown() + "'");
            key(key);
        }));
        steps.add(new Step(700L, client -> check("drops-nothing-happens-" + name, com.tacz.guns.client.compat.TaczClientAccess.screen(client) == null
                        && which(client.player.getMainHandItem()).equals(held[0]) && which(client.player.getInventory().getItem(0)).equals(held[1])
                        && client.player.getOffhandItem().isEmpty(),
                com.tacz.guns.client.compat.TaczClientAccess.screen(client) + ", hand " + which(client.player.getMainHandItem()) + ", off hand " + client.player.getOffhandItem())));
    }

    /** Right after the kill: the next round clears the ground. */
    static void tick(Minecraft client) {
        if (deadFor > 25) {
            if (++deadFor == 40) shot(client, "death" + com.tacz.guns.csgo.client.CsgoMatchHudState.roundNumber());
            if (deadFor > 40) deadFor = 0;
            return;
        }
        if (client.level == null || client.player == null || !lastLeft.isEmpty() || !com.tacz.guns.csgo.client.CsgoMatchHudState.matchActive()) return;
        if (nearest(client, "smoke") == null && nearest(client, "m67") == null && nearest(client, "flash") == null) deadFor = 0;
        else if (++deadFor == 25) {
            lastLeft = names(client);
            log("left behind: " + lastLeft);
            ItemEntity gun = nearest(client, AK);
            if (gun != null) look(client, gun.position());
            deadFor++;
        }
    }

    private static List<String> lastLeft = List.of("");
    private static int deadFor;

    private static void pile(List<Step> steps, int i, float yaw, float pitch) {
        steps.add(new Step(150L, client -> arenaAction("buy_item", i % 2 == 0 ? AK : AWP)));
        steps.add(new Step(450L, client -> { arenaSelect(client, 0); client.player.setYRot(yaw); client.player.setXRot(pitch); }));
        steps.add(new Step(150L, client -> { if (!client.player.getInventory().getItem(0).isEmpty()) key("q"); }));
    }

    private static void cost(List<Step> steps, String name) {
        boolean old = drawnByTheGame;
        steps.add(new Step(500L, client -> { nanos = 0L; frames = 0; client.options.enableVsync().set(false); client.options.framerateLimit().set(260); }));
        steps.add(new Step(0L, client -> log(String.format(Locale.ROOT, "COST %s: %.2f ms per frame, fps %d", name, nanos / 1.0e6 / frames, client.getFps())),
                "cost-" + name, client -> {
            // Until the next tick the renderer sees no match and floats and turns them as before
            if (old) com.tacz.guns.cs2data.Cs2Match.active = false;
            nanos += client.getFrameTimeNs();
            return ++frames >= 120;
        }, 15_000L, null));
    }

    static List<Step> mateSteps() {
        List<Step> steps = new ArrayList<>();
        waitMark(steps, "drops-room1", 300_000L);
        act(steps, 1_000L, "join_t", MATES);
        act(steps, 1_500L, "ready", "");
        mark(steps, "drops-ready1");
        steps.add(new Step(1_000L, client -> { }, "mates-live", tdmGate("LIVE"), 90_000L, client -> arenaAction("refresh", "")));
        walkTo(steps, "aside", -3.0, -13.0);
        waitMark(steps, "drops-meet", 240_000L);
        walkTo(steps, "meeting", -3.5, -3.5);
        steps.add(new Step(500L, client -> { aimAtOther(client, 1.0); check("drops-mate-has-no-gun", client.player.getInventory().getItem(0).isEmpty(), "slot 1 " + gunIdAt(client, 0)); }));
        mark(steps, "drops-mate-there");
        steps.add(new Step(0L, client -> client.options.keyUp.setDown(false), "gun-from-the-mate", client -> {
            ItemEntity gun = told("drops-thrown-gun").isEmpty() ? null : lyingGun(client, told("drops-thrown-gun"));
            boolean has = !client.player.getInventory().getItem(0).isEmpty();
            if (gun != null && gun.onGround() && !has) { look(client, gun.position()); client.options.keyUp.setDown(true); }
            return has;
        }, 12_000L, null));
        steps.add(new Step(200L, client -> {
            check("drops-mate-caught-it", instance(client).equals(told("drops-thrown-gun")) && rounds(client, 0) > 0,
                    gunIdAt(client, 0) + " " + instance(client) + ", thrown " + told("drops-thrown-gun"));
            shot(client, "caught");
        }));
        mark(steps, "drops-mate-has-it");
        waitMark(steps, "drops-throw-awp", 20_000L);
        // The new gun leaves the old one at the feet: it goes to somebody else later
        walkTo(steps, "back", -3.5, -3.5);
        buyStep(steps, AWP);
        steps.add(new Step(1_200L, client -> { arenaSelect(client, 0); aimAtOther(client, 1.0); client.player.setXRot(30.0f); }));
        steps.add(new Step(900L, client -> key("q")));
        steps.add(new Step(1_200L, client -> check("drops-mate-throws-the-awp", nearest(client, AWP) != null, names(client).toString())));
        mark(steps, "drops-awp-thrown");
        waitMark(steps, "drops-both", 60_000L);
        buyStep(steps, "cs2_wt:sawedoff");
        steps.add(new Step(800L, client -> { }));
        walkTo(steps, "same-gun", AWP, 1.7);
        steps.add(new Step(500L, client -> { arenaSelect(client, 0); log("line " + CsgoUseKey.shown()); }));
        steps.add(new Step(0L, client -> tell("drops-race-start", instance(client))));
        mark(steps, "drops-both-there");
        for (int i = 0; i < RACES; i++) race(steps, false, i);
        String[] had = {""};
        steps.add(new Step(0L, client -> {
            had[0] = instance(client);
            com.tacz.guns.network.NetworkHandler.sendToServer(new com.tacz.guns.network.message.ClientMessageCsgoUse(Integer.parseInt(told("drops-alone"))));
        }, "drops-alone", client -> !told("drops-alone").isEmpty(), 60_000L, null));
        steps.add(new Step(1_000L, client -> {
            check("drops-the-mate-alone-gets-it", !instance(client).equals(had[0]) && lyingGun(client, had[0]) != null, had[0] + " -> " + instance(client));
            tell("drops-alone-done", instance(client));
        }));
        waitMark(steps, "drops-both-done", 20_000L);
        mark(steps, "drops-both-seen");
        walkTo(steps, "aside", 6.0, -3.0);
        waitMark(steps, "drops-mates-done", 180_000L);

        waitMark(steps, "drops-room2", 60_000L);
        act(steps, 1_000L, "join_t", DEATH);
        act(steps, 1_500L, "ready", "");
        mark(steps, "drops-ready2");
        for (int round = 1; round <= 2; round++) {
            int now = round;
            steps.add(waitPhase(round, "FREEZE", 90_000L));
            for (String item : new String[]{AK, "lrtactical:flash_grenade", "lrtactical:flash_grenade", "lrtactical:smoke_grenade", "lrtactical:m67"}) buyStep(steps, item);
            steps.add(waitPhase(round, "LIVE", 60_000L));
            if (round == 1) {
                steps.add(new Step(300L, client -> { arenaSelect(client, 6); client.player.setYRot(0.0f); client.player.setXRot(10.0f); }));
                steps.add(new Step(900L, client -> { check("drops-c4-in-hand", isThrowable(client.player.getMainHandItem(), "lrtactical:c4"), String.valueOf(client.player.getMainHandItem())); key("q"); }));
                steps.add(new Step(1_600L, client -> {
                    check("drops-primary-after-the-c4", slot(client) == 0, "slot " + (slot(client) + 1));
                    shot(client, "c4_lies");
                }));
                walkTo(steps, "c4", "c4", 1.9);
                steps.add(new Step(400L, client -> { check("drops-line-c4", CsgoUseKey.shown().startsWith("[E] 拾取 C4"), "'" + CsgoUseKey.shown() + "'"); shot(client, "c4_near"); key("e"); }));
                steps.add(new Step(300L, client -> check("drops-c4-back", slot(client) == 0, "slot " + (slot(client) + 1)), "c4-back",
                        client -> isThrowable(client.player.getInventory().getItem(6), "lrtactical:c4"), 5_000L, null));
            }
            steps.add(new Step(500L, client -> {
                arenaSelect(client, now == 1 ? 0 : throwableSlot(client, "lrtactical:flash_grenade"));
                log("carries " + java.util.stream.IntStream.range(0, 9).mapToObj(i -> idOf(client.player.getInventory().getItem(i)) + "x" + client.player.getInventory().getItem(i).getCount()).toList());
            }));
            steps.add(new Step(800L, client -> { }));
            if (round == 2) {
                nothingHappens(steps, "f-with-a-grenade", client -> { }, "f");
                nothingHappens(steps, "f-with-the-c4", client -> arenaSelect(client, 6), "f");
                steps.add(new Step(300L, client -> arenaSelect(client, throwableSlot(client, "lrtactical:flash_grenade"))));
                steps.add(new Step(800L, client -> { }));
            }
            mark(steps, "drops-kill" + round);
        }
        steps.add(waitPhase(3, "FREEZE", 90_000L));
        buyStep(steps, AK);
        plantSteps(steps, 3);
        steps.add(new Step(300L, client -> check("drops-primary-after-the-plant", slot(client) == 0, "slot " + (slot(client) + 1))));
        steps.add(new Step(200L, client -> { client.player.setYRot(-90.0f); client.player.setXRot(80.0f); })); // not in the way back
        steps.add(new Step(300L, client -> key("q")));
        // Away at once, or the empty hand takes it up again
        walkTo(steps, "away-from-the-c4", 13.5, -8.0);
        steps.add(new Step(100L, client -> check("drops-gun-beside-the-c4", nearest(client, AK) != null && client.player.getInventory().getItem(0).isEmpty(), names(client).toString())));
        mark(steps, "drops-planted");
        steps.add(new Step(1_500L, client -> key("e"), "match-over", client -> !matchActive(), 60_000L, null));
        steps.add(new Step(500L, client -> check("drops-mate-after-the-match-e-opens-the-backpack",
                com.tacz.guns.client.compat.TaczClientAccess.screen(client) instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>,
                String.valueOf(com.tacz.guns.client.compat.TaczClientAccess.screen(client)))));
        return steps;
    }

    private static final String SPAWN = "spawnpistol";
    private static final String USP = "cs2guns:usp_naodong";
    private static final String GLOCK = "cs2guns:glock_17_gold";

    private static String pistols(Minecraft client) {
        List<String> found = new ArrayList<>();
        for (int i = 0; i < 36; i++) if (gunIdAt(client, i).matches(".*(usp|glock).*")) found.add((i + 1) + ":" + gunIdAt(client, i) + " " + rounds(client, i));
        return found + ", reserve " + reserveRounds(client);
    }

    private static void killTheOther(List<Step> steps, int round) {
        steps.add(new Step(200L, client -> arenaSelect(client, 0)));
        for (int i = 0; i < 5; i++) {
            steps.add(new Step(800L, client -> {
                if (live(round)) com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator.fromLocalPlayer(client.player).aim(true);
            }));
            steps.add(new Step(1_200L, client -> {
                if (!live(round) || otherPlayer(client) == null || !aimAtOther(client, 1.3)) return;
                log("shoot -> " + com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot());
            }));
        }
    }

    /** Point 51: who survives without a pistol has the one of their side in the next round. Roles pistol and botpistol. */
    static List<Step> pistolHostSteps() {
        List<Step> steps = new ArrayList<>();
        String[] start = {""};
        int[] money = {0};
        command(steps, 100L, "csgo admin close " + SPAWN);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        command(steps, 500L, "gamemode survival");
        act(steps, 3_000L, "create_room", SPAWN + "|" + SPAWN + "|DEFUSAL|2|10|5|0|false|true|true|selftest");
        steps.add(new Step(2_500L, client -> { }));
        openRules(steps);
        ruleClicks(steps, "起始金钱", true, true, 16);
        steps.add(new Step(800L, client -> client.player.closeContainer()));
        act(steps, 1_500L, "ready", "");
        mark(steps, "pistol-room");
        waitMark(steps, "pistol-ready", 120_000L);
        steps.add(new Step(1_000L, client -> arenaAction("start", "")));

        steps.add(waitPhase(1, "FREEZE", 90_000L));
        buyStep(steps, AWP);
        steps.add(new Step(1_500L, client -> { start[0] = pistols(client); log("round 1: " + start[0]); arenaSelect(client, 1); }));
        steps.add(waitPhase(1, "LIVE", 60_000L));
        steps.add(new Step(400L, client -> { client.player.setYRot(180.0f); client.player.setXRot(0.0f); }));
        steps.add(new Step(500L, client -> { nanos = System.nanoTime(); key("q"); }));
        steps.add(new Step(0L, client -> check("pistol-dropped", client.player.getInventory().getItem(1).isEmpty(),
                pistols(client) + ", ground " + names(client) + " after " + (System.nanoTime() - nanos) / 1_000_000L + " ms"),
                "pistol-on-the-ground", client -> nearest(client, USP) != null, 5_000L, null));
        killTheOther(steps, 1);

        steps.add(waitPhase(2, "FREEZE", 90_000L));
        steps.add(new Step(1_500L, client -> {
            check("pistol-back-in-the-next-round", gunIdAt(client, 1).equals(USP) && pistols(client).equals(start[0]), pistols(client) + ", round 1 " + start[0]);
            check("pistol-the-rest-stays", gunIdAt(client, 0).equals(AWP) && !client.player.getInventory().getItem(2).isEmpty(), gunIdAt(client, 0) + ", " + gunIdAt(client, 2));
            check("pistol-hand-stays", slot(client) == 0, "slot " + (slot(client) + 1));
            check("pistol-old-one-is-gone", nearest(client, USP) == null, names(client).toString());
            check("pistol-shop-gives-no-money-for-it", com.tacz.guns.csgo.client.CsgoBuyClientState.refund(USP) <= 0, String.valueOf(com.tacz.guns.csgo.client.CsgoBuyClientState.refund(USP)));
            money[0] = com.tacz.guns.csgo.client.CsgoBuyClientState.balance();
            arenaAction("sell_item", USP);
        }));
        steps.add(new Step(1_000L, client -> check("pistol-has-no-refund", com.tacz.guns.csgo.client.CsgoBuyClientState.balance() == money[0] && gunIdAt(client, 1).equals(USP),
                "balance " + money[0] + " -> " + com.tacz.guns.csgo.client.CsgoBuyClientState.balance() + ", " + gunIdAt(client, 1))));
        // The own one goes, the one of the other side comes from the ground
        steps.add(new Step(0L, client -> arenaSelect(client, 1)));
        steps.add(waitPhase(2, "LIVE", 60_000L));
        steps.add(new Step(400L, client -> { client.player.setYRot(90.0f); client.player.setXRot(0.0f); }));
        steps.add(new Step(500L, client -> key("q")));
        waitMark(steps, "pistol-glock", 60_000L);
        walkOffPlatformSteps(steps);
        steps.add(new Step(300L, client -> { client.options.keyUp.setDown(false); log("down with " + pistols(client) + ", ground " + names(client)); }, "down", landedGate(), 10_000L, null));
        walkTo(steps, "glock", GLOCK, 1.9);
        steps.add(new Step(400L, client -> { log("line " + CsgoUseKey.shown()); key("e"); }));
        steps.add(new Step(300L, client -> check("pistol-of-the-other-side", gunIdAt(client, 1).equals(GLOCK), pistols(client)), "glock-taken",
                client -> !client.player.getInventory().getItem(1).isEmpty(), 5_000L, null));
        killTheOther(steps, 2);

        steps.add(waitPhase(3, "FREEZE", 90_000L));
        steps.add(new Step(1_500L, client -> {
            check("pistol-of-the-other-side-stays", gunIdAt(client, 1).equals(GLOCK), pistols(client));
            check("pistol-no-second-one", pistols(client).split(":", -1).length - 1 == 2, pistols(client));
        }));
        mark(steps, "pistol-done");
        command(steps, 1_500L, "csgo admin close " + SPAWN);
        steps.add(new Step(1_500L, client -> { }, "match-over", client -> !matchActive(), 30_000L, null));
        return steps;
    }

    static List<Step> pistolMateSteps() {
        List<Step> steps = new ArrayList<>();
        waitMark(steps, "pistol-room", 300_000L);
        act(steps, 1_000L, "join_t", SPAWN);
        act(steps, 1_500L, "ready", "");
        mark(steps, "pistol-ready");
        steps.add(waitPhase(1, "FREEZE", 90_000L));
        steps.add(waitPhase(2, "FREEZE", 120_000L));
        steps.add(new Step(1_500L, client -> { check("pistol-the-dead-has-one", gunIdAt(client, 1).equals(GLOCK), pistols(client)); arenaSelect(client, 1); }));
        steps.add(waitPhase(2, "LIVE", 60_000L));
        // Not where the other one comes down: an empty slot takes it up in passing
        steps.add(new Step(400L, client -> { client.player.setYRot(-90.0f); client.player.setXRot(40.0f); }));
        steps.add(new Step(500L, client -> key("q")));
        steps.add(new Step(900L, client -> check("pistol-glock-lies", nearest(client, GLOCK) != null, names(client).toString())));
        walkTo(steps, "aside", -3.5, -14.0);
        mark(steps, "pistol-glock");
        waitMark(steps, "pistol-done", 180_000L);
        return steps;
    }
}
