package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.client.bridge.BridgeBombClient;
import com.tacz.guns.client.bridge.SmokeVisualStore;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.client.renderer.item.drop.DropPose;
import com.tacz.guns.compat.lrtactical.ClientMessageBombPlant;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.csgo.client.CsgoRoomState;
import com.tacz.guns.network.NetworkHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

import static cn.sh1rocu.tacz.client.TaczDevRounds.*;
import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * What was mended, all in one match: roles mend, matemend1 and botmend. The server needs MapTest.
 * Lobby: the owner leaves and the next member starts the match, with diamonds on the cursor; the enemy does so with a full inventory.
 * Round 1: the old owner joins late and throws his stack away in every tick. Round 2: he dies while a smoke hides his mate.
 * Round 3: he leaves, watches and joins while the C4 ticks. Round 4: the carrier leaves before the C4 has come.
 */
final class TaczDevMend {
    private static final String MATE = TaczDevSelfCheck.mate("matemend1");
    private static final String C4 = "lrtactical:c4";
    /** On the floor beside the map, so far apart that what one of them lets fall is not taken for that of another. */
    private static final double[] HOST_HOME = {26.5, 0, -1.5};
    private static final double[] MATE_HOME = {32.5, 0, -4.5};
    private static final double[] BOT_HOME = {32.5, 0, 4.0};
    private static final double AROUND = 5.0;
    private static final int GOLD = 5;
    /** The place of the smoke is the one of TaczDevVeil. */
    private static final double SMOKE_X = -9.5;
    private static final double SEEN = -8.0;
    private static final double BEHIND = 5.5;
    /** Whatever does not come true: after this time every one of the three clients ends by itself. */
    private static final long MOST = 285_000L;

    private static long started;
    private static boolean met;
    private static long until;
    private static int played;
    private static long asked;
    private static long joined;
    private static long gone;
    private static long seen;
    private static long begun;
    private static boolean before;
    private static boolean watched;
    private static int lay;
    private static int most;
    private static int drops;
    private static int from;

    private TaczDevMend() {}

    // ══ helpers ══

    private static long now() { return System.currentTimeMillis(); }

    /** Milliseconds between two moments, of which the second may never have come. */
    private static String after(long since, long then) { return then == 0L ? "never" : (then - since) + " ms"; }

    /** Ends the script when it has taken too long; an error in a step does that and counts as a failure. */
    private static List<Step> limited(List<Step> steps) {
        List<Step> all = new ArrayList<>();
        for (Step step : steps) {
            if (step.gate() == null) {
                all.add(new Step(step.delayMs(), client -> { late(client, "a step"); step.action().accept(client); }));
            } else {
                all.add(new Step(step.delayMs(), step.action(), step.label(), client -> { late(client, step.label()); return step.gate().test(client); }, step.timeoutMs(), step.whileWaiting()));
            }
        }
        return all;
    }

    private static void late(Minecraft client, String where) {
        if (started == 0L) started = now();
        if (now() - started > MOST) throw new IllegalStateException("mend: not at the end after " + MOST / 1_000L + " s, at " + where + ", " + state(client));
    }

    private static String state(Minecraft client) {
        return "match " + matchActive() + ", round " + CsgoMatchHudState.roundNumber() + " " + CsgoMatchHudState.phase() + ", " + where(client);
    }

    /** Waits for what is tested without ending the script: the check fails when it has not come in time. */
    private static void soon(List<Step> steps, String name, long most, Predicate<Minecraft> cond, Function<Minecraft, String> detail, Consumer<Minecraft> meanwhile) {
        step(steps, 0L, client -> { met = false; asked = now(); until = asked + most; });
        steps.add(new Step(0L, client -> check(name, met, detail.apply(client) + ", after " + (now() - asked) + " ms"), name,
                client -> (met = cond.test(client)) || now() > until, most + 60_000L, meanwhile));
    }

    private static void soon(List<Step> steps, String name, long most, Predicate<Minecraft> cond, Function<Minecraft, String> detail) {
        soon(steps, name, most, cond, detail, client -> arenaAction(matchActive() ? "refresh" : "lobby", ""));
    }

    /** Gives something its time. Whether it has come is not checked here, the check after it says so. */
    private static void waits(List<Step> steps, String label, long most, Predicate<Minecraft> cond) {
        step(steps, 0L, client -> { met = false; until = now() + most; });
        steps.add(new Step(0L, client -> log("mend " + label + ": " + met), "mend-" + label, client -> (met = cond.test(client)) || now() > until, most + 60_000L,
                client -> arenaAction("refresh", "")));
    }

