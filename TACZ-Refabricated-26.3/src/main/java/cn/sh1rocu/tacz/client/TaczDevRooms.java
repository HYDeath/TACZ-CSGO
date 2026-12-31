package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.client.input.BombDefuseClient;
import com.tacz.guns.csgo.client.CsgoAdminScreen;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoCalls;
import com.tacz.guns.csgo.client.CsgoMatchEndScreen;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.csgo.client.CsgoPage;
import com.tacz.guns.csgo.client.CsgoRadar;
import com.tacz.guns.csgo.client.CsgoRoomState;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * Rooms, the lobby and room rules. Roles rooms, materooms1 and botrooms: help, joining and refusals, the rules page,
 * then one match to three with many rules changed (T: the host, CT: the other two). Roles rooms2, materooms2 and botrooms2:
 * a sniper room with the straight C4, a pistol room and the admin buttons that ask twice (the map is deleted at the very end).
 */
final class TaczDevRooms {
    private static final String ROOM = "roomsroom";
    private static final String OTHER = "roomsother";
    private static final String SNIPERS = "roomsroomb";
    private static final String PISTOLS = "roomsroomc";
    private static final String MAP = "selftest";
    private static final String HOST = "TaczSelfCheck";
    private static final String MATE = TaczDevSelfCheck.mate("materooms1");
    private static final String MATE2 = TaczDevSelfCheck.mate("materooms2");
    private static final String ENEMY = "TaczBot";
    private static final String HE = "lrtactical:m67";
    private static final String FIRE = "lrtactical:incendiary_grenade";
    private static final String C4 = "lrtactical:c4";
    private static final int C4_SLOT = 6;

    private static boolean met;
    private static long until;
    private static long clock;
    private static long took;
    private static boolean halfSeen;
    private static boolean inBox;
    private static int money;
    private static float health;
    private static int from;
    private static int to;
    /** Tick and place, for the log. */
    private static final StringBuilder way = new StringBuilder();
    private static double fromX;
    private static double toX;
    private static double startY;

    private TaczDevRooms() {}

    // ── Small helpers ──

    /** Waits for what is tested without ending the script: the check fails when it has not come in time. */
    private static void soon(List<Step> steps, String name, long most, Predicate<Minecraft> cond, Function<Minecraft, String> detail) {
        steps.add(new Step(0L, client -> { met = false; until = System.currentTimeMillis() + most; }));
        steps.add(new Step(0L, client -> check(name, met, detail.apply(client)), name,
                client -> (met = cond.test(client)) || System.currentTimeMillis() > until, most + 60_000L,
                client -> arenaAction(matchActive() ? "refresh" : "lobby", "")));
    }

    private static void later(List<Step> steps, long delay, String name, Predicate<Minecraft> cond, Function<Minecraft, String> detail) {
        steps.add(new Step(delay, client -> check(name, cond.test(client), detail.apply(client))));
    }

    private static void round(List<Step> steps, int round, String phase, boolean host) {
        steps.add(new Step(0L, client -> log("reached round " + round + " " + phase), "rooms-r" + round + "-" + phase, client -> {
            halfSeen |= CsgoCalls.state().now() == CsgoCalls.Break.HALF_TIME;
            return matchActive() && CsgoMatchHudState.roundNumber() == round && phase.equals(CsgoMatchHudState.phase());
        }, 150_000L, client -> arenaAction(host && round == 1 && !matchActive() ? "start" : "refresh", "")));
    }

    private static CsgoRoomState.Member mine(Minecraft client) {
        var room = CsgoRoomState.room();
        return room == null ? null : room.members().stream().filter(member -> member.id().equals(client.player.getUUID())).findFirst().orElse(null);
    }

    private static boolean onSide(Minecraft client, int side) {
        var member = mine(client);
        return member != null && member.side() == side;
    }

    private static String roomNow(Minecraft client) {
        var room = CsgoRoomState.room();
        var member = mine(client);
        return room == null ? "no room" : room.title() + ", side " + (member == null ? "none" : member.side() + ", ready " + member.ready());
    }

    private static CsgoBuyClientState.RoomEntry listed(String name) {
        return CsgoBuyClientState.rooms().stream().filter(room -> !room.isTemplate() && room.name().equals(name)).findFirst().orElse(null);
    }

    private static boolean mapListed() {
        return CsgoBuyClientState.rooms().stream().anyMatch(room -> room.isTemplate() && room.id().equals(MAP));
    }

    private static CsgoRoomState.Rule ruleOf(String key) {
        var room = CsgoRoomState.room();
        return room == null ? null : room.rules().stream().filter(rule -> rule.key().equals(key)).findFirst().orElse(null);
    }

    /** The same request as the rules page sends, straight to the value that is wanted. The page must be open. */
    private static void set(List<Step> steps, String key, int value) {
        steps.add(new Step(200L, client -> {
            var room = CsgoRoomState.room();
            if (room != null) arenaAction("rule_set", room.scope() + "|" + key + "|" + value);
        }));
    }

    static void rules(List<Step> steps, String name, Object[][] wanted) {
        openRules(steps);
        for (Object[] rule : wanted) set(steps, (String) rule[0], (Integer) rule[1]);
        steps.add(new Step(1_700L, client -> {
            List<String> wrong = new ArrayList<>();
            for (Object[] rule : wanted) {
                var now = ruleOf((String) rule[0]);
                if (now == null || now.value() != (Integer) rule[1]) wrong.add(rule[0] + "=" + (now == null ? "missing" : now.value()));
            }
            check(name, wrong.isEmpty(), "not set: " + wrong);
            client.player.closeContainer();
        }));
    }

    private static void put(List<Step> steps, long delay, String who, double x, double y, double z, int yaw) {
        steps.add(new Step(delay, client -> place(who, x, y, z, yaw)));
    }

    private static void place(String who, double x, double y, double z, int yaw) {
        consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f %d 0", who, baseX + x, baseY + y, baseZ + z, yaw));
    }

