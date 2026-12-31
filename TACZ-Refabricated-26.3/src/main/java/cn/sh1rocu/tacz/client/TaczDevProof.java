package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.mojang.blaze3d.platform.InputConstants;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.client.bridge.BridgeBombClient;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.client.input.FireSelectKey;
import com.tacz.guns.client.input.InspectKey;
import com.tacz.guns.client.input.ReloadKey;
import com.tacz.guns.client.input.TaczKeys;
import com.tacz.guns.client.input.ZoomKey;
import com.tacz.guns.compat.lrtactical.ClientMessageBombPlant;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.csgo.client.CsgoRadar;
import com.tacz.guns.csgo.client.MatchHud;
import com.tacz.guns.csgo.client.MatchKeys;
import com.tacz.guns.csgo.client.hud.Waypoint;
import com.tacz.guns.network.NetworkHandler;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3d;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * Rows that want a picture or a measurement: the C4 marker and its light, names through a wall, the turning radar, our
 * keys, and what the blast takes from somebody in a small cell of one material. Roles proof (CT, host), mateproof1 (CT)
 * and botproof (T, plants). Round 1 has the pictures, rounds 2 to 5 one blast each with two witnesses. No wait ends the
 * script: what does not come in time is written down as FAIL and the script goes on.
 */
final class TaczDevProof {
    private static final String ROOM = "proofroom";
    private static final String HOST = "TaczSelfCheck";
    private static final String MATE = TaczDevSelfCheck.mate("mateproof1");
    private static final String ENEMY = "TaczBot";
    private static final String C4 = "lrtactical:c4";
    private static final String AWP = "cs2_wt:awp";
    private static final int C4_SLOT = 6;