    /** The next round, whichever number it has. */
    private static void next(List<Step> steps, String phase) {
        when(steps, "mend-next-" + phase + "-" + steps.size(), client -> matchActive() && CsgoMatchHudState.roundNumber() > played && phase.equals(CsgoMatchHudState.phase()), 60_000L, client -> {
            if (phase.equals("LIVE")) played = CsgoMatchHudState.roundNumber();
            log("mend round " + CsgoMatchHudState.roundNumber() + " " + phase);
        });
    }

    private static int count(Minecraft client, Item item) {
        int count = 0;
        for (int i = 0; i < client.player.getInventory().getContainerSize(); i++) {
            var stack = client.player.getInventory().getItem(i);
            if (stack.is(item)) count += stack.getCount();
        }
        return count;
    }

    private static int cursor(Minecraft client, Item item) {
        var stack = client.player.containerMenu.getCarried();
        return stack.is(item) ? stack.getCount() : 0;
    }

    /** In the 2x2 crafting grid of the own inventory page, slots 1 to 4. */
    private static int grid(Minecraft client, Item item) {
        int count = 0;
        for (int i = 1; i <= 4; i++) {
            var stack = client.player.inventoryMenu.getSlot(i).getItem();
            if (stack.is(item)) count += stack.getCount();
        }
        return count;
    }

    private static int everywhere(Minecraft client, Item item) { return count(client, item) + cursor(client, item) + grid(client, item); }

    private static String has(Minecraft client, Item item) {
        return count(client, item) + " in the inventory, " + cursor(client, item) + " on the cursor, " + grid(client, item) + " in the grid";
    }

    private static List<ItemEntity> lying(Minecraft client, Item item, double[] home) {
        List<ItemEntity> found = new ArrayList<>();
        for (var entity : client.level.entitiesForRendering()) {
            if (entity instanceof ItemEntity one && one.getItem().is(item) && Math.hypot(one.getX() - baseX - home[0], one.getZ() - baseZ - home[2]) < AROUND) found.add(one);
        }
        return found;
    }

    private static int lies(Minecraft client, Item item, double[] home) { return lying(client, item, home).stream().mapToInt(one -> one.getItem().getCount()).sum(); }

    private static String places(Minecraft client, Item item, double[] home) {
        StringBuilder text = new StringBuilder(lies(client, item, home) + " lie there");
        for (ItemEntity one : lying(client, item, home)) {
            text.append(String.format(Locale.ROOT, " [%d at %.1f %.1f %.1f]", one.getItem().getCount(), one.getX() - baseX, one.getY() - baseY, one.getZ() - baseZ));
        }
        return text.toString();
    }

    /** The console puts somebody onto the first of these items. */
    private static void onto(Minecraft client, String who, Item item, double[] home) {
        List<ItemEntity> there = lying(client, item, home);
        if (there.isEmpty()) return;
        Vec3 at = there.getFirst().position();
        consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f 180 0", who, at.x, at.y, at.z));
    }

    private static boolean at(Player who, double x, double z) { return who != null && Math.hypot(who.getX() - baseX - x, who.getZ() - baseZ - z) < 1.2; }

    /** The click of the inventory page: 0 is the left button, 1 the right one. */
    private static void click(Minecraft client, int slot, int button) {
        client.gameMode.handleContainerInput(client.player.containerMenu.containerId, slot, button, ContainerInput.PICKUP, client.player);
    }

    /** Where it is on the inventory page: 9 to 35 the inventory, 36 to 44 the hotbar. */
    private static int pageSlot(Minecraft client, Item item) {
        for (int i = 9; i <= 44; i++) if (client.player.inventoryMenu.getSlot(i).getItem().is(item)) return i;
        return -1;
    }

    private static boolean pageOpen(Minecraft client) { return TaczClientAccess.screen(client) instanceof InventoryScreen; }

    private static String owners() {
        var room = CsgoRoomState.room();
        return room == null ? "no room" : String.join(" ", room.members().stream().filter(CsgoRoomState.Member::owner).map(CsgoRoomState.Member::name).toList());
    }

    private static CsgoBuyClientState.RoomEntry entry() {
        return CsgoBuyClientState.rooms().stream().filter(room -> !room.isTemplate() && room.id().equals(ROOM)).findFirst().orElse(null);
    }

