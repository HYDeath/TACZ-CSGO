package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.csgo.client.CsgoMatchEndScreen;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.csgo.client.CsgoRoomState;
import com.tacz.guns.csgo.client.CsgoRulesScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static cn.sh1rocu.tacz.client.TaczDevRounds.*;
import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * What was mended in the team deathmatch: roles mendtdm (host, T), botmendtdm (CT) and matemendtdm1 (watches first, then CT).
 * First room: the preparation time, a fall at 100%, a door, a watcher who changes to a side. Second room: a fall at 0%, and
 * the kill that ends the match. Two rooms, as the rules of a room are locked once its match runs. A deathmatch ends at 50 kills
 * at the least, so the test plugin gives the first ones and the last six are shots.
 * No gate of this class ends the script: what does not come is a check that fails, and once the time is over all gates open.
 */
final class TaczDevMendTdm {
    private static final String AK = "cs2_wt:ak47";
    /** Only when the AK has no rounds left: the shop does not sell a second one. */
    private static final String AWP = "cs2_wt:awp";
    private static final int KNIFE_SLOT = 2;
    private static final int KILLS = 50;
    /** From here on only the enemy is shot, so that he is the last one. The score on the client is a moment old: three kills of room. */
    private static final int SPARES_THE_MATE = KILLS - 3;

    /** Outside of the map, on the floor of prepare(). */
    private static final double[] MATE_HOME = {28.5, 0, 0.5};
    private static final double[] BOT_HOME = {30.5, 0, 3.5};
    /** Where every new life goes, in front of the gun. */
    private static final double[] BOT_PLACE = {-1.5, 0, -2.5};
    private static final double[] MATE_PLACE = {2.5, 0, -2.5};

    /** From the moment everybody is there until all gates open, on every client. */
    private static final long LAST = 275_000L;
    private static final long KILLS_UNTIL = 245_000L;
    /** What the host needs from there to "mendtdm-set". The others begin to count at that mark. */
    private static final long BUILDING = 26_000L;

    /** 250 units per second, the knife in CS2. */
    private static final double KNIFE_SPEED = 6.35;
    private static final double FALL = 10.0;

    private static long begin;
    // The gate that was asked last
    private static boolean met;
    private static long started;
    private static long took;

    private static float before;
    private static Vec3 spot;
    private static int fromTick;
    private static double fromWay;
    private static double speed;

    private static boolean inAir;
    private static boolean died;
    private static double highest;
    private static float lowest;
    private static long landed;

    private static boolean doorThere;
    private static boolean doorOpen;

    private static String mate = "";
    private static final long[] seen = new long[2];
    private static long nextShot;
    private static long nextReload;
    private static long emptySince;
    private static long shotAt;
    private static int shots;
    private static int shownScore;
    private static long huntSince;

    private static boolean watched;
    private static long switched;
    private static boolean fought;

    private static boolean wasDead;
    private static long diedAt;
    private static long endedAt;
    private static long aliveSince;
    private static long nextMove;
    private static int deaths;
    private static int pages;
    private static boolean killedLast;

    private TaczDevMendTdm() {}

    // ── Small helpers ──

    private static long now() { return System.currentTimeMillis(); }

    private static boolean over() { return begin != 0L && now() - begin > LAST; }

    /** Waits for something, but never longer than this, and goes on in any case: {@code then} looks at {@link #met}. */
    private static void await(List<Step> steps, String label, long most, Predicate<Minecraft> cond, Consumer<Minecraft> meanwhile, Consumer<Minecraft> then) {
        step(steps, 0L, client -> { met = false; took = 0L; started = now(); });
        steps.add(new Step(0L, client -> {
            if (!met) log("mendtdm-" + label + " has not come after " + took + " ms" + (over() ? ", the time of the script is over" : ""));
            then.accept(client);
        }, "mendtdm-" + label, client -> {
            met = cond.test(client);
            took = now() - started;
            return met || took > most || over();
        }, most + 600_000L, meanwhile));
    }

    /** A pause that is left out once the time is over. */
    private static void later(List<Step> steps, long delay, Consumer<Minecraft> action) {
        step(steps, 0L, client -> started = now());
        steps.add(new Step(0L, action, "mendtdm-pause", client -> now() - started >= delay || over(), delay + 600_000L, null));
    }