    private static void look(Minecraft client, double x, double y, double z) {
        double dx = baseX + x - client.player.getX();
        double dy = baseY + y - client.player.getEyeY();
        double dz = baseZ + z - client.player.getZ();
        client.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
        client.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz))));
    }

    /** Somebody who has not moved is not at the keyboard, and drops the C4. */
    private static void wiggle(List<Step> steps) {
        steps.add(new Step(500L, client -> client.player.setYRot(client.player.getYRot() + 20.0f)));
        steps.add(new Step(200L, client -> client.player.setYRot(client.player.getYRot() - 20.0f)));
    }

    /** Sixteen blocks with the knife along the edge of the map. Every tick is in the log with all that could slow him. */
    private static void run(List<Step> steps, String name) {
        put(steps, 200L, HOST, -12.0, 0, -13.0, -90);
        steps.add(new Step(800L, client -> arenaSelect(client, 2)));
        steps.add(new Step(1_500L, client -> { from = 0; to = 0; way.setLength(0); clock = System.currentTimeMillis(); }));
        soon(steps, name + "-ran-the-line", 10_000L, client -> {
            client.player.setYRot(-90.0f);
            client.player.setXRot(0.0f);
            double x = client.player.getX() - baseX;
            if (to == 0) way.append(String.format(Locale.ROOT, " %d/%dms:%.2f%s%s%s", client.player.tickCount, System.currentTimeMillis() - clock, x,
                    client.player.isSprinting() ? "s" : "", client.player.horizontalCollision ? "!" : "", client.player.onGround() ? "" : "^"));
            if (from == 0 && x > -9.0) { from = client.player.tickCount; fromX = x; }
            if (to == 0 && x > 7.0) { to = client.player.tickCount; toX = x; }
            client.options.keyUp.setDown(to == 0);
            return to != 0;
        }, client -> "x " + (client.player.getX() - baseX));
        steps.add(new Step(0L, client -> {
            client.options.keyUp.setDown(false);
            double speed = to > from ? (toX - fromX) / ((to - from) / 20.0) : 0.0;
            var walk = client.player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
            log("ran:" + way);
            log("ran with speed " + walk.getValue() + " of " + walk.getBaseValue() + " by " + walk.getModifiers() + ", food " + client.player.getFoodData().getFoodLevel()
                    + ", health " + client.player.getHealth() + ", effects " + client.player.getActiveEffects() + ", in the hand " + client.player.getMainHandItem()
                    + String.format(Locale.ROOT, ", measured from %.2f to %.2f in %d ticks", fromX, toX, to - from));
            check(name, Math.abs(speed - 9.53) < 0.7, String.format(Locale.ROOT, "%.2f blocks per second with the knife, 100%% is 6.35", speed));
        }));
    }

    private static boolean carries(Minecraft client) { return isThrowable(client.player.getInventory().getItem(C4_SLOT), C4); }

    private static void plant(List<Step> steps, String who) {
        steps.add(new Step(300L, client -> { if (carries(client)) place(who, 13.5, 0, 0.5, 0); }));
        steps.add(new Step(800L, client -> { if (carries(client)) arenaSelect(client, C4_SLOT); }));
        steps.add(new Step(1_800L, client -> {
            clock = System.currentTimeMillis();
            if (carries(client)) com.tacz.guns.network.NetworkHandler.sendToServer(new com.tacz.guns.compat.lrtactical.ClientMessageBombPlant(0));
        }));
    }

    /** Holds the use key on the C4 at site A and measures until the client lets it count as done. */
    private static void defuse(List<Step> steps, String name, long least, long most) {
        put(steps, 300L, ENEMY, 13.5, 0, 2.0, 180);
        steps.add(new Step(1_000L, client -> look(client, 13.5, 0.1, 0.5)));
        steps.add(new Step(800L, client -> {
            clock = System.currentTimeMillis();
            took = -1L;
            client.options.keyInventory.setDown(true);
        }));
        later(steps, 700L, name + "-is-running", client -> BombDefuseClient.isHolding(), client -> "bomb planted " + CsgoMatchHudState.bombPlanted());
        soon(steps, name + "-ends", 20_000L, client -> !BombDefuseClient.isHolding(), client -> "");
        steps.add(new Step(0L, client -> {
            took = System.currentTimeMillis() - clock;
            client.options.keyInventory.setDown(false);
            check(name, took >= least && took <= most, took + " ms, wanted " + least + " to " + most);
        }));
    }

    private static void throwAtOwnFeet(List<Step> steps, String grenade) {
        steps.add(new Step(300L, client -> {
            arenaSelect(client, throwableSlot(client, grenade));
            client.player.setXRot(90.0f);
        }));
        steps.add(new Step(1_600L, client -> {
            client.player.setXRot(90.0f);
            health = client.player.getHealth();
            check("rooms-" + (grenade.equals(HE) ? "he" : "incendiary") + "-thrown", isThrowable(client.player.getMainHandItem(), grenade) && throwHeld(client),
                    "held " + client.player.getMainHandItem());
        }));
    }

    private static boolean has(Minecraft client, net.minecraft.world.item.Item item) {
        for (int i = 0; i < client.player.getInventory().getContainerSize(); i++) if (client.player.getInventory().getItem(i).is(item)) return true;
        return false;
    }

    private static void noEmerald(List<Step> steps) {
        later(steps, 500L, "rooms-no-emerald-with-the-mod", client -> matchActive() && !has(client, Items.EMERALD), client -> "");
    }

    private static CsgoMatchEndScreen.Result result() {
        return (CsgoMatchEndScreen.Result) secret(CsgoMatchEndScreen.class, null, "last");
    }

    private static CsgoRadar.State radar() { return (CsgoRadar.State) call(CsgoRadar.class, "state"); }

    private static int mates() { return ((Map<?, ?>) call(CsgoRadar.class, "mates")).size(); }

    private static String score() { return CsgoMatchHudState.tScore() + " : " + CsgoMatchHudState.ctScore(); }

    private static void out(List<Step> steps, String name) {
        soon(steps, name, 45_000L, client -> !matchActive(), client -> "still in the match " + matchActive());
    }

    // ── First set: lobby, rules page and a match to three ──

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo admin close " + OTHER);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        waitMark(steps, "materooms1-online", 400_000L);
        waitMark(steps, "botrooms-online", 400_000L);
        mark(steps, "rooms-map");

        // C-019, C-020: help and the tutorial pages of an admin
        command(steps, 500L, "csgo help");
        later(steps, 2_000L, "rooms-help-text", client -> heard("已迁移到 TACZ 图形界面") && heard("打开竞技大厅") && heard("/csgo gui"), client -> "");
        later(steps, 0L, "rooms-help-tells-an-admin-of-the-admin-commands", client -> heard("命令入口仍可用"), client -> "");
        command(steps, 300L, "csgo help reload");
        later(steps, 2_000L, "rooms-tutorial-reload", client -> heard("教程已热重载，共 5 页"), client -> "");
        command(steps, 300L, "csgo admin help");
        later(steps, 2_000L, "rooms-admin-tutorial-page-1", client -> heard("[管理教程]") && heard("1/2"), client -> "");
        command(steps, 300L, "csgo admin help 2");
        later(steps, 2_000L, "rooms-admin-tutorial-page-2", client -> heard("2/2"), client -> "");
        command(steps, 300L, "csgo admin help 9");
        later(steps, 2_000L, "rooms-admin-tutorial-no-page-9", client -> heard("没有第 9 页"), client -> "");
        console(steps, 300L, "deop " + ENEMY);
        mark(steps, "rooms-deopped");
        waitMark(steps, "rooms-bot-help", 60_000L);
        console(steps, 300L, "op " + ENEMY);
        mark(steps, "rooms-opped");

        // C-009: a room of two that is full takes nobody
        mark(steps, "rooms-make-other");
        waitMark(steps, "rooms-other-full", 60_000L);
        act(steps, 500L, "join_t", OTHER);
        soon(steps, "rooms-a-full-room-takes-nobody", 8_000L, client -> heard("房间已满") && CsgoRoomState.room() == null
                && listed(OTHER) != null && listed(OTHER).players() == 2, client -> roomNow(client) + ", " + listed(OTHER));
        mark(steps, "rooms-full-seen");
        waitMark(steps, "rooms-other-free", 60_000L);

        act(steps, 1_000L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|4|3|0|false|true|true|" + MAP);
        act(steps, 1_500L, "team_t", "");

        // C-015: not a second room, and not into another one
        act(steps, 1_500L, "create_room", "roomssecond|roomssecond|DEFUSAL|2|4|3|0|false|true|true|" + MAP);
        // The answer is the message of one snapshot: nothing else may be asked for before it is read.
        later(steps, 1_500L, "rooms-no-second-room-of-ones-own", client -> CsgoBuyClientState.message().contains("你已经在一个房间中"),
                client -> "message '" + CsgoBuyClientState.message() + "'");
        act(steps, 500L, "join_t", OTHER);
        act(steps, 2_000L, "lobby", "");
        later(steps, 1_500L, "rooms-not-into-two-rooms", client -> heard("你已经在一个比赛房间中了") && listed("roomssecond") == null
                && CsgoRoomState.room() != null && CsgoRoomState.room().title().equals(ROOM), TaczDevRooms::roomNow);
        mark(steps, "rooms-other-leave");

        // Joining by command, then the mate, then a third on a full side; ready and not ready
        mark(steps, "rooms-room");
        waitMark(steps, "rooms-lobby-done", 200_000L);
        act(steps, 500L, "start", "");
        later(steps, 2_500L, "rooms-no-start-while-somebody-is-not-ready", client -> heard("还有选手未准备：" + MATE) && !matchActive(), client -> "match " + matchActive());

        // C-035 before, C-510: single reset, reset all, mid-join
        act(steps, 500L, "lobby", "");
        later(steps, 1_500L, "rooms-unchanged-room-has-the-official-reward", client -> listed(ROOM) != null && listed(ROOM).officialReward()
                && CsgoRoomState.room() != null && !CsgoRoomState.room().note().contains("没有官方奖励"),
                client -> listed(ROOM) + ", note '" + (CsgoRoomState.room() == null ? "" : CsgoRoomState.room().note()) + "'");
        openRules(steps);
        ruleClicks(steps, "起始生命", true, false, 2);
        ruleClicks(steps, "摔落伤害", false, false, 2);
        later(steps, 1_700L, "rooms-two-rules-changed", client -> "120".equals(ruleText("起始生命")) && "80%".equals(ruleText("摔落伤害")),
                client -> ruleText("起始生命") + ", " + ruleText("摔落伤害"));
        steps.add(new Step(300L, client -> press(client, "起始生命 ")));
        later(steps, 1_700L, "rooms-reset-one-rule-only", client -> "100".equals(ruleText("起始生命")) && "80%".equals(ruleText("摔落伤害"))
                && ruleOf("start-health") != null && !ruleOf("start-health").own(), client -> ruleText("起始生命") + ", " + ruleText("摔落伤害"));
        ruleClicks(steps, "起始生命", true, false, 2);
        steps.add(new Step(1_700L, client -> press(client, "全部恢复默认")));
        later(steps, 1_700L, "rooms-reset-all-rules", client -> "100".equals(ruleText("起始生命")) && "100%".equals(ruleText("摔落伤害"))
                && !ruleOf("start-health").own() && !ruleOf("fall-damage").own(),
                client -> ruleText("起始生命") + ", " + ruleText("摔落伤害"));
        // C-633: this map has 70 s; the first press goes back to those, the next one to CS2
        ruleClicks(steps, "回合时间", true, false, 2);
        later(steps, 1_700L, "rooms-round-time-changed", client -> ruleOf("round-time") != null && ruleOf("round-time").value() == 80, client -> ruleText("回合时间"));
        steps.add(new Step(300L, client -> press(client, "回合时间 ")));
        later(steps, 1_700L, "rooms-reset-goes-to-the-map-first", client -> ruleOf("round-time") != null && ruleOf("round-time").value() == 70, client -> ruleText("回合时间"));
        steps.add(new Step(300L, client -> press(client, "回合时间 ")));
        later(steps, 1_700L, "rooms-reset-goes-to-cs2-next", client -> ruleOf("round-time") != null && ruleOf("round-time").value() == 115, client -> ruleText("回合时间"));
        steps.add(new Step(300L, client -> press(client, "全部恢复默认")));
        later(steps, 1_700L, "rooms-reset-all-goes-to-the-map", client -> ruleOf("round-time") != null && ruleOf("round-time").value() == 70, client -> ruleText("回合时间"));
        steps.add(new Step(300L, client -> press(client, "比赛中途加入 ")));
        later(steps, 1_700L, "rooms-mid-join-off", client -> CsgoRoomState.room() != null && !CsgoRoomState.room().midJoin(), TaczDevRooms::roomNow);
        steps.add(new Step(300L, client -> press(client, "比赛中途加入 ")));
        later(steps, 1_700L, "rooms-mid-join-on-again", client -> CsgoRoomState.room() != null && CsgoRoomState.room().midJoin(), TaczDevRooms::roomNow);
        steps.add(new Step(300L, client -> client.player.closeContainer()));

        rules(steps, "rooms-rules-set", new Object[][]{{"rounds-to-win", 3}, {"warmup", 0}, {"round-time", 115}, {"start-money", 1500}, {"max-money", 2000}, {"buy-time", 5},
                {"plant-time", 60}, {"defuse-time", 70}, {"defuse-kit-time", 30}, {"fall-damage", 50}, {"run-speed", 150}, {"round-end-time", 3},
                {"half-time", 0}, {"timeouts", 0}, {"surrender", 0}, {"vote-kick", 0}, {"team-damage-kick", 0}, {"overtime", 0}, {"team-names", 0},
                {"friendly-fire-grenades", 20}, {"self-damage", 0}, {"friendly-fire-other", 100}});
        act(steps, 500L, "lobby", "");
        later(steps, 1_500L, "rooms-changed-room-says-no-official-reward", client -> listed(ROOM) != null && !listed(ROOM).officialReward()
                && CsgoRoomState.room() != null && CsgoRoomState.room().note().contains("改过规则的房间没有官方奖励"),
                client -> listed(ROOM) + ", note '" + (CsgoRoomState.room() == null ? "" : CsgoRoomState.room().note()) + "'");
        mark(steps, "rooms-ruled");
        waitMark(steps, "rooms-mate-ready", 60_000L);
        waitMark(steps, "rooms-bot-ready", 60_000L);

        // Round 1: money, buy time, run speed, plant time
        round(steps, 1, "FREEZE", true);
        later(steps, 2_000L, "rooms-start-money-1500", client -> CsgoBuyClientState.balance() == 1500, client -> "balance " + CsgoBuyClientState.balance());
        later(steps, 0L, "rooms-changed-room-is-told-at-the-start", client -> heard("本房间改过规则，这场比赛没有官方奖励"), client -> "");
        later(steps, 0L, "rooms-no-timeouts-to-call", client -> CsgoCalls.state().timeouts()[0] == 0 && CsgoCalls.state().timeouts()[1] == 0 && !CsgoCalls.state().mayCall(),
                client -> "T " + CsgoCalls.state().timeouts()[0] + " CT " + CsgoCalls.state().timeouts()[1]);
        noEmerald(steps);
        round(steps, 1, "LIVE", true);
        wiggle(steps);
        buyStep(steps, "lrtactical:flash_grenade");
        later(steps, 1_500L, "rooms-can-buy-just-after-the-start", client -> CsgoBuyClientState.balance() == 1300, client -> "balance " + CsgoBuyClientState.balance());
        steps.add(new Step(5_000L, client -> arenaAction("buy_item", "lrtactical:flash_grenade")));
        act(steps, 800L, "refresh", "");
        later(steps, 1_200L, "rooms-buy-time-of-5-seconds-is-over", client -> CsgoBuyClientState.balance() == 1300,
                client -> "balance " + CsgoBuyClientState.balance() + ", message '" + CsgoBuyClientState.message() + "'");
        waitMark(steps, "rooms-bot-down", 60_000L);
        put(steps, 200L, ENEMY, -8.0, 0, 8.0, 180);
        put(steps, 200L, MATE, -6.0, 0, 8.0, 0);
        mark(steps, "rooms-he-ready");
        run(steps, "rooms-run-speed-150-percent");
        run(steps, "rooms-run-speed-150-percent-again");
        waitMark(steps, "rooms-he-done", 60_000L);
        plant(steps, HOST);
        later(steps, 4_200L, "rooms-plant-still-runs-after-4-seconds", client -> !CsgoMatchHudState.bombPlanted(), client -> "");
        soon(steps, "rooms-planted", 8_000L, client -> CsgoMatchHudState.bombPlanted(), client -> "");
        steps.add(new Step(0L, client -> {
            took = System.currentTimeMillis() - clock;
            check("rooms-plant-takes-6-seconds", CsgoMatchHudState.bombPlanted() && took >= 5_600 && took <= 8_000, took + " ms");
        }));
        mark(steps, "rooms-planted-1");
        soon(steps, "rooms-first-round-is-defused", 45_000L, client -> CsgoMatchHudState.ctScore() == 1, client -> score());

        // Round 2: the cap, the team damage, the fire, the pause after the round
        round(steps, 2, "FREEZE", true);
        later(steps, 1_500L, "rooms-money-stops-at-2000", client -> CsgoBuyClientState.balance() == 2000, client -> "balance " + CsgoBuyClientState.balance());
        put(steps, 200L, ENEMY, -8.0, 0, 8.0, 180);
        put(steps, 200L, MATE, -8.0, 0, 7.0, 0);
        mark(steps, "rooms-placed-2");
        round(steps, 2, "LIVE", true);
        wiggle(steps);
        waitMark(steps, "rooms-fire-seen", 90_000L);
        steps.add(new Step(500L, client -> {
            for (var face : CsgoMatchHudState.counterTerrorists()) if (face.alive()) consoleNow("kill " + face.name());
        }));
        soon(steps, "rooms-second-round-to-the-t", 15_000L, client -> CsgoMatchHudState.tScore() == 1, client -> score());
        steps.add(new Step(0L, client -> { clock = System.currentTimeMillis(); halfSeen = false; }));
        round(steps, 3, "FREEZE", true);
        steps.add(new Step(0L, client -> {
            took = System.currentTimeMillis() - clock;
            check("rooms-pause-after-the-round-3-seconds", took >= 2_000 && took <= 4_800, took + " ms from the score to the freeze time");
        }));

        // Round 3: no half-time
        later(steps, 2_000L, "rooms-no-half-time", client -> !halfSeen && !CsgoMatchHudState.isCounterTerrorist(client.player.getUUID()),
                client -> "half-time seen " + halfSeen);
        later(steps, 0L, "rooms-money-is-not-reset-without-half-time", client -> CsgoBuyClientState.balance() == 2000, client -> "balance " + CsgoBuyClientState.balance());
        round(steps, 3, "LIVE", true);
        wiggle(steps);
        plant(steps, HOST);
        soon(steps, "rooms-planted-again", 12_000L, client -> CsgoMatchHudState.bombPlanted(), client -> "");
        mark(steps, "rooms-planted-3");
        soon(steps, "rooms-third-round-is-defused", 45_000L, client -> CsgoMatchHudState.ctScore() == 2, client -> score());

        // Round 4: level at the end of regulation is a draw
        round(steps, 4, "LIVE", true);
        wiggle(steps);
        waitMark(steps, "rooms-surrender-seen", 60_000L);
        console(steps, 300L, "kill " + ENEMY);
        soon(steps, "rooms-level-score-is-a-draw", 30_000L, client -> result() != null && result().winner() == 2 && result().terrorists() == 2
                && result().counterTerrorists() == 2 && heard("平局"), client -> score() + ", " + result());
        later(steps, 0L, "rooms-draw-pays-nothing", client -> result() != null && result().own() != null && result().own().reward() == 0L, client -> String.valueOf(result()));
        out(steps, "rooms-draw-ends-the-match");
        command(steps, 3_000L, "csgo admin close " + ROOM);
        mark(steps, "rooms-over");
        return steps;
    }

    static List<Step> mateSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo leave");
        mark(steps, "materooms1-online");
        waitMark(steps, "rooms-map", 400_000L);
        sameBase(steps);
        waitMark(steps, "rooms-make-other", 120_000L);
        act(steps, 500L, "create_room", OTHER + "|" + OTHER + "|DEFUSAL|2|2|3|0|false|true|true|" + MAP);
        mark(steps, "rooms-other-made");
        waitMark(steps, "rooms-other-leave", 120_000L);
        act(steps, 200L, "leave", "");
        waitMark(steps, "rooms-join-t", 120_000L);
        act(steps, 500L, "join_t", ROOM);
        soon(steps, "rooms-second-player-joins-the-t", 8_000L, client -> onSide(client, 0), TaczDevRooms::roomNow);
        mark(steps, "rooms-mate-joined");

        // C-010, C-012
        waitMark(steps, "rooms-third-refused", 60_000L);
        act(steps, 500L, "team_ct", "");
        soon(steps, "rooms-switches-to-the-ct-in-the-room", 8_000L, client -> onSide(client, 1), TaczDevRooms::roomNow);
        act(steps, 500L, "team_t", "");
        soon(steps, "rooms-switches-back-to-the-t", 8_000L, client -> onSide(client, 0), TaczDevRooms::roomNow);
        act(steps, 500L, "ready", "");
        soon(steps, "rooms-ready-shows", 8_000L, client -> mine(client) != null && mine(client).ready(), TaczDevRooms::roomNow);
        act(steps, 500L, "unready", "");
        soon(steps, "rooms-unready-shows", 8_000L, client -> mine(client) != null && !mine(client).ready(), TaczDevRooms::roomNow);
        mark(steps, "rooms-lobby-done");

        waitMark(steps, "rooms-ruled", 200_000L);
        // The match has one terrorist, so that the C4 is the host's.
        act(steps, 500L, "team_ct", "");
        act(steps, 1_500L, "ready", "");
        mark(steps, "rooms-mate-ready");

        round(steps, 1, "FREEZE", false);
        later(steps, 1_500L, "rooms-mate-start-money-1500", client -> CsgoBuyClientState.balance() == 1500, client -> "balance " + CsgoBuyClientState.balance());
        noEmerald(steps);
        buyStep(steps, HE);
        round(steps, 1, "LIVE", false);
        waitMark(steps, "rooms-bot-waits-for-he", 90_000L);
        throwAtOwnFeet(steps, HE);
        mark(steps, "rooms-he-thrown");
        later(steps, 3_500L, "rooms-own-grenade-does-no-harm-at-0", client -> client.player.getHealth() == health && client.player.isAlive(),
                client -> health + " -> " + client.player.getHealth());
        mark(steps, "rooms-he-done");

        // Round 2: a heavy stab right after the start, then fire
        round(steps, 2, "FREEZE", false);
        later(steps, 1_500L, "rooms-mate-money-stops-at-2000", client -> CsgoBuyClientState.balance() == 2000, client -> "balance " + CsgoBuyClientState.balance());
        buyStep(steps, FIRE);
        steps.add(new Step(800L, client -> arenaSelect(client, 2)));
        waitMark(steps, "rooms-placed-2", 30_000L);
        round(steps, 2, "LIVE", false);
        steps.add(new Step(700L, client -> aimAtName(client, ENEMY)));
        steps.add(new Step(500L, client -> {
            aimAtName(client, ENEMY);
            com.tacz.guns.client.gameplay.KnifeGunClient.swing(com.tacz.guns.client.gameplay.KnifeGunClient.HEAVY);
        }));
        steps.add(new Step(400L, client -> { }));
        mark(steps, "rooms-stabbed");
        waitMark(steps, "rooms-stab-seen", 30_000L);
        later(steps, 2_000L, "rooms-team-damage-kick-off", client -> matchActive() && !heard("因为伤害队友被请出比赛")
                && CsgoMatchHudState.counterTerrorists().stream().anyMatch(face -> face.id().equals(client.player.getUUID())), client -> "match " + matchActive());
        throwAtOwnFeet(steps, FIRE);
        mark(steps, "rooms-fire-thrown");

        // Round 4: leaves, so that the other CT would be allowed to give up
        round(steps, 4, "FREEZE", false);
        command(steps, 500L, "csgo leave");
        out(steps, "rooms-mate-is-out");
        mark(steps, "rooms-mate-gone");
        waitMark(steps, "rooms-over", 300_000L);
        return steps;
    }

    private static void aimAtName(Minecraft client, String name) {
        for (var other : client.level.players()) {
            if (other == client.player || !other.getScoreboardName().equals(name)) continue;
            look(client, other.getX() - baseX, other.getY() + 1.2 - baseY, other.getZ() - baseZ);
        }
    }

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo leave");
        mark(steps, "botrooms-online");
        waitMark(steps, "rooms-map", 400_000L);
        sameBase(steps);

        // C-019: without op
        waitMark(steps, "rooms-deopped", 60_000L);
        command(steps, 2_000L, "csgo help");
        command(steps, 500L, "csgo help reload");
        command(steps, 500L, "csgo admin help");
        later(steps, 2_500L, "rooms-help-hides-the-admin-commands-without-op", client -> heard("打开竞技大厅") && !heard("命令入口仍可用"), client -> "");
        later(steps, 0L, "rooms-no-tutorial-reload-or-admin-pages-without-op", client -> heard("权限不足") && !heard("教程已热重载") && !heard("[管理教程]"), client -> "");
        mark(steps, "rooms-bot-help");
        waitMark(steps, "rooms-opped", 60_000L);

        waitMark(steps, "rooms-other-made", 120_000L);
        act(steps, 500L, "join_t", OTHER);
        soon(steps, "rooms-second-of-two-joins", 8_000L, client -> onSide(client, 0), TaczDevRooms::roomNow);
        mark(steps, "rooms-other-full");
        waitMark(steps, "rooms-full-seen", 60_000L);
        act(steps, 200L, "leave", "");
        gone(steps, "rooms-leaves-the-other-room");
        mark(steps, "rooms-other-free");

        // C-011
        waitMark(steps, "rooms-room", 120_000L);
        joinByCommand(steps, "csgo join " + ROOM + " T", "rooms-join-command-with-t", 0);
        command(steps, 500L, "csgo leave");
        gone(steps, "rooms-leave-command");
        joinByCommand(steps, "csgo join " + ROOM, "rooms-join-command-without-side-is-ct", 1);
        command(steps, 500L, "csgo leave");
        gone(steps, "rooms-leave-command-again");
        joinByCommand(steps, "csgo join " + ROOM + " CT", "rooms-join-command-with-ct", 1);
        command(steps, 500L, "csgo leave");
        gone(steps, "rooms-leave-command-third");

        // C-008: two on the T already
        mark(steps, "rooms-join-t");
        waitMark(steps, "rooms-mate-joined", 60_000L);
        act(steps, 500L, "join_t", ROOM);
        act(steps, 2_000L, "lobby", "");
        later(steps, 1_500L, "rooms-a-full-side-takes-nobody", client -> heard("该队伍已满（每队最多 2 人）") && CsgoRoomState.room() == null, TaczDevRooms::roomNow);
        act(steps, 500L, "join_ct", ROOM);
        soon(steps, "rooms-joins-the-other-side", 8_000L, client -> onSide(client, 1), TaczDevRooms::roomNow);
        act(steps, 500L, "ready", "");
        mark(steps, "rooms-third-refused");

        waitMark(steps, "rooms-ruled", 200_000L);
        act(steps, 1_000L, "ready", "");
        mark(steps, "rooms-bot-ready");

        // Round 1: names off, refused calls, fall damage, grenade on a teammate, defuse without a kit
        round(steps, 1, "FREEZE", false);
        later(steps, 1_500L, "rooms-bot-start-money-1500", client -> CsgoBuyClientState.balance() == 1500, client -> "balance " + CsgoBuyClientState.balance());
        noEmerald(steps);
        later(steps, 500L, "rooms-no-names-over-teammates", client -> radar() != null && !radar().names() && radar().radar() && mates() > 0,
                client -> radar() == null ? "no radar state" : "names " + radar().names() + ", radar " + radar().radar() + ", mates " + mates());
        steps.add(new Step(0L, client -> shot(client, "rooms_no_names")));
        command(steps, 200L, "csgo timeout");
        later(steps, 1_500L, "rooms-timeout-refused-at-0", client -> heard("这个房间不能暂停") && CsgoCalls.state().vote() == null
                && CsgoCalls.state().now() == CsgoCalls.Break.NONE, client -> String.valueOf(CsgoCalls.state().now()));
        command(steps, 200L, "csgo votekick " + MATE);
        later(steps, 1_500L, "rooms-vote-kick-off", client -> heard("这个房间不能投票踢人") && CsgoCalls.state().vote() == null && !CsgoCalls.state().mayKick(), client -> "");

        round(steps, 1, "LIVE", false);
        steps.add(new Step(300L, client -> startY = client.player.getY()));
        soon(steps, "rooms-walked-off-the-platform", 12_000L, client -> {
            boolean falling = client.player.getY() < startY - 0.5;
            client.player.setYRot(180.0f);
            client.player.setXRot(0.0f);
            client.options.keyUp.setDown(!falling);
            return client.player.onGround() && client.player.getY() < startY - 7.0;
        }, client -> "y " + client.player.getY() + " from " + startY);
        later(steps, 1_000L, "rooms-fall-damage-50-percent", client -> client.player.getHealth() > 84.0f && client.player.getHealth() < 87.0f,
                client -> "health " + client.player.getHealth() + ", 100% leaves 71");
        mark(steps, "rooms-bot-down");
        waitMark(steps, "rooms-he-ready", 60_000L);
        steps.add(new Step(1_000L, client -> health = client.player.getHealth()));
        mark(steps, "rooms-bot-waits-for-he");
        waitMark(steps, "rooms-he-thrown", 60_000L);
        later(steps, 3_500L, "rooms-teammate-grenade-20-percent", client -> health - client.player.getHealth() > 0.5f && health - client.player.getHealth() <= 22.0f,
                client -> health + " -> " + client.player.getHealth());
        waitMark(steps, "rooms-planted-1", 90_000L);
        defuse(steps, "rooms-defuse-without-kit-takes-7-seconds", 6_700, 8_700);

        // Round 2
        round(steps, 2, "FREEZE", false);
        later(steps, 1_500L, "rooms-bot-money-stops-at-2000", client -> CsgoBuyClientState.balance() == 2000, client -> "balance " + CsgoBuyClientState.balance());
        waitMark(steps, "rooms-stabbed", 60_000L);
        later(steps, 800L, "rooms-knife-on-a-teammate-at-100-percent", client -> client.player.isAlive() && !client.player.isSpectator() && client.player.getHealth() < 50.0f,
                client -> "health " + client.player.getHealth());
        steps.add(new Step(0L, client -> health = client.player.getHealth()));
        mark(steps, "rooms-stab-seen");
        waitMark(steps, "rooms-fire-thrown", 30_000L);
        soon(steps, "rooms-teammate-fire-burns", 10_000L, client -> client.player.isSpectator() || !client.player.isAlive() || client.player.getHealth() < health - 0.5f,
                client -> health + " -> " + client.player.getHealth());
        mark(steps, "rooms-fire-seen");

        // Round 3: with a kit
        round(steps, 3, "FREEZE", false);
        later(steps, 1_500L, "rooms-sides-stay-without-half-time", client -> CsgoMatchHudState.isCounterTerrorist(client.player.getUUID()), client -> "");
        buyStep(steps, "DEFUSE_KIT");
        waitMark(steps, "rooms-planted-3", 90_000L);
        defuse(steps, "rooms-defuse-with-kit-takes-3-seconds", 2_700, 4_500);

        // Round 4: a team that somebody has left, in a room without surrender
        waitMark(steps, "rooms-mate-gone", 120_000L);
        later(steps, 1_500L, "rooms-surrender-off-offers-none", client -> matchActive() && !CsgoCalls.state().maySurrender(),
                client -> "may " + CsgoCalls.state().maySurrender());
        command(steps, 200L, "csgo surrender");
        later(steps, 1_500L, "rooms-surrender-off-refused", client -> heard("这个房间不能投降") && CsgoCalls.state().vote() == null && matchActive(), client -> "");
        mark(steps, "rooms-surrender-seen");
        waitMark(steps, "rooms-over", 120_000L);
        return steps;
    }

    private static void joinByCommand(List<Step> steps, String text, String name, int side) {
        command(steps, 3_000L, text);
        soon(steps, name, 8_000L, client -> onSide(client, side), TaczDevRooms::roomNow);
    }

    private static void gone(List<Step> steps, String name) {
        soon(steps, name, 12_000L, client -> CsgoRoomState.room() == null, TaczDevRooms::roomNow);
        steps.add(new Step(2_000L, client -> { }));
    }

    // ── Second set: snipers, pistols and the admin buttons ──

    static List<Step> secondHostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + SNIPERS);
        command(steps, 300L, "csgo admin close " + PISTOLS);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        waitMark(steps, "materooms2-online", 400_000L);
        waitMark(steps, "botrooms2-online", 400_000L);
        act(steps, 1_500L, "create_room", SNIPERS + "|" + SNIPERS + "|DEFUSAL|2|4|2|0|false|true|true|" + MAP);
        act(steps, 1_500L, "team_t", "");
        rules(steps, "rooms-sniper-rules-set", new Object[][]{{"warmup", 0}, {"round-time", 115}, {"weapons", 2}, {"start-money", 16000}, {"c4-blast", 1},
                {"bomb-time", 25}, {"spectate", 1}, {"radar", 0}, {"half-time", 0}});
        mark(steps, "rooms2-room");
        waitMark(steps, "rooms2-mate-ready", 90_000L);
        waitMark(steps, "rooms2-bot-ready", 90_000L);

        // Round 1: what a sniper room sells, no radar, watching an enemy
        round(steps, 1, "FREEZE", true);
        act(steps, 1_000L, "buy", "refresh");
        later(steps, 1_200L, "rooms-sniper-room-no-pistol-at-the-start", client -> client.player.getInventory().getItem(0).isEmpty()
                && client.player.getInventory().getItem(1).isEmpty() && !client.player.getInventory().getItem(2).isEmpty(),
                client -> "'" + gunIdAt(client, 0) + "' '" + gunIdAt(client, 1) + "'");
        later(steps, 0L, "rooms-sniper-shop-lists-snipers-and-gear-only", client -> {
            var entries = CsgoBuyClientState.entries();
            return entries.stream().anyMatch(e -> e.id().equals("cs2_wt:awp")) && entries.stream().anyMatch(e -> e.id().equals("cs2_wt:ssg08"))
                    && entries.stream().anyMatch(e -> e.category().equals("GRENADE")) && entries.stream().anyMatch(e -> e.category().equals("GEAR"))
                    && entries.stream().noneMatch(e -> e.id().equals("x27:zeusx27") || List.of("RIFLE", "SMG", "SHOTGUN", "PISTOL").contains(e.category()));
        }, client -> String.valueOf(CsgoBuyClientState.entries().stream().map(e -> e.category()).distinct().toList()));
        steps.add(new Step(0L, client -> money = CsgoBuyClientState.balance()));
        buyStep(steps, "cs2_wt:ak47");
        buyStep(steps, "cs2_wt:deagle");
        buyStep(steps, "x27:zeusx27");
        later(steps, 1_500L, "rooms-sniper-room-sells-no-rifle-pistol-or-zeus", client -> CsgoBuyClientState.balance() == money
                && client.player.getInventory().getItem(0).isEmpty() && client.player.getInventory().getItem(1).isEmpty(), client -> money + " -> " + CsgoBuyClientState.balance());
        buyStep(steps, "cs2_wt:ssg08");
        later(steps, 1_500L, "rooms-sniper-room-sells-the-ssg08", client -> "cs2_wt:ssg08".equals(gunIdAt(client, 0)) && CsgoBuyClientState.balance() < money,
                client -> gunIdAt(client, 0) + " " + CsgoBuyClientState.balance());
        steps.add(new Step(0L, client -> money = CsgoBuyClientState.balance()));
        buyStep(steps, "cs2_wt:awp");
        later(steps, 1_500L, "rooms-sniper-room-sells-the-awp", client -> "cs2_wt:awp".equals(gunIdAt(client, 0)) && CsgoBuyClientState.balance() < money,
                client -> gunIdAt(client, 0) + " " + CsgoBuyClientState.balance());
        later(steps, 300L, "rooms-radar-off", client -> radar() != null && !radar().radar() && radar().names() && radar().enemies().isEmpty() && mates() > 0,
                client -> radar() == null ? "no radar state" : "radar " + radar().radar() + ", names " + radar().names() + ", mates " + mates());
        steps.add(new Step(0L, client -> shot(client, "rooms_no_radar")));
        round(steps, 1, "LIVE", true);
        console(steps, 1_000L, "kill " + HOST);
        steps.add(new Step(4_000L, client -> clock = 0L));
        soon(steps, "rooms-dead-may-watch-the-enemy", 10_000L, client -> {
            var bot = CsgoMatchHudState.counterTerrorists().stream().filter(face -> face.name().equals(ENEMY)).findFirst().orElse(null);
            if (bot == null || !client.player.isSpectator()) return false;
            if (System.currentTimeMillis() - clock > 1_500L) {
                clock = System.currentTimeMillis();
                arenaAction("watch", bot.id().toString());
            }
            return client.getCameraEntity() != null && client.getCameraEntity().getUUID().equals(bot.id());
        }, client -> "camera " + (client.getCameraEntity() == null ? "none" : client.getCameraEntity().getScoreboardName()));
        console(steps, 1_000L, "kill " + ENEMY);
        soon(steps, "rooms-snipers-first-round-to-the-t", 15_000L, client -> CsgoMatchHudState.tScore() == 1, client -> score());

        // Round 2: the C4 goes off, the CT sits in a box of stone without a way in
        round(steps, 2, "FREEZE", true);
        steps.add(new Step(500L, client -> consoleNow("fill " + (baseX + 6) + " " + baseY + " " + (baseZ + 7) + " " + (baseX + 8) + " " + (baseY + 2) + " " + (baseZ + 9) + " minecraft:stone")));
        steps.add(new Step(500L, client -> consoleNow("fill " + (baseX + 7) + " " + baseY + " " + (baseZ + 8) + " " + (baseX + 7) + " " + (baseY + 1) + " " + (baseZ + 8) + " minecraft:air")));
        round(steps, 2, "LIVE", true);
        wiggle(steps);
        plant(steps, HOST);
        soon(steps, "rooms-snipers-planted", 20_000L, client -> CsgoMatchHudState.bombPlanted(), client -> "");
        mark(steps, "rooms2-planted");
        soon(steps, "rooms-changed-room-match-is-won", 60_000L, client -> result() != null && result().winner() == 0, client -> score() + ", " + result());
        later(steps, 0L, "rooms-changed-room-pays-the-winner-no-official-reward", client -> result() != null && result().own() != null && result().own().reward() == 0L
                && heard("本房间改过规则，这场比赛没有官方奖励"), client -> String.valueOf(result()));
        steps.add(new Step(500L, client -> consoleNow("fill " + (baseX + 6) + " " + baseY + " " + (baseZ + 7) + " " + (baseX + 8) + " " + (baseY + 2) + " " + (baseZ + 9) + " minecraft:air")));
        out(steps, "rooms-snipers-match-over");
        command(steps, 3_000L, "csgo admin close " + SNIPERS);
        waitMark(steps, "rooms2-bot-out", 90_000L);

        // Pistols only
        act(steps, 3_000L, "create_room", PISTOLS + "|" + PISTOLS + "|DEFUSAL|2|4|5|0|false|true|true|" + MAP);
        act(steps, 1_500L, "team_t", "");
        rules(steps, "rooms-pistol-rules-set", new Object[][]{{"warmup", 0}, {"weapons", 1}, {"start-money", 16000}});
        mark(steps, "rooms2-third");
        waitMark(steps, "rooms2-bot-ready-again", 90_000L);
        round(steps, 1, "FREEZE", true);
        act(steps, 1_000L, "buy", "refresh");
        later(steps, 1_200L, "rooms-pistol-room-starts-with-a-pistol-only", client -> client.player.getInventory().getItem(0).isEmpty() && !gunIdAt(client, 1).isEmpty(),
                client -> "'" + gunIdAt(client, 0) + "' '" + gunIdAt(client, 1) + "'");
        later(steps, 0L, "rooms-pistol-shop-lists-no-long-gun", client -> CsgoBuyClientState.entries().stream().anyMatch(e -> e.category().equals("PISTOL"))
                && CsgoBuyClientState.entries().stream().noneMatch(e -> List.of("RIFLE", "SMG", "SHOTGUN", "SNIPER").contains(e.category())),
                client -> String.valueOf(CsgoBuyClientState.entries().stream().map(e -> e.category()).distinct().toList()));
        steps.add(new Step(0L, client -> money = CsgoBuyClientState.balance()));
        buyStep(steps, "cs2_wt:ak47");
        buyStep(steps, "cs2_wt:awp");
        later(steps, 1_500L, "rooms-pistol-room-sells-no-rifle-or-awp", client -> CsgoBuyClientState.balance() == money && client.player.getInventory().getItem(0).isEmpty(),
                client -> money + " -> " + CsgoBuyClientState.balance());
        buyStep(steps, "cs2_wt:deagle");
        later(steps, 1_500L, "rooms-pistol-room-sells-a-deagle", client -> "cs2_wt:deagle".equals(gunIdAt(client, 1)) && CsgoBuyClientState.balance() < money,
                client -> gunIdAt(client, 1) + " " + CsgoBuyClientState.balance());

        // C-017: closing a room that plays asks first
        steps.add(new Step(300L, client -> TaczClientAccess.setScreen(client, new CsgoAdminScreen())));
        soon(steps, "rooms-admin-page-lists-the-room", 8_000L, client -> CsgoBuyClientState.isAdmin() && listed(PISTOLS) != null, client -> String.valueOf(CsgoBuyClientState.rooms()));
        steps.add(new Step(800L, client -> check("rooms-close-button", press(client, PISTOLS + " 关闭"), "")));
        later(steps, 1_500L, "rooms-close-room-first-click-only-asks", client -> listed(PISTOLS) != null && matchActive(), client -> "listed " + listed(PISTOLS));
        later(steps, 4_000L, "rooms-close-room-question-runs-out", client -> !press(client, PISTOLS + " 确认关闭") && listed(PISTOLS) != null, client -> "");
        steps.add(new Step(500L, client -> press(client, PISTOLS + " 关闭")));
        steps.add(new Step(800L, client -> check("rooms-confirm-close-button", press(client, PISTOLS + " 确认关闭"), "")));
        soon(steps, "rooms-close-room-second-click-closes", 45_000L, client -> listed(PISTOLS) == null && !matchActive(), client -> "listed " + listed(PISTOLS) + ", match " + matchActive());

        // Discarding a draft that has points
        steps.add(new Step(3_000L, client -> TaczClientAccess.setScreen(client, new CsgoAdminScreen())));
        soon(steps, "rooms-admin-page-lists-the-map", 8_000L, client -> mapListed(), client -> String.valueOf(CsgoBuyClientState.rooms()));
        steps.add(new Step(800L, client -> check("rooms-edit-button", press(client, MAP + " 编辑"), "")));
        soon(steps, "rooms-draft-with-points-is-open", 8_000L, client -> editing(client) && CsgoBuyClientState.draftChecklist().contains("T×1"),
                client -> CsgoBuyClientState.draftChecklist());
        steps.add(new Step(800L, client -> check("rooms-discard-button", press(client, "放弃草稿，返回列表"), "")));
        later(steps, 1_200L, "rooms-discard-draft-first-click-only-asks", client -> editing(client) && !CsgoBuyClientState.message().contains("草稿已丢弃"), client -> "");
        steps.add(new Step(0L, client -> check("rooms-confirm-discard-button", press(client, "确认放弃草稿"), "")));
        // Looked at in every tick and without asking for anything: the next refresh of the page wipes the message.
        steps.add(new Step(0L, client -> { met = false; until = System.currentTimeMillis() + 6_000L; }));
        steps.add(new Step(0L, client -> check("rooms-discard-draft-second-click-discards", met, "editing " + editing(client) + ", '" + CsgoBuyClientState.message() + "'"),
                "rooms-discarded", client -> (met = !editing(client) && CsgoBuyClientState.message().contains("草稿已丢弃")) || System.currentTimeMillis() > until, 60_000L, null));

        // Deleting the map, last of all: the next host builds it again
        steps.add(new Step(3_000L, client -> check("rooms-delete-button", press(client, MAP + " 删除"), "")));
        later(steps, 1_500L, "rooms-delete-map-first-click-only-asks", client -> mapListed(), client -> String.valueOf(CsgoBuyClientState.rooms()));
        steps.add(new Step(0L, client -> check("rooms-confirm-delete-button", press(client, MAP + " 确认删除"), "")));
        soon(steps, "rooms-delete-map-second-click-deletes", 10_000L, client -> !mapListed(), client -> CsgoBuyClientState.message() + " " + CsgoBuyClientState.rooms());
        steps.add(new Step(500L, client -> TaczClientAccess.setScreen(client, null)));
        mark(steps, "rooms2-over");
        return steps;
    }

    private static boolean press(Minecraft client, String button) {
        return TaczClientAccess.screen(client) instanceof CsgoPage page && page.press(button, false);
    }

    private static boolean editing(Minecraft client) {
        return TaczClientAccess.screen(client) instanceof CsgoAdminScreen screen && (Boolean) secret(CsgoAdminScreen.class, screen, "editing");
    }

    static List<Step> secondMateSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo leave");
        mark(steps, "materooms2-online");
        waitMark(steps, "rooms2-room", 400_000L);
        sameBase(steps);
        act(steps, 1_000L, "join_t", SNIPERS);
        act(steps, 3_000L, "ready", "");
        mark(steps, "rooms2-mate-ready");
        round(steps, 2, "LIVE", false);
        wiggle(steps);
        plant(steps, MATE2);
        soon(steps, "rooms-mate-sees-the-match-end", 90_000L, client -> result() != null, client -> String.valueOf(result()));
        out(steps, "rooms-mate-is-home");
        waitMark(steps, "rooms2-over", 300_000L);
        return steps;
    }

    static List<Step> secondEnemySteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo leave");
        mark(steps, "botrooms2-online");
        waitMark(steps, "rooms2-room", 400_000L);
        sameBase(steps);
        act(steps, 1_000L, "join_ct", SNIPERS);
        act(steps, 3_000L, "ready", "");
        mark(steps, "rooms2-bot-ready");
        round(steps, 2, "LIVE", false);
        waitMark(steps, "rooms2-planted", 60_000L);
        steps.add(new Step(0L, client -> {
            clock = System.currentTimeMillis();
            inBox = false;
            place(ENEMY, 7.5, 0, 8.5, 0);
        }));
        soon(steps, "rooms-something-reaches-into-the-box", 40_000L, client -> {
            boolean hurt = client.player.isSpectator() || !client.player.isAlive() || client.player.getHealth() < client.player.getMaxHealth() - 0.5f;
            if (!hurt) inBox = Math.abs(client.player.getX() - baseX - 7.5) < 0.6 && Math.abs(client.player.getZ() - baseZ - 8.5) < 0.6;
            return hurt;
        }, client -> "health " + client.player.getHealth());
        steps.add(new Step(0L, client -> {
            took = System.currentTimeMillis() - clock;
            check("rooms-c4-straight-blast-goes-through-walls", met && inBox && took >= 18_000 && took <= 30_000,
                    "in the box " + inBox + ", hurt " + took + " ms after the plant, fuse 25 s, health " + client.player.getHealth());
        }));
        soon(steps, "rooms-loser-sees-the-match-end", 40_000L, client -> result() != null && result().winner() == 0, client -> String.valueOf(result()));
        later(steps, 0L, "rooms-changed-room-pays-the-loser-no-official-reward", client -> result() != null && result().own() != null && result().own().reward() == 0L,
                client -> String.valueOf(result()));
        out(steps, "rooms-bot-is-home");
        mark(steps, "rooms2-bot-out");
        waitMark(steps, "rooms2-third", 90_000L);
        act(steps, 1_000L, "join_ct", PISTOLS);
        act(steps, 3_000L, "ready", "");
        mark(steps, "rooms2-bot-ready-again");
        waitMark(steps, "rooms2-over", 300_000L);
        return steps;
    }
}