    private static String lobby() {
        var room = CsgoRoomState.room();
        var entry = entry();
        return "owner '" + owners() + "' of " + (room == null ? "nobody" : room.members().stream().map(CsgoRoomState.Member::name).toList())
                + ", in the list " + (entry == null ? "missing" : entry.state() + ", mine " + entry.owner()) + ", admin " + CsgoBuyClientState.isAdmin() + ", told '" + CsgoBuyClientState.message() + "'";
    }

    private static List<String> carriers() { return CsgoMatchHudState.terrorists().stream().filter(CsgoMatchHudState.Face::hasBomb).map(CsgoMatchHudState.Face::name).toList(); }

    private static boolean alive(String name) { return CsgoMatchHudState.terrorists().stream().anyMatch(face -> face.name().equals(name) && face.alive()); }

    /** The C4 this client knows of, from the base of the map, or null. */
    private static Vector3d bomb() {
        Vector3d at = new Vector3d();
        return BridgeBombClient.lying(at) ? at.sub(baseX, baseY, baseZ) : null;
    }

    private static boolean ticks() {
        Vector3d at = bomb();
        return at != null && !BridgeBombClient.isDropped() && Math.hypot(at.x - 12.5, at.z - 0.5) < 3.0;
    }

    private static String bombText() {
        Vector3d at = bomb();
        return at == null ? "knows of no C4" : String.format(Locale.ROOT, "C4 %s at %.1f %.1f %.1f", BridgeBombClient.isDropped() ? "dropped" : "planted", at.x, at.y, at.z);
    }

    /** Whoever has the C4 plants it where he stands. */
    private static void plant(List<Step> steps) {
        step(steps, 900L, client -> { if (slot(client, C4) >= 0) arenaSelect(client, slot(client, C4)); });
        step(steps, 1_600L, client -> { if (isThrowable(client.player.getMainHandItem(), C4)) NetworkHandler.sendToServer(new ClientMessageBombPlant(0)); });
    }

    /** Leaves while the C4 ticks. Two seconds after he is out he must know nothing of it any more. */
    private static void leaves(List<Step> steps, String name) {
        step(steps, 500L, client -> { before = ticks(); gone = 0L; asked = now(); arenaAction("leave", ""); });
        steps.add(new Step(0L, client -> check(name, before && gone != 0L && bomb() == null,
                "knew of it before " + before + ", out after " + after(asked, gone) + ", two seconds later " + bombText()), name, client -> {
            if (gone == 0L && !matchActive()) gone = now();
            return gone != 0L ? now() - gone > 2_000L : now() - asked > 20_000L;
        }, 60_000L, null));
    }

    /** Comes while the C4 ticks. He is told of it within two seconds of being in. */
    private static void enters(List<Step> steps, String name, String action) {
        step(steps, 1_000L, client -> { before = bomb() != null; joined = 0L; seen = 0L; asked = now(); arenaAction(action, ROOM); });
        steps.add(new Step(0L, client -> check(name, !before && seen != 0L,
                "knew of one before " + before + ", in after " + after(asked, joined) + ", told " + after(joined, seen) + " later, " + bombText() + ", planted " + CsgoMatchHudState.bombPlanted() + ", " + state(client)), name, client -> {
            if (joined == 0L && matchActive()) joined = now();
            if (joined != 0L && seen == 0L && ticks()) seen = now();
            return seen != 0L || (joined != 0L ? now() - joined > 2_000L : now() - asked > 15_000L);
        }, 60_000L, client -> {
            // His things may still be on the way back: then the server asks him to try again
            if (!matchActive() && now() - asked > 2_500L) arenaAction(action, ROOM);
        }));
    }

    /** Nothing somebody came with is in his hands while he plays: it is saved, and there would be two of it. */
    private static void nothingOwn(List<Step> steps, String name, Item... things) {
        soon(steps, name, 6_000L, client -> {
            for (Item thing : things) if (everywhere(client, thing) != 0) return false;
            return matchActive();
        }, client -> {
            StringBuilder text = new StringBuilder("page open " + pageOpen(client));
            for (Item thing : things) text.append(", ").append(thing).append(": ").append(has(client, thing));
            return text.toString();
        });
    }

    // ══ mend: T, owner of the room, then outside, then late ══

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        prepare(steps, "mend", new String[]{"matemend1", "botmend"}, new String[]{MATE, ENEMY}, new double[][]{MATE_HOME, BOT_HOME});
        console(steps, 100L, "maptest smokes end");
        put(steps, HOST, HOST_HOME[0], HOST_HOME[1], HOST_HOME[2], 180, 0);