    /** A mark with something in it: the one who waits can ask for it without a gate that ends the script. */
    private static void say(List<Step> steps, String name) { step(steps, 0L, client -> { tell("mendtdm-" + name, "yes"); log("says " + name); }); }

    private static boolean said(String name) { return !told("mendtdm-" + name).isEmpty(); }

    private static void hear(List<Step> steps, String name, long most) { await(steps, "hears-" + name, most, client -> said(name), null, client -> { }); }

    private static void place(String who, double x, double y, double z, float yaw, float pitch) {
        consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f %.1f %.1f", who, baseX + x, baseY + y, baseZ + z, yaw, pitch));
    }

    private static boolean live() { return matchActive() && CsgoMatchHudState.tdm() && "LIVE".equals(CsgoMatchHudState.phase()); }

    private static boolean freeze() { return matchActive() && CsgoMatchHudState.tdm() && "FREEZE".equals(CsgoMatchHudState.phase()); }

    private static CsgoMatchEndScreen.Result result() { return (CsgoMatchEndScreen.Result) secret(CsgoMatchEndScreen.class, null, "last"); }

    private static String score() { return CsgoMatchHudState.tScore() + " : " + CsgoMatchHudState.ctScore() + " " + CsgoMatchHudState.phase(); }

    private static double fromBase(Minecraft client) { return client.player.position().distanceTo(new Vec3(baseX, baseY, baseZ)); }

    private static double from(Player who, double[] at) { return Math.hypot(who.getX() - baseX - at[0], who.getZ() - baseZ - at[2]); }

    private static boolean away(Player who, double[] at) { return from(who, at) > 1.5 || who.getY() > baseY + 2; }

    private static boolean home(Minecraft client, double[] at) { return own(client) && from(client.player, at) < 3.0; }

    /** Alive on the server's word and not only looking. */
    private static boolean stands(Minecraft client) { return !client.player.isDeadOrDying() && !client.player.isSpectator(); }

    private static void aimAt(Minecraft client, Player other, double height) {
        double dx = other.getX() - client.player.getX();
        double dy = other.getY() + height - client.player.getEyeY();
        double dz = other.getZ() - client.player.getZ();
        client.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
        client.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
    }

    // ── The door and the rule of the map ──

    private static BlockPos doorAt() { return new BlockPos(baseX + 6, baseY, baseZ - 9); }

    private static void lookAtTheDoor(Minecraft client) {
        var state = client.level.getBlockState(doorAt());
        doorThere = state.hasProperty(BlockStateProperties.OPEN);
        doorOpen = doorThere && state.getValue(BlockStateProperties.OPEN);
    }

    private static String door() { return doorThere ? doorOpen ? "open" : "closed" : "not there"; }

    /** The rule belongs to the map: only an admin sets it, and a room that is made after that has it. It is saved when the screen closes. */
    private static void doors(List<Step> steps, String name, int value) {
        command(steps, 500L, "csgo admin rules selftest");
        await(steps, "rules-of-the-map", 6_000L, client -> TaczClientAccess.screen(client) instanceof CsgoRulesScreen && CsgoRoomState.room() != null && CsgoRoomState.room().isMap(), null, client -> {
            if (met) arenaAction("rule_set", CsgoRoomState.room().scope() + "|doors|" + value);
        });
        step(steps, 1_500L, client -> {
            var room = CsgoRoomState.room();
            var rule = room == null || !room.isMap() ? null : room.rules().stream().filter(one -> one.key().equals("doors")).findFirst().orElse(null);
            check(name, rule != null && rule.value() == value, rule == null ? "no rules of the map" : "doors " + rule.value());
            client.player.closeContainer();
        });
    }

    // ── A fall ──

    /** Health lost in a fall on the 100-health scale at 100%, as Cs2FallDamage of YG-CSGOArena has it. */
    private static double cs2(double blocks) {
        double landing = Math.sqrt(2.0 * 800.0 * blocks / 0.0254);
        return landing <= 580.0 ? 0.0 : Math.max(1.0, Math.round((landing - 580.0) * 100.0 / (1024.0 - 580.0)));
    }

    private static double fell() { return inAir ? highest : 0.0; }

    private static double lost() { return before - lowest; }

