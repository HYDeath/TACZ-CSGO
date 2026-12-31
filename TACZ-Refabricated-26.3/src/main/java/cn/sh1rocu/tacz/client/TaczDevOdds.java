package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.client.bridge.BridgeBallisticTrailClient;
import com.tacz.guns.client.bridge.FireVisualStore;
import com.tacz.guns.client.bridge.SmokeVisualStore;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.client.input.BombDefuseClient;
import com.tacz.guns.compat.lrtactical.ClientMessageBombPlant;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoMatchEndScreen;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.network.NetworkHandler;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

import static cn.sh1rocu.tacz.client.TaczDevRounds.*;
import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * Single mends and the pistons of a map: roles odds, mateodds1 and botodds. The server needs MapTest with the commands
 * sidesmoke, fire and away.
 * Lobby: the bot leaves it with a C4 of its own. Before the match: tracers of a hidden shooter, tints of two smokes,
 * smoke and fire after another world, a piston off the map. Round 1: a piston on the map, a defuse with a kit.
 * Round 2: the only T loses the connection. Round 3: he is back, then leaves, and the host leaves from the end page.
 */
final class TaczDevOdds {
    private static final String MATE = TaczDevSelfCheck.mate("mateodds1");
    private static final String C4 = "lrtactical:c4";
    private static final String RIFLE = "cs2_wt:ak47";
    /** Beside the map, where prepare() has built a floor. */
    private static final double[] MATE_HOME = {28.5, 0, -4.5};
    private static final double[] BOT_HOME = {32.5, 0, 4.0};
    /** The place of the smoke is the one of TaczDevVeil. */
    private static final double SMOKE_X = -9.5;
    private static final double SEEN = -8.0;
    private static final double BEHIND = 5.5;
    /** Of the whole run, from the moment all clients are in. */
    private static final long MOST = 285_000L;

    private static long started;
    private static boolean met;
    private static long until;
    private static long asked;
    private static int played;
    private static int score;
    private static boolean arrived;
    private static boolean went;
    private static int trips;
    private static long pressed;
    private static long took;
    private static long ends;
    private static int reopened;

    private TaczDevOdds() {}

    // ══ helpers ══

    private static long now() { return System.currentTimeMillis(); }

    private static List<Step> limited(List<Step> steps) {
        List<Step> all = new ArrayList<>();
        for (Step step : steps) {
            if (step.gate() == null) {
                all.add(new Step(step.delayMs(), client -> { late("a step"); step.action().accept(client); }));
            } else {
                all.add(new Step(step.delayMs(), step.action(), step.label(), client -> { late(step.label()); return step.gate().test(client); }, step.timeoutMs(), step.whileWaiting()));
            }
        }
        return all;
    }

    private static void late(String where) {
        if (started != 0L && now() - started > MOST) throw new IllegalStateException("odds: not at the end after " + MOST / 1_000L + " s, at " + where);
    }

    private static void clock(List<Step> steps) { step(steps, 0L, client -> started = now()); }

    /** Waits, but never ends the script. */
    private static void upTo(List<Step> steps, String label, long most, Predicate<Minecraft> cond, Consumer<Minecraft> meanwhile) {
        step(steps, 0L, client -> { met = false; asked = now(); until = asked + most; });
        steps.add(new Step(0L, client -> log("odds " + label + ": " + met + " after " + (now() - asked) + " ms"), "odds-wait-" + label,
                client -> (met = cond.test(client)) || now() > until, most + 60_000L, meanwhile));
    }

    private static void upTo(List<Step> steps, String label, long most, Predicate<Minecraft> cond) {
        upTo(steps, label, most, cond, client -> arenaAction(matchActive() ? "refresh" : "lobby", ""));
    }

    private static void soon(List<Step> steps, String name, long most, Predicate<Minecraft> cond, Function<Minecraft, String> detail, Consumer<Minecraft> meanwhile) {
        upTo(steps, name, most, cond, meanwhile);
        step(steps, 0L, client -> check(name, met, detail.apply(client)));
    }

    private static void soon(List<Step> steps, String name, long most, Predicate<Minecraft> cond, Function<Minecraft, String> detail) {
        soon(steps, name, most, cond, detail, client -> arenaAction(matchActive() ? "refresh" : "lobby", ""));
    }