        // The room, and its owner goes. The mate is the one who has been in it longest
        create(steps, "DEFUSAL", 13, 0);
        TaczDevRooms.rules(steps, "mend-rules", new Object[][]{{"warmup", 0}, {"freeze-time", 5}, {"round-time", 180}, {"round-end-time", 3}, {"killer-view", 0}, {"bomb-time", 60}});
        // Ready as well: when the mate cannot start it, that is only because it is not his room
        act(steps, 1_000L, "ready", "");
        mark(steps, "mend-room");
        waitMark(steps, "mend-tried", 120_000L);
        act(steps, 0L, "leave", "");
        mark(steps, "mend-owner-left");
        waits(steps, "owner-is-out", 6_000L, client -> !matchActive() && (entry() == null || !entry().member()));

        // Outside of a match he may drop what he has, and this client sees it: without that the check of the late one could not fail
        step(steps, 800L, client -> { arenaSelect(client, Math.max(0, client.player.getInventory().getSelectedSlot())); hold(client); });
        put(steps, HOST, HOST_HOME[0], HOST_HOME[1], HOST_HOME[2], 180, 0);
        step(steps, 1_000L, client -> { lay = lies(client, Items.DIAMOND, HOST_HOME); drops = 0; });
        // Right after he has left the server gives the stack back; then it must be in his hand again, and he tries once more
        soon(steps, "mend-a-dropped-stack-is-seen", 9_000L, client -> lay == 0 && lies(client, Items.DIAMOND, HOST_HOME) == 7 && count(client, Items.DIAMOND) == 0,
                client -> "before " + lay + ", now " + places(client, Items.DIAMOND, HOST_HOME) + ", he has " + count(client, Items.DIAMOND) + ", pressed " + drops + " times", client -> {
                    if (count(client, Items.DIAMOND) != 7) return;
                    hold(client);
                    aim(client);
                    client.gameMode.dropItem(client.player, true);
                    drops++;
                });
        step(steps, 1_300L, client -> onto(client, HOST, Items.DIAMOND, HOST_HOME));
        waits(steps, "diamonds-taken-up", 5_000L, client -> count(client, Items.DIAMOND) == 7);
        step(steps, 0L, client -> {
            if (count(client, Items.DIAMOND) == 7) return;
            log("mend: the seven diamonds were not taken up again, he gets new ones");
            consoleNow("clear " + HOST);
            consoleNow("give " + HOST + " minecraft:diamond 7");
        });
        put(steps, HOST, HOST_HOME[0], HOST_HOME[1], HOST_HOME[2], 180, 0);
        waits(steps, "host-at-home", 3_000L, client -> at(client.player, HOST_HOME[0], HOST_HOME[2]) && count(client, Items.DIAMOND) == 7);
        mark(steps, "mend-host-looks");

        // What the enemy had no room for when the match began
        waitMark(steps, "mend-runs", 120_000L);
        soon(steps, "mend-what-does-not-fit-lies-where-he-stood", 5_000L, client -> lies(client, Items.GOLD_INGOT, BOT_HOME) == GOLD, client -> places(client, Items.GOLD_INGOT, BOT_HOME) + " of " + GOLD);
        step(steps, 200L, client -> onto(client, HOST, Items.GOLD_INGOT, BOT_HOME));
        // An item can be taken up two seconds after it fell
        step(steps, 3_000L, client -> {
            double near = lying(client, Items.GOLD_INGOT, BOT_HOME).stream().mapToDouble(one -> one.position().distanceTo(client.player.position())).min().orElse(99.0);
            check("mend-nobody-else-takes-it", near < 1.2 && lies(client, Items.GOLD_INGOT, BOT_HOME) == GOLD && count(client, Items.GOLD_INGOT) == 0,
                    String.format(Locale.ROOT, "he stands %.1f from it and has %d, ", near, count(client, Items.GOLD_INGOT)) + places(client, Items.GOLD_INGOT, BOT_HOME));
        });
        put(steps, HOST, HOST_HOME[0], HOST_HOME[1], HOST_HOME[2], 180, 0);

