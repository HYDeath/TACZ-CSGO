package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.entity.ShootResult;
import com.tacz.guns.client.bridge.Cs2FlashOverlay;
import com.tacz.guns.client.gameplay.KnifeGunClient;
import com.tacz.guns.client.gui.overlay.GunHudOverlay;
import com.tacz.guns.client.input.BombDefuseClient;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoCalls;
import com.tacz.guns.csgo.client.CsgoDamageReport;
import com.tacz.guns.csgo.client.CsgoKillFeed;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.csgo.client.CsgoPings;
import com.tacz.guns.csgo.client.CsgoVoteKeys;
import com.tacz.guns.csgo.client.CsgoWatchHud;
import com.tacz.guns.csgo.client.MatchDraw;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ClientMessageCsgoRadio;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/** Three against one: the points 79 to 84 and what was different from CS2. Roles fresh, matefresh1, matefresh2 and botfresh. */
final class TaczDevNew {
    private static final String ROOM = "freshroom";
    private static final String HOST = "TaczSelfCheck";
    private static final String MATE = TaczDevSelfCheck.mate("matefresh1");
    private static final String OTHER_MATE = TaczDevSelfCheck.mate("matefresh2");
    private static final String ENEMY = "TaczBot";
    private static final String[] OTHERS = {"matefresh1", "matefresh2", "botfresh"};
    private static final String HE = "lrtactical:m67";
    private static final String FLASH = "lrtactical:flash_grenade";
    private static final String SMOKE = "lrtactical:smoke_grenade";

    private static long since;
    private static float before;
    private static double slowest;
    private static float brightest;

    private TaczDevNew() {}

    /** On every tick of these roles: what is over before a step could look. */
    static void tick(Minecraft client) {
        if (client.player == null) return;
        AttributeModifier slow = client.player.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(Identifier.parse("ygcsgo:hit_slowdown"));
        if (slow != null) slowest = Math.min(slowest, slow.amount());
        brightest = Math.max(brightest, alpha());
    }

