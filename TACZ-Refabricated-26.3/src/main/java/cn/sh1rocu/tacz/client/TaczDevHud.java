package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.mojang.blaze3d.platform.InputConstants;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.client.bridge.BridgeBombClient;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.client.gui.overlay.GunHudOverlay;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoCalls;
import com.tacz.guns.csgo.client.CsgoCrosshairScreen;
import com.tacz.guns.csgo.client.CsgoMatchEndScreen;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.csgo.client.CsgoVoteKeys;
import com.tacz.guns.csgo.client.CsgoWatchHud;
import com.tacz.guns.csgo.client.hud.Crosshair;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * HUD, pages, radar, names, death, watching and chat in real matches. Two matches, three T and one CT: in the first
 * everybody plays, in the second the third T only watches. Roles hud, matehud1, matehud2 and bothud.
 */
final class TaczDevHud {
    private static final String ROOM = "hudroom";
    private static String mate = "";
    private static final String SECOND = "hudroom2";
    private static final String HOST = "TaczSelfCheck";
    private static final String MATE = TaczDevSelfCheck.mate("matehud1");
    private static final String OTHER = TaczDevSelfCheck.mate("matehud2");
    private static final String ENEMY = "TaczBot";
    private static final String[] OTHERS = {"matehud1", "matehud2", "bothud"};
    private static final String SMOKE = "lrtactical:smoke_grenade";
    private static final String C4 = "lrtactical:c4";
    private static final int C4_SLOT = 6;

    private static long since;
    private static long waitingFrom;
    private static List<Object> saved = List.of();
    private static String clipboard = "";

    private TaczDevHud() {}

    // ── Small things ──

    private static void when(List<Step> steps, String label, Predicate<Minecraft> gate, long most, Consumer<Minecraft> then) {
        steps.add(new Step(0L, then, label, gate, most, null));
    }

    /** Waits for something that is only tested: after {@code most} the script goes on, and {@code then} has to look itself. */
    private static void soft(List<Step> steps, String label, Predicate<Minecraft> wanted, long most, Consumer<Minecraft> then) {
        steps.add(new Step(0L, client -> waitingFrom = System.currentTimeMillis()));
        when(steps, label, client -> wanted.test(client) || System.currentTimeMillis() - waitingFrom > most, most + 10_000L, then);
    }

    private static void later(List<Step> steps, long delay, Consumer<Minecraft> then) { steps.add(new Step(delay, then)); }

    /** From the console: nobody may type it in a match. Only the host knows where the map is. */
    private static void tp(String who, double x, double y, double z, int yaw, int pitch) {
        consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f %d %d", who, baseX + x, baseY + y, baseZ + z, yaw, pitch));
    }

    private static void put(List<Step> steps, String who, double x, double y, double z, int yaw, int pitch) {
        later(steps, 250L, client -> tp(who, x, y, z, yaw, pitch));
    }

    private static Player player(Minecraft client, String name) {
        for (Player other : client.level.players()) if (other.getScoreboardName().equals(name)) return other;
        return null;
    }

    private static UUID id(Minecraft client, String name) {
        for (var info : client.player.connection.getOnlinePlayers()) if (info.getProfile().name().equals(name)) return info.getProfile().id();
        return new UUID(0L, 0L);
    }