    private static String fallen() {
        return String.format(Locale.ROOT, "fell %.1f blocks, health %.1f -> %.1f, lost %.1f, died %s; CS2 takes %.0f, vanilla %.0f",
                fell(), before, lowest, lost(), died, cs2(fell()), Math.max(0.0, fell() - 3.0));
    }

    /** The host falls onto the floor of the map. The lowest health counts: whoever dies is back with all of it. */
    private static void fall(List<Step> steps, String label, Consumer<Minecraft> then) {
        later(steps, 300L, client -> {
            before = lowest = client.player.getHealth();
            inAir = died = false;
            highest = 0.0;
            landed = 0L;
            place(HOST, -9.5, FALL, 0.5, 0, 0);
        });
        await(steps, label, 12_000L, client -> {
            double y = client.player.getY() - baseY;
            if (landed == 0L && y > FALL - 2.0) inAir = true;
            if (inAir && landed == 0L) highest = Math.max(highest, y);
            lowest = Math.min(lowest, client.player.getHealth());
            died |= client.player.isDeadOrDying();
            if (inAir && landed == 0L && (died || client.player.onGround() && y < 1.0)) landed = now();
            // The damage comes a moment after the landing
            return landed != 0L && now() - landed > 1_200L;
        }, null, then);
    }

    /** Ten points from the console, which go past nothing: whoever cannot be hurt by them would not be hurt by a fall either. */
    private static void hurt(List<Step> steps, String name) {
        later(steps, 300L, client -> { before = client.player.getHealth(); consoleNow("damage " + HOST + " 10"); });
        await(steps, "is-hurt", 4_000L, client -> client.player.getHealth() < before, null,
                client -> check(name, met, "health " + before + " -> " + client.player.getHealth() + " after " + took + " ms, " + CsgoMatchHudState.phase()));
    }

    // ── The host ──

    private static void runs(List<Step> steps, String number) {
        await(steps, "runs-" + number, 40_000L, client -> freeze() || live(), client -> arenaAction(matchActive() ? "refresh" : "start", ""),
                client -> check("mendtdm-the-deathmatch-runs-" + number, met, "after " + took + " ms, " + score()));
    }

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        // The clients come one after the other: the time counts from when all are there
        waitMark(steps, "botmendtdm-online", 400_000L);
        waitMark(steps, "matemendtdm1-online", 400_000L);
        step(steps, 0L, client -> begin = now());
        prepare(steps, "mendtdm", new String[]{"botmendtdm", "matemendtdm1"}, new String[]{ENEMY}, new double[][]{BOT_HOME});
        // The door beside the T spawn, and nothing in the way of whoever falls
        step(steps, 300L, client -> {
            var server = client.player.connection;
            server.sendCommand("fill " + (baseX - 11) + " " + baseY + " " + (baseZ - 1) + " " + (baseX - 8) + " " + (baseY + 13) + " " + (baseZ + 2) + " minecraft:air");
            server.sendCommand("setblock " + (baseX + 6) + " " + baseY + " " + (baseZ - 9) + " minecraft:oak_door[half=lower,facing=south]");
            server.sendCommand("setblock " + (baseX + 6) + " " + (baseY + 1) + " " + (baseZ - 9) + " minecraft:oak_door[half=upper,facing=south]");
        });
        doors(steps, "mendtdm-the-map-lets-doors-open", 1);
        firstRoom(steps);
        secondRoom(steps);