    private static void marked(List<Step> steps, String name, long most) {
        upTo(steps, name, most, client -> Files.exists(Path.of("cs2sync").resolve(name)));
    }

    private static boolean near(Player who, double x, double z) { return who != null && Math.hypot(who.getX() - baseX - x, who.getZ() - baseZ - z) < 1.2; }

    private static boolean phaseIs(String phase) { return matchActive() && phase.equals(CsgoMatchHudState.phase()); }

    private static int c4s(Minecraft client) {
        int count = 0;
        for (int i = 0; i < client.player.getInventory().getContainerSize(); i++) if (isThrowable(client.player.getInventory().getItem(i), C4)) count++;
        return count;
    }

    private static boolean kit(Minecraft client) {
        for (int i = 0; i < client.player.getInventory().getContainerSize(); i++) if (client.player.getInventory().getItem(i).is(Items.SHEARS)) return true;
        return false;
    }

    private static CsgoBuyClientState.RoomEntry entry() {
        return CsgoBuyClientState.rooms().stream().filter(room -> !room.isTemplate() && room.id().equals(ROOM)).findFirst().orElse(null);
    }

    private static boolean member() { return entry() != null && entry().member(); }

    // ── what the client draws ──

    private static <T> T fake(Class<T> type, BiFunction<Method, Object[], Object> answer) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, method, args) -> {
            if (method.getReturnType() == type || type == SubmitNodeCollector.class && method.getName().equals("order")) {
                answer.apply(method, args);
                return self;
            }
            return answer.apply(method, args);
        }));
    }

    /** What a renderer of the level hands to the game in one frame: the custom geometry of it. */
    private static List<SubmitNodeCollector.CustomGeometryRenderer> submitted(Consumer<LevelRenderContext> renderer) {
        List<SubmitNodeCollector.CustomGeometryRenderer> found = new ArrayList<>();
        SubmitNodeCollector collector = fake(SubmitNodeCollector.class, (method, args) -> {
            if (method.getName().equals("submitCustomGeometry")) found.add((SubmitNodeCollector.CustomGeometryRenderer) args[2]);
            return null;
        });
        PoseStack pose = new PoseStack();
        renderer.accept(fake(LevelRenderContext.class, (method, args) -> method.getName().equals("poseStack") ? pose
                : method.getName().equals("submitNodeCollector") ? collector : null));
        return found;
    }

    private static int shots;

    private static int tracers() { return submitted(BridgeBallisticTrailClient::collectSubmits).size(); }

    /** Trails on their way, of a shooter who is an entity here or of one who is not. */
    private static int trails(Minecraft client, boolean hidden) {
        int count = 0;
        for (Object bullet : (Iterable<?>) secret(BridgeBallisticTrailClient.class, null, "TRAILS")) {
            if ((client.level.getEntity((int) secret(bullet.getClass(), bullet, "shooterEntityId")) == null) == hidden) count++;
        }
        return count;
    }

    /** The side whose colour the veil before the eye has: 1 T (warm), 2 CT (cold), 0 none. The veil and the wisps come last. */
    private static int tint() {
        List<Integer> colors = new ArrayList<>();
        VertexConsumer consumer = fake(VertexConsumer.class, (method, args) -> {
            if (method.getName().equals("setColor") && args.length == 1) colors.add((Integer) args[0]);
            return null;
        });
        for (var geometry : submitted(SmokeVisualStore::collectSubmits)) geometry.render(new PoseStack().last(), consumer);
        if (colors.size() < 12) return 0;
        int warm = 0;
        for (int color : colors.subList(colors.size() - 12, colors.size())) warm += (color >> 16 & 255) - (color & 255);
        return warm >= 8 * 12 ? 1 : warm <= -8 * 12 ? 2 : 0;
    }

    // ── blocks ──

    private static BlockPos block(int x, int z) { return new BlockPos(baseX + x, baseY, baseZ + z); }

    private static void set(List<Step> steps, int x, int z, String block) {
        step(steps, 300L, client -> consoleNow("setblock " + (baseX + x) + " " + baseY + " " + (baseZ + z) + " minecraft:" + block));
    }

    private static boolean is(Minecraft client, int x, int z, Block block) { return client.level.getBlockState(block(x, z)).is(block); }

    /** A redstone block, a piston that looks east and a stone in front of it, from x on. */
    private static void piston(List<Step> steps, int x, int z) {
        set(steps, x + 1, z, "piston[facing=east]");
        set(steps, x + 2, z, "stone");
        set(steps, x, z, "redstone_block");
    }

    /** The power first, so that the piston pulls back before it goes. */
    private static void noPiston(List<Step> steps, int x, int z) {
        for (int i = 0; i < 4; i++) set(steps, x + i, z, "air");
    }

    private static String row(Minecraft client, int x, int z) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 4; i++) text.append(client.level.getBlockState(block(x + i, z))).append(' ');
        return text.toString();
    }

    // ══ odds: CT, owner of the room ══

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        prepare(steps, "odds", new String[]{"mateodds1", "botodds"}, new String[]{MATE, ENEMY}, new double[][]{MATE_HOME, BOT_HOME});
        clock(steps);
        console(steps, 100L, "maptest smokes end");

        create(steps, "DEFUSAL", 13, 0);
        act(steps, 1_000L, "team_ct", "");
        TaczDevRooms.rules(steps, "odds-rules", new Object[][]{{"warmup", 0}, {"freeze-time", 15}, {"round-time", 180}, {"round-end-time", 3},
                {"killer-view", 0}, {"bomb-time", 60}, {"defuse-time", 30}, {"defuse-kit-time", 50}, {"start-money", 16000}});
        mark(steps, "odds-room");
        marked(steps, "odds-bot-left", 40_000L);

        tracerSteps(steps);
        tintSteps(steps);
        awaySteps(steps);

        // C-678, the control: off the map the same piston moves
        piston(steps, 26, 5);
        soon(steps, "odds-a-piston-off-the-map-moves", 5_000L, client -> is(client, 29, 5, Blocks.STONE), client -> row(client, 26, 5));
        noPiston(steps, 26, 5);

        put(steps, HOST, 0.5, 0, 0.5, 0, 0);
        mark(steps, "odds-outside-done");
        marked(steps, "odds-mate-ready", 30_000L);
        marked(steps, "odds-bot-ready", 30_000L);
        act(steps, 500L, "ready", "");
        step(steps, 1_000L, client -> arenaAction("start", ""));
        soon(steps, "odds-the-match-runs", 30_000L, client -> phaseIs("FREEZE") || phaseIs("LIVE"), client -> "phase " + CsgoMatchHudState.phase(),
                client -> arenaAction(matchActive() ? "refresh" : "start", ""));
        buyStep(steps, "DEFUSE_KIT");
        soon(steps, "odds-the-ct-has-a-kit", 5_000L, TaczDevOdds::kit, client -> "shears " + kit(client) + ", money " + CsgoBuyClientState.balance());

        upTo(steps, "round-1-live", 30_000L, client -> phaseIs("LIVE"));
        step(steps, 0L, client -> { played = CsgoMatchHudState.roundNumber(); score = CsgoMatchHudState.ctScore(); });
        mark(steps, "odds-live");
        soon(steps, "odds-the-c4-is-planted", 20_000L, client -> CsgoMatchHudState.bombPlanted(), client -> "planted " + CsgoMatchHudState.bombPlanted());

        // C-678: the same piston on the map while the round runs
        piston(steps, 4, 12);
        step(steps, 2_000L, client -> check("odds-a-piston-on-the-map-of-a-running-match-stays", phaseIs("LIVE") && is(client, 4, 12, Blocks.REDSTONE_BLOCK)
                && is(client, 5, 12, Blocks.PISTON) && !client.level.getBlockState(block(5, 12)).getValue(BlockStateProperties.EXTENDED)
                && is(client, 6, 12, Blocks.STONE) && client.level.getBlockState(block(7, 12)).isAir(), CsgoMatchHudState.phase() + ", " + row(client, 4, 12)));
        noPiston(steps, 4, 12);

        // C-666: with a kit 5 s are set and 3 s without one; a busy machine adds up to a second, and without the repair it takes more than 5
        put(steps, HOST, 13.5, 0, 2.0, 180, 0);
        step(steps, 1_000L, client -> {
            double dy = baseY + 0.1 - client.player.getEyeY();
            double dz = baseZ + 0.5 - client.player.getZ();
            client.player.setYRot(180.0f);
            client.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.abs(dz))));
        });
        step(steps, 800L, client -> { pressed = now(); took = -1L; client.options.keyInventory.setDown(true); });
        step(steps, 700L, client -> check("odds-the-defuse-runs", BombDefuseClient.isHolding(), "planted " + CsgoMatchHudState.bombPlanted() + ", kit " + kit(client)));
        upTo(steps, "defused", 9_000L, client -> {
            if (!BombDefuseClient.isHolding() && took < 0L) took = now() - pressed;
            return took >= 0L;
        });
        step(steps, 0L, client -> client.options.keyInventory.setDown(false));
        upTo(steps, "defuse-counts", 5_000L, client -> CsgoMatchHudState.ctScore() > score);
        step(steps, 0L, client -> check("odds-a-kit-never-makes-the-defuse-longer", took >= 2_600L && took <= 4_800L && CsgoMatchHudState.ctScore() > score,
                took + " ms, wanted 3000, CT score " + score + " -> " + CsgoMatchHudState.ctScore()));

        // C-668: the only T goes in round 2
        upTo(steps, "round-2-live", 40_000L, client -> phaseIs("LIVE") && CsgoMatchHudState.roundNumber() > played);
        step(steps, 0L, client -> { played = CsgoMatchHudState.roundNumber(); score = CsgoMatchHudState.ctScore(); });
        mark(steps, "odds-go-offline");
        soon(steps, "odds-the-cts-win-when-the-only-t-has-gone", 10_000L, client -> CsgoMatchHudState.ctScore() > score,
                client -> "CT " + score + " -> " + CsgoMatchHudState.ctScore() + ", " + CsgoMatchHudState.phase());
        upTo(steps, "freeze-without-t", 10_000L, client -> phaseIs("FREEZE") && CsgoMatchHudState.roundNumber() > played);
        step(steps, 0L, client -> { if (met) tell("odds-new-freeze", String.valueOf(now())); });
        marked(steps, "odds-bot-c4", 40_000L);

        // C-665: the bot leaves, so the match is over; the host leaves while the end page counts
        step(steps, 0L, client -> ends = 0L);
        mark(steps, "odds-leave-now");
        soon(steps, "odds-the-end-page-counts-down", 15_000L, client -> {
            var result = (CsgoMatchEndScreen.Result) secret(CsgoMatchEndScreen.class, null, "last");
            if (result == null || result.seconds() <= 0 || !(TaczClientAccess.screen(client) instanceof CsgoMatchEndScreen)) return false;
            ends = (long) secret(CsgoMatchEndScreen.class, null, "since") + result.seconds() * 1_000L;
            return true;
        }, client -> "counts " + (ends == 0L ? "nothing" : ends - now() + " ms more") + ", screen " + TaczClientAccess.screen(client));
        // What the chat key does on that page
        step(steps, 1_200L, client -> TaczClientAccess.setScreen(client, new ChatScreen("", false)));
        step(steps, 500L, client -> client.player.connection.sendCommand("csgo leave"));
        upTo(steps, "host-out", 5_000L, client -> !matchActive());
        step(steps, 500L, client -> {
            check("odds-the-host-is-out-while-the-end-page-still-counts", !matchActive() && ends - now() > 2_000L, "in the match " + matchActive() + ", " + (ends - now()) + " ms left");
            met = !matchActive() && ends - now() > 2_000L;
            arrived = met;
            reopened = 0;
            TaczClientAccess.setScreen(client, null);
        });
        steps.add(new Step(0L, client -> check("odds-the-end-page-does-not-come-back", arrived && reopened == 0, "left in time " + arrived + ", ticks with the page " + reopened),
                "odds-end-watched", client -> {
            if (TaczClientAccess.screen(client) instanceof CsgoMatchEndScreen) reopened++;
            return now() > ends + 1_500L;
        }, 60_000L, null));

        console(steps, 300L, "csgo admin close " + ROOM);
        mark(steps, "odds-over");
        return limited(steps);
    }

    /** C-663: first a shooter who is seen, to show that the tracers can be counted, then the same one behind a smoke. */
    private static void tracerSteps(List<Step> steps) {
        put(steps, HOST, SMOKE_X, 0, SEEN, 0, 0);
        put(steps, ENEMY, SMOKE_X, 0, BEHIND, 180, 0);
        console(steps, 300L, "clear " + ENEMY);
        console(steps, 300L, "taczgun give " + ENEMY + " " + RIFLE + " 30 AUTO");
        upTo(steps, "shooter-in-place", 8_000L, client -> near(client.player, SMOKE_X, SEEN) && near(player(client, ENEMY), SMOKE_X, BEHIND) && SmokeVisualStore.known() == 0);
        mark(steps, "odds-shoot-seen");
        soon(steps, "odds-a-tracer-of-a-seen-shooter-is-drawn", 10_000L, client -> {
                    if (tracers() > 0 && shots < 4) TaczDevSelfCheck.shot(client, "odds_tracer_seen_" + ++shots);
                    return player(client, ENEMY) != null && trails(client, false) > 0 && tracers() > 0 && shots >= 2;
                },
                client -> "shooter there " + (player(client, ENEMY) != null) + ", trails " + trails(client, false), client -> { });
        marked(steps, "odds-shot-seen", 15_000L);
        step(steps, 300L, client -> consoleNow(String.format(Locale.ROOT, "maptest smoke %d %d %d 1600", (int) Math.floor(baseX + SMOKE_X), baseY, baseZ)));
        soon(steps, "odds-the-smoke-hides-the-shooter", 8_000L, client -> player(client, ENEMY) == null && SmokeVisualStore.known() == 1,
                client -> "there " + (player(client, ENEMY) != null) + ", smokes " + SmokeVisualStore.known());
        step(steps, 2_000L, client -> { arrived = false; shots = 0; });
        mark(steps, "odds-shoot-hidden");
        upTo(steps, "hidden-tracer", 10_000L, client -> {
            boolean hidden = player(client, ENEMY) == null && SmokeVisualStore.known() == 1 && trails(client, true) > 0 && trails(client, false) == 0;
            arrived |= hidden;
            if (hidden && tracers() > 0) TaczDevSelfCheck.shot(client, "odds_tracer_hidden_" + ++shots);
            return hidden && tracers() > 0;
        }, client -> { });
        step(steps, 0L, client -> {
            check("odds-the-shot-of-a-hidden-shooter-arrives", arrived, "a trail without its shooter " + arrived);
            check("odds-the-shot-of-a-hidden-shooter-has-a-tracer", arrived && met, "trail " + arrived + ", tracer " + met);
        });
        marked(steps, "odds-shot-hidden", 15_000L);
        console(steps, 300L, "maptest smokes end");
    }

    /** C-664: the first smoke is of the T, the second of the CT. */
    private static void tintSteps(List<Step> steps) {
        put(steps, HOST, 0.5, 0, -4.0, 0, 0);
        put(steps, ENEMY, BOT_HOME[0], BOT_HOME[1], BOT_HOME[2], 0, 0);
        upTo(steps, "no-smoke", 5_000L, client -> SmokeVisualStore.known() == 0);
        sideSmoke(steps, -9, -9, 1);
        upTo(steps, "first-smoke", 5_000L, client -> SmokeVisualStore.known() == 1);
        sideSmoke(steps, 8, 8, 2);
        upTo(steps, "second-smoke", 5_000L, client -> SmokeVisualStore.known() == 2);
        step(steps, 3_000L, client -> { });
        put(steps, HOST, -8.5, 0, -8.5, 0, 0);
        soon(steps, "odds-inside-the-first-smoke-the-tint-is-of-its-side", 6_000L,
                client -> near(client.player, -8.5, -8.5) && SmokeVisualStore.known() == 2 && SmokeVisualStore.obscured() && tint() == 1,
                client -> "smokes " + SmokeVisualStore.known() + ", inside " + SmokeVisualStore.obscured() + ", tint of side " + tint());
        put(steps, HOST, 8.5, 0, 8.5, 0, 0);
        soon(steps, "odds-inside-the-second-smoke-the-tint-is-of-its-side", 6_000L,
                client -> near(client.player, 8.5, 8.5) && SmokeVisualStore.known() == 2 && SmokeVisualStore.obscured() && tint() == 2,
                client -> "smokes " + SmokeVisualStore.known() + ", inside " + SmokeVisualStore.obscured() + ", tint of side " + tint());
        console(steps, 100L, "maptest smokes end");
    }

    private static void sideSmoke(List<Step> steps, int x, int z, int side) {
        step(steps, 300L, client -> consoleNow("maptest sidesmoke " + (baseX + x) + " " + baseY + " " + (baseZ + z) + " 1600 " + side));
    }

    /**
     * C-673. The server tells a smoke anew by itself when the player is away at one of its looks, every 10 ticks:
     * so the stay is short, and there are three of them.
     */
    private static void awaySteps(List<Step> steps) {
        put(steps, HOST, 0.5, 0, -8.0, 0, 0);
        upTo(steps, "smokes-gone", 5_000L, client -> SmokeVisualStore.known() == 0);
        // The first way there loads that world and can take long, too long for a fire of 7 s: made once before
        away(steps, "warm-up");
        step(steps, 300L, client -> consoleNow(String.format(Locale.ROOT, "maptest smoke %d %d %d 1600", (int) Math.floor(baseX + SMOKE_X), baseY, baseZ)));
        upTo(steps, "smoke-stands", 6_000L, client -> SmokeVisualStore.known() == 1);
        step(steps, 2_000L, client -> consoleNow("maptest fire " + (baseX + 9) + " " + baseY + " " + (baseZ + 9)));
        soon(steps, "odds-smoke-and-fire-stand-before-going-away", 4_000L, client -> SmokeVisualStore.known() == 1 && FireVisualStore.fires() > 0,
                client -> "smokes " + SmokeVisualStore.known() + ", fires " + FireVisualStore.fires(), client -> { });
        step(steps, 0L, client -> trips = 0);
        for (int i = 0; i < 3; i++) {
            boolean first = i == 0;
            away(steps, String.valueOf(i));
            upTo(steps, "smoke-again-" + i, 3_000L, client -> went && SmokeVisualStore.known() == 1, client -> { });
            step(steps, 0L, client -> {
                if (met) trips++;
                if (first) check("odds-the-fire-is-there-again-after-another-world", went && FireVisualStore.fires() > 0, "was away " + went + ", fires " + FireVisualStore.fires());
            });
        }
        step(steps, 0L, client -> check("odds-the-smoke-is-told-again-after-another-world", trips == 3, "after " + trips + " of 3 stays"));
        console(steps, 100L, "maptest smokes end");
    }

    private static void away(List<Step> steps, String which) {
        step(steps, 800L, client -> {
            went = false;
            consoleNow("maptest away " + HOST + " 150");
        });
        upTo(steps, "away-and-back-" + which, 12_000L, client -> {
            if (client.level.dimension() != Level.OVERWORLD) went = true;
            return went && client.level.dimension() == Level.OVERWORLD;
        }, client -> { });
    }

    // ══ mateodds1: CT, only there so that the side is not one player ══

    static List<Step> mateSteps() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "mateodds1", "odds");
        clock(steps);
        marked(steps, "odds-room", 40_000L);
        act(steps, 300L, "join_ct", ROOM);
        marked(steps, "odds-outside-done", 150_000L);
        act(steps, 300L, "ready", "");
        mark(steps, "odds-mate-ready");
        marked(steps, "odds-over", 200_000L);
        return limited(steps);
    }

    // ══ botodds: the only T ══

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "botodds", "odds");
        clock(steps);
        marked(steps, "odds-room", 40_000L);

        // C-672
        console(steps, 100L, "clear " + ENEMY);
        console(steps, 300L, "taczgun c4 " + ENEMY);
        upTo(steps, "own-c4", 6_000L, client -> c4s(client) == 1);
        act(steps, 300L, "join_t", ROOM);
        upTo(steps, "in-lobby", 8_000L, client -> member());
        soon(steps, "odds-in-the-lobby-he-has-his-own-c4", 3_000L, client -> member() && !matchActive() && c4s(client) == 1,
                client -> "member " + member() + ", C4 " + c4s(client));
        step(steps, 300L, client -> { went = member(); client.player.connection.sendCommand("csgo leave"); });
        upTo(steps, "out-of-lobby", 8_000L, client -> !member());
        step(steps, 3_000L, client -> check("odds-an-own-c4-is-still-his-after-leaving-the-lobby", went && !member() && c4s(client) == 1,
                "was in " + went + ", is in " + member() + ", C4 " + c4s(client)));
        mark(steps, "odds-bot-left");

        // C-663: over the head of the host
        shoots(steps, "seen");
        shoots(steps, "hidden");

        marked(steps, "odds-outside-done", 120_000L);
        console(steps, 100L, "clear " + ENEMY);
        act(steps, 500L, "join_t", ROOM);
        upTo(steps, "in-again", 8_000L, client -> member());
        act(steps, 300L, "ready", "");
        mark(steps, "odds-bot-ready");

        marked(steps, "odds-live", 60_000L);
        awake(steps);
        put(steps, ENEMY, 13.5, 0, 0.5, 90, 0);
        upTo(steps, "c4-for-the-round", 5_000L, client -> slot(client, C4) >= 0);
        step(steps, 500L, client -> { if (slot(client, C4) >= 0) arenaSelect(client, slot(client, C4)); });
        step(steps, 1_600L, client -> NetworkHandler.sendToServer(new ClientMessageBombPlant(0)));
        upTo(steps, "planted", 15_000L, client -> CsgoMatchHudState.bombPlanted(), client -> {
            if (slot(client, C4) >= 0) {
                arenaSelect(client, slot(client, C4));
                NetworkHandler.sendToServer(new ClientMessageBombPlant(0));
            }
        });
        put(steps, ENEMY, 0.5, 0, -10.0, 0, 0);

        // C-668
        marked(steps, "odds-go-offline", 60_000L);
        awake(steps);
        step(steps, 500L, client -> played = CsgoMatchHudState.roundNumber());
        goOffline(steps, true, 6_000L);
        step(steps, 0L, client -> pressed = now());
        upTo(steps, "c4-again", 8_000L, client -> phaseIs("FREEZE") && CsgoMatchHudState.roundNumber() > played && slot(client, C4) >= 0);
        step(steps, 500L, client -> {
            String freeze = told("odds-new-freeze");
            boolean late = !freeze.isEmpty() && Long.parseLong(freeze) < pressed;
            check("odds-he-comes-back-after-the-freeze-time-has-begun", late, "freeze " + (freeze.isEmpty() ? "not seen" : pressed - Long.parseLong(freeze) + " ms before he was back"));
            check("odds-who-comes-back-in-the-freeze-time-has-the-c4", late && met, "came late " + late + ", C4 in the freeze time " + met + ", now " + c4s(client)
                    + ", round " + CsgoMatchHudState.roundNumber() + " " + CsgoMatchHudState.phase());
        });
        mark(steps, "odds-bot-c4");

        // C-665: he leaves and the match is over
        marked(steps, "odds-leave-now", 30_000L);
        step(steps, 300L, client -> client.player.connection.sendCommand("csgo leave"));
        marked(steps, "odds-over", 60_000L);
        return limited(steps);
    }

    private static void shoots(List<Step> steps, String which) {
        marked(steps, "odds-shoot-" + which, 40_000L);
        step(steps, 200L, client -> { if (slot(client, RIFLE) >= 0) arenaSelect(client, slot(client, RIFLE)); });
        step(steps, 1_500L, client -> log("shoots with slot " + slot(client, RIFLE) + ", holds " + gunIdAt(client, client.player.getInventory().getSelectedSlot())));
        for (int i = 0; i < 10; i++) {
            step(steps, 400L, client -> {
                client.player.setYRot(180.0f);
                client.player.setXRot(-10.0f);
                log("shoot -> " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot());
            });
        }
        mark(steps, "odds-shot-" + which);
    }
}