        // Late. What he drops before the server has saved his things is his to drop, so he begins with the first news of the
        // match; the thread that saves stands still, and that news comes long before the saving is done.
        // The mate is near, for the late one looks through his eyes and must still see the place he came from.
        waitMark(steps, "mend-live", 60_000L);
        put(steps, MATE, 13.0, 0, -2.0, 0, 0);
        console(steps, 300L, "maptest slow 7000");
        step(steps, 2_500L, client -> {
            hold(client);
            aim(client);
            before = client.player.getMainHandItem().is(Items.DIAMOND) && client.player.getMainHandItem().getCount() == 7 && !matchActive();
            lay = lies(client, Items.DIAMOND, HOST_HOME);
            most = 0;
            drops = 0;
            joined = 0L;
            gone = 0L;
            asked = now();
            arenaAction("join_t", ROOM);
        });
        steps.add(new Step(0L, client -> check("mend-nothing-falls-while-he-joins", before && joined != 0L && gone != 0L && drops >= 5 && most == lay,
                "seven in the hand before " + before + ", in after " + after(asked, joined) + ", watches after " + after(asked, gone) + ", pressed " + drops + " times, lay there before " + lay
                        + ", at most " + most + ", " + places(client, Items.DIAMOND, HOST_HOME)), "mend-joins-late", client -> {
            if (joined == 0L && matchActive()) joined = now();
            if (joined != 0L && !client.player.isSpectator()) {
                client.gameMode.dropItem(client.player, true); // what the game does for Ctrl+Q; it does nothing for a spectator either
                drops++;
            } else if (joined != 0L && gone == 0L) {
                gone = now();
            }
            most = Math.max(most, lies(client, Items.DIAMOND, HOST_HOME));
            return joined != 0L ? now() - joined > 5_000L : now() - asked > 15_000L;
        }, 60_000L, null));
        step(steps, 0L, client -> played = CsgoMatchHudState.roundNumber());
        console(steps, 300L, "kill " + ENEMY);

        // A smoke hides the mate, he dies, and the smoke ends
        next(steps, "LIVE");
        put(steps, HOST, SMOKE_X, 0, SEEN, 0, 0);
        put(steps, MATE, SMOKE_X, 0, BEHIND, 180, 0);
        soon(steps, "mend-without-a-smoke-the-mate-is-there", 6_000L, client -> at(client.player, SMOKE_X, SEEN) && at(player(client, MATE), SMOKE_X, BEHIND) && SmokeVisualStore.known() == 0, TaczDevMend::mateText);
        step(steps, 200L, client -> consoleNow(String.format(Locale.ROOT, "maptest smoke %d %d %d 1600", (int) Math.floor(baseX + SMOKE_X), baseY, baseZ)));
        soon(steps, "mend-the-smoke-hides-the-mate", 8_000L, client -> player(client, MATE) == null && SmokeVisualStore.known() == 1, TaczDevMend::mateText);
        step(steps, 700L, client -> { before = player(client, MATE) == null && alive(MATE); consoleNow("kill " + HOST); });
        waits(steps, "host-watches", 8_000L, client -> client.player.isSpectator());
        step(steps, 1_500L, client -> {
            watched = client.player.isSpectator() && matchActive() && !alive(HOST);
            log("mend dead, the smoke is still there: " + mateText(client));
            gone = 0L;
            seen = 0L;
            asked = now();
            consoleNow("maptest smokes end");
        });
        // All of the three seconds: he may not vanish again either
        steps.add(new Step(0L, client -> check("mend-the-mate-is-there-when-the-smoke-is-gone", before && watched && gone != 0L && alive(MATE) && player(client, MATE) != null,
                "hidden when he died " + before + ", watcher " + watched + ", smoke gone " + after(asked, gone) + " after the command, first seen after " + after(asked, seen) + ", " + mateText(client)), "mend-smoke-is-gone", client -> {
            if (gone == 0L && SmokeVisualStore.known() == 0) gone = now();
            if (gone != 0L && seen == 0L && player(client, MATE) != null) seen = now();
            return gone != 0L ? now() - gone > 3_000L : now() - asked > 10_000L;
        }, 60_000L, null));
        console(steps, 200L, "kill " + ENEMY);
        next(steps, "FREEZE");
        step(steps, 2_000L, client -> check("mend-the-mate-is-there-in-the-next-round", player(client, MATE) != null && !client.player.isSpectator() && client.player.isAlive(), mateText(client)));
        next(steps, "LIVE");
        put(steps, HOST, 13.5, 0, 0.5, 0, 0);
        put(steps, MATE, 11.5, 0, 0.5, 0, 0);
        mark(steps, "mend-plant");
        plant(steps);
        step(steps, 0L, client -> check("mend-and-when-it-is-live", at(player(client, MATE), 11.5, 0.5), mateText(client)));