    private static float alpha() {
        try {
            var method = Cs2FlashOverlay.class.getDeclaredMethod("currentAlpha", long.class);
            method.setAccessible(true);
            return (float) method.invoke(null, System.nanoTime());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Player player(Minecraft client, String name) {
        for (Player other : client.level.players()) if (other.getScoreboardName().equals(name)) return other;
        return null;
    }

    private static void aimAt(Minecraft client, String name, double height) {
        Player other = player(client, name);
        if (other == null) return;
        var way = other.position().add(0.0, height, 0.0).subtract(client.player.getEyePosition());
        client.player.setYRot((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
        client.player.setXRot((float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance())));
    }

    private static void put(List<Step> steps, String who, double x, double y, double z, int yaw, int pitch) {
        steps.add(new Step(200L, client -> now(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f %d %d", who, baseX + x, baseY + y, baseZ + z, yaw, pitch))));
    }

    /** The console needs up to some seconds to move somebody, with a proxy and four clients on this machine. */
    private static boolean near(Minecraft client, String who, double x, double z) {
        var one = who.equals(client.player.getScoreboardName()) ? client.player : player(client, who);
        return one != null && Math.hypot(one.getX() - baseX - x, one.getZ() - baseZ - z) < 0.8;
    }

    private static void now(String text) {
        List<Step> one = new ArrayList<>();
        console(one, 0L, text);
        one.getFirst().action().accept(Minecraft.getInstance());
    }

    private static void when(List<Step> steps, String label, Predicate<Minecraft> gate, long most, java.util.function.Consumer<Minecraft> then) {
        steps.add(new Step(0L, then, label, gate, most, null));
    }

    private static int slot(Minecraft client, String id) {
        for (int i = 0; i < 9; i++) if (gunIdAt(client, i).equals(id) || isThrowable(client.player.getInventory().getItem(i), id)) return i;
        return -1;
    }

    private static void bought(List<Step> steps, String id) {
        buyStep(steps, id);
        steps.add(new Step(0L, client -> { }, "bought-" + id, client -> slot(client, id) >= 0, 6_000L, null));
    }

    private static void click(KeyMapping key) { KeyMapping.click(net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.getBoundKeyOf(key)); }

    private static void pingNow(Minecraft client) {
        log(String.format(Locale.ROOT, "ping along %.1f %.1f, told the server %.1f %.1f", client.player.getYRot(), client.player.getXRot(),
                ((Number) secret(net.minecraft.client.player.LocalPlayer.class, client.player, "yRotLast")).floatValue(), ((Number) secret(net.minecraft.client.player.LocalPlayer.class, client.player, "xRotLast")).floatValue()));
        click(CsgoPings.KEY);
    }

    private static ShootResult shoot(Minecraft client) { return IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot(); }

    @SuppressWarnings("unchecked")
    private static List<Object> feed() { return new ArrayList<>((List<Object>) secret(CsgoKillFeed.class, null, "LINES")); }

    private static String told(Object owner, String field) {
        Object line = secret(owner instanceof Class<?> type ? type : owner.getClass(), owner instanceof Class<?> ? null : owner, field);
        if (line == null) return "";
        Object text = secret(line.getClass(), line, "source");
        return text instanceof net.minecraft.network.chat.Component component ? component.getString() : String.valueOf(text);
    }

    private static String lines() {
        StringBuilder all = new StringBuilder();
        for (Object line : feed()) {
            all.append('[').append(told(line, "killer")).append(" + ").append(told(line, "assister")).append(" flash ").append(secret(line.getClass(), line, "byFlash"))
                    .append(" with ").append(secret(line.getClass(), line, "weapon")).append('/').append(told(line, "weaponName")).append(" > ").append(told(line, "victim")).append("] ");
        }
        return all.toString();
    }

    private static Object last(String victim) {
        List<Object> all = feed();
        for (int i = all.size() - 1; i >= 0; i--) if (told(all.get(i), "victim").equals(victim)) return all.get(i);
        return null;
    }

    private static Map<?, ?> pings() { return (Map<?, ?>) secret(CsgoPings.class, null, "PINGS"); }

    private static void ends(List<Step> steps, int round) {
        console(steps, 700L, "kill " + ENEMY);
        steps.add(waitPhase(round + 1, "FREEZE", 60_000L));
        steps.add(new Step(1_200L, client -> { }));
    }

    /** Alone against one: what the server says to a grenade that is thrown too early, and to a ping of a place after one of an enemy. Roles draw and botdraw. */
    static List<Step> drawHostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        waitMark(steps, "botdraw-online", 400_000L);
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|5|0|false|true|true|selftest");
        act(steps, 1_500L, "team_t", "");
        mark(steps, "new-room");
        waitMark(steps, "botdraw-ready", 90_000L);
        steps.add(waitPhase(1, "FREEZE", 90_000L));
        steps.add(new Step(1_500L, client -> { }));
        bought(steps, HE);
        steps.add(waitPhase(1, "LIVE", 60_000L));
        put(steps, HOST, 0.5, 0, -11.5, 0, 0);
        put(steps, ENEMY, 0.5, 0, -5.5, 180, 0);
        steps.add(new Step(1_500L, client -> { arenaSelect(client, 1); aimAt(client, ENEMY, 1.0); }));
        for (int i = 0; i < 3; i++) {
            int number = i;
            steps.add(new Step(400L, client -> aimAt(client, ENEMY, 1.0)));
            steps.add(new Step(300L, client -> pingNow(client)));
            steps.add(new Step(700L, client -> { check("draw-ping-of-an-enemy-" + number, pinged(true), pings().size() + " pings"); client.player.setYRot(60.0f - 40.0f * number); client.player.setXRot(30.0f); }));
            if (i == 2) break;
            steps.add(new Step(300L, client -> pingNow(client)));
            steps.add(new Step(700L, client -> check("draw-ping-of-a-place-" + number, pinged(false), pings().size() + " pings")));
        }
        for (int i = 0; i < 2; i++) {
            int number = i;
            steps.add(new Step(300L, client -> arenaSelect(client, number == 0 ? 2 : 1)));
            steps.add(new Step(1_500L, client -> { arenaSelect(client, slot(client, HE)); aimAt(client, ENEMY, 0.2); }));
            steps.add(new Step(300L, client -> log("too early -> " + throwHeld(client))));
            steps.add(new Step(700L, client -> check("draw-the-server-keeps-it-back-" + number, slot(client, HE) >= 0, "HE in slot " + slot(client, HE))));
        }
        steps.add(new Step(100L, client -> arenaSelect(client, slot(client, HE))));
        steps.add(new Step(1_200L, client -> { aimAt(client, ENEMY, 0.2); check("draw-then-it-flies", throwHeld(client), ""); }));
        steps.add(new Step(700L, client -> check("draw-it-is-gone", slot(client, HE) < 0, "HE in slot " + slot(client, HE))));
        console(steps, 300L, "kill " + ENEMY);
        waitMark(steps, "draw-died", 15_000L);
        mark(steps, "draw-over");
        command(steps, 2_000L, "csgo admin close " + ROOM);
        steps.add(new Step(1_000L, client -> { }));
        return steps;
    }

    private static boolean pinged(boolean enemy) {
        return pings().size() == 1 && (boolean) secret(pings().values().iterator().next().getClass(), pings().values().iterator().next(), "enemy") == enemy;
    }

    static List<Step> drawEnemySteps() {
        List<Step> steps = new ArrayList<>();
        join(steps, "botdraw", "join_ct");
        when(steps, "draw-dead", client -> matchActive() && (client.player.isDeadOrDying() || client.player.isSpectator()), 300_000L, client -> log("dead " + client.player.isDeadOrDying()));
        for (int i = 0; i < 4; i++) {
            int number = i;
            steps.add(new Step(100L, client -> { check("draw-no-page-of-the-game-" + number, TaczDevSelfCheck.deathPages == 0, TaczDevSelfCheck.deathPages + " pages, dead " + client.player.isDeadOrDying()); shot(client, "dead" + number); }));
        }
        when(steps, "draw-watches", client -> client.player.isSpectator(), 6_000L, client -> check("draw-the-server-brings-them-back", true, ""));
        steps.add(new Step(300L, client -> shot(client, "watches")));
        mark(steps, "draw-died");
        waitMark(steps, "draw-over", 400_000L);
        return steps;
    }

    /** As another mod asks for it. */
    private static int[] top() {
        return ((java.util.function.Supplier<int[]>) net.fabricmc.loader.api.FabricLoader.getInstance().getObjectShare().get("tacz:match_top")).get();
    }

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        for (String who : OTHERS) waitMark(steps, who + "-online", 400_000L);
        console(steps, 200L, "time set noon");
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|5|0|false|true|true|selftest");
        act(steps, 1_500L, "team_t", "");
        openRules(steps);
        ruleClicks(steps, "回合时间", true, true, 6);
        steps.add(new Step(1_700L, client -> { check("new-rules", ruleText("阵亡时掉的手雷").equals("全部") && !ruleText("踢出打队友的人").equals("missing") && !ruleText("可以投票踢人").equals("missing"),
                ruleText("阵亡时掉的手雷") + ", " + ruleText("踢出打队友的人") + ", " + ruleText("可以投票踢人")); client.player.closeContainer(); }));
        mark(steps, "new-room");
        for (String who : OTHERS) waitMark(steps, who + "-ready", 90_000L);

        // Round 1: radio, ping, the time in the hand, an HE that slows, an assist, the cards and the report
        steps.add(waitPhase(1, "FREEZE", 90_000L));
        steps.add(new Step(1_500L, client -> NetworkHandler.sendToServer(new ClientMessageCsgoRadio(6))));
        mark(steps, "new-radio-1");
        bought(steps, HE);
        steps.add(waitPhase(1, "LIVE", 60_000L));
        put(steps, HOST, 0.5, 0, -11.5, 0, 0);
        put(steps, MATE, 3.5, 0, -11.5, 0, 0);
        put(steps, OTHER_MATE, -9.5, 0, -13.5, 0, 0);
        put(steps, ENEMY, 0.5, 0, -5.5, 180, 0);
        steps.add(new Step(1_500L, client -> { arenaSelect(client, 1); aimAt(client, ENEMY, 1.0); }));
        steps.add(new Step(300L, client -> pingNow(client)));
        when(steps, "new-ping-enemy", client -> pings().size() == 1, 3_000L, client -> check("new-ping-of-an-enemy", (boolean) secret(pings().values().iterator().next().getClass(), pings().values().iterator().next(), "enemy"), "own"));
        mark(steps, "new-pinged-enemy");
        waitMark(steps, "new-saw-enemy", 10_000L);
        steps.add(new Step(300L, client -> { client.player.setYRot(60.0f); client.player.setXRot(30.0f); }));
        steps.add(new Step(300L, client -> { pingNow(client); }));
        steps.add(new Step(700L, client -> { check("new-ping-of-a-place", pings().size() == 1 && !(boolean) secret(pings().values().iterator().next().getClass(), pings().values().iterator().next(), "enemy"), pings().size() + " pings"); shot(client, "ping"); }));
        mark(steps, "new-pinged-place");
        steps.add(new Step(200L, client -> arenaSelect(client, 2)));
        steps.add(new Step(250L, client -> check("new-the-knife-is-not-ready", !MatchDraw.ready(client.player) && !KnifeGunClient.swing(KnifeGunClient.LIGHT), "ready " + MatchDraw.ready(client.player))));
        steps.add(new Step(1_000L, client -> check("new-the-knife-is-ready-after-a-second", KnifeGunClient.swing(KnifeGunClient.LIGHT), "ready " + MatchDraw.ready(client.player))));
        steps.add(new Step(700L, client -> { arenaSelect(client, slot(client, HE)); aimAt(client, ENEMY, 0.2); }));
        steps.add(new Step(300L, client -> { check("new-the-grenade-is-not-ready", !MatchDraw.ready(client.player), "slot " + client.player.getInventory().getSelectedSlot()); throwHeld(client); }));
        // The client takes it out of the hand at once, the server gives it back when its answer is here
        steps.add(new Step(500L, client -> { }));
        when(steps, "new-kept-back", client -> slot(client, HE) >= 0, 5_000L, client -> check("new-the-server-keeps-it-back", true, "HE in slot " + slot(client, HE)));
        steps.add(new Step(100L, client -> arenaSelect(client, slot(client, HE))));
        steps.add(new Step(1_200L, client -> { aimAt(client, ENEMY, 0.4); check("new-he-thrown", throwHeld(client), ""); }));
        mark(steps, "new-he");
        waitMark(steps, "new-he-felt", 12_000L);
        steps.add(new Step(300L, client -> arenaSelect(client, 1)));
        mark(steps, "new-mate-kills");
        when(steps, "new-first-kill", client -> last(ENEMY) != null, 25_000L, client -> check("new-an-assist-from-25-damage", told(last(ENEMY), "killer").equals(MATE) && told(last(ENEMY), "assister").contains(HOST), lines()));
        steps.add(new Step(900L, client -> {
            Map<?, ?> report = (Map<?, ?>) secret(CsgoDamageReport.class, null, "entries");
            check("new-other-mods-know-the-top", top() != null && top()[3] >= com.tacz.guns.csgo.client.MatchHud.layout().report.bottom() && top()[3] < client.getWindow().getHeight() / 2, java.util.Arrays.toString(top()));
            check("new-the-report-after-the-round", report.size() == 1 && ((CsgoDamageReport.Entry) report.values().iterator().next()).dealt() >= 25, CsgoMatchHudState.phase() + " " + report);
            shot(client, "report");
        }));
        // The border also holds after the round
        put(steps, HOST, 19.5, 0, 0.5, 0, 0);
        steps.add(new Step(2_500L, client -> check("new-the-border-holds-after-the-round", client.player.getX() < baseX + 17.5, CsgoMatchHudState.phase() + " at x " + (client.player.getX() - baseX))));

        // Round 2: the own HE kills, and all grenades fall; the enemy falls to death
        steps.add(waitPhase(2, "FREEZE", 60_000L));
        steps.add(new Step(1_000L, client -> check("new-the-report-is-gone", ((Map<?, ?>) secret(CsgoDamageReport.class, null, "entries")).isEmpty(), "")));
        bought(steps, HE);
        bought(steps, FLASH);
        bought(steps, SMOKE);
        steps.add(waitPhase(2, "LIVE", 60_000L));
        put(steps, HOST, 6.5, 0, -11.5, 0, 90);
        console(steps, 300L, "damage " + HOST + " 85");
        steps.add(new Step(300L, client -> arenaSelect(client, slot(client, HE))));
        steps.add(new Step(1_400L, client -> { client.player.setXRot(90.0f); throwHeld(client); }));
        when(steps, "new-own-he", client -> last(HOST) != null, 8_000L, client -> check("new-the-own-grenade-is-named", secret(last(HOST).getClass(), last(HOST), "weapon").equals(HE) && told(last(HOST), "killer").isEmpty()
                && told(CsgoWatchHud.class, "KILLER").startsWith("死于自己的"), lines() + told(CsgoWatchHud.class, "KILLER")));
        steps.add(new Step(3_000L, client -> {
            int lying = 0;
            for (var entity : client.level.entitiesForRendering()) if (entity instanceof ItemEntity item && (isThrowable(tryRebuild(item), FLASH) || isThrowable(tryRebuild(item), SMOKE))) lying++;
            check("new-all-grenades-fall", lying == 2, lying + " grenades on the ground");
            shot(client, "own_he");
        }));
        put(steps, ENEMY, -6.5, 26, -6.5, 0, 0);
        when(steps, "new-fall", client -> last(ENEMY) != null && told(last(ENEMY), "killer").isEmpty(), 8_000L, client -> { check("new-a-fall-is-named", told(last(ENEMY), "weaponName").equals("坠落"), lines()); shot(client, "fall"); });

        // Round 3: a flash that helps; every gun has its own reserve
        steps.add(waitPhase(3, "FREEZE", 60_000L));
        steps.add(new Step(1_000L, client -> { }));
        bought(steps, "lradd:p250");
        bought(steps, "lradd:p90");
        steps.add(new Step(300L, client -> arenaSelect(client, slot(client, "lradd:p250"))));
        steps.add(new Step(700L, client -> { GunHudOverlay.read(client.player, client.player.getMainHandItem()); check("new-the-p250-has-its-own-reserve", GunHudOverlay.reserve() == 39, "reserve " + GunHudOverlay.reserve()); }));
        steps.add(new Step(300L, client -> arenaSelect(client, slot(client, "lradd:p90"))));
        steps.add(new Step(700L, client -> { GunHudOverlay.read(client.player, client.player.getMainHandItem()); check("new-the-p90-has-its-own-reserve", GunHudOverlay.reserve() == 100, "reserve " + GunHudOverlay.reserve()); }));
        steps.add(waitPhase(3, "LIVE", 60_000L));
        put(steps, HOST, 0.5, 0, -11.5, 180, 0);
        put(steps, MATE, 3.5, 0, -11.5, 0, 0);
        put(steps, ENEMY, 0.5, 0, -4.5, 180, 0);
        mark(steps, "new-flash");
        waitMark(steps, "new-is-blind", 20_000L);
        steps.add(new Step(100L, client -> aimAt(client, ENEMY, 1.5)));
        for (int i = 0; i < 12; i++) steps.add(new Step(110L, client -> { if (last(ENEMY) == null) { aimAt(client, ENEMY, 1.5); shoot(client); } }));
        when(steps, "new-flash-kill", client -> last(ENEMY) != null, 5_000L, client -> check("new-a-flash-assist", (boolean) secret(last(ENEMY).getClass(), last(ENEMY), "byFlash") && told(last(ENEMY), "assister").equals(MATE), lines()));
        steps.add(new Step(500L, client -> { check("new-own-kills-of-the-round", CsgoKillFeed.ownKills() == 1, "kills " + CsgoKillFeed.ownKills()); shot(client, "flash_assist"); }));

        // Round 4: the C4 with the use key, and the hands of whoever defuses
        steps.add(waitPhase(4, "FREEZE", 60_000L));
        steps.add(new Step(1_000L, client -> check("new-the-kills-begin-again", CsgoKillFeed.ownKills() == 0, "kills " + CsgoKillFeed.ownKills())));
        steps.add(waitPhase(4, "LIVE", 60_000L));
        put(steps, ENEMY, -12.5, 0, 12.5, 180, 0);
        steps.add(new Step(300L, client -> { for (String who : new String[]{HOST, MATE, OTHER_MATE}) now(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f 0 30", who, baseX + 13.5, (double) baseY, baseZ + 0.5)); }));
        planterSteps(steps);
        put(steps, HOST, 0.5, 0, -14.5, 0, 0);
        put(steps, MATE, 2.5, 0, -14.5, 0, 0);
        put(steps, OTHER_MATE, 4.5, 0, -14.5, 0, 0);
        mark(steps, "new-planted");
        waitMark(steps, "new-defused", 60_000L);

        // Round 5: a vote puts one out; who is out of the match is not blinded by it
        steps.add(waitPhase(5, "FREEZE", 60_000L));
        steps.add(new Step(1_200L, client -> { }));
        bought(steps, FLASH);
        steps.add(waitPhase(5, "LIVE", 60_000L));
        steps.add(new Step(300L, client -> client.player.connection.sendCommand("csgo votekick " + OTHER_MATE)));
        when(steps, "new-kick-vote", client -> CsgoCalls.state().vote() != null, 5_000L, client -> { check("new-a-vote-to-kick", CsgoCalls.state().vote().yes() == 1, String.valueOf(CsgoCalls.state().vote())); shot(client, "vote_kick"); });
        mark(steps, "new-kick-asked");
        when(steps, "new-kicked", client -> heard("被队友投票请出比赛"), 15_000L, client -> { });
        steps.add(new Step(2_000L, client -> check("new-the-vote-puts-them-out", Math.max(CsgoMatchHudState.terrorists().size(), CsgoMatchHudState.counterTerrorists().size()) == 2, CsgoMatchHudState.terrorists().size() + " and " + CsgoMatchHudState.counterTerrorists().size())));
        waitMark(steps, "new-is-out", 20_000L);
        put(steps, HOST, 0.5, 0, -11.5, 0, 0);
        put(steps, MATE, 14.5, 0, -14.5, 90, 0);
        put(steps, OTHER_MATE, 0.5, 0, -4.5, 180, 0);
        mark(steps, "new-flash-outside");
        steps.add(new Step(800L, client -> arenaSelect(client, slot(client, FLASH))));
        steps.add(new Step(1_300L, client -> { client.player.setYRot(0.0f); client.player.setXRot(5.0f); throwHeld(client); client.player.setYRot(180.0f); }));
        steps.add(new Step(3_000L, client -> { }));
        mark(steps, "new-flash-outside-over");
        waitMark(steps, "new-outside-saw", 10_000L);

        // Over the edge of the platform while crouching, and nothing lifts anybody onto a block
        put(steps, HOST, 0.5, 8, 3.5, 180, 0);
        steps.add(new Step(900L, client -> { client.options.keyShift.setDown(true); client.options.keyUp.setDown(true); }));
        steps.add(new Step(300L, client -> { client.options.keyShift.setDown(false); client.options.keyUp.setDown(false); check("new-crouching-over-the-edge", true, "y " + (client.player.getY() - baseY)); },
                "fell", client -> client.player.getY() < baseY + 7.0, 6_000L, null));
        steps.add(new Step(1_200L, client -> {
            client.options.autoJump().set(true);
            try {
                var method = LocalPlayer.class.getDeclaredMethod("canAutoJump");
                method.setAccessible(true);
                check("new-no-auto-jump", !(boolean) method.invoke(client.player), "");
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
            client.options.autoJump().set(false);
            check("new-hurt-by-the-fall-only", client.player.getHealth() > 0.0f, "health " + client.player.getHealth());
        }));

        // The knife of a mate in the back at the start of a round is too much
        ends(steps, 5);
        steps.add(waitPhase(6, "LIVE", 60_000L));
        steps.add(new Step(0L, client -> {
            now(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f 0 0", HOST, baseX + 0.5, (double) baseY, baseZ - 10.5));
            now(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f 0 0", MATE, baseX + 0.5, (double) baseY, baseZ - 11.6));
            before = client.player.getHealth();
        }));
        when(steps, "new-back-to-back", client -> near(client, HOST, 0.5, -10.5) && near(client, MATE, 0.5, -11.6), 10_000L, client -> { });
        mark(steps, "new-stab");
        when(steps, "new-stabbed", client -> heard("因为伤害队友被请出比赛"), 12_000L, client -> { });
        steps.add(new Step(1_500L, client -> check("new-who-hurts-mates-is-put-out", client.player.getHealth() < before && CsgoMatchHudState.terrorists().size() == 1,
                "health " + before + " -> " + client.player.getHealth() + ", " + CsgoMatchHudState.terrorists().size() + " on the side")));
        mark(steps, "new-end");
        for (String who : OTHERS) waitMark(steps, who + "-done", 30_000L);
        command(steps, 500L, "csgo admin close " + ROOM);
        steps.add(new Step(2_000L, client -> { }));
        return steps;
    }

    private static net.minecraft.world.item.ItemStack tryRebuild(ItemEntity item) { return com.tacz.guns.client.util.ProxyGunRebuilder.tryRebuild(item.getItem()); }

    /** Whoever of the three has the C4 plants it with the use key. */
    private static void planterSteps(List<Step> steps) {
        steps.add(new Step(1_500L, client -> {
            int slot = slot(client, "lrtactical:c4");
            if (slot < 0) return;
            arenaSelect(client, slot);
            since = System.currentTimeMillis();
            client.options.keyInventory.setDown(true);
        }));
        steps.add(new Step(0L, client -> {
            boolean own = client.options.keyInventory.isDown();
            client.options.keyInventory.setDown(false);
            long took = System.currentTimeMillis() - since;
            if (own) check("new-the-use-key-plants", took > 4_000L && took < 6_500L, took + " ms with 1.2 s in the hand and 3.2 s of planting");
        }, "new-c4-planted", client -> CsgoMatchHudState.bombPlanted(), 20_000L, null));
    }

    private static void join(List<Step> steps, String role, String side) {
        mark(steps, role + "-online");
        waitMark(steps, "new-room", 400_000L);
        sameBase(steps);
        act(steps, 1_000L, side, ROOM);
        act(steps, 4_000L, "ready", "");
        mark(steps, role + "-ready");
    }

    private static boolean pageOpen;

    static List<Step> mateSteps(String role) {
        boolean first = role.equals("matefresh1");
        List<Step> steps = new ArrayList<>();
        join(steps, role, "join_t");
        if (!first) {
            // The match begins while the page for the crosshair is open
            steps.add(new Step(0L, client -> {
                try {
                    var page = Class.forName("com.tacz.guns.csgo.client.CsgoCrosshairScreen").getDeclaredConstructors()[0];
                    page.setAccessible(true);
                    com.tacz.guns.client.compat.TaczClientAccess.setScreen(client, (net.minecraft.client.gui.screens.Screen) page.newInstance((Object) null));
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
                pageOpen = !CsgoMatchHudState.matchActive() && com.tacz.guns.client.compat.TaczClientAccess.screen(client) != null;
            }));
        }
        waitMark(steps, "new-radio-1", 200_000L);
        if (!first) steps.add(new Step(0L, client -> check("new-the-crosshair-page-closes", pageOpen && com.tacz.guns.client.compat.TaczClientAccess.screen(client) == null,
                "was open " + pageOpen + ", now " + com.tacz.guns.client.compat.TaczClientAccess.screen(client))));
        steps.add(new Step(1_200L, client -> { check("new-a-mate-reads-the-radio", (heard("我们打 A 点") || heard("Our plan is A")) && heard("潜伏者"), "heard"); shot(client, "radio_chat"); }));
        if (first) {
            waitMark(steps, "new-pinged-enemy", 90_000L);
            steps.add(new Step(200L, client -> check("new-a-mate-sees-the-ping", pings().size() == 1, pings().size() + " pings")));
            steps.add(new Step(100L, client -> { aimAt(client, ENEMY, 3.0); shot(client, "ping_seen"); }));
            mark(steps, "new-saw-enemy");
            waitMark(steps, "new-mate-kills", 60_000L);
            steps.add(new Step(200L, client -> arenaSelect(client, 1)));
            steps.add(new Step(1_400L, client -> { }));
            for (int i = 0; i < 8; i++) steps.add(new Step(350L, client -> { if (last(ENEMY) == null) { aimAt(client, ENEMY, 1.65); shoot(client); } }));
            steps.add(waitPhase(3, "FREEZE", 150_000L));
            steps.add(new Step(1_000L, client -> { }));
            bought(steps, FLASH);
            waitMark(steps, "new-flash", 90_000L);
            steps.add(new Step(300L, client -> arenaSelect(client, slot(client, FLASH))));
            steps.add(new Step(1_400L, client -> { aimAt(client, ENEMY, 2.6); throwHeld(client); client.player.setYRot(180.0f); }));
        }
        steps.add(waitPhase(4, "LIVE", 200_000L));
        planterSteps(steps);
        waitMark(steps, "new-kick-asked", 200_000L);
        if (first) {
            when(steps, "new-kick-shown", client -> CsgoCalls.state().vote() != null, 5_000L, client -> check("new-f1-votes-to-kick", CsgoVoteKeys.takes(client, com.mojang.blaze3d.platform.InputConstants.KEY_F1, com.mojang.blaze3d.platform.InputConstants.PRESS),
                    String.valueOf(CsgoCalls.state().vote())));
            steps.add(new Step(200L, client -> shot(client, "vote_kick_mate")));
            steps.add(waitPhase(6, "FREEZE", 120_000L));
            steps.add(new Step(1_000L, client -> arenaSelect(client, 2)));
            waitMark(steps, "new-stab", 60_000L);
            when(steps, "new-behind-him", client -> near(client, HOST, 0.5, -10.5) && near(client, MATE, 0.5, -11.6), 10_000L, client -> { });
            steps.add(new Step(900L, client -> { aimAt(client, HOST, 1.1); log("stab " + KnifeGunClient.swing(KnifeGunClient.HEAVY)); }));
            when(steps, "new-put-out", client -> !matchActive(), 12_000L, client -> { check("new-out-after-the-stab", heard("因为伤害队友被请出比赛"), "told"); shot(client, "put_out"); });
        } else {
            when(steps, "new-voted-out", client -> !matchActive(), 20_000L, client -> check("new-out-after-the-vote", heard("被队友投票请出比赛"), "told"));
            mark(steps, "new-is-out");
            waitMark(steps, "new-flash-outside", 30_000L);
            steps.add(new Step(300L, client -> { client.player.setYRot(180.0f); client.player.setXRot(0.0f); brightest = 0.0f; }));
            waitMark(steps, "new-flash-outside-over", 30_000L);
            steps.add(new Step(0L, client -> check("new-a-flash-is-only-for-the-match", brightest == 0.0f, "alpha " + brightest + ", distance to the host " + (player(client, HOST) == null ? "?" : player(client, HOST).distanceTo(client.player)))));
            mark(steps, "new-outside-saw");
        }
        waitMark(steps, "new-end", 200_000L);
        mark(steps, role + "-done");
        return steps;
    }

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        join(steps, "botfresh", "join_ct");
        waitMark(steps, "new-pinged-enemy", 200_000L);
        steps.add(new Step(200L, client -> { check("new-the-enemy-sees-no-ping", pings().isEmpty(), pings().size() + " pings"); check("new-the-enemy-reads-no-radio", !heard("我们打 A 点") && !heard("Our plan is A"), "chat"); slowest = 0.0; }));
        waitMark(steps, "new-he", 60_000L);
        steps.add(new Step(0L, client -> check("new-an-he-slows", slowest < -0.5, String.format(Locale.ROOT, "speed %.2f, health %.1f", slowest, client.player.getHealth())), "new-he-hits", client -> client.player.getHealth() < 100.0f, 10_000L, null));
        mark(steps, "new-he-felt");
        when(steps, "new-dead", client -> client.player.isSpectator() || client.player.isDeadOrDying(), 60_000L, client -> { });
        steps.add(new Step(100L, client -> { check("new-no-page-of-the-game", TaczDevSelfCheck.deathPages == 0, TaczDevSelfCheck.deathPages + " pages"); shot(client, "dead"); }));
        steps.add(new Step(1_000L, client -> { check("new-the-card-has-the-damage", (boolean) secret(CsgoWatchHud.class, null, "blows") && told(CsgoWatchHud.class, "KILLER").equals(MATE) && told(CsgoWatchHud.class, "TAKEN").startsWith("你受到 "),
                told(CsgoWatchHud.class, "KILLER") + ", " + told(CsgoWatchHud.class, "GIVEN") + ", " + told(CsgoWatchHud.class, "TAKEN")); shot(client, "card"); }));
        waitMark(steps, "new-flash", 200_000L);
        steps.add(new Step(0L, client -> { brightest = 0.0f; client.player.setYRot(180.0f); client.player.setXRot(0.0f); }));
        when(steps, "new-blind", client -> alpha() > 0.5f, 15_000L, client -> { });
        mark(steps, "new-is-blind");
        waitMark(steps, "new-planted", 200_000L);
        steps.add(new Step(200L, client -> now(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f 0 60", ENEMY, baseX + 13.5, (double) baseY, baseZ - 0.7))));
        when(steps, "new-at-the-c4", client -> near(client, ENEMY, 13.5, -0.7), 10_000L, client -> { });
        steps.add(new Step(900L, client -> { arenaSelect(client, 1); client.player.setYRot(0.0f); client.player.setXRot(60.0f); }));
        steps.add(new Step(1_400L, client -> client.options.keyInventory.setDown(true)));
        steps.add(new Step(900L, client -> {
            IClientPlayerGunOperator gun = IClientPlayerGunOperator.fromLocalPlayer(client.player);
            gun.aim(true);
            check("new-hands-at-the-c4", BombDefuseClient.isHolding() && BombDefuseClient.lowered(1.0f) == 1.0f && !gun.isAim() && shoot(client) != ShootResult.SUCCESS,
                    "holding " + BombDefuseClient.isHolding() + ", down " + BombDefuseClient.lowered(1.0f) + ", aims " + gun.isAim());
            shot(client, "defusing");
        }));
        steps.add(new Step(300L, client -> { client.options.keyInventory.setDown(false); }));
        steps.add(new Step(60L, client -> check("new-no-shot-right-after", shoot(client) != ShootResult.SUCCESS, "60 ms after")));
        steps.add(new Step(300L, client -> { client.player.setXRot(-60.0f); ShootResult result = shoot(client); check("new-a-shot-a-little-later", result == ShootResult.SUCCESS, String.valueOf(result)); }));
        steps.add(new Step(500L, client -> { client.player.setXRot(60.0f); client.options.keyInventory.setDown(true); }));
        steps.add(new Step(0L, client -> client.options.keyInventory.setDown(false), "new-defused", client -> !CsgoMatchHudState.bombPlanted(), 15_000L, null));
        mark(steps, "new-defused");
        waitMark(steps, "new-end", 300_000L);
        mark(steps, "botfresh-done");
        return steps;
    }
}