    private static final String[] SIDES = {"west", "east", "north", "south"};
    private static final String[] OPPOSITE = {"east", "west", "south", "north"};
    private static final int[][] TOWARD = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};
    /** Blocks from the base of the map. The bot plants at 13.5, 0.5: both are six blocks from there. */
    private static final int[] HOST_CELL = {7, 0, 0};
    private static final int[] MATE_CELL = {13, 0, 6};

    /**
     * @param block what the walls are made of, null for no cell at all
     * @param roof  what lies over the head
     * @param hurts what BlastBlocks says: whether the wave gets in
     */
    private record Cell(String name, String block, String roof, boolean hurts) {
        /** The block of the wall on this side, as setblock takes it. Stairs and doors close the face towards the middle. */
        String wall(int side, boolean upper) {
            if (block.equals("oak_stairs")) return block + "[facing=" + OPPOSITE[side] + ",half=bottom]";
            if (block.equals("oak_door")) return block + "[facing=" + SIDES[side] + ",half=" + (upper ? "upper" : "lower") + "]";
            if (block.equals("oak_slab")) return block + "[type=bottom]";
            return block;
        }

        String lid() {
            if (roof.equals("oak_stairs")) return roof + "[facing=east,half=bottom]";
            if (roof.equals("oak_slab")) return roof + "[type=bottom]";
            if (roof.equals("oak_trapdoor")) return roof + "[half=bottom]";
            return roof;
        }
    }

    private static final Cell OPEN = new Cell("open", null, null, true);
    private static final Cell PANE = new Cell("glass-pane", "glass_pane", "glass_pane", false);
    private static final Cell GLOWSTONE = new Cell("glowstone", "glowstone", "glowstone", false);
    private static final Cell STAIRS = new Cell("stairs", "oak_stairs", "oak_stairs", false);
    private static final Cell SLAB = new Cell("bottom-slab", "oak_slab", "oak_slab", true);
    /** A door cannot lie flat: the lid is a closed trapdoor of the same wood. */
    private static final Cell DOOR = new Cell("wooden-door", "oak_door", "oak_trapdoor", false);
    private static final Cell STONE = new Cell("stone", "stone", "stone", false);
    private static final Cell OPEN_AGAIN = new Cell("open-again", null, null, true);
    /** Rounds 2 to 5: the cell of the host and the cell of the mate. */
    private static final Cell[][] ROUNDS = {{OPEN, PANE}, {GLOWSTONE, STAIRS}, {SLAB, DOOR}, {STONE, OPEN_AGAIN}};

    private static final List<KeyMapping> FOREIGN = new ArrayList<>();

    private static long until;
    private static boolean met;
    private static boolean planted;
    private static boolean died;
    private static float before;
    private static float lowest;
    private static double distance;
    private static float lit;
    /** Rounds of the terrorists before the blast. */
    private static int won;

    private TaczDevProof() {}

    // ── Waiting and placing ──

    private static void step(List<Step> steps, long delay, Consumer<Minecraft> action) { steps.add(new Step(delay, action)); }

    private static void pause(List<Step> steps, long millis) { step(steps, millis, client -> { }); }

    private static String hud() {
        return "round " + CsgoMatchHudState.roundNumber() + " " + CsgoMatchHudState.phase() + ", match " + matchActive();
    }

    /** Goes on when it is there, and after so long with a FAIL. */
    private static void await(List<Step> steps, String label, long most, Predicate<Minecraft> done, Consumer<Minecraft> meanwhile) {
        step(steps, 0L, client -> {
            until = System.currentTimeMillis() + most;
            met = false;
        });
        steps.add(new Step(0L, client -> { if (!met) check("proof-wait-" + label, false, "not within " + most / 1000 + " s, " + hud()); },
                label, client -> {
                    met = done.test(client);
                    return met || System.currentTimeMillis() > until;
                }, most + 60_000L, meanwhile));
    }

    private static void phase(List<Step> steps, int round, String phase, long most, String start) {
        await(steps, "r" + round + "-" + phase, most,
                client -> matchActive() && CsgoMatchHudState.roundNumber() == round && phase.equals(CsgoMatchHudState.phase()),
                client -> arenaAction(matchActive() || round != 1 ? "refresh" : start, ""));
    }

    private static void say(List<Step> steps, String name) { step(steps, 0L, client -> tell(name, "ok")); }

    private static void hear(List<Step> steps, String name, long most) {
        await(steps, name, most, client -> !told(name).isEmpty(), null);
    }

    private static void tp(String who, double x, double y, double z, double yaw, double pitch) {
        consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f %.0f %.0f", who, x, y, z, yaw, pitch));
    }

    /** From the base of the map; only call it while the script runs. */
    private static void tpBase(String who, double x, double y, double z, double yaw) {
        tp(who, baseX + x, baseY + y, baseZ + z, yaw, 0.0);
    }

    // ── What this client knows ──

    private static Vector3d lies() {
        Vector3d at = new Vector3d();
        return BridgeBombClient.lying(at) ? at : null;
    }

    private static boolean plantedNow() { return lies() != null && !BridgeBombClient.isDropped(); }

    private static double flat(Minecraft client, Vector3d at) {
        return at == null ? -1.0 : Math.hypot(client.player.getX() - at.x, client.player.getZ() - at.z);
    }

    private static boolean carries(Minecraft client) { return isThrowable(client.player.getInventory().getItem(C4_SLOT), C4); }

    /** Turns the head to a place, {@code off} degrees to the right of it. */
    private static void look(Minecraft client, Vector3d at, float off) {
        if (at == null) return;
        double dx = at.x - client.player.getX();
        double dy = at.y + 0.2 - client.player.getEyeY();
        double dz = at.z - client.player.getZ();
        client.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)) + off);
        client.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
    }

    private static Class<?> type(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException gone) {
            throw new IllegalStateException(gone);
        }
    }

    /** The mark of the C4 on the screen. Its distance is set anew in every frame that places it. */
    private static Object marker() { return secret(type("com.tacz.guns.csgo.client.CsgoBombMarker"), null, "MARK"); }

    private static Object ofMarker(String field) {
        Object mark = marker();
        return secret(mark.getClass(), mark, field);
    }

    private static void forgetMarker() {
        try {
            Object mark = marker();
            Field field = mark.getClass().getDeclaredField("distance");
            field.setAccessible(true);
            field.setDouble(mark, -1.0);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Whether the mark was drawn since {@link #forgetMarker}, and on which side of the edge it stands. Beyond 3.5 blocks
     * it is never too faint to be drawn.
     */
    private static void markerIs(List<Step> steps, String name, boolean atEdge, boolean scoped) {
        step(steps, 100L, client -> forgetMarker());
        step(steps, 600L, client -> {
            double far = (double) ofMarker("distance");
            float missing = ((Waypoint) ofMarker("point")).missing;
            float aiming = (float) ofMarker("aiming");
            boolean aims = IClientPlayerGunOperator.fromLocalPlayer(client.player).isAim();
            boolean ok = far > 3.5 && (scoped ? aims && aiming < 0.7f : atEdge ? missing > 0.0f : missing == 0.0f);
            check(name, ok, String.format(Locale.ROOT, "distance %.1f, at %d %d, %.0f px from the place, %.0f from the crosshair, strength by aim %.2f, aims %s",
                    far, (int) ofMarker("x"), (int) ofMarker("y"), missing, (float) ofMarker("out"), aiming, aims));
        });
    }

    /** How bright the light of the planted C4 is now, -1 without a bomb. */
    private static float light() {
        try {
            for (Object bomb : ((Map<?, ?>) secret(BridgeBombClient.class, null, "ACTIVE")).values()) {
                var millis = bomb.getClass().getDeclaredMethod("millisLeft");
                millis.setAccessible(true);
                var at = type("com.tacz.guns.client.bridge.C4Light").getDeclaredMethod("at", long.class);
                at.setAccessible(true);
                return (float) at.invoke(null, (long) millis.invoke(bomb));
            }
            return -1.0f;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static CsgoRadar.State radar() { return (CsgoRadar.State) secret(CsgoRadar.class, null, "state"); }

    /** The entry of the mate in what the radar and the names are drawn from. */
    private static Object mate(Minecraft client) {
        for (var entry : ((Map<?, ?>) secret(CsgoRadar.class, null, "MATES")).entrySet()) {
            if (!((UUID) entry.getKey()).equals(client.player.getUUID())) return entry.getValue();
        }
        return null;
    }

    private static void matesName(Minecraft client, String name, boolean clear) {
        Object mate = mate(client);
        boolean names = radar() != null && radar().names();
        boolean seen = mate != null && (boolean) secret(mate.getClass(), mate, "clear");
        boolean entity = mate != null && client.level.getPlayerByUUID((UUID) secret(mate.getClass(), mate, "id")) != null;
        check(name, names && mate != null && entity && seen == clear,
                "names " + names + ", mate told " + (mate != null) + ", entity " + entity + ", in plain view " + seen);
    }

    /** C-390: in a match our keys are ours alone, outside of it we take none from anybody. */
    private static void keys(Minecraft client, boolean inMatch) {
        KeyMapping[] ours = {ReloadKey.RELOAD_KEY, InspectKey.INSPECT_KEY, FireSelectKey.FIRE_SELECT_KEY, ZoomKey.ZOOM_KEY};
        String[] names = {"reload", "inspect", "fire-select", "zoom"};
        for (int i = 0; i < ours.length; i++) {
            InputConstants.Key key = KeyMappingHelper.getBoundKeyOf(ours[i]);
            // Not registered with the game: only an object to ask about.
            if (FOREIGN.size() <= i) FOREIGN.add(TaczKeys.create("key.selfcheck.foreign_" + names[i], key.getName()));
            boolean mine = MatchKeys.reaches(key, ours[i]);
            boolean other = MatchKeys.reaches(key, FOREIGN.get(i));
            boolean noScreen = TaczClientAccess.screen(client) == null;
            check("proof-c390-" + names[i] + (inMatch ? "-in-the-match" : "-after-the-match"),
                    noScreen && !ours[i].isUnbound() && MatchHud.active() == inMatch && mine && other != inMatch,
                    key.getName() + ": ours " + mine + ", foreign " + other + ", match " + MatchHud.active() + ", no screen " + noScreen);
        }
    }

    // ── The cells ──

    private static void set(int[] at, int dx, int dy, int dz, String block) {
        consoleNow("setblock " + (baseX + at[0] + dx) + " " + (baseY + at[1] + dy) + " " + (baseZ + at[2] + dz) + " minecraft:" + block);
    }

    private static void clear(int[] at) {
        consoleNow("fill " + (baseX + at[0] - 1) + " " + (baseY + at[1]) + " " + (baseZ + at[2] - 1) + " "
                + (baseX + at[0] + 1) + " " + (baseY + at[1] + 2) + " " + (baseZ + at[2] + 1) + " minecraft:air");
    }

    /** The first half: the walls, of a door only the lower halves. */
    private static void walls(Cell cell, int[] at) {
        if (cell.block() == null) return;
        for (int side = 0; side < 4; side++) {
            set(at, TOWARD[side][0], 0, TOWARD[side][1], cell.wall(side, false));
            if (!cell.block().equals("oak_door")) set(at, TOWARD[side][0], 1, TOWARD[side][1], cell.wall(side, true));
        }
    }

    private static void lids(Cell cell, int[] at) {
        if (cell.block() == null) return;
        if (cell.block().equals("oak_door")) {
            for (int side = 0; side < 4; side++) set(at, TOWARD[side][0], 1, TOWARD[side][1], cell.wall(side, true));
        }
        set(at, 0, 2, 0, cell.lid());
    }

    /** Whether this block stands there; {@code wanted} is written as for setblock. */
    private static boolean is(Minecraft client, int x, int y, int z, String wanted) {
        BlockState state = client.level.getBlockState(new BlockPos(x, y, z));
        int open = wanted.indexOf('[');
        if (!BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath().equals(open < 0 ? wanted : wanted.substring(0, open))) return false;
        if (open < 0) return true;
        for (String pair : wanted.substring(open + 1, wanted.length() - 1).split(",")) {
            String[] part = pair.split("=");
            var property = state.getBlock().getStateDefinition().getProperty(part[0]);
            if (property == null) return false;
            Object value = state.getValue(property);
            if (!part[1].equals(value instanceof StringRepresentable named ? named.getSerializedName() : String.valueOf(value))) return false;
        }
        return true;
    }

    /** Whether the cell stands as it was asked for, or nothing at all for the open one. */
    private static String wrong(Minecraft client, Cell cell, int[] at) {
        int x = baseX + at[0];
        int y = baseY + at[1];
        int z = baseZ + at[2];
        StringBuilder wrong = new StringBuilder();
        for (int side = 0; side < 4; side++) {
            for (int up = 0; up < 2; up++) {
                if (!is(client, x + TOWARD[side][0], y + up, z + TOWARD[side][1], cell.block() == null ? "air" : cell.wall(side, up == 1))) {
                    wrong.append(SIDES[side]).append(up).append(' ');
                }
            }
        }
        if (!is(client, x, y + 2, z, cell.block() == null ? "air" : cell.lid())) wrong.append("roof");
        return wrong.toString();
    }

    /** The wall between host and mate. */
    private static void between(String block) {
        consoleNow("fill " + (baseX - 11) + " " + baseY + " " + (baseZ - 1) + " " + (baseX - 5) + " " + (baseY + 2) + " " + (baseZ - 1) + " minecraft:" + block);
    }

    /** What still stands of everything this script has built. */
    private static String left(Minecraft client) {
        StringBuilder left = new StringBuilder();
        for (int[] at : new int[][]{HOST_CELL, MATE_CELL}) {
            for (int dx = -1; dx <= 1; dx++) for (int dy = 0; dy <= 2; dy++) for (int dz = -1; dz <= 1; dz++) {
                if (!is(client, baseX + at[0] + dx, baseY + at[1] + dy, baseZ + at[2] + dz, "air")) {
                    left.append(at[0] + dx).append('/').append(at[1] + dy).append('/').append(at[2] + dz).append(' ');
                }
            }
        }
        for (int x = -11; x <= -5; x++) for (int y = 0; y <= 2; y++) {
            if (!is(client, baseX + x, baseY + y, baseZ - 1, "air")) left.append(x).append('/').append(y).append("/-1 ");
        }
        return left.toString();
    }

    private static void track(Minecraft client) {
        lowest = Math.min(lowest, client.player.getHealth());
        if (client.player.isSpectator()) died = true;
    }

    /** C-556, for host and mate alike: stands in the cell, sees the C4 planted and reads what the blast leaves. */
    private static void witness(List<Step> steps, int round, Cell cell, int[] at, boolean host) {
        String name = "proof-c556-" + cell.name();
        hear(steps, "proof-boxed" + round, 90_000L);
        step(steps, 700L, client -> {
            before = client.player.getHealth();
            lowest = before;
            died = false;
            planted = false;
            distance = -1.0;
            won = CsgoMatchHudState.tScore();
            String wrong = wrong(client, cell, at);
            double off = Math.hypot(client.player.getX() - baseX - at[0] - 0.5, client.player.getZ() - baseZ - at[2] - 0.5);
            check(name + "-stands", wrong.isEmpty() && off < 0.5 && before == 100.0f,
                    String.format(Locale.ROOT, "%.2f off the middle, health %.1f, wrong blocks '%s'", off, before, wrong));
        });
        await(steps, "c4-" + round + "-" + cell.name(), 45_000L, client -> {
            track(client);
            if (!plantedNow()) return false;
            planted = true;
            Vector3d c4 = lies();
            distance = Math.sqrt(client.player.distanceToSqr(c4.x, c4.y, c4.z));
            return true;
        }, null);
        // Without a plant the round would run for six minutes.
        if (host) step(steps, 0L, client -> { if (!planted) consoleNow("kill " + ENEMY); });
        // The next freeze time heals everybody, so the lowest value on the way there counts.
        await(steps, "blast-" + round + "-" + cell.name(), 60_000L, client -> {
            track(client);
            return !matchActive() || CsgoMatchHudState.roundNumber() > round && "FREEZE".equals(CsgoMatchHudState.phase());
        }, client -> arenaAction("refresh", ""));
        step(steps, 0L, client -> {
            // The only T cannot win in any other way: without this a C4 that never went off would leave everybody "unhurt".
            boolean blew = CsgoMatchHudState.tScore() == won + 1;
            String what = String.format(Locale.ROOT, "distance %.1f, health before %.1f, lowest after %.1f, died %s, the T side won by it %s, expected %s", distance, before, lowest, died, blew,
                    cell.hurts() ? "killed (about 450 damage)" : "unhurt");
            log("blast " + cell.name() + ": " + what);
            check(name, planted && blew && distance < 7.0 && before == 100.0f && (cell.hurts() ? died || lowest <= 0.0f : !died && lowest >= before), what);
        });
    }

    // ── The three scripts ──

    private static int bodies;

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        for (String who : new String[]{"mateproof1", "botproof"}) hear(steps, "proof-" + who + "-online", 400_000L);
        for (String who : new String[]{HOST, MATE, ENEMY}) {
            command(steps, 200L, "gamemode survival " + who);
            command(steps, 200L, "clear " + who);
            command(steps, 200L, "tp " + who + " @s");
        }
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|13|0|false|true|true|selftest");
        act(steps, 1_500L, "team_ct", "");
        openRules(steps);
        ruleClicks(steps, "C4 爆炸倒计时", false, false, 5);
        ruleClicks(steps, "回合时间", true, true, 5);
        ruleClicks(steps, "准备时间", false, false, 8);
        ruleClicks(steps, "起始金钱", true, true, 15);
        ruleClicks(steps, "起始金钱", true, false, 2);
        step(steps, 1_700L, client -> check("proof-rules",
                "15 秒".equals(ruleText("C4 爆炸倒计时")) && "冲击波，不穿墙".equals(ruleText("C4 爆炸方式")) && "100".equals(ruleText("起始生命"))
                        && "不送".equals(ruleText("每回合送护甲")) && "$16000".equals(ruleText("起始金钱"))
                        && "4 秒".equals(ruleText("准备时间")) && "320 秒".equals(ruleText("回合时间")),
                "fuse " + ruleText("C4 爆炸倒计时") + ", " + ruleText("C4 爆炸方式") + ", health " + ruleText("起始生命") + ", armor " + ruleText("每回合送护甲")
                        + ", money " + ruleText("起始金钱") + ", freeze " + ruleText("准备时间") + ", round " + ruleText("回合时间")));
        step(steps, 300L, client -> client.player.closeContainer());
        say(steps, "proof-room");
        for (String who : new String[]{"mateproof1", "botproof"}) hear(steps, "proof-" + who + "-ready", 90_000L);

        // Round 1
        phase(steps, 1, "LIVE", 150_000L, "start");
        step(steps, 1_000L, client -> {
            TaczClientAccess.setScreen(client, null);
            keys(client, true);
        });
        hear(steps, "proof-bot-live", 30_000L);
        hear(steps, "proof-mate-live", 30_000L);
        step(steps, 200L, client -> {
            tpBase(HOST, 0.5, 0, -13.0, 0);
            tpBase(MATE, -8.0, 0, 2.0, 180);
            tpBase(ENEMY, -6.5, 0, -8.5, -90);
        });
        step(steps, 1_200L, client -> tell("proof-drop-here", "ok"));
        hear(steps, "proof-c4-at", 40_000L);

        // C-405: the C4 lies, and a CT is neither told nor shown
        step(steps, 500L, client -> look(client, told3("proof-c4-at"), 0.0f));
        step(steps, 100L, client -> forgetMarker());
        step(steps, 800L, client -> {
            // Only worth something while the T has told that it lies there.
            boolean lying = told3("proof-c4-at") != null;
            boolean none = lying && lies() == null && radar() != null && radar().bomb() == null && (double) ofMarker("distance") == -1.0;
            check("proof-c405-ct-has-no-marker", none, "dropped by the T " + lying + ", told to the CT " + (lies() != null) + ", on the radar " + (radar() != null && radar().bomb() != null) + ", mark " + ofMarker("distance"));
            shot(client, "c405_ct_no_marker");
        });
        step(steps, 200L, client -> {
            Vector3d at = told3("proof-c4-at");
            if (at != null) tp(ENEMY, at.x - 9.0, baseY, at.z, -90, 0);
        });
        step(steps, 1_200L, client -> tell("proof-viewing", "ok"));
        hear(steps, "proof-lies-seen", 60_000L);

        // C-428: the name of a mate, first in plain view, then with a wall between
        step(steps, 200L, client -> {
            tpBase(HOST, -8.0, 0, -4.0, 0);
            tpBase(MATE, -8.0, 0, 2.0, 180);
        });
        step(steps, 1_000L, client -> {
            client.player.setYRot(0.0f);
            client.player.setXRot(0.0f);
        });
        pause(steps, 500L);
        await(steps, "mate-in-view", 8_000L, client -> mate(client) != null && (boolean) secret(mate(client).getClass(), mate(client), "clear"), null);
        step(steps, 0L, client -> {
            matesName(client, "proof-c428-control-mate-in-view", true);
            between("stone");
        });
        await(steps, "wall-stands", 10_000L, client -> is(client, baseX - 8, baseY + 1, baseZ - 1, "stone"), null);
        step(steps, 800L, client -> {
            matesName(client, "proof-c428-mate-behind-a-wall", false);
            shot(client, "c428_mate_behind_wall");
        });
        step(steps, 500L, client -> between("air"));

        // C-415: the radar turns with the view
        step(steps, 200L, client -> tpBase(HOST, 0.5, 0, -6.0, 0));
        pause(steps, 1_200L);
        for (int yaw : new int[]{0, 90, 180, 270}) {
            step(steps, 200L, client -> {
                client.player.setYRot(yaw);
                client.player.setXRot(0.0f);
            });
            step(steps, 900L, client -> {
                Class<?> drawn = type("com.tacz.guns.csgo.client.CsgoRadarHud");
                float x = (float) secret(drawn, null, "aheadX");
                float z = (float) secret(drawn, null, "aheadZ");
                boolean on = radar() != null && radar().radar() && RenderConfig.CS2_RADAR.get() == RenderConfig.Cs2Radar.CS2;
                check("proof-c415-radar-" + yaw, on && Math.abs(x + Math.sin(Math.toRadians(yaw))) < 0.05 && Math.abs(z - Math.cos(Math.toRadians(yaw))) < 0.05,
                        String.format(Locale.ROOT, "radar %s, up on it is x %.2f z %.2f", on, x, z));
                shot(client, "c415_radar_" + yaw);
            });
        }

        // The bot takes it up again and plants
        step(steps, 200L, client -> {
            Vector3d at = told3("proof-c4-at");
            if (at != null) tp(ENEMY, at.x, baseY, at.z, -90, 0);
            tell("proof-pickup", "ok");
        });
        hear(steps, "proof-picked", 40_000L);
        step(steps, 200L, client -> tpBase(ENEMY, 13.5, 0, 0.5, 90));
        step(steps, 1_000L, client -> tell("proof-plant1", "ok"));
        await(steps, "c4-planted-1", 45_000L, client -> plantedNow(), null);
        step(steps, 0L, client -> {
            if (!plantedNow()) consoleNow("kill " + ENEMY);
            Vector3d at = lies();
            tpBase(ENEMY, 5.5, 0, 0.5, -90);
            if (at != null) tp(HOST, at.x, baseY, at.z - 3.0, 0, 27);
            tell("proof-planted-view", "ok");
        });
        // The red light: once with a beep and once between two
        step(steps, 900L, client -> look(client, lies(), 0.0f));
        pause(steps, 300L);
        // A beep is as bright as it gets for 60 ms and dark after 150, so what is read a step later is already fading: it is
        // read in the wait itself. The picture comes a tick after that, when a frame with the light has been drawn.
        step(steps, 0L, client -> lit = -1.0f);
        await(steps, "c4-beep", 6_000L, client -> {
            if (lit < 0.99f) {
                lit = light();
                return false;
            }
            shot(client, "c617_light_a");
            return true;
        }, null);
        // About 200 ms after the beep; the next one comes after 350 at the earliest at this time of the fuse.
        step(steps, 60L, client -> {
            float later = light();
            shot(client, "c617_light_b");
            check("proof-c617-red-light", lit >= 0.99f && later >= 0.0f && later < 0.5f,
                    String.format(Locale.ROOT, "brightness %.2f with the beep, %.2f after it, %.1f blocks away", lit, later, flat(client, lies())));
        });

        // Rounds 2 to 5: the blast
        for (int i = 0; i < ROUNDS.length; i++) {
            int round = i + 2;
            Cell mine = ROUNDS[i][0];
            Cell theirs = ROUNDS[i][1];
            phase(steps, round, "LIVE", 120_000L, "start");
            step(steps, 0L, client -> {
                clear(HOST_CELL);
                clear(MATE_CELL);
            });
            step(steps, 600L, client -> {
                walls(mine, HOST_CELL);
                walls(theirs, MATE_CELL);
            });
            step(steps, 600L, client -> {
                lids(mine, HOST_CELL);
                lids(theirs, MATE_CELL);
            });
            await(steps, "cells-" + round, 10_000L, client -> wrong(client, mine, HOST_CELL).isEmpty() && wrong(client, theirs, MATE_CELL).isEmpty(), null);
            step(steps, 100L, client -> {
                tpBase(HOST, HOST_CELL[0] + 0.5, HOST_CELL[1], HOST_CELL[2] + 0.5, -90);
                tpBase(MATE, MATE_CELL[0] + 0.5, MATE_CELL[1], MATE_CELL[2] + 0.5, 180);
                tpBase(ENEMY, 13.5, 0, 0.5, 90);
            });
            step(steps, 1_500L, client -> tell("proof-boxed" + round, "ok"));
            witness(steps, round, mine, HOST_CELL, true);
            step(steps, 300L, client -> {
                clear(HOST_CELL);
                clear(MATE_CELL);
            });
        }

        // The map stays as it was found
        pause(steps, 1_200L);
        await(steps, "blocks-gone", 15_000L, client -> left(client).isEmpty(), client -> {
            clear(HOST_CELL);
            clear(MATE_CELL);
            between("air");
        });
        step(steps, 0L, client -> check("proof-blocks-are-gone", left(client).isEmpty(), "still there: '" + left(client) + "'"));

        // Whoever leaves once the round is decided hears nothing of the next one: the body has to go with him
        phase(steps, ROUNDS.length + 2, "LIVE", 120_000L, "ready");
        step(steps, 1_000L, client -> consoleNow("kill " + ENEMY));
        await(steps, "somebody-lies-there", 10_000L, client -> !TaczDevHud.corpses().isEmpty() && !"LIVE".equals(CsgoMatchHudState.phase()), null);
        step(steps, 800L, client -> {
            bodies = TaczDevHud.corpses().size();
            client.player.connection.sendCommand("csgo leave");
        });
        await(steps, "left-after-the-round", 30_000L, client -> !matchActive(), null);
        step(steps, 1_500L, client -> check("proof-nobody-lies-there-for-whoever-has-left", bodies > 0 && TaczDevHud.corpses().isEmpty(), bodies + " before, " + TaczDevHud.corpses().size() + " after"));
        command(steps, 500L, "csgo admin close " + ROOM);
        await(steps, "match-over", 60_000L, client -> !matchActive() && !MatchHud.active(), client -> arenaAction("refresh", ""));
        step(steps, 2_000L, client -> {
            TaczClientAccess.setScreen(client, null);
            keys(client, false);
        });
        for (String who : new String[]{"mateproof1", "botproof"}) hear(steps, "proof-" + who + "-done", 90_000L);
        return steps;
    }

    /** A place another client has told, or null. */
    private static Vector3d told3(String name) {
        String[] xyz = told(name).split(" ");
        return xyz.length < 3 ? null : new Vector3d(Double.parseDouble(xyz[0]), Double.parseDouble(xyz[1]), Double.parseDouble(xyz[2]));
    }

    private static void join(List<Step> steps, String role, String side) {
        say(steps, "proof-" + role + "-online");
        hear(steps, "proof-room", 500_000L);
        await(steps, "arena-base", 10_000L, client -> !told("arena-base").isEmpty(), null);
        step(steps, 0L, client -> {
            String[] base = told("arena-base").split(" ");
            if (base.length < 3) return;
            baseX = Integer.parseInt(base[0]);
            baseY = Integer.parseInt(base[1]);
            baseZ = Integer.parseInt(base[2]);
        });
        act(steps, 1_000L, side, ROOM);
        act(steps, 4_000L, "ready", "");
        say(steps, "proof-" + role + "-ready");
    }

    private static void leave(List<Step> steps, String role) {
        await(steps, "match-over", 150_000L, client -> !matchActive(), client -> arenaAction("refresh", ""));
        say(steps, "proof-" + role + "-done");
    }

    static List<Step> mateSteps() {
        List<Step> steps = new ArrayList<>();
        join(steps, "mateproof1", "join_ct");
        phase(steps, 1, "LIVE", 150_000L, "ready");
        say(steps, "proof-mate-live");
        for (int i = 0; i < ROUNDS.length; i++) {
            phase(steps, i + 2, "LIVE", i == 0 ? 400_000L : 120_000L, "ready");
            witness(steps, i + 2, ROUNDS[i][1], MATE_CELL, false);
        }
        leave(steps, "mateproof1");
        return steps;
    }

    private static void plant(List<Step> steps, String label) {
        step(steps, 500L, client -> { if (carries(client)) arenaSelect(client, C4_SLOT); });
        step(steps, 1_600L, client -> NetworkHandler.sendToServer(new ClientMessageBombPlant(0)));
        await(steps, label, 30_000L, client -> plantedNow(), client -> {
            if (carries(client)) {
                arenaSelect(client, C4_SLOT);
                NetworkHandler.sendToServer(new ClientMessageBombPlant(0));
            }
        });
    }

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        join(steps, "botproof", "join_t");
        // The shop is open for 20 s after the freeze time, which has only 4
        await(steps, "r1-shop", 150_000L, client -> matchActive() && CsgoMatchHudState.roundNumber() == 1
                && ("FREEZE".equals(CsgoMatchHudState.phase()) || "LIVE".equals(CsgoMatchHudState.phase())), client -> arenaAction(matchActive() ? "refresh" : "ready", ""));
        step(steps, 1_000L, client -> arenaAction("buy_item", AWP));
        phase(steps, 1, "LIVE", 60_000L, "ready");
        awake(steps);
        say(steps, "proof-bot-live");

        // The C4 on the ground
        hear(steps, "proof-drop-here", 40_000L);
        step(steps, 500L, client -> { if (carries(client)) arenaSelect(client, C4_SLOT); });
        step(steps, 1_000L, client -> {
            client.player.setYRot(-90.0f);
            client.player.setXRot(0.0f);
        });
        step(steps, 500L, client -> {
            log("drops the C4, has it " + carries(client));
            KeyMapping.click(KeyMappingHelper.getBoundKeyOf(client.options.keyDrop));
        });
        await(steps, "c4-dropped", 8_000L, client -> !carries(client) && BridgeBombClient.isDropped() && lies() != null, null);
        step(steps, 2_500L, client -> {
            Vector3d at = lies();
            tell("proof-c4-at", at == null ? "none" : at.x + " " + at.y + " " + at.z);
        });
        hear(steps, "proof-viewing", 30_000L);
        await(steps, "bot-stepped-away", 10_000L, client -> flat(client, lies()) > 7.0, null);
        step(steps, 500L, client -> look(client, lies(), 25.0f));
        markerIs(steps, "proof-c405-marker-in-view", false, false);
        step(steps, 0L, client -> shot(client, "c405_marker"));
        step(steps, 300L, client -> look(client, lies(), 150.0f));
        markerIs(steps, "proof-c405-arrow-when-behind", true, false);
        step(steps, 0L, client -> shot(client, "c405_arrow_behind"));
        step(steps, 300L, client -> arenaSelect(client, 0));
        step(steps, 1_500L, client -> {
            look(client, lies(), 4.0f);
            log("holds " + gunIdAt(client, 0));
            IClientPlayerGunOperator.fromLocalPlayer(client.player).aim(true);
        });
        pause(steps, 1_200L);
        markerIs(steps, "proof-c562-marker-while-scoped", false, true);
        step(steps, 0L, client -> shot(client, "c562_scoped"));
        step(steps, 300L, client -> IClientPlayerGunOperator.fromLocalPlayer(client.player).aim(false));
        say(steps, "proof-lies-seen");

        // Takes it up and plants it
        hear(steps, "proof-pickup", 60_000L);
        await(steps, "c4-picked-up", 12_000L, client -> carries(client), client -> {
            Vector3d at = lies();
            if (at != null) tp(ENEMY, at.x, baseY, at.z, -90, 0);
        });
        say(steps, "proof-picked");
        hear(steps, "proof-plant1", 20_000L);
        plant(steps, "bot-planted-1");
        hear(steps, "proof-planted-view", 50_000L);
        await(steps, "bot-stepped-back", 5_000L, client -> flat(client, lies()) > 6.0, null);
        step(steps, 200L, client -> look(client, lies(), 25.0f));
        markerIs(steps, "proof-c405-planted-marker", false, false);
        step(steps, 0L, client -> shot(client, "c405_planted_marker"));
        step(steps, 200L, client -> look(client, lies(), 150.0f));
        markerIs(steps, "proof-c405-planted-arrow", true, false);
        step(steps, 0L, client -> shot(client, "c405_planted_arrow"));

        // Plants once in every blast round
        for (int i = 0; i < ROUNDS.length; i++) {
            int round = i + 2;
            phase(steps, round, "LIVE", 120_000L, "ready");
            awake(steps);
            hear(steps, "proof-boxed" + round, 40_000L);
            plant(steps, "bot-planted-" + round);
        }
        leave(steps, "botproof");
        return steps;
    }
}