        // The map keeps its rules: back to what it was, also when the time is over
        step(steps, 0L, client -> begin = now());
        command(steps, 300L, "csgo admin close " + ROOM);
        step(steps, 500L, client -> client.player.connection.sendCommand("fill " + (baseX + 6) + " " + baseY + " " + (baseZ - 9) + " " + (baseX + 6) + " " + (baseY + 1) + " " + (baseZ - 9) + " minecraft:air"));
        doors(steps, "mendtdm-the-rule-of-the-map-is-off-again", 0);
        step(steps, 500L, client -> { });
        return steps;
    }

    private static void firstRoom(List<Step> steps) {
        create(steps, "TEAM_DEATHMATCH", KILLS, 0);
        TaczDevRooms.rules(steps, "mendtdm-rules-1", new Object[][]{{"freeze-time", 14}, {"fall-damage", 100}});
        say(steps, "room1");
        hear(steps, "bot-ready1", 60_000L);
        hear(steps, "mate-ready1", 30_000L);
        runs(steps, "1");

        // A. The preparation time
        await(steps, "freeze", 20_000L, client -> freeze(), client -> arenaAction("refresh", ""), client -> { });
        later(steps, 2_500L, client -> { arenaSelect(client, KNIFE_SLOT); client.player.setYRot(0.0f); client.player.setXRot(0.0f); });
        say(steps, "walks");
        later(steps, 400L, client -> {
            spot = client.player.position();
            before = client.player.getHealth();
            consoleNow("damage " + HOST + " 10");
            client.options.keyUp.setDown(true);
        });
        later(steps, 2_000L, client -> client.options.keyUp.setDown(false));
        // A second for the server to put him back
        later(steps, 1_000L, client -> {
            double went = client.player.position().distanceTo(spot);
            check("mendtdm-nobody-walks-in-the-preparation-time", freeze() && went <= 0.3, String.format(Locale.ROOT, "went %.2f blocks with the key held for 2 s, %s", went, CsgoMatchHudState.phase()));
            check("mendtdm-nobody-is-hurt-in-the-preparation-time", freeze() && client.player.getHealth() == before, "health " + before + " -> " + client.player.getHealth() + ", " + CsgoMatchHudState.phase());
        });
        say(steps, "walked");
        await(steps, "live-1", 25_000L, client -> live(), client -> arenaAction("refresh", ""), client -> check("mendtdm-the-preparation-time-ends", met, score()));
        later(steps, 400L, client -> { spot = client.player.position(); fromTick = 0; speed = 0.0; client.player.setYRot(0.0f); client.player.setXRot(0.0f); });
        // Without the first block, in which he only gets faster
        await(steps, "walk", 5_000L, client -> {
            client.options.keyUp.setDown(true);
            double way = client.player.position().distanceTo(spot);
            if (fromTick == 0 && way > 1.0) { fromTick = client.player.tickCount; fromWay = way; }
            if (fromTick == 0 || client.player.tickCount - fromTick < 16) return false;
            speed = (way - fromWay) / ((client.player.tickCount - fromTick) / 20.0);
            return true;
        }, null, client -> client.options.keyUp.setDown(false));
        later(steps, 1_000L, client -> {
            double went = client.player.position().distanceTo(spot);
            check("mendtdm-after-it-he-walks-at-normal-speed", Math.abs(speed - KNIFE_SPEED) < 1.0 && went > 4.0,
                    String.format(Locale.ROOT, "%.2f blocks per second with the knife, wanted %.2f; %.2f blocks away a second later", speed, KNIFE_SPEED, went));
        });
        hurt(steps, "mendtdm-after-it-he-can-be-hurt-again");

        // B. A fall at 100%
        fall(steps, "fall-100", client -> check("mendtdm-a-fall-costs-what-cs2-takes", met && fell() > FALL - 1.0 && !died && Math.abs(lost() - cs2(fell())) <= 4.0, fallen()));

        // C. The door
        put(steps, HOST, 6.5, 0, -10.5, 0, 30);
        later(steps, 1_300L, client -> {
            lookAtTheDoor(client);
            check("mendtdm-the-door-is-closed-at-the-start", doorThere && !doorOpen, door());
            BlockPos at = doorAt();
            client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(at).add(0.0, 0.0, -0.45), Direction.NORTH, at, false));
        });
        // Long enough for the server to take back what the client has only guessed
        later(steps, 1_500L, client -> {
            lookAtTheDoor(client);
            check("mendtdm-a-living-player-opens-the-door", live() && stands(client) && doorOpen, door() + ", " + where(client) + ", " + score());
            shot(client, "door");
        });

        hear(steps, "mate-left", 30_000L);
        step(steps, 0L, client -> lookAtTheDoor(client));
        command(steps, 100L, "csgo admin close " + ROOM);
        await(steps, "host-out-1", 20_000L, client -> !matchActive(), null, client -> { });
        later(steps, 2_500L, client -> {
            String was = door();
            boolean open = doorOpen;
            lookAtTheDoor(client);
            check("mendtdm-the-door-is-closed-when-the-room-is-closed", open && doorThere && !doorOpen, "before " + was + ", after " + door() + ", " + where(client));
        });
    }

    private static void secondRoom(List<Step> steps) {
        step(steps, 0L, client -> CsgoMatchEndScreen.clear());
        create(steps, "TEAM_DEATHMATCH", KILLS, 0);
        TaczDevRooms.rules(steps, "mendtdm-rules-2", new Object[][]{{"freeze-time", 1}, {"fall-damage", 0}});
        say(steps, "room2");
        hear(steps, "bot-ready2", 60_000L);
        hear(steps, "mate-ready2", 30_000L);
        runs(steps, "2");
        await(steps, "live-2", 20_000L, client -> live(), client -> arenaAction("refresh", ""), client -> { });

        // B. A fall at 0%, and that it was not because nothing can hurt him
        act(steps, 500L, "buy_item", AK);
        fall(steps, "fall-0", client -> check("mendtdm-a-fall-costs-nothing-with-the-rule-at-0", met && live() && fell() > FALL - 1.0 && !died && lost() == 0.0, fallen()));
        hurt(steps, "mendtdm-without-fall-damage-other-things-still-hurt");

        // E. Fifty kills, the last six of them real
        put(steps, HOST, 0.5, 0, -8.5, 0, 0);
        later(steps, 1_200L, client -> {
            int at = slot(client, AK);
            arenaSelect(client, at >= 0 ? at : 1);
            mate = told("mendtdm-mate-name");
            huntSince = now();
            // Fifty is the least a room can be set to; all but the last six are given to him
            consoleNow("maptest kills " + (KILLS - 6));
            log("hunts with " + gunIdAt(client, client.player.getInventory().getSelectedSlot()) + ", the mate is '" + mate + "'");
        });
        await(steps, "fifty-kills", KILLS_UNTIL, TaczDevMendTdm::hunt, null, client -> {
            var result = result();
            String what = (result == null ? "no result, " + score() : result.terrorists() + " : " + result.counterTerrorists() + ", winner " + result.winner()) + ", " + shots + " shots in " + (now() - huntSince) / 1000
                    + " s, the last one " + (now() - shotAt) + " ms ago";
            check("mendtdm-a-shot-ends-the-deathmatch", result != null && result.winner() == 0 && result.terrorists() == KILLS && now() - shotAt < 3_000L, what);
            tell("mendtdm-ended", result == null ? "no" : "yes");
        });
        // A match that nobody has won is not waited for
        step(steps, 0L, client -> { if (result() == null) client.player.connection.sendCommand("csgo admin close " + ROOM); });
        hear(steps, "bot-home", 45_000L);
        hear(steps, "mate-home", 10_000L);
    }

    /** Shoots whoever stands at his place and can be hurt: a new life cannot be for two seconds. */
    private static boolean hunt(Minecraft client) {
        if (result() != null) return true;
        long now = now();
        if (now - begin > KILLS_UNTIL) return true;
        int score = CsgoMatchHudState.tScore();
        if (score / 10 != shownScore / 10) log("kills " + score + " after " + (now - huntSince) / 1000 + " s, " + shots + " shots");
        shownScore = score;
        Player aim = null;
        long longest = Long.MAX_VALUE;
        for (int i = 0; i < 2; i++) {
            Player one = player(client, i == 0 ? ENEMY : mate);
            if (one == null || !one.isAlive() || one.isSpectator()) {
                seen[i] = 0L;
                continue;
            }
            if (seen[i] == 0L) seen[i] = now;
            if (i == 1 && score >= SPARES_THE_MATE || now - seen[i] < 2_000L || away(one, i == 0 ? BOT_PLACE : MATE_PLACE) || seen[i] >= longest) continue;
            aim = one;
            longest = seen[i];
        }
        var gun = IClientPlayerGunOperator.fromLocalPlayer(client.player);
        int rounds = heldRounds(client);
        if (rounds != 0) emptySince = 0L;
        else if (emptySince == 0L) emptySince = now;
        else if (now - emptySince > 7_000L) {
            // Reloading brings nothing any more
            emptySince = now;
            arenaAction("buy_item", AWP);
            return false;
        }
        if ((rounds == 0 || aim == null && rounds > 0 && rounds < 8) && now >= nextReload) {
            nextReload = now + 3_500L;
            gun.reload();
            return false;
        }
        if (aim == null || rounds == 0 || now < nextShot) return false;
        // Long enough for the kick of an AK to be gone: every shot is a first one, at the head
        nextShot = now + 600L;
        aimAt(client, aim, 1.55);
        var fired = gun.shoot();
        if (fired == com.tacz.guns.api.entity.ShootResult.SUCCESS) {
            shotAt = now;
            shots++;
        }
        return false;
    }

    // ── The others ──

    private static void arriveInTime(List<Step> steps, String role) {
        step(steps, 0L, client -> { if (role.startsWith("mate")) tell("mendtdm-mate-name", client.player.getScoreboardName()); });
        mark(steps, role + "-online");
        waitMark(steps, "mendtdm-set", 200_000L);
        step(steps, 0L, client -> begin = now() - BUILDING);
        sameBase(steps);
    }

    /** Every new life goes to the same place, and the end of the match is seen from the ground as well. */
    private static boolean victim(Minecraft client, double[] at) {
        long now = now();
        boolean dead = client.player.isDeadOrDying();
        if (dead && !wasDead) {
            diedAt = now;
            deaths++;
            pages = deathPages;
        }
        wasDead = dead;
        if (endedAt == 0L && result() != null) endedAt = now;
        // The health may come a moment after the result
        if (endedAt != 0L) return now - endedAt > 500L;
        if (told("mendtdm-ended").equals("no")) return true;
        if (dead || client.player.isSpectator() || !live()) {
            aliveSince = 0L;
            return false;
        }
        if (aliveSince == 0L) aliveSince = now;
        // The server puts him at the spawn of his side first
        if (now - aliveSince > 300L && now >= nextMove && away(client.player, at)) {
            nextMove = now + 1_200L;
            place(client.player.getScoreboardName(), at[0], at[1], at[2], 180, 0);
        }
        return false;
    }

    private static void isShot(List<Step> steps, String who, double[] at) {
        hear(steps, "room2", 200_000L);
        step(steps, 0L, client -> CsgoMatchEndScreen.clear());
        sit(steps, "join_ct");
        say(steps, who + "-ready2");
        await(steps, who + "-live-2", 90_000L, client -> live(), client -> arenaAction("refresh", ""), client -> { });
        await(steps, who + "-is-shot", LAST, client -> victim(client, at), null, client -> {
            killedLast = endedAt != 0L && diedAt > endedAt - 1_500L;
            log("died " + deaths + " times, the match ended " + (endedAt != 0L) + ", killed by the last kill " + killedLast + ", " + where(client));
        });
    }

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        arriveInTime(steps, "botmendtdm");
        hear(steps, "room1", 60_000L);
        sit(steps, "join_ct");
        say(steps, "bot-ready1");

        // The place of the host as the server tells it to somebody else. He may be hidden behind the edge of the platform: then there is nothing to say.
        hear(steps, "walks", 90_000L);
        step(steps, 0L, client -> { Player host = player(client, HOST); spot = host == null ? null : host.position(); });
        hear(steps, "walked", 20_000L);
        step(steps, 0L, client -> {
            Player host = player(client, HOST);
            if (spot == null || host == null) log("NOT MEASURED: the enemy does not see the host in the preparation time");
            else check("mendtdm-the-enemy-sees-him-stand-still-too", freeze() && host.position().distanceTo(spot) <= 0.3,
                    String.format(Locale.ROOT, "%.2f blocks, %s", host.position().distanceTo(spot), CsgoMatchHudState.phase()));
        });

        isShot(steps, "bot", BOT_PLACE);
        // E. On his feet for the result. The client of the script presses the button only on the page of the game, which comes after five seconds.
        await(steps, "stands-again", 5_000L, client -> stands(client) && fromBase(client) < 60.0, null, client -> {
            long lay = diedAt == 0L ? -1L : now() - diedAt;
            check("mendtdm-whoever-dies-last-stands-within-four-seconds", killedLast && met && lay <= 5_500L && deathPages == pages && matchActive(),
                    "killed by the last kill " + killedLast + ", stands " + met + " after " + lay + " ms, pages of the game " + (deathPages - pages) + ", " + where(client) + ", " + score());
        });
        later(steps, 3_000L, client -> {
            check("mendtdm-he-sees-the-result-on-the-map", killedLast && stands(client) && fromBase(client) < 60.0 && result() != null && matchActive(),
                    String.format(Locale.ROOT, "killed by the last kill %s, %.1f blocks from the base, result shown %s, %s, %s", killedLast, fromBase(client), result() != null, where(client), score()));
            shot(client, "result");
        });
        await(steps, "bot-home", 30_000L, client -> home(client, BOT_HOME), null,
                client -> check("mendtdm-after-the-result-he-is-home-with-his-diamonds", killedLast && met, "killed by the last kill " + killedLast + ", home " + met + " after " + took + " ms, " + where(client) + ", match " + matchActive()));
        say(steps, "bot-home");
        return steps;
    }

    static List<Step> mateSteps() {
        List<Step> steps = new ArrayList<>();
        arriveInTime(steps, "matemendtdm1");
        // What prepare() does for the others: his name is only known here
        step(steps, 100L, client -> consoleNow("gamemode survival " + client.player.getScoreboardName()));
        step(steps, 100L, client -> consoleNow("clear " + client.player.getScoreboardName()));
        step(steps, 400L, client -> consoleNow("give " + client.player.getScoreboardName() + " minecraft:diamond 7"));
        step(steps, 300L, client -> place(client.player.getScoreboardName(), MATE_HOME[0], MATE_HOME[1], MATE_HOME[2], 0, 0));
        await(steps, "mate-is-set", 8_000L, client -> home(client, MATE_HOME), null, client -> check("mendtdm-the-watcher-has-seven-diamonds-before", met, where(client)));

        // D. A watcher who chooses a side
        hear(steps, "room1", 60_000L);
        act(steps, 1_000L, "spectate", ROOM);
        step(steps, 2_000L, client -> { });
        say(steps, "mate-ready1");
        await(steps, "mate-watches", 90_000L, client -> live() && client.player.isSpectator(), client -> arenaAction("refresh", ""), client -> { });
        later(steps, 1_500L, client -> {
            watched = live() && client.player.isSpectator();
            check("mendtdm-he-watches-first", watched, where(client) + ", " + score());
            switched = now();
            arenaAction("team_ct", "");
        });
        await(steps, "mate-fights", 5_000L, client -> stands(client) && client.gameMode.getPlayerMode() == net.minecraft.world.level.GameType.ADVENTURE && CsgoMatchHudState.isCounterTerrorist(client.player.getUUID()), null, client -> {
            fought = watched && met && live();
            check("mendtdm-a-watcher-who-chooses-a-side-fights-at-once", fought, "watched before " + watched + ", on the field " + met + " after " + (now() - switched) + " ms, CT "
                    + CsgoMatchHudState.isCounterTerrorist(client.player.getUUID()) + ", " + where(client) + ", " + score());
        });
        // Slots of a match; before it he has only the diamonds in the first one
        await(steps, "mate-is-armed", 3_000L, client -> stands(client) && (IGun.getIGunOrNull(client.player.getInventory().getItem(1)) != null || !client.player.getInventory().getItem(KNIFE_SLOT).isEmpty()), null,
                client -> check("mendtdm-and-has-a-gun-or-a-knife", watched && met && now() - switched <= 6_000L, "after " + (now() - switched) + " ms: pistol '" + gunIdAt(client, 1) + "', knife '"
                        + client.player.getInventory().getItem(KNIFE_SLOT) + "', health " + client.player.getHealth() + ", " + where(client)));
        later(steps, 1_500L, client -> client.player.connection.sendCommand("csgo leave"));
        await(steps, "mate-leaves", 15_000L, client -> home(client, MATE_HOME), null, client -> check("mendtdm-after-leaving-he-has-his-seven-diamonds", fought && met,
                "had fought " + fought + ", home " + met + " after " + took + " ms, " + where(client) + ", match " + matchActive()));
        say(steps, "mate-left");

        isShot(steps, "mate", MATE_PLACE);
        await(steps, "mate-home", 30_000L, client -> home(client, MATE_HOME), null, client -> check("mendtdm-the-other-one-is-home-with-his-diamonds-too", met, "after " + took + " ms, " + where(client) + ", match " + matchActive()));
        say(steps, "mate-home");
        return steps;
    }
}