        // Out of the room, watching it, out again and into the team while the C4 ticks
        soon(steps, "mend-the-c4-ticks", 12_000L, client -> CsgoMatchHudState.bombPlanted() && ticks(), client -> bombText() + ", planted " + CsgoMatchHudState.bombPlanted() + ", carriers " + carriers());
        leaves(steps, "mend-a-player-who-leaves-forgets-the-c4");
        waits(steps, "own-things", 6_000L, TaczDevRounds::own);
        step(steps, 1_000L, client -> check("mend-who-joined-late-has-seven-again", own(client) && everywhere(client, Items.DIAMOND) == 7 && lies(client, Items.DIAMOND, HOST_HOME) == lay,
                has(client, Items.DIAMOND) + ", " + places(client, Items.DIAMOND, HOST_HOME) + ", before " + lay + ", " + state(client)));
        enters(steps, "mend-a-watcher-is-told-of-the-c4", "spectate");
        leaves(steps, "mend-a-watcher-who-leaves-forgets-the-c4");
        enters(steps, "mend-who-joins-is-told-of-the-c4", "join_t");

        // The next round: he comes onto the field, the mate has the C4 and goes at once
        step(steps, 200L, client -> { gone = 0L; seen = 0L; asked = now(); });
        mark(steps, "mend-last-carrier");
        console(steps, 500L, "kill " + ENEMY);
        steps.add(new Step(0L, client -> check("mend-another-t-has-the-c4", gone != 0L && seen != 0L && c4s(client) == 1 && carriers().equals(List.of(HOST)) && !BridgeBombClient.isDropped() && lyingC4s(client) == 0,
                "mate: " + told("mend-carrier-left") + "; had it " + after(gone, seen) + " later, " + c4s(client) + " in the inventory, " + lyingC4s(client) + " lie, carriers " + carriers() + ", " + bombText() + ", it fell in his place "
                        + heard("C4 已掉在原地") + ", " + state(client)), "mend-passed-on", client -> {
            if (gone == 0L && !told("mend-carrier-left").isEmpty()) gone = now();
            if (gone != 0L && seen == 0L && slot(client, C4) >= 0) seen = now();
            return gone != 0L ? now() - gone > 3_000L : now() - asked > 40_000L;
        }, 60_000L, null));