    private static void aimAt(Minecraft client, String name, double height) {
        Player other = player(client, name);
        if (other == null) return;
        var way = other.position().add(0.0, height, 0.0).subtract(client.player.getEyePosition());
        client.player.setYRot((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
        client.player.setXRot((float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance())));
    }

    /** What the game would write over the head of this player. */
    private static String nameOver(Minecraft client, String name) {
        Player other = player(client, name);
        return other == null ? "not here" : String.valueOf(client.getEntityRenderDispatcher().getRenderer(other).createRenderState(other, 1.0f).nameTag);
    }

    private static int slot(Minecraft client, String id) {
        for (int i = 0; i < 9; i++) if (gunIdAt(client, i).equals(id) || isThrowable(client.player.getInventory().getItem(i), id)) return i;
        return -1;
    }

    private static void select(Minecraft client, String id) {
        if (slot(client, id) >= 0) arenaSelect(client, slot(client, id));
    }

    private static boolean carries(Minecraft client) { return isThrowable(client.player.getInventory().getItem(C4_SLOT), C4); }

    private static String watched(Minecraft client) {
        return client.getCameraEntity() == client.player || client.getCameraEntity() == null ? "" : client.getCameraEntity().getScoreboardName();
    }

    private static Class<?> hud(String name) {
        try {
            return Class.forName("com.tacz.guns.csgo.client." + name);
        } catch (ClassNotFoundException error) {
            throw new IllegalStateException(error);
        }
    }

    private static Object of(Object record, String field) { return secret(record.getClass(), record, field); }

    /** The text of one of the lines that a HUD class keeps. */
    private static String line(String owner, String field) {
        Object source = of(secret(hud(owner), null, field), "source");
        return source instanceof net.minecraft.network.chat.Component component ? component.getString() : String.valueOf(source);
    }

    private static Object invoke(String owner, String method, Class<?> type, Object argument) {
        try {
            var declared = hud(owner).getDeclaredMethod(method, type);
            declared.setAccessible(true);
            return declared.invoke(null, argument);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    private static boolean dead(Minecraft client) { return client.player.isSpectator() || client.player.isDeadOrDying(); }

    static List<?> corpses() { return (List<?>) secret(com.tacz.guns.client.bridge.BridgeCorpseClient.class, null, "ACTIVE"); }

    private static Object corpseOf(Minecraft client, String name) {
        UUID wanted = id(client, name);
        for (Object marker : corpses()) if (wanted.equals(of(marker, "victimId"))) return marker;
        return null;
    }

    private static boolean endPage(Minecraft client) { return TaczClientAccess.screen(client) instanceof CsgoMatchEndScreen; }

    private static CsgoMatchEndScreen.Result result() { return (CsgoMatchEndScreen.Result) secret(CsgoMatchEndScreen.class, null, "last"); }

    private static long endSince() { return (long) secret(CsgoMatchEndScreen.class, null, "since"); }

    // ── Radar ──

    private static CsgoRadarView radar() {
        Object state = secret(hud("CsgoRadar"), null, "state");
        return state == null ? null : new CsgoRadarView(state);
    }

    /** The records of the radar are public, their class is reached the same way as the rest. */
    private record CsgoRadarView(Object state) {
        List<?> friends() { return (List<?>) of(state, "friends"); }

        List<?> enemies() { return (List<?>) of(state, "enemies"); }

        Object bomb() { return of(state, "bomb"); }

        boolean planted() { return (boolean) of(state, "planted"); }

        int plan() { return (int) of(state, "plan"); }
    }

    private static double axis(Object place, String axis) { return (double) of(place, axis); }

    private static String at(Object place) {
        return place == null ? "nowhere" : String.format(Locale.ROOT, "%.1f %.1f %.1f", axis(place, "x") - baseX, axis(place, "y") - baseY, axis(place, "z") - baseZ);
    }

    private static String seen() {
        CsgoRadarView now = radar();
        if (now == null) return "no radar";
        StringBuilder text = new StringBuilder(now.friends().size() + " friends, " + now.enemies().size() + " enemies");
        for (Object enemy : now.enemies()) text.append(" age ").append(of(enemy, "age")).append(' ').append(at(of(enemy, "place")));
        return text + ", C4 " + (now.bomb() == null ? "unknown" : (now.planted() ? "planted " : "dropped ") + at(now.bomb()));
    }

    private static boolean none() { return radar() != null && radar().enemies().isEmpty(); }

    private static int age() { return radar() == null || radar().enemies().size() != 1 ? -1 : (int) of(radar().enemies().getFirst(), "age"); }

    private static boolean spottedAt(double x) {
        return age() == 0 && Math.abs(axis(of(radar().enemies().getFirst(), "place"), "x") - baseX - x) < 0.6;
    }

    /** The mate looks along +z at the enemy, who stands behind what is at this x. */
    private static void facing(List<Step> steps, double x) {
        put(steps, MATE, x, 0, -7.5, 0, 0);
        put(steps, ENEMY, x, 0, -0.5, 180, 0);
    }

    private static Object news(Minecraft client) {
        return TaczClientAccess.screen(client) instanceof com.tacz.guns.csgo.client.CsgoMapRadarScreen screen
                ? secret(com.tacz.guns.csgo.client.CsgoMapRadarScreen.class, screen, "news") : null;
    }

    /** The page of the map for admins, and its button that reads the blocks again. */
    private static void readMapAgain(List<Step> steps, String check) {
        later(steps, 1_000L, client -> {
            try {
                var made = com.tacz.guns.csgo.client.CsgoMapRadarScreen.class.getDeclaredConstructor(String.class);
                made.setAccessible(true);
                TaczClientAccess.setScreen(client, made.newInstance("selftest"));
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException(error);
            }
            arenaAction("admin_radar", "selftest|0");
        });
        later(steps, 3_000L, client -> arenaAction("admin_radar", "selftest|0"));
        soft(steps, "hud-map-page", client -> news(client) != null && !(boolean) of(news(client), "reading"), 30_000L, client -> { });
        // Old enough that a new reading can be told from the one before.
        later(steps, 5_000L, client -> arenaAction("admin_radar", "selftest|0"));
        later(steps, 1_000L, client -> {
            since = System.currentTimeMillis();
            if (news(client) == null) return;
            log("map read " + of(news(client), "seconds") + " s ago");
            ((com.tacz.guns.csgo.client.CsgoMapRadarScreen) TaczClientAccess.screen(client)).press("重新读取方块", false);
        });
        later(steps, 3_000L, client -> arenaAction("admin_radar", "selftest|0"));
        later(steps, 1_000L, client -> {
            Object now = news(client);
            int ago = now == null ? -99 : (int) of(now, "seconds");
            check(check, now != null && !(boolean) of(now, "reading") && ((String) of(now, "problem")).isEmpty() && ago >= 0 && ago <= 5,
                    now == null ? "no page" : "read " + ago + " s ago, pressed " + (System.currentTimeMillis() - since) + " ms ago, " + of(now, "problem"));
            TaczClientAccess.setScreen(client, null);
        });
    }

    /** A wall with a part of stairs and a door in it, and an upper floor that is large enough for the radar. */
    private static void build(List<Step> steps, boolean there) {
        later(steps, 500L, client -> {
            String stone = there ? "minecraft:stone_bricks" : "minecraft:air";
            client.player.connection.sendCommand("fill " + (baseX - 8) + " " + baseY + " " + (baseZ - 4) + " " + (baseX + 8) + " " + (baseY + 3) + " " + (baseZ - 4) + " " + stone);
            client.player.connection.sendCommand("fill " + (baseX - 16) + " " + (baseY + 7) + " " + (baseZ + 5) + " " + (baseX - 5) + " " + (baseY + 7) + " " + (baseZ + 16) + " " + stone);
            if (!there) client.player.connection.sendCommand("fill " + (baseX - 5) + " " + baseY + " " + (baseZ + 14) + " " + (baseX - 4) + " " + (baseY + 7) + " " + (baseZ + 14) + " minecraft:air");
        });
        if (!there) return;
        later(steps, 500L, client -> {
            client.player.connection.sendCommand("fill " + (baseX + 3) + " " + baseY + " " + (baseZ - 4) + " " + (baseX + 5) + " " + (baseY + 3) + " " + (baseZ - 4) + " minecraft:stone_brick_stairs");
            client.player.connection.sendCommand("setblock " + (baseX - 4) + " " + baseY + " " + (baseZ - 4) + " minecraft:oak_door[half=lower]");
        });
        later(steps, 500L, client -> client.player.connection.sendCommand("setblock " + (baseX - 4) + " " + (baseY + 1) + " " + (baseZ - 4) + " minecraft:oak_door[half=upper]"));
        // The radar knows the floors one can walk to: a ladder leads up.
        later(steps, 500L, client -> {
            client.player.connection.sendCommand("fill " + (baseX - 5) + " " + baseY + " " + (baseZ + 14) + " " + (baseX - 5) + " " + (baseY + 7) + " " + (baseZ + 14) + " minecraft:stone_bricks");
            client.player.connection.sendCommand("fill " + (baseX - 4) + " " + baseY + " " + (baseZ + 14) + " " + (baseX - 4) + " " + (baseY + 7) + " " + (baseZ + 14) + " minecraft:ladder[facing=east]");
        });
    }

    // ── The crosshair page ──

    private static List<Object> crosshair() {
        return List.of(RenderConfig.CS2_CROSSHAIR_LENGTH.get(), RenderConfig.CS2_CROSSHAIR_THICKNESS.get(), RenderConfig.CS2_CROSSHAIR_GAP.get(),
                RenderConfig.CS2_CROSSHAIR_OUTLINE.get(), RenderConfig.CS2_CROSSHAIR_COLOR.get(), RenderConfig.CS2_CROSSHAIR_ALPHA.get(),
                RenderConfig.CS2_CROSSHAIR_DOT.get(), RenderConfig.CS2_CROSSHAIR_TOP.get(), RenderConfig.CS2_CROSSHAIR_OPENS.get(), RenderConfig.CS2_CROSSHAIR_FOLLOWS_RECOIL.get());
    }

    private static void restore(List<Object> was) {
        RenderConfig.CS2_CROSSHAIR_LENGTH.set((Double) was.get(0));
        RenderConfig.CS2_CROSSHAIR_THICKNESS.set((Double) was.get(1));
        RenderConfig.CS2_CROSSHAIR_GAP.set((Double) was.get(2));
        RenderConfig.CS2_CROSSHAIR_OUTLINE.set((Double) was.get(3));
        RenderConfig.CS2_CROSSHAIR_COLOR.set((String) was.get(4));
        RenderConfig.CS2_CROSSHAIR_ALPHA.set((Integer) was.get(5));
        RenderConfig.CS2_CROSSHAIR_DOT.set((Boolean) was.get(6));
        RenderConfig.CS2_CROSSHAIR_TOP.set((Boolean) was.get(7));
        RenderConfig.CS2_CROSSHAIR_OPENS.set((Boolean) was.get(8));
        RenderConfig.CS2_CROSSHAIR_FOLLOWS_RECOIL.set((Boolean) was.get(9));
    }

    private static boolean press(Minecraft client, String button) {
        return TaczClientAccess.screen(client) instanceof CsgoCrosshairScreen screen && screen.press(button, false);
    }

    private static void crosshairPage(List<Step> steps) {
        later(steps, 500L, client -> {
            saved = crosshair();
            clipboard = client.keyboardHandler.getClipboard();
            restore(List.of(4.0, 1.0, 2.0, 0.0, "FFFFFF", 90, true, true, true, true));
            try {
                var made = CsgoCrosshairScreen.class.getDeclaredConstructor(net.minecraft.client.gui.screens.Screen.class);
                made.setAccessible(true);
                TaczClientAccess.setScreen(client, made.newInstance((Object) null));
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException(error);
            }
        });
        String[] names = {"长度", "粗细", "间距", "描边", "颜色", "不透明度", "中心点", "上面那一条", "随散布张开", "跟着后坐力"};
        for (int i = 0; i < names.length; i++) {
            int number = i;
            // The alpha starts near its end, so it goes down; every other one goes up.
            String button = names[i] + (names[i].equals("不透明度") ? " ‹" : " ›");
            later(steps, 250L, client -> {
                Object before = crosshair().get(number);
                boolean pressed = press(client, button);
                Object after = crosshair().get(number);
                check("hud-crosshair-setting-" + (number + 1), pressed && !before.equals(after), button + ": " + before + " -> " + after);
            });
        }
        later(steps, 300L, client -> {
            shot(client, "crosshair_page");
            boolean pressed = press(client, "复制代码");
            String code = client.keyboardHandler.getClipboard();
            check("hud-crosshair-code-is-copied", pressed && code.equals(CsgoCrosshairScreen.look().code()) && CsgoCrosshairScreen.look().equals(Crosshair.read(code)), code);
        });
        later(steps, 300L, client -> {
            Crosshair given = new Crosshair(6, 1.5, 3, 0.5, 0x32FF32, 70, false, false, false);
            client.keyboardHandler.setClipboard(given.code());
            boolean pressed = press(client, "粘贴代码");
            check("hud-crosshair-code-is-pasted", pressed && given.equals(CsgoCrosshairScreen.look()), CsgoCrosshairScreen.look().code() + ", wanted " + given.code());
        });
        later(steps, 300L, client -> {
            boolean pressed = press(client, "恢复默认");
            check("hud-crosshair-default", pressed && Crosshair.DEFAULT.equals(CsgoCrosshairScreen.look()) && RenderConfig.CS2_CROSSHAIR_FOLLOWS_RECOIL.get(), CsgoCrosshairScreen.look().code());
        });
        later(steps, 300L, client -> {
            restore(saved);
            client.keyboardHandler.setClipboard(clipboard);
            TaczClientAccess.setScreen(client, null);
        });
    }

    // ── The host ──

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo admin close " + SECOND);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        build(steps, true);
        readMapAgain(steps, "hud-the-map-is-read-again");
        crosshairPage(steps);
        for (String who : OTHERS) waitMark(steps, who + "-online", 400_000L);

        // Outside of a match: the locator bar points at the others and names are over their heads
        command(steps, 200L, "gamemode survival " + HOST);
        command(steps, 200L, "clear " + HOST);
        for (int i = 0; i < OTHERS.length; i++) {
            String who = new String[]{MATE, OTHER, ENEMY}[i];
            command(steps, 200L, "gamemode survival " + who);
            command(steps, 200L, "clear " + who);
        }
        later(steps, 500L, client -> {
            tp(HOST, 0.5, 0, -11.5, 0, 0);
            tp(MATE, 3.5, 0, -11.5, 0, 0);
            tp(OTHER, -2.5, 0, -11.5, 0, 0);
            tp(ENEMY, 0.5, 0, -7.5, 180, 0);
        });
        later(steps, 2_000L, client -> {
            // Folia sends no waypoints at all (its trackWaypoint is empty): a control needs a Paper server.
            log("waypoints outside of a match: " + client.player.connection.getWaypointManager().hasWaypoints());
            check("hud-a-name-outside-of-a-match", nameOver(client, ENEMY).contains(ENEMY), nameOver(client, ENEMY));
        });
        mark(steps, "hud-together");
        for (String who : OTHERS) waitMark(steps, who + "-seen", 30_000L);

        firstMatch(steps);
        secondMatch(steps);

        build(steps, false);
        readMapAgain(steps, "hud-the-map-is-read-again-after");
        mark(steps, "hud-all-over");
        return steps;
    }

    private static void firstMatch(List<Step> steps) {
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|2|0|false|true|true|selftest");
        act(steps, 1_500L, "team_t", "");
        openRules(steps);
        ruleClicks(steps, "回合时间", true, true, 6);
        ruleClicks(steps, "起始金钱", true, true, 9);
        ruleClicks(steps, "每回合送护甲", true, false, 2);
        ruleClicks(steps, "半场换边", true, false, 1);
        later(steps, 1_700L, client -> {
            check("hud-rules", "关".equals(ruleText("半场换边")) && "防弹衣和头盔".equals(ruleText("每回合送护甲")), ruleText("半场换边") + ", " + ruleText("每回合送护甲") + ", " + ruleText("起始金钱"));
            client.player.closeContainer();
        });
        mark(steps, "hud-room");
        for (String who : OTHERS) waitMark(steps, who + "-ready", 90_000L);

        // Round 1: reserve by magazines, chat, commands, names, the card of the dead, the marker on the ground
        steps.add(waitPhase(1, "FREEZE", 90_000L));
        later(steps, 1_000L, client -> arenaAction("buy_item", "cs2_wt:nova"));
        soft(steps, "hud-nova", client -> slot(client, "cs2_wt:nova") >= 0, 5_000L, client -> select(client, "cs2_wt:nova"));
        later(steps, 600L, client -> {
            String shown = line("CsgoWeaponHud", "RESERVE");
            check("hud-shotgun-reserve-in-shells", shown.equals(String.valueOf(GunHudOverlay.reserve())) && GunHudOverlay.reserve() >= 8, "shows " + shown + ", " + GunHudOverlay.reserve() + " shells");
            arenaAction("buy_item", "lradd:p90");
        });
        soft(steps, "hud-p90", client -> slot(client, "lradd:p90") >= 0, 5_000L, client -> select(client, "lradd:p90"));
        later(steps, 600L, client -> {
            check("hud-p90-reserve-in-magazines", line("CsgoWeaponHud", "RESERVE").equals("2") && GunHudOverlay.reserve() == 100, "shows " + line("CsgoWeaponHud", "RESERVE") + ", " + GunHudOverlay.reserve() + " rounds");
            arenaAction("buy_item", "lradd:p250");
        });
        soft(steps, "hud-p250", client -> slot(client, "lradd:p250") >= 0, 5_000L, client -> select(client, "lradd:p250"));
        later(steps, 600L, client -> {
            check("hud-pistol-reserve-in-magazines", line("CsgoWeaponHud", "RESERVE").equals("3") && GunHudOverlay.reserve() == 39, "shows " + line("CsgoWeaponHud", "RESERVE") + ", " + GunHudOverlay.reserve() + " rounds");
            shot(client, "reserve");
        });
        steps.add(waitPhase(1, "LIVE", 60_000L));
        put(steps, HOST, 0.5, 0, -11.5, 0, 0);
        put(steps, MATE, 3.5, 0, -11.5, 0, 0);
        put(steps, OTHER, -3.5, 0, -11.5, 0, 0);
        put(steps, ENEMY, 0.5, 0, -5.5, 180, 0);
        // An operator reads every chat.
        console(steps, 300L, "deop " + ENEMY);
        console(steps, 300L, "deop " + MATE);
        later(steps, 1_500L, client -> {
            check("hud-no-locator-bar-in-a-match", !client.player.connection.getWaypointManager().hasWaypoints(), "waypoints " + client.player.connection.getWaypointManager().hasWaypoints());
            check("hud-no-name-over-the-enemy", nameOver(client, ENEMY).equals("null"), nameOver(client, ENEMY));
            client.player.connection.sendChat("hudteam-host");
        });
        later(steps, 800L, client -> client.player.connection.sendChat("!hudall-host"));
        mark(steps, "hud-chat");
        waitMark(steps, "hud-chat-matehud1", 30_000L);
        waitMark(steps, "hud-chat-bothud", 30_000L);
        console(steps, 200L, "op " + ENEMY);
        console(steps, 200L, "op " + MATE);
        console(steps, 500L, "damage " + ENEMY + " 90");
        later(steps, 300L, client -> {
            arenaSelect(client, slot(client, "lradd:p250"));
            tell("hud-gun", gunIdAt(client, slot(client, "lradd:p250")));
        });
        mark(steps, "hud-shoot");
        later(steps, 1_300L, client -> aimAt(client, ENEMY, 1.2));
        for (int i = 0; i < 10; i++) later(steps, 300L, client -> {
            Player enemy = player(client, ENEMY);
            if (enemy == null || !enemy.isAlive() || CsgoMatchHudState.tScore() > 0) return;
            aimAt(client, ENEMY, 1.2);
            IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot();
        });
        soft(steps, "hud-first-win", client -> CsgoMatchHudState.tScore() == 1, 12_000L, client -> {
            if (CsgoMatchHudState.tScore() == 0) consoleNow("kill " + ENEMY);
        });
        soft(steps, "hud-first-round-over", client -> CsgoMatchHudState.tScore() == 1, 8_000L, client -> { });
        later(steps, 700L, client -> {
            Object marker = corpseOf(client, ENEMY);
            var place = marker == null ? null : (net.minecraft.world.phys.Vec3) of(marker, "position");
            check("hud-a-marker-where-the-dead-lay", place != null && Math.hypot(place.x - baseX - 0.5, place.z - baseZ + 5.5) < 1.5, String.valueOf(place));
            aimAt(client, ENEMY, 0.0);
            if (place != null) {
                var way = place.subtract(client.player.getEyePosition());
                client.player.setYRot((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
                client.player.setXRot((float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance())));
            }
        });
        later(steps, 500L, client -> shot(client, "corpse"));

        // Round 2: what the radar does not see, what a dead player is told, watching
        steps.add(waitPhase(2, "FREEZE", 60_000L));
        later(steps, 1_000L, client -> check("hud-the-marker-is-gone-in-the-next-round", corpses().isEmpty(), corpses().size() + " markers"));
        mark(steps, "hud-freeze2");
        steps.add(waitPhase(2, "LIVE", 60_000L));
        put(steps, HOST, -14.5, 0, -14.5, 180, 0);
        put(steps, OTHER, 14.5, 0, -14.5, 180, 0);
        console(steps, 200L, "damage " + MATE + " 30");
        facing(steps, 0.5);
        // Who was seen on the way here is forgotten after five seconds.
        later(steps, 6_500L, client -> check("hud-radar-not-through-stone", none(), seen()));
        facing(steps, 4.5);
        later(steps, 1_500L, client -> check("hud-radar-not-through-stairs", none(), seen()));
        facing(steps, -3.5);
        later(steps, 1_500L, client -> check("hud-radar-not-through-a-closed-door", none(), seen()));
        facing(steps, 11.5);
        soft(steps, "hud-spotted", client -> spottedAt(11.5), 8_000L, client -> check("hud-radar-sees-past-the-end-of-the-wall", spottedAt(11.5), seen()));
        mark(steps, "hud-smoke");
        soft(steps, "hud-smoke-hides", client -> age() != 0, 12_000L, client -> {
            since = System.currentTimeMillis();
            check("hud-radar-not-through-smoke", age() > 0, seen());
            shot(client, "radar_last_place");
        });
        soft(steps, "hud-forgotten", client -> none(), 12_000L, client -> {
            long took = System.currentTimeMillis() - since;
            check("hud-radar-last-place-lasts-five-seconds", none() && took > 4_000L && took < 6_000L, took + " ms, " + seen());
        });
        // The same places once the door and the stairs are gone
        later(steps, 100L, client -> {
            consoleNow("fill " + (baseX + 3) + " " + baseY + " " + (baseZ - 4) + " " + (baseX + 5) + " " + (baseY + 3) + " " + (baseZ - 4) + " minecraft:air");
            consoleNow("setblock " + (baseX - 4) + " " + (baseY + 1) + " " + (baseZ - 4) + " minecraft:air");
            consoleNow("setblock " + (baseX - 4) + " " + baseY + " " + (baseZ - 4) + " minecraft:air");
        });
        readMapAgain(steps, "hud-the-map-is-read-again-in-a-match");
        facing(steps, -3.5);
        soft(steps, "hud-door-gone", client -> spottedAt(-3.5), 8_000L, client -> check("hud-radar-sees-where-the-door-was", spottedAt(-3.5), seen()));
        facing(steps, 4.5);
        soft(steps, "hud-stairs-gone", client -> spottedAt(4.5), 8_000L, client -> check("hud-radar-sees-where-the-stairs-were", spottedAt(4.5), seen()));

        // The host dies: the radar tells the dead no more than the living see
        put(steps, MATE, -11.5, 0, -7.5, 180, 0);
        put(steps, ENEMY, 0.5, 0, -0.5, 180, 0);
        console(steps, 500L, "kill " + HOST);
        when(steps, "hud-host-dead", client -> client.player.isSpectator(), 10_000L, client -> { });
        later(steps, 6_500L, client -> check("hud-radar-dead-sees-nobody-the-side-does-not", none() && radar().friends().size() == 2
                && radar().friends().stream().noneMatch(friend -> of(friend, "id").equals(id(client, ENEMY))), seen()));
        put(steps, ENEMY, -11.5, 0, -0.5, 180, 0);
        put(steps, MATE, -11.5, 0, -7.5, 0, 0);
        soft(steps, "hud-dead-told", client -> spottedAt(-11.5), 8_000L, client -> tell("hud-enemy", spottedAt(-11.5) ? at(of(radar().enemies().getFirst(), "place")) : "the dead was not told"));
        mark(steps, "hud-dead-look");
        waitMark(steps, "hud-dead-looked", 20_000L);

        // Watching: what the watched one has, and the keys with numbers
        later(steps, 300L, client -> { if (!watched(client).equals(MATE)) KeyMapping.click(InputConstants.getKey("key.mouse.left")); });
        later(steps, 1_000L, client -> { if (!watched(client).equals(MATE)) KeyMapping.click(InputConstants.getKey("key.mouse.left")); });
        mark(steps, "hud-tell");
        waitMark(steps, "hud-told", 20_000L);
        later(steps, 500L, client -> {
            String[] has = told("hud-mate").split("\\|");
            Player one = player(client, MATE);
            int health = one == null ? -1 : (int) Math.ceil(one.getHealth());
            check("hud-watched-health", watched(client).equals(MATE) && String.valueOf(health).equals(has[0]) && line("CsgoWatchHud", "HEALTH").equals(has[0]) && !has[0].equals("100"),
                    watched(client) + " " + health + " shown " + line("CsgoWatchHud", "HEALTH") + ", has " + has[0]);
            int armor = (int) secret(CsgoWatchHud.class, null, "armor");
            check("hud-watched-armour", String.valueOf(armor).equals(has[1]) && armor > 0, "shown " + armor + ", has " + has[1]);
            check("hud-watched-gun", secret(CsgoWatchHud.class, null, "heldId").equals(has[2]) && !line("CsgoWatchHud", "HELD").isEmpty(),
                    secret(CsgoWatchHud.class, null, "heldId") + " " + line("CsgoWatchHud", "HELD") + ", has " + has[2]);
            shot(client, "watching");
        });
        for (String who : new String[]{OTHER, MATE}) {
            later(steps, 500L, client -> number(client, who));
            later(steps, 1_200L, client -> check(who.equals(OTHER) ? "hud-number-key-goes-to-the-second" : "hud-number-key-goes-to-the-first", watched(client).equals(who), "watches " + watched(client) + ", wanted " + who));
        }
        later(steps, 500L, client -> number(client, HOST));
        later(steps, 1_200L, client -> check("hud-number-key-of-a-dead-one-does-nothing", watched(client).equals(MATE), watched(client)));
        console(steps, 300L, "kill " + ENEMY);

        // The end of the match: this one only waits
        soft(steps, "hud-end-page", TaczDevHud::endPage, 40_000L, client -> {
            var own = result() == null ? null : result().own();
            check("hud-end-page-own-numbers-of-the-host", own != null && result().winner() == 0 && own.kills() == 1 && own.deaths() == 1 && own.damage() > 0 && own.damage() <= 100, String.valueOf(result()));
        });
        later(steps, 2_000L, client -> shot(client, "end"));
        soft(steps, "hud-end-page-gone", client -> !endPage(client), 20_000L, client -> {
            long took = System.currentTimeMillis() - endSince();
            check("hud-end-page-closes-by-itself", !endPage(client) && took > 10_500L && took < 14_000L, took + " ms");
        });
        later(steps, 1_500L, client -> check("hud-end-page-stays-closed", !endPage(client), String.valueOf(TaczClientAccess.screen(client))));
        for (String who : OTHERS) waitMark(steps, who + "-first-over", 60_000L);
        steps.add(new Step(0L, client -> { }, "hud-first-left", client -> !matchActive(), 60_000L, client -> arenaAction("refresh", "")));
        command(steps, 3_000L, "csgo admin close " + ROOM);
    }

    /** The key with the number of this player's face at the top of the screen. */
    private static void number(Minecraft client, String name) {
        var side = CsgoMatchHudState.terrorists();
        for (int i = 0; i < side.size(); i++) {
            if (side.get(i).id().equals(id(client, name))) KeyMapping.click(InputConstants.getKey("key.keyboard." + (i + 1)));
        }
    }

    private static void secondMatch(List<Step> steps) {
        act(steps, 3_000L, "create_room", SECOND + "|" + SECOND + "|DEFUSAL|2|10|3|0|false|true|true|selftest");
        act(steps, 1_500L, "team_t", "");
        openRules(steps);
        ruleClicks(steps, "回合时间", true, true, 6);
        ruleClicks(steps, "半场换边", true, false, 1);
        ruleClicks(steps, "每次暂停多久", false, true, 2);
        later(steps, 1_700L, client -> client.player.closeContainer());
        mark(steps, "hud-second-room");
        for (String who : OTHERS) waitMark(steps, who + "-second-ready", 90_000L);

        // Round 1: the C4 on the radar, on the ground and planted, behind smoke, and a side that is wiped out
        steps.add(waitPhase(1, "FREEZE", 90_000L));
        mark(steps, "hud-second-freeze");
        steps.add(waitPhase(1, "LIVE", 60_000L));
        put(steps, HOST, -12.5, 0, -12.5, 0, 0);
        put(steps, MATE, -9.5, 0, -12.5, 0, 0);
        put(steps, ENEMY, 14.5, 0, 14.5, 0, 0);
        mark(steps, "hud-drop");
        letGo(steps);
        waitMark(steps, "hud-let-go", 20_000L);
        later(steps, 100L, client -> {
            tp(HOST, -12.5, 0, -8.5, 180, 0);
            tp(MATE, -9.5, 0, -8.5, 180, 0);
        });
        when(steps, "hud-c4-lies", client -> BridgeBombClient.isDropped(), 10_000L, client -> { });
        later(steps, 1_500L, client -> {
            var lies = new org.joml.Vector3d();
            BridgeBombClient.lying(lies);
            Object bomb = radar().bomb();
            check("hud-radar-dropped-c4", bomb != null && !radar().planted() && Math.hypot(axis(bomb, "x") - lies.x, axis(bomb, "z") - lies.z) < 1.0, seen());
            shot(client, "radar_c4_lies");
        });
        mark(steps, "hud-c4-lies");
        waitMark(steps, "hud-c4-lies-matehud1", 20_000L);
        waitMark(steps, "hud-c4-lies-bothud", 20_000L);
        awake(steps);
        later(steps, 200L, client -> {
            var lies = new org.joml.Vector3d();
            if (BridgeBombClient.isDropped() && BridgeBombClient.lying(lies)) consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f 0 0", HOST, lies.x, (double) baseY, lies.z));
        });
        when(steps, "hud-c4-taken", TaczDevHud::carries, 10_000L, client -> { });
        put(steps, HOST, 13.5, 0, 0.5, 0, 30);
        later(steps, 800L, client -> arenaSelect(client, C4_SLOT));
        later(steps, 1_600L, client -> com.tacz.guns.network.NetworkHandler.sendToServer(new com.tacz.guns.compat.lrtactical.ClientMessageBombPlant(0)));
        when(steps, "hud-planted", client -> CsgoMatchHudState.bombPlanted(), 20_000L, client -> { });
        later(steps, 1_000L, client -> {
            Object bomb = radar().bomb();
            check("hud-radar-planted-c4", bomb != null && radar().planted() && Math.hypot(axis(bomb, "x") - baseX - 13.5, axis(bomb, "z") - baseZ - 0.5) < 1.5, seen());
        });
        mark(steps, "hud-planted");
        waitMark(steps, "hud-planted-bothud", 10_000L);
        put(steps, ENEMY, 13.5, 0, 3.5, 0, 0);
        mark(steps, "hud-c4-smoke");
        waitMark(steps, "hud-c4-smoke-done", 35_000L);
        later(steps, 100L, client -> {
            consoleNow("kill " + HOST);
            consoleNow("kill " + MATE);
        });
        when(steps, "hud-wiped", client -> client.player.isSpectator(), 6_000L, client -> { });
        later(steps, 1_500L, client -> {
            check("hud-wiped-side-reads-that-it-watches-the-c4", line("CsgoWatchHud", "FREE").equals("队友全部阵亡 · 正在看 C4"), line("CsgoWatchHud", "FREE") + ", watches '" + watched(client) + "'");
            shot(client, "wiped_c4");
        });
        soft(steps, "hud-blown", client -> CsgoMatchHudState.tScore() == 1, 40_000L, client -> check("hud-wiped-t-still-win-with-the-c4", CsgoMatchHudState.tScore() == 1, CsgoMatchHudState.tScore() + ":" + CsgoMatchHudState.ctScore()));

        // Round 2: other keys for a vote, a lost line, the upper floor on the radar
        steps.add(waitPhase(2, "LIVE", 80_000L));
        command(steps, 1_000L, "csgo timeout");
        mark(steps, "hud-vote");
        waitMark(steps, "hud-voted", 30_000L);
        later(steps, 500L, client -> check("hud-vote-with-the-new-key-passes", CsgoCalls.state().next() == 0, "next " + CsgoCalls.state().next() + ", vote " + CsgoCalls.state().vote()));
        mark(steps, "hud-unplug");
        waitMark(steps, "hud-plugged", 90_000L);
        put(steps, HOST, -10.5, 8, 10.5, 0, 0);
        later(steps, 3_000L, client -> {
            var plan = (com.tacz.guns.csgo.client.hud.RadarPlan) invoke("CsgoRadarMap", "plan", int.class, radar().plan());
            check("hud-radar-has-an-upper-floor", plan != null && plan.layers.size() >= 2 && plan.layerAt(client.player.getY()) > plan.layerAt(baseY),
                    plan == null ? "no plan" : plan.layers.size() + " floors, here " + plan.layerAt(client.player.getY()) + ", ground " + plan.layerAt(baseY));
            shot(client, "radar_upper_floor");
        });
        kill(steps, HOST, MATE);
        soft(steps, "hud-one-each", client -> CsgoMatchHudState.ctScore() == 1, 15_000L, client -> { });

        // Rounds 3 and 4: two each, and the break before the overtime
        steps.add(waitPhase(3, "LIVE", 80_000L));
        console(steps, 1_000L, "kill " + ENEMY);
        steps.add(waitPhase(4, "LIVE", 60_000L));
        kill(steps, HOST, MATE);
        soft(steps, "hud-overtime", client -> CsgoCalls.state().now() == CsgoCalls.Break.OVERTIME, 30_000L, client -> { });
        later(steps, 1_000L, client -> {
            check("hud-overtime-banner", line("CsgoCallsHud", "LARGE").equals("准备加时") && CsgoMatchHudState.tScore() == 2 && CsgoMatchHudState.ctScore() == 2,
                    line("CsgoCallsHud", "LARGE") + " at " + CsgoMatchHudState.tScore() + ":" + CsgoMatchHudState.ctScore());
            shot(client, "overtime");
        });
        later(steps, 500L, client -> { });
        command(steps, 500L, "csgo admin close " + SECOND);
        mark(steps, "hud-second-over");
        for (String who : OTHERS) waitMark(steps, who + "-done", 60_000L);
        steps.add(new Step(0L, client -> { }, "hud-second-left", client -> !matchActive(), 60_000L, client -> arenaAction("refresh", "")));
    }

    private static void kill(List<Step> steps, String one, String two) {
        later(steps, 500L, client -> {
            consoleNow("kill " + one);
            consoleNow("kill " + two);
        });
    }

    /** Whoever has the C4 lets it fall at his feet. */
    private static void letGo(List<Step> steps) {
        later(steps, 500L, client -> {
            if (!carries(client)) return;
            arenaSelect(client, C4_SLOT);
            client.player.setXRot(90.0f);
        });
        later(steps, 1_300L, client -> {
            if (carries(client)) client.player.connection.send(new net.minecraft.network.protocol.game.ServerboundPlayerActionPacket(
                    net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS, net.minecraft.core.BlockPos.ZERO, net.minecraft.core.Direction.DOWN));
        });
    }

    // ── The others ──

    private static void start(List<Step> steps, String role) {
        mark(steps, role + "-online");
        waitMark(steps, "hud-together", 500_000L);
        sameBase(steps);
    }

    private static void join(List<Step> steps, String role, String mark, String action, String room, String ready) {
        waitMark(steps, mark, 500_000L);
        act(steps, 1_000L, action, room);
        if (!action.equals("spectate")) act(steps, 4_000L, "ready", "");
        mark(steps, ready);
    }

    private static void noLocatorBar(List<Step> steps, String role) {
        later(steps, 200L, client -> check("hud-no-locator-bar-for-" + role, !client.player.connection.getWaypointManager().hasWaypoints(),
                "waypoints " + client.player.connection.getWaypointManager().hasWaypoints()));
    }

    private static void seenOutside(List<Step> steps, String role) {
        later(steps, 500L, client -> log("waypoints outside of a match: " + client.player.connection.getWaypointManager().hasWaypoints()));
        mark(steps, role + "-seen");
    }

    static List<Step> mateSteps() {
        List<Step> steps = new ArrayList<>();
        start(steps, "matehud1");
        seenOutside(steps, "matehud1");
        join(steps, "matehud1", "hud-room", "join_t", ROOM, "matehud1-ready");

        waitMark(steps, "hud-chat", 200_000L);
        noLocatorBar(steps, "matehud1");
        later(steps, 1_000L, client -> {
            check("hud-team-chat-reaches-the-team", heard("hudteam-host"), "heard " + heard("hudteam-host"));
            check("hud-team-chat-says-the-side", heardBoth("hudteam-host", "潜伏者"), "潜伏者 in the line");
        });
        later(steps, 2_500L, client -> check("hud-team-chat-of-the-enemy-stays-there", !heard("hudteam-bot"), "heard " + heard("hudteam-bot")));
        mark(steps, "hud-chat-matehud1");

        // Round 2: stands where the host puts him, and tells what he has
        waitMark(steps, "hud-dead-look", 300_000L);
        later(steps, 500L, client -> {
            CsgoRadarView now = radar();
            String own = now == null || now.enemies().size() != 1 ? "nothing" : at(of(now.enemies().getFirst(), "place"));
            check("hud-radar-dead-and-living-are-told-the-same", own.equals(told("hud-enemy")), "living " + own + ", dead " + told("hud-enemy"));
        });
        mark(steps, "hud-dead-looked");
        waitMark(steps, "hud-tell", 60_000L);
        later(steps, 300L, client -> {
            try {
                var armor = hud("CsgoHealthHudOverlay").getDeclaredMethod("armorPoints", Player.class);
                armor.setAccessible(true);
                tell("hud-mate", (int) Math.ceil(client.player.getHealth()) + "|" + armor.invoke(null, client.player) + "|" + gunIdAt(client, client.player.getInventory().getSelectedSlot()));
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException(error);
            }
        });
        mark(steps, "hud-told");

        // The end of the match: closed with Esc
        soft(steps, "hud-end-page", TaczDevHud::endPage, 300_000L, client -> {
            var own = result() == null ? null : result().own();
            check("hud-end-page-own-numbers-of-a-mate", own != null && own.kills() == 0 && own.deaths() == 0 && own.damage() == 0, String.valueOf(result()));
        });
        later(steps, 2_000L, client -> {
            TaczDevFire.system(client, InputConstants.KEY_ESCAPE, 1, 0);
            TaczDevFire.system(client, InputConstants.KEY_ESCAPE, 0, 0);
        });
        later(steps, 300L, client -> check("hud-end-page-closes-with-escape", !endPage(client) && result() != null, String.valueOf(TaczClientAccess.screen(client))));
        later(steps, 1_500L, client -> check("hud-end-page-does-not-come-back", !endPage(client), String.valueOf(TaczClientAccess.screen(client))));
        mark(steps, "matehud1-first-over");

        join(steps, "matehud1", "hud-second-room", "join_t", SECOND, "matehud1-second-ready");
        waitMark(steps, "hud-drop", 200_000L);
        letGo(steps);
        later(steps, 200L, client -> { });
        mark(steps, "hud-let-go");
        waitMark(steps, "hud-c4-lies", 60_000L);
        later(steps, 300L, client -> check("hud-radar-dropped-c4-for-a-mate", radar() != null && radar().bomb() != null && !radar().planted(), seen()));
        mark(steps, "hud-c4-lies-matehud1");
        waitMark(steps, "hud-planted", 60_000L);
        later(steps, 300L, client -> check("hud-radar-planted-c4-for-a-mate", radar() != null && radar().bomb() != null && radar().planted(), seen()));

        // Round 2: the vote with other keys
        waitMark(steps, "hud-vote", 120_000L);
        soft(steps, "hud-asked", client -> CsgoCalls.state().vote() != null, 6_000L, client -> {
            CsgoVoteKeys.YES_KEY.setKey(InputConstants.getKey("key.keyboard.y"));
            KeyMapping.resetMapping();
            String keys = String.valueOf(call(CsgoVoteKeys.class, "keys"));
            check("hud-vote-hint-names-the-new-key", keys.startsWith("Y "), keys);
        });
        // The line is written anew with every second that is told.
        later(steps, 1_300L, client -> shot(client, "vote_key_y"));
        later(steps, 200L, client -> {
            boolean old = CsgoVoteKeys.takes(client, InputConstants.KEY_F1, InputConstants.PRESS);
            check("hud-vote-old-key-is-free", !old && CsgoCalls.state().vote() != null && CsgoCalls.state().vote().own() == 0, "F1 taken " + old);
            check("hud-vote-new-key-votes", CsgoVoteKeys.takes(client, InputConstants.KEY_Y, InputConstants.PRESS), String.valueOf(CsgoCalls.state().vote()));
        });
        later(steps, 500L, client -> {
            CsgoVoteKeys.YES_KEY.setKey(CsgoVoteKeys.YES_KEY.getDefaultKey());
            KeyMapping.resetMapping();
        });
        mark(steps, "hud-voted");

        // A panel of a round and a report are left on the screen, and the line is lost
        waitMark(steps, "hud-unplug", 60_000L);
        later(steps, 300L, client -> {
            try {
                var field = com.tacz.guns.csgo.client.CsgoResultPanel.class.getDeclaredField("since");
                field.setAccessible(true);
                field.setLong(null, System.currentTimeMillis());
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException(error);
            }
            com.tacz.guns.csgo.client.CsgoDamageReport.apply(List.of(new com.tacz.guns.csgo.client.CsgoDamageReport.Entry(id(client, ENEMY), 50, 2, 0, 0)));
        });
        goOffline(steps, true, 4_000L);
        later(steps, 1_500L, client -> {
            long panel = (long) secret(com.tacz.guns.csgo.client.CsgoResultPanel.class, null, "since");
            var report = (java.util.Map<?, ?>) secret(com.tacz.guns.csgo.client.CsgoDamageReport.class, null, "entries");
            check("hud-nothing-of-the-panels-is-left-after-a-lost-line", panel == 0L && report.isEmpty() && matchActive(), "panel since " + panel + ", report " + report.size() + ", in the match " + matchActive());
        });
        mark(steps, "hud-plugged");
        waitMark(steps, "hud-second-over", 300_000L);
        mark(steps, "matehud1-done");
        waitMark(steps, "hud-all-over", 120_000L);
        return steps;
    }

    static List<Step> otherSteps() {
        List<Step> steps = new ArrayList<>();
        start(steps, "matehud2");
        seenOutside(steps, "matehud2");
        join(steps, "matehud2", "hud-room", "join_t", ROOM, "matehud2-ready");

        // The end of the match: the chat key opens an empty chat
        soft(steps, "hud-end-page", TaczDevHud::endPage, 500_000L, client -> check("hud-end-page-is-there", endPage(client), String.valueOf(TaczClientAccess.screen(client))));
        later(steps, 1_500L, client -> {
            int key = net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.getBoundKeyOf(client.options.keyChat).getValue();
            TaczDevFire.system(client, key, 1, 0);
            TaczDevInputLock.scripted = true;
            try {
                var typed = net.minecraft.client.KeyboardHandler.class.getDeclaredMethod("charTyped", long.class, net.minecraft.client.input.CharacterEvent.class);
                typed.setAccessible(true);
                typed.invoke(client.keyboardHandler, client.getWindow().handle(), new net.minecraft.client.input.CharacterEvent('t'));
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException(error);
            } finally {
                TaczDevInputLock.scripted = false;
            }
            TaczDevFire.system(client, key, 0, 0);
        });
        later(steps, 600L, client -> {
            String typed = "no chat";
            if (TaczClientAccess.screen(client) instanceof ChatScreen chat) typed = ((net.minecraft.client.gui.components.EditBox) secret(ChatScreen.class, chat, "input")).getValue();
            check("hud-chat-from-the-end-page-is-empty", typed.isEmpty(), "'" + typed + "'");
            TaczClientAccess.setScreen(client, null);
        });
        later(steps, 600L, client -> check("hud-end-page-comes-back-after-the-chat", endPage(client), String.valueOf(TaczClientAccess.screen(client))));
        mark(steps, "matehud2-first-over");

        // The second match: only watching
        join(steps, "matehud2", "hud-second-room", "spectate", SECOND, "matehud2-second-ready");
        waitMark(steps, "hud-drop", 300_000L);
        // The server lets nobody fly while there is somebody to watch: to sneak goes to the next one.
        later(steps, 500L, client -> { mate = watched(client); client.options.keyShift.setDown(true); });
        later(steps, 500L, client -> client.options.keyShift.setDown(false));
        later(steps, 1_000L, client -> check("hud-watcher-does-not-get-a-free-view", client.player.isSpectator() && !watched(client).isEmpty(), "watched '" + mate + "', now '" + watched(client) + "'"));
        // What is written when nobody is left to watch; here only our own camera is taken off.
        later(steps, 200L, client -> client.setCameraEntity(client.player));
        later(steps, 400L, client -> {
            check("hud-watcher-reads-free-view", client.player.isSpectator() && watched(client).isEmpty() && line("CsgoWatchHud", "FREE").startsWith("自由视角"),
                    "'" + line("CsgoWatchHud", "FREE") + "', watches '" + watched(client) + "'");
            shot(client, "free_view");
        });
        later(steps, 500L, client -> client.options.keyShift.setDown(true));
        later(steps, 500L, client -> client.options.keyShift.setDown(false));
        waitMark(steps, "hud-second-over", 400_000L);
        mark(steps, "matehud2-done");
        waitMark(steps, "hud-all-over", 120_000L);
        return steps;
    }

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        start(steps, "bothud");
        seenOutside(steps, "bothud");
        join(steps, "bothud", "hud-room", "join_ct", ROOM, "bothud-ready");

        // Round 1: chat and commands of somebody who is no operator
        waitMark(steps, "hud-chat", 200_000L);
        noLocatorBar(steps, "bothud");
        later(steps, 1_000L, client -> {
            check("hud-team-chat-stays-in-the-team", heard("hudall-host") && !heard("hudteam-host"), "room " + heard("hudall-host") + ", team " + heard("hudteam-host"));
            client.player.connection.sendChat("hudteam-bot");
        });
        later(steps, 1_000L, client -> {
            check("hud-team-chat-says-the-other-side", heardBoth("hudteam-bot", "保卫者"), "保卫者 in the line");
            client.player.connection.sendCommand("list");
        });
        later(steps, 1_000L, client -> check("hud-a-command-outside-the-list-is-stopped", heard("对局中只能使用"), "told " + heard("对局中只能使用")));
        mark(steps, "hud-chat-bothud");

        // Killed by the host's pistol
        waitMark(steps, "hud-shoot", 60_000L);
        when(steps, "hud-bot-dead", TaczDevHud::dead, 60_000L, client -> { });
        later(steps, 700L, client -> {
            String gun = told("hud-gun");
            check("hud-card-names-who-and-what", line("CsgoWatchHud", "KILLER").equals(HOST) && gun.equals(secret(CsgoWatchHud.class, null, "weapon")) && !line("CsgoWatchHud", "WEAPON").isEmpty(),
                    line("CsgoWatchHud", "KILLER") + " with " + secret(CsgoWatchHud.class, null, "weapon") + " '" + line("CsgoWatchHud", "WEAPON") + "', the host held " + gun);
            shot(client, "card");
        });
        later(steps, 3_500L, client -> {
            check("hud-wiped-side-waits-for-the-next-round", line("CsgoWatchHud", "FREE").equals("队友全部阵亡 · 等待下一回合"), "'" + line("CsgoWatchHud", "FREE") + "'");
            shot(client, "wiped");
        });

        // Round 2: a smoke at the own feet
        waitMark(steps, "hud-freeze2", 60_000L);
        later(steps, 500L, client -> arenaAction("buy_item", SMOKE));
        waitMark(steps, "hud-smoke", 120_000L);
        smoke(steps, "hud-smoke-for-the-enemy");

        soft(steps, "hud-end-page", TaczDevHud::endPage, 300_000L, client -> {
            long after = System.currentTimeMillis() - endSince();
            if (endPage(client) && after < 800L) {
                TaczClientAccess.screen(client).mouseClicked(click(), false);
                check("hud-end-page-ignores-an-early-click", endPage(client), after + " ms after it came");
            } else log("too late for the early click: " + after + " ms");
            var own = result() == null ? null : result().own();
            check("hud-end-page-own-numbers-of-the-loser", own != null && result().winner() == 0 && own.kills() == 0 && own.deaths() == 2, String.valueOf(result()));
        });
        later(steps, 2_000L, client -> { if (endPage(client)) TaczClientAccess.screen(client).mouseClicked(click(), false); });
        later(steps, 300L, client -> check("hud-end-page-closes-with-a-click", !endPage(client) && result() != null, String.valueOf(TaczClientAccess.screen(client))));
        mark(steps, "bothud-first-over");

        // The second match: the C4 on the ground and planted
        join(steps, "bothud", "hud-second-room", "join_ct", SECOND, "bothud-second-ready");
        waitMark(steps, "hud-second-freeze", 200_000L);
        later(steps, 500L, client -> arenaAction("buy_item", SMOKE));
        waitMark(steps, "hud-c4-lies", 200_000L);
        later(steps, 300L, client -> check("hud-radar-dropped-c4-not-for-the-enemy", radar() != null && radar().bomb() == null, seen()));
        mark(steps, "hud-c4-lies-bothud");
        waitMark(steps, "hud-planted", 60_000L);
        later(steps, 1_000L, client -> check("hud-radar-planted-c4-not-before-it-is-seen", radar() != null && radar().bomb() == null, seen()));
        mark(steps, "hud-planted-bothud");
        waitMark(steps, "hud-c4-smoke", 30_000L);
        smoke(steps, "hud-smoke-for-the-c4");
        later(steps, 2_500L, client -> { client.player.setYRot(180.0f); client.player.setXRot(25.0f); });
        later(steps, 1_500L, client -> {
            check("hud-radar-c4-behind-smoke-is-not-seen", radar() != null && radar().bomb() == null, seen());
            shot(client, "c4_behind_smoke");
        });
        soft(steps, "hud-smoke-gone", client -> radar() != null && radar().bomb() != null, 22_000L,
                client -> check("hud-radar-c4-is-seen-once-the-smoke-is-gone", radar() != null && radar().bomb() != null && radar().planted(), seen()));
        mark(steps, "hud-c4-smoke-done");
        waitMark(steps, "hud-second-over", 300_000L);
        mark(steps, "bothud-done");
        waitMark(steps, "hud-all-over", 120_000L);
        return steps;
    }

    private static void smoke(List<Step> steps, String name) {
        later(steps, 300L, client -> select(client, SMOKE));
        later(steps, 1_400L, client -> client.player.setXRot(90.0f));
        later(steps, 300L, client -> check(name, throwHeld(client), "slot " + client.player.getInventory().getSelectedSlot()));
    }

    private static net.minecraft.client.input.MouseButtonEvent click() {
        return new net.minecraft.client.input.MouseButtonEvent(10.0, 10.0, new net.minecraft.client.input.MouseButtonInfo(0, 0));
    }

    /** Whether one line of the chat has both. */
    private static boolean heardBoth(String one, String two) {
        for (Object line : (java.util.Set<?>) secret(TaczDevSelfCheck.class, null, "heard")) {
            if (String.valueOf(line).contains(one) && String.valueOf(line).contains(two)) return true;
        }
        return false;
    }
}