        waitMark(steps, "mend-mate-done", 60_000L);
        command(steps, 300L, "csgo admin close " + ROOM);
        mark(steps, "mend-closed");
        waits(steps, "host-has-his-things", 20_000L, TaczDevRounds::own);
        step(steps, 1_000L, client -> check("mend-the-host-has-seven-at-the-end", own(client) && everywhere(client, Items.DIAMOND) == 7, has(client, Items.DIAMOND) + ", " + state(client)));
        // Also when the mate did not get as far as that
        console(steps, 0L, "op " + MATE);
        return limited(steps);
    }

    /** The diamonds come into the hand. */
    private static void hold(Minecraft client) {
        for (int i = 0; i < 9; i++) if (client.player.getInventory().getItem(i).is(Items.DIAMOND)) client.player.getInventory().setSelectedSlot(i);
    }

    /** What he throws lands on the floor beside the map. */
    private static void aim(Minecraft client) {
        client.player.setYRot(180.0f);
        client.player.setXRot(0.0f);
    }

    private static String mateText(Minecraft client) {
        Player mate = player(client, MATE);
        var eyes = client.getCameraEntity();
        return "mate " + (mate == null ? "not there" : String.format(Locale.ROOT, "at %.1f %.1f %.1f", mate.getX() - baseX, mate.getY() - baseY, mate.getZ() - baseZ)) + ", alive " + alive(MATE)
                + ", " + SmokeVisualStore.known() + " smokes, eyes of " + (eyes == null ? "nobody" : eyes.getScoreboardName()) + ", " + state(client);
    }

    private static int c4s(Minecraft client) {
        int count = 0;
        for (int i = 0; i < client.player.getInventory().getContainerSize(); i++) if (isThrowable(client.player.getInventory().getItem(i), C4)) count++;
        return count;
    }

    private static int lyingC4s(Minecraft client) {
        int count = 0;
        for (var entity : client.level.entitiesForRendering()) {
            DropPose pose = entity instanceof ItemEntity item ? DropPose.of(item) : null;
            if (pose != null && isThrowable(pose.stack(), C4)) count++;
        }
        return count;
    }

    // ══ matemend1: T, the next owner, no admin ══

    static List<Step> mateSteps() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "matemend1", "mend");
        // An admin can start any room: then a room without an owner would not be noticed
        console(steps, 0L, "deop " + MATE);
        waitMark(steps, "mend-room", 120_000L);
        sitDown(steps, "join_t");
        mark(steps, "mend-mate-in");
        waitMark(steps, "mend-bot-in", 60_000L);
        act(steps, 300L, "lobby", "");
        step(steps, 1_000L, client -> { before = owners().equals(HOST) && !CsgoBuyClientState.isAdmin(); log("mend before: " + lobby()); arenaAction("start", ""); });
        step(steps, 1_800L, client -> check("mend-a-member-cannot-start-it", before && entry() != null && "LOBBY".equals(entry().state()) && !entry().owner() && !matchActive(),
                "host was the owner and he no admin " + before + ", " + lobby()));
        mark(steps, "mend-tried");
        waitMark(steps, "mend-owner-left", 60_000L);
        soon(steps, "mend-the-next-member-owns-the-room", 6_000L, client -> owners().equals(MATE) && entry() != null && entry().owner() && !CsgoBuyClientState.isAdmin(), client -> lobby());

        // Three on the cursor, one in each of two places of the grid, two stay
        step(steps, 300L, client -> TaczClientAccess.setScreen(client, new InventoryScreen(client.player)));
        step(steps, 700L, client -> { from = pageSlot(client, Items.DIAMOND); if (from >= 0) click(client, from, 0); });
        for (int i = 0; i < 2; i++) step(steps, 250L, client -> { if (from >= 0) click(client, from, 1); });
        step(steps, 250L, client -> click(client, 1, 1));
        step(steps, 250L, client -> click(client, 2, 1));
        step(steps, 800L, client -> check("mend-mate-holds-three-and-has-two-in-the-grid", pageOpen(client) && cursor(client, Items.DIAMOND) == 3 && grid(client, Items.DIAMOND) == 2 && count(client, Items.DIAMOND) == 2,
                "page open " + pageOpen(client) + ", " + has(client, Items.DIAMOND)));
        waitMark(steps, "mend-bot-holds", 60_000L);
        waitMark(steps, "mend-host-looks", 60_000L);
        step(steps, 200L, client -> { before = pageOpen(client) && cursor(client, Items.DIAMOND) == 3 && !CsgoBuyClientState.isAdmin(); arenaAction("start", ""); });
        soon(steps, "mend-the-new-owner-starts-the-match", 15_000L, client -> matchActive() && CsgoMatchHudState.roundNumber() == 1, client -> state(client) + ", the page was still open and he no admin " + before + ", told '" + CsgoBuyClientState.message() + "'",
                client -> arenaAction(matchActive() ? "refresh" : "start", ""));
        mark(steps, "mend-runs");
        console(steps, 0L, "op " + MATE);
        nothingOwn(steps, "mend-mate-plays-with-nothing-of-his-own", Items.DIAMOND);
        phase(steps, 1, "LIVE");
        mark(steps, "mend-live");
        waitMark(steps, "mend-plant", 150_000L);
        plant(steps);

        // The last one with the C4. The kit brings it 8 ticks after the round began, so he goes in the tick in which he learns of it
        waitMark(steps, "mend-last-carrier", 90_000L);
        step(steps, 0L, client -> { played = CsgoMatchHudState.roundNumber(); begun = 0L; gone = 0L; before = false; watched = false; });
        steps.add(new Step(0L, client -> check("mend-the-carrier-goes-before-he-has-the-c4", before && watched, told("mend-carrier-left")), "mend-carrier", client -> {
            if (!matchActive() || CsgoMatchHudState.roundNumber() <= played || !"FREEZE".equals(CsgoMatchHudState.phase())) return false;
            if (begun == 0L) begun = now();
            List<String> carriers = carriers();
            if (carriers.isEmpty() && now() - begun < 1_500L) return false;
            arenaAction("leave", "");
            before = carriers.equals(List.of(MATE));
            watched = c4s(client) == 0;
            tell("mend-carrier-left", "carriers " + carriers + ", left " + (now() - begun) + " ms after the first news of round " + CsgoMatchHudState.roundNumber() + ", C4 in his hands " + !watched);
            return true;
        }, 60_000L, null));
        waits(steps, "mate-has-his-things", 15_000L, TaczDevRounds::own);
        step(steps, 1_000L, client -> check("mend-mate-has-his-seven-again", own(client) && count(client, Items.DIAMOND) == 7 && everywhere(client, Items.DIAMOND) == 7 && c4s(client) == 0,
                has(client, Items.DIAMOND) + ", " + c4s(client) + " C4, " + places(client, Items.DIAMOND, MATE_HOME) + ", " + state(client)));
        mark(steps, "mend-mate-done");
        return limited(steps);
    }

    // ══ botmend: CT, with an inventory without a free place ══

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "botmend", "mend");
        waitMark(steps, "mend-mate-in", 150_000L);
        sitDown(steps, "join_ct");
        mark(steps, "mend-bot-in");
        waitMark(steps, "mend-owner-left", 60_000L);

        // Seven diamonds, five ingots and 34 stacks of dirt fill it. The place of the ingots is filled while he holds them
        console(steps, 0L, "give " + ENEMY + " minecraft:gold_ingot " + GOLD);
        console(steps, 300L, "give " + ENEMY + " minecraft:dirt " + 34 * 64);
        waits(steps, "bot-is-full", 6_000L, client -> client.player.getInventory().getFreeSlot() < 0 && count(client, Items.GOLD_INGOT) == GOLD);
        step(steps, 200L, client -> TaczClientAccess.setScreen(client, new InventoryScreen(client.player)));
        step(steps, 700L, client -> { from = pageSlot(client, Items.GOLD_INGOT); if (from >= 0) click(client, from, 0); });
        step(steps, 250L, client -> click(client, 1, 1));
        step(steps, 300L, client -> {
            if (from >= 0) consoleNow("maptest put " + ENEMY + " " + (from >= 36 ? from - 36 : from) + " DIRT 64");
        });
        soon(steps, "mend-bot-is-full-and-holds-the-gold", 5_000L, client -> pageOpen(client) && client.player.getInventory().getFreeSlot() < 0 && cursor(client, Items.GOLD_INGOT) == GOLD - 1 && grid(client, Items.GOLD_INGOT) == 1
                && count(client, Items.DIAMOND) == 7, client -> "page open " + pageOpen(client) + ", free place " + client.player.getInventory().getFreeSlot() + ", gold: " + has(client, Items.GOLD_INGOT) + ", diamonds: " + has(client, Items.DIAMOND));
        // What does not fit flies the way he looks: not over the edge of the floor
        step(steps, 0L, client -> client.player.setYRot(180.0f));
        step(steps, 400L, client -> { });
        mark(steps, "mend-bot-holds");
        waitMark(steps, "mend-runs", 90_000L);
        nothingOwn(steps, "mend-bot-plays-with-nothing-of-his-own", Items.DIAMOND, Items.GOLD_INGOT, Items.DIRT);

        waitMark(steps, "mend-closed", 250_000L);
        waits(steps, "bot-has-his-things", 20_000L, TaczDevRounds::own);
        step(steps, 1_000L, client -> check("mend-bot-has-what-was-saved-and-the-gold-still-lies", own(client) && count(client, Items.DIRT) == 35 * 64 && count(client, Items.GOLD_INGOT) == 0 && lies(client, Items.GOLD_INGOT, BOT_HOME) == GOLD,
                count(client, Items.DIRT) + " dirt, gold: " + has(client, Items.GOLD_INGOT) + ", " + places(client, Items.GOLD_INGOT, BOT_HOME) + ", " + state(client)));
        console(steps, 0L, "clear " + ENEMY + " minecraft:dirt");
        step(steps, 1_200L, client -> onto(client, ENEMY, Items.GOLD_INGOT, BOT_HOME));
        // It may be two items, each in its own place
        soon(steps, "mend-he-gets-back-what-did-not-fit", 8_000L, client -> count(client, Items.GOLD_INGOT) == GOLD && lies(client, Items.GOLD_INGOT, BOT_HOME) == 0,
                client -> count(client, Items.GOLD_INGOT) + " in the inventory, " + places(client, Items.GOLD_INGOT, BOT_HOME), client -> onto(client, ENEMY, Items.GOLD_INGOT, BOT_HOME));
        step(steps, 500L, client -> check("mend-bot-has-seven-at-the-end", own(client) && everywhere(client, Items.DIAMOND) == 7, has(client, Items.DIAMOND) + ", " + state(client)));
        return limited(steps);
    }

    /** As TaczDevRounds.sit, without the long wait. */
    private static void sitDown(List<Step> steps, String side) {
        act(steps, 200L, side, ROOM);
        act(steps, 1_500L, "ready", "");
        step(steps, 700L, client -> { });
    }
}
