package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import cn.sh1rocu.tacz.mixin.accessor.HudAccessor;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.client.bridge.BridgeBombClient;
import com.tacz.guns.client.bridge.C4ExplosionClient;
import com.tacz.guns.client.bridge.FireVisualStore;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.client.gameplay.KnifeGunClient;
import com.tacz.guns.client.sound.SoundPlayManager;
import com.tacz.guns.compat.lrtactical.ClientMessageBombDefuse;
import com.tacz.guns.compat.lrtactical.ClientMessageBombPlant;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoCalls;
import com.tacz.guns.csgo.client.CsgoHurtFrom;
import com.tacz.guns.csgo.client.CsgoKillFeed;
import com.tacz.guns.csgo.client.CsgoMatchEndScreen;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.csgo.client.CsgoRadar;
import com.tacz.guns.csgo.client.CsgoToastOverlay;
import com.tacz.guns.csgo.client.CsgoVoteKeys;
import com.tacz.guns.csgo.client.MatchHud;
import com.tacz.guns.csgo.client.hud.Line;
import com.tacz.guns.init.ModItems;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ServerMessageCsgoKill.Person;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * The missing halves of rows of the test matrix, two against one. Roles halves (operator), matehalves1 and bothalves.
 * Three rooms, because their rules exclude each other: a long match with overtime (host and mate against the bot),
 * a room with all three on one side (only there a team is large enough to vote somebody out), and a stake match.
 * The change of server needs the proxy; {@code -Dtacz.dev.halves.proxy=false} leaves it out.
 */
final class TaczDevHalves {
    private static final String ROOM = "halvesroom";
    private static final String KICK_ROOM = "halveskick";
    private static final String STAKE_ROOM = "halvesstake";
    private static final String HOST = "TaczSelfCheck";
    private static final String MATE = TaczDevSelfCheck.mate("matehalves1");
    private static final String ENEMY = "TaczBot";
    private static final String C4 = "lrtactical:c4";
    private static final String HE = "lrtactical:m67";
    private static final String INCENDIARY = "lrtactical:incendiary_grenade";
    private static final String AWP = "cs2_wt:awp";
    private static final int C4_SLOT = 6;
    private static final boolean PROXY = Boolean.parseBoolean(System.getProperty("tacz.dev.halves.proxy", "true"));

    private static long since;
    private static int money;
    private static int round;
    private static float health;
    private static float smallest;
    private static long hurtAt;
    private static Vec3 bombAt;
    private static final Set<String> own = new java.util.TreeSet<>();
    private static List<String> blocks = List.of();
    private static NativeImage picture;

    // What the host saw happen, to hold the end page against.
    private static boolean listening;
    private static Consumer<Minecraft> watch;
    private static final Set<Object> seenLines = Collections.newSetFromMap(new IdentityHashMap<>());
    private static int kills;
    private static int deaths;
    private static int assists;
    private static int headshots;
    private static long panelSeen;
    private static long panelAt;
    private static int panelRound;
    private static final Map<String, Integer> mvps = new HashMap<>();
    private static final Map<Integer, Long> pauses = new HashMap<>();

    // What was there just before the line was cut, and just after.
    private static int linesBefore;
    private static int toastsBefore;
    private static int linesAfter;
    private static int toastsAfter;
    private static long goneFor;

    private TaczDevHalves() {}

    // ── Small helpers ──

    private static void step(List<Step> steps, long delay, Consumer<Minecraft> what) { steps.add(new Step(delay, what)); }

    private static void pause(List<Step> steps, long millis) { step(steps, millis, client -> { }); }

    private static void when(List<Step> steps, String label, Predicate<Minecraft> gate, long most, Consumer<Minecraft> then) {
        steps.add(new Step(0L, then, label, gate, most, null));
    }

    /** Goes on also when it does not come to be, so that one row does not take the others with it: {@code then} checks. */
    private static void until(List<Step> steps, String label, long most, Predicate<Minecraft> wanted, Consumer<Minecraft> then) {
        long[] from = {0L};
        steps.add(new Step(0L, client -> {
            from[0] = 0L;
            then.accept(client);
        }, label, client -> {
            if (from[0] == 0L) from[0] = System.currentTimeMillis();
            return wanted.test(client) || System.currentTimeMillis() - from[0] > most;
        }, most + 20_000L, null));
    }

    private static boolean at(int number, String phase) {
        return matchActive() && CsgoMatchHudState.roundNumber() == number && phase.equals(CsgoMatchHudState.phase());
    }

    /** As waitPhase, but never asks to start a match. */
    private static void phase(List<Step> steps, int number, String phase) {
        steps.add(new Step(0L, client -> log("reached round " + number + " " + phase), "r" + number + "-" + phase,
                client -> at(number, phase), 200_000L, client -> arenaAction("refresh", "")));
    }

    private static void tpNow(String who, double x, double y, double z, int yaw, int pitch) {
        consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f %d %d", who, baseX + x, baseY + y, baseZ + z, yaw, pitch));
    }

    private static Player player(Minecraft client, String name) {
        for (Player other : client.level.players()) if (other.getScoreboardName().equals(name)) return other;
        return null;
    }

    private static boolean near(Minecraft client, String who, double x, double z) {
        Player one = who.equals(client.player.getScoreboardName()) ? client.player : player(client, who);
        return one != null && Math.hypot(one.getX() - baseX - x, one.getZ() - baseZ - z) < 0.6;
    }

    /** Asks the console and waits until this client sees him there. Yaw and pitch are set here for oneself. */
    private static void put(List<Step> steps, String who, double x, double z, int yaw, int pitch) {
        step(steps, 250L, client -> tpNow(who, x, 0, z, yaw, pitch));
        until(steps, "at-" + who + "-" + (int) x + "-" + (int) z, 12_000L, client -> near(client, who, x, z), client -> {
            if (who.equals(client.player.getScoreboardName())) {
                client.player.setYRot(yaw);
                client.player.setXRot(pitch);
            }
        });
    }

    private static UUID idOf(Minecraft client, String name) {
        for (var info : client.player.connection.getOnlinePlayers()) if (info.getProfile().name().equals(name)) return info.getProfile().id();
        return new UUID(0L, 0L);
    }

    private static int slot(Minecraft client, String id) {
        for (int i = 0; i < 9; i++) if (id.equals(gunIdAt(client, i)) || isThrowable(client.player.getInventory().getItem(i), id)) return i;
        return -1;
    }

    private static void aimAt(Minecraft client, Vec3 place) {
        Vec3 way = place.subtract(client.player.getEyePosition());
        client.player.setYRot((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
        client.player.setXRot((float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance())));
    }

    private static void aimAt(Minecraft client, String name, double height) {
        Player other = player(client, name);
        if (other != null) aimAt(client, other.position().add(0.0, height, 0.0));
    }

    private static Vec3 lies() {
        Vector3d out = new Vector3d();
        return BridgeBombClient.lying(out) ? new Vec3(out.x, out.y, out.z) : null;
    }

    private static int bombs(boolean standalone) {
        int found = 0;
        for (Object bomb : ((Map<?, ?>) secret(BridgeBombClient.class, null, "ACTIVE")).values()) {
            if (((String) secret(bomb.getClass(), bomb, "roundId")).startsWith("standalone-") == standalone) found++;
        }
        return found;
    }

    private static boolean cloud() { return !((List<?>) secret(C4ExplosionClient.class, null, "ACTIVE")).isEmpty(); }

    /** The names of the boss bars this client was told about: planting and defusing show one. */
    static String bars(Minecraft client) {
        StringBuilder all = new StringBuilder();
        Object overlay = client.gui.hud.getBossOverlay();
        for (Object bar : ((Map<?, ?>) secret(overlay.getClass(), overlay, "events")).values()) {
            all.append(((net.minecraft.world.BossEvent) bar).getName().getString()).append(';');
        }
        return all.toString();
    }

    private static String actionBar(Minecraft client) {
        HudAccessor hud = (HudAccessor) client.gui.hud;
        return hud.tacz$messageTime() > 0 && hud.tacz$message() != null ? hud.tacz$message().getString() : "";
    }

    private static String text(Class<?> owner, Object from, String field) {
        Object line = secret(owner, from, field);
        if (line == null) return "";
        Object source = secret(Line.class, line, "source");
        return source instanceof net.minecraft.network.chat.Component component ? component.getString() : String.valueOf(source);
    }

    private static int lines() { return ((List<?>) secret(CsgoKillFeed.class, null, "LINES")).size(); }

    private static int toasts() { return ((java.util.Collection<?>) secret(CsgoToastOverlay.class, null, "QUEUE")).size(); }

    private static long newestHurt() { return java.util.Arrays.stream((long[]) secret(CsgoHurtFrom.class, null, "AT")).max().orElse(0L); }

    private static CsgoMatchEndScreen.Result result() { return (CsgoMatchEndScreen.Result) secret(CsgoMatchEndScreen.class, null, "last"); }

    private static Class<?> named(String name) {
        try {
            return Class.forName("com.tacz.guns.csgo.client." + name);
        } catch (ClassNotFoundException error) {
            throw new IllegalStateException(error);
        }
    }

    private static boolean alive(List<CsgoMatchHudState.Face> side, UUID id) { return side.stream().anyMatch(face -> face.id().equals(id) && face.alive()); }

    /** Turns of the head: without them the C4 is dropped by who has it. */
    private static void stir(List<Step> steps) { awake(steps); }

    private static void listen(List<Step> steps) {
        step(steps, 0L, client -> {
            if (listening) return;
            listening = true;
            ClientTickEvents.END_CLIENT_TICK.register(minecraft -> {
                if (watch != null) watch.accept(minecraft);
                if (minecraft.player == null) return;
                long panel = (long) secret(named("CsgoResultPanel"), null, "since");
                if (panel != 0L && panel != panelSeen) {
                    panelSeen = panel;
                    panelAt = System.currentTimeMillis();
                    panelRound = CsgoMatchHudState.roundNumber();
                    Person best = (Person) secret(named("CsgoResultPanel"), null, "best");
                    if (best != null) mvps.merge(best.name(), 1, Integer::sum);
                    log("round " + panelRound + " panel, best " + (best == null ? "nobody" : best.name()));
                }
                if (panelAt != 0L && matchActive() && "FREEZE".equals(CsgoMatchHudState.phase()) && CsgoMatchHudState.roundNumber() > panelRound) {
                    pauses.put(panelRound, System.currentTimeMillis() - panelAt);
                    panelAt = 0L;
                }
                String self = minecraft.player.getScoreboardName();
                for (Object entry : (List<?>) secret(CsgoKillFeed.class, null, "LINES")) {
                    if (!seenLines.add(entry)) continue;
                    String killer = text(entry.getClass(), entry, "killer");
                    boolean died = text(entry.getClass(), entry, "victim").equals(self);
                    if (killer.equals(self) && !died) {
                        kills++;
                        if (((int) secret(entry.getClass(), entry, "flags") & 1) != 0) headshots++;
                    }
                    if (died) deaths++;
                    if (text(entry.getClass(), entry, "assister").equals("+ " + self)) assists++;
                }
            });
        });
    }

    private static void pausedFor(List<Step> steps, int number, String name, long least, long most) {
        step(steps, 500L, client -> {
            Long took = pauses.get(number);
            check(name, took != null && took >= least && took <= most, "round " + number + ": " + took + " ms from the result to the next freeze time, wanted " + least + " to " + most);
        });
    }

    private static void create(List<Step> steps, String room, int target, int stake, boolean midJoin) {
        act(steps, 1_500L, "create_room", room + "|" + room + "|DEFUSAL|2|10|" + target + "|" + stake + "|false|" + midJoin + "|true|selftest");
    }

    private static void join(List<Step> steps, String side, String room, boolean stake) {
        act(steps, 1_000L, side, room);
        if (stake) act(steps, 4_000L, "stake_confirm", "");
        act(steps, stake ? 1_000L : 4_000L, "ready", "");
    }

    private static void left(List<Step> steps, String label) {
        steps.add(new Step(500L, client -> log(label), label, client -> !matchActive(), 60_000L, client -> arenaAction("refresh", "")));
    }

    private static List<String> glass(Minecraft client) {
        List<String> all = new ArrayList<>();
        for (int y = 0; y <= 1; y++) {
            for (int[] place : new int[][]{{15, -1}, {15, 0}, {15, 1}, {15, 2}, {13, 3}, {14, 3}, {13, -3}, {14, -3}}) {
                all.add(client.level.getBlockState(new BlockPos(baseX + place[0], baseY + y, baseZ + place[1])).toString());
            }
        }
        return all;
    }

    private static void fill(List<Step> steps, int x1, int z1, int x2, int z2, String block) {
        step(steps, 300L, client -> client.player.connection.sendCommand("fill " + (baseX + x1) + " " + baseY + " " + (baseZ + z1) + " "
                + (baseX + x2) + " " + (baseY + 1) + " " + (baseZ + z2) + " " + block));
    }

    /** At site A with the packet of the plant, again if it did not work. */
    private static void plant(List<Step> steps, int number) {
        put(steps, ENEMY, 13.5, 0.5, 90, 0);
        step(steps, 500L, client -> arenaSelect(client, C4_SLOT));
        step(steps, 1_600L, client -> NetworkHandler.sendToServer(new ClientMessageBombPlant(0)));
        steps.add(new Step(0L, client -> log("planted"), "planted-" + number, client -> CsgoMatchHudState.bombPlanted(), 25_000L, client -> {
            if (isThrowable(client.player.getInventory().getItem(C4_SLOT), C4)) {
                arenaSelect(client, C4_SLOT);
                NetworkHandler.sendToServer(new ClientMessageBombPlant(0));
            }
        }));
    }

    private static void changeServerStep(List<Step> steps, long delay, String server) {
        try {
            var method = TaczDevSelfCheck.class.getDeclaredMethod("changeServer", List.class, long.class, String.class);
            method.setAccessible(true);
            method.invoke(null, steps, delay, server);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    // ── The radar ──

    private static CsgoRadar.State radar() { return (CsgoRadar.State) secret(CsgoRadar.class, null, "state"); }

    private static void snap(List<Step> steps, long delay) {
        step(steps, delay, client -> {
            picture = null;
            Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> picture = image);
        });
        when(steps, "picture", client -> picture != null, 10_000L, client -> { });
    }

    /** Where this place of the world stands in the window: x, y and the window pixels of one design pixel. */
    private static float[] onRadar(Minecraft client, double x, double z) {
        var rect = MatchHud.layout().input.minimap();
        float pixel = rect.w() / 270.0f;
        float zoom = 5.6f / 0.7f * RenderConfig.CS2_RADAR_ZOOM.get().floatValue() * pixel;
        double yaw = Math.toRadians(client.player.getYRot());
        double aheadX = -Math.sin(yaw);
        double aheadZ = Math.cos(yaw);
        double dx = x - client.player.getX();
        double dz = z - client.player.getZ();
        return new float[]{(float) (rect.x() + rect.w() / 2.0f + (dx * -aheadZ + dz * aheadX) * zoom),
                (float) (rect.y() + rect.h() / 2.0f - (dx * aheadX + dz * aheadZ) * zoom), pixel};
    }

    /** The direction of the mate's arrow as drawn: the pixels of their colour outside of their dot. */
    private static void arrow(List<Step> steps, String name, int yaw) {
        waitMark(steps, "halves-mate-looks-" + name, 60_000L);
        snap(steps, 800L);
        step(steps, 0L, client -> {
            Player mate = player(client, MATE);
            CsgoRadar.State state = radar();
            var friend = state == null ? null : state.friends().stream().filter(one -> one.id().equals(idOf(client, MATE))).findFirst().orElse(null);
            if (mate == null || friend == null) {
                check("half-radar-arrow-" + name, false, "mate " + (mate != null) + ", on the radar " + (friend != null));
                picture.close();
                return;
            }
            int color = ((int[]) secret(CsgoRadar.class, null, "COLORS"))[Math.floorMod(friend.color(), 5)];
            float[] at = onRadar(client, mate.getX(), mate.getZ());
            float pixel = at[2];
            float inner = (Math.max(4, Math.round(2.08f * 7.6f * pixel)) + 2 * Math.max(1, Math.round(pixel))) / 2.0f + 0.5f;
            float outer = Math.max(5, Math.round(4.1f * 7.6f * pixel)) / 2.0f + 1.0f;
            double sumX = 0.0;
            double sumY = 0.0;
            int found = 0;
            for (int x = (int) (at[0] - outer); x <= at[0] + outer; x++) {
                for (int y = (int) (at[1] - outer); y <= at[1] + outer; y++) {
                    float away = (float) Math.hypot(x + 0.5f - at[0], y + 0.5f - at[1]);
                    if (away < inner || away > outer || x < 0 || y < 0 || x >= picture.getWidth() || y >= picture.getHeight()) continue;
                    int seen = picture.getPixel(x, y);
                    if (Math.abs((seen >> 16 & 255) - (color >> 16 & 255)) > 40 || Math.abs((seen >> 8 & 255) - (color >> 8 & 255)) > 40
                            || Math.abs((seen & 255) - (color & 255)) > 40) continue;
                    sumX += x + 0.5f - at[0];
                    sumY += y + 0.5f - at[1];
                    found++;
                }
            }
            picture.close();
            double turned = Math.toRadians(yaw - client.player.getYRot());
            double wantX = Math.sin(turned);
            double wantY = -Math.cos(turned);
            double length = Math.hypot(sumX, sumY);
            double fits = length == 0.0 ? -1.0 : (sumX * wantX + sumY * wantY) / length;
            check("half-radar-arrow-" + name, found >= 4 && fits > 0.87 && Math.abs(net.minecraft.util.Mth.wrapDegrees(friend.yaw() - yaw)) < 5.0f,
                    String.format(Locale.ROOT, "mate yaw %d, told %.0f, %d pixels of their colour around the dot, towards %.2f %.2f, wanted %.2f %.2f",
                            yaw, friend.yaw(), found, length == 0 ? 0 : sumX / length, length == 0 ? 0 : sumY / length, wantX, wantY));
            shot(client, "radar_" + name);
        });
        mark(steps, "halves-seen-" + name);
    }

    private static int enemyAge;
    private static long lostAt;
    private static long goneAt;
    private static int olderAge;
    private static boolean fades;
    private static final List<String> samples = new ArrayList<>();
    private static double earlyRed;
    private static double lateRed;
    private static Vec3 lastPlace;

    private static double red(Minecraft client) {
        float[] at = onRadar(client, lastPlace.x, lastPlace.z);
        int half = Math.round(13.0f * at[2]);
        double sum = 0.0;
        for (int x = (int) at[0] - half; x <= at[0] + half; x++) {
            for (int y = (int) at[1] - half; y <= at[1] + half; y++) {
                if (x < 0 || y < 0 || x >= picture.getWidth() || y >= picture.getHeight()) continue;
                int seen = picture.getPixel(x, y);
                sum += Math.max(0, (seen >> 16 & 255) - (seen >> 8 & 255) - 20);
            }
        }
        return sum;
    }

    /** The age the server tells for the only enemy, -1 when the radar has none. */
    private static int age() {
        var state = radar();
        return state == null || state.enemies().isEmpty() ? -1 : state.enemies().getFirst().age();
    }

    private static void question(List<Step> steps) {
        until(steps, "enemy-on-radar", 10_000L, client -> age() == 0, client -> {
            check("half-radar-enemy-is-seen-first", age() == 0, "age " + age());
            var state = radar();
            if (age() == 0) lastPlace = new Vec3(state.enemies().getFirst().place().x(), state.enemies().getFirst().place().y(), state.enemies().getFirst().place().z());
            samples.clear();
            lostAt = 0L;
            goneAt = 0L;
            olderAge = 0;
            earlyRed = lateRed = -1.0;
            fades = true;
            client.player.setYRot(180.0f);
        });
        Predicate<Minecraft> sample = client -> {
            enemyAge = age();
            long now = System.currentTimeMillis();
            if (enemyAge >= 1) {
                if (lostAt == 0L) lostAt = now;
                if (enemyAge < olderAge) fades = false;
                if (enemyAge != olderAge) samples.add(enemyAge + "@" + (now - lostAt));
                olderAge = enemyAge;
            } else if (enemyAge < 0 && lostAt != 0L && goneAt == 0L) {
                goneAt = now;
            }
            return false;
        };
        for (long moment : new long[]{800L, 3_500L}) {
            until(steps, "question-" + moment, 8_000L, client -> {
                sample.test(client);
                return lostAt != 0L && System.currentTimeMillis() - lostAt >= moment;
            }, client -> { });
            snap(steps, 0L);
            step(steps, 0L, client -> {
                if (lastPlace != null) {
                    if (moment == 800L) earlyRed = red(client);
                    else lateRed = red(client);
                }
                picture.close();
                shot(client, "question_" + moment);
            });
        }
        until(steps, "question-gone", 8_000L, client -> {
            sample.test(client);
            return goneAt != 0L;
        }, client -> {
            long took = goneAt == 0L ? -1L : goneAt - lostAt;
            float forgotten = (float) secret(named("CsgoRadarHud"), null, "FORGOTTEN");
            check("half-radar-question-mark-ages-and-goes-in-5-s", fades && olderAge >= forgotten * 0.7f && took >= 4_000L && took <= 6_500L,
                    "gone after " + took + " ms, never younger again " + fades + ", ages@ms " + samples);
        });
        // The ground of a bomb site is reddish itself
        snap(steps, 300L);
        step(steps, 0L, client -> {
            double ground = lastPlace == null ? 0.0 : red(client);
            picture.close();
            double early = earlyRed - ground, late = lateRed - ground;
            check("half-radar-question-mark-is-drawn-fainter", early > 500.0 && late >= 0.0 && late < early * 0.65,
                    "red around it " + Math.round(early) + " at 0.8 s, " + Math.round(late) + " at 3.5 s, the ground alone " + Math.round(ground));
        });
    }

    // ── The host ──

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        for (String room : new String[]{ROOM, KICK_ROOM, STAKE_ROOM}) command(steps, 150L, "csgo admin close " + room);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        listen(steps);
        // Glass, panes, ice and leaves around site A.
        fill(steps, 15, -1, 15, 0, "minecraft:glass");
        fill(steps, 15, 1, 15, 2, "minecraft:glass_pane");
        fill(steps, 13, 3, 14, 3, "minecraft:ice");
        fill(steps, 13, -3, 14, -3, "minecraft:oak_leaves[persistent=true]");
        step(steps, 1_500L, client -> {
            blocks = glass(client);
            check("half-blast-fragile-blocks-are-there-before", blocks.stream().noneMatch(block -> block.contains("air")), blocks.toString());
        });
        for (String who : new String[]{"matehalves1", "bothalves"}) waitMark(steps, "halves-" + who + "-online", 400_000L);

        mainMatch(steps);
        kickRoom(steps);
        stakeRoom(steps);
        fill(steps, 13, -3, 15, 3, "minecraft:air");
        for (String who : new String[]{"matehalves1", "bothalves"}) waitMark(steps, "halves-" + who + "-done", 90_000L);
        mark(steps, "halves-all-over");
        return steps;
    }

    private static void mainMatch(List<Step> steps) {
        create(steps, ROOM, 3, 0, true);
        act(steps, 1_500L, "team_ct", "");
        openRules(steps);
        ruleClicks(steps, "热身时间", false, false, 3);
        ruleClicks(steps, "准备时间", false, false, 3);
        ruleClicks(steps, "回合时间", true, true, 1);
        ruleClicks(steps, "回合结束后停顿", false, false, 7);
        ruleClicks(steps, "半场换边", false, false, 1);
        ruleClicks(steps, "中场休息", false, true, 3);
        ruleClicks(steps, "每次暂停多久", false, true, 3);
        ruleClicks(steps, "C4 爆炸倒计时", false, false, 3);
        ruleClicks(steps, "C4 致命距离", false, true, 4);
        ruleClicks(steps, "起始生命", true, true, 1);
        ruleClicks(steps, "队友刀伤和火伤", true, false, 12);
        ruleClicks(steps, "踢出打队友的人", false, false, 1);
        step(steps, 1_700L, client -> {
            String told = "";
            for (String label : new String[]{"回合结束后停顿", "半场换边", "中场休息", "C4 爆炸倒计时", "C4 致命距离", "起始生命", "队友刀伤和火伤", "踢出打队友的人"}) {
                told += label + "=" + ruleText(label) + "; ";
            }
            check("half-rules-main", "跟着胜利音乐".equals(ruleText("回合结束后停顿")) && "关".equals(ruleText("半场换边")) && "25 秒".equals(ruleText("C4 爆炸倒计时"))
                    && "10 格".equals(ruleText("C4 致命距离")) && "200".equals(ruleText("起始生命")) && "100%".equals(ruleText("队友刀伤和火伤"))
                    && "关".equals(ruleText("踢出打队友的人")), told);
            client.player.closeContainer();
        });
        mark(steps, "halves-room");
        waitMark(steps, "halves-bot-ready", 90_000L);
        steps.add(waitPhase(1, "LIVE", 90_000L));
        put(steps, HOST, 0.5, 9.5, 0, 0);
        mark(steps, "halves-r1");

        // C-635: the mate, not in the room, has planted a C4 of the survival world here.
        waitMark(steps, "halves-outside-planted", 40_000L);
        put(steps, HOST, 1.7, 9.5, 90, 50);
        step(steps, 500L, client -> {
            aimAt(client, new Vec3(baseX + 0.5, baseY, baseZ + 9.5));
            client.options.keyInventory.setDown(true);
            NetworkHandler.sendToServer(new ClientMessageBombDefuse());
        });
        step(steps, 2_000L, client -> {
            client.options.keyInventory.setDown(false);
            check("half-e-in-a-match-does-not-defuse-the-outside-c4", bombs(true) == 1 && !cloud() && !bars(client).contains("拆除")
                            && client.player.distanceToSqr(baseX + 0.5, baseY, baseZ + 9.5) <= 4.0 && matchActive(),
                    "outside C4 " + bombs(true) + ", bars '" + bars(client) + "', " + client.player.position());
            TaczClientAccess.setScreen(client, null);
            NetworkHandler.sendToServer(new com.tacz.guns.compat.lrtactical.ClientMessageBombCancelDefuse());
        });
        put(steps, HOST, -12.5, 12.5, 0, 0);
        mark(steps, "halves-tried");

        // C-425 is checked by the mate, who joins now; the C4 is with the bot.
        waitMark(steps, "halves-waiter-checked", 90_000L);
        console(steps, 300L, "kill " + HOST);

        // Round 2: C-587 and C-067
        phase(steps, 2, "FREEZE");
        pausedFor(steps, 1, "half-pause-follows-the-music-after-a-wipe-out-9-s", 8_200L, 10_500L);
        waitMark(steps, "halves-asked", 20_000L);
        step(steps, 300L, client -> arenaAction("refresh", ""));
        step(steps, 1_000L, client -> {
            money = CsgoBuyClientState.balance();
            CsgoBuyClientState.message("");
            arenaAction("buy_for", idOf(client, MATE) + "|" + AWP);
        });
        step(steps, 1_500L, client -> check("half-poor-payer-is-refused-and-keeps-the-money",
                CsgoBuyClientState.message().contains("INSUFFICIENT_FUNDS") && CsgoBuyClientState.balance() == money && money < 4750 && slot(client, AWP) < 0,
                "money " + money + " -> " + CsgoBuyClientState.balance() + ", told '" + CsgoBuyClientState.message() + "'"));
        step(steps, 100L, client -> {
            CsgoBuyClientState.message("");
            arenaAction("buy_for", idOf(client, MATE) + "|" + AWP);
        });
        step(steps, 1_200L, client -> check("half-the-mates-wish-stays-after-the-refusal", CsgoBuyClientState.message().contains("INSUFFICIENT_FUNDS"),
                "asked a second time, told '" + CsgoBuyClientState.message() + "'"));
        mark(steps, "halves-paid");
        buyStep(steps, INCENDIARY);
        phase(steps, 2, "LIVE");
        put(steps, ENEMY, -12.5, -12.5, 0, 0);
        put(steps, HOST, 0.5, -10.0, 0, 0);
        for (String who : new String[]{"mate", "enemy"}) {
            String name = who.equals("mate") ? MATE : ENEMY;
            put(steps, name, 0.5, -8.8, 180, 0);
            mark(steps, "halves-knife-" + who);
            waitMark(steps, "halves-knife-ready-" + who, 15_000L);
            step(steps, 200L, client -> arenaSelect(client, 2));
            step(steps, 1_300L, client -> aimAt(client, name, 1.2));
            step(steps, 200L, client -> log("knife " + KnifeGunClient.swing(KnifeGunClient.LIGHT)));
            waitMark(steps, "halves-knifed-" + who, 20_000L);
            put(steps, name, who.equals("mate") ? -12.5 : 12.5, -12.5, 0, 0);
        }
        step(steps, 200L, client -> {
            float mate = number(told("halves-mate-knife"));
            float enemy = number(told("halves-enemy-knife"));
            check("half-knife-hurts-a-mate-by-the-set-100-percent", Math.abs(mate - 40.0f) < 0.5f && Math.abs(enemy - 40.0f) < 0.5f,
                    "first light swing from the front: mate lost " + mate + ", enemy " + enemy + ", at the 40% of the rules it would be 16");
        });
        put(steps, MATE, -0.5, -10.0, 0, 0);
        put(steps, ENEMY, 1.5, -10.0, 0, 0);
        mark(steps, "halves-fire-set");
        pause(steps, 500L);
        step(steps, 300L, client -> arenaSelect(client, Math.max(0, slot(client, INCENDIARY))));
        step(steps, 1_400L, client -> {
            client.player.setXRot(90.0f);
            log("thrown " + throwHeld(client));
        });
        until(steps, "fire-burns", 8_000L, client -> FireVisualStore.fires() > 0, client -> shot(client, "fire"));
        step(steps, 1_200L, client -> {
            tpNow(HOST, 0.5, 0, 12.5, 0, 0);
            tpNow(MATE, -12.5, 0, 12.5, 0, 0);
            tpNow(ENEMY, 12.5, 0, -12.5, 0, 0);
        });
        pause(steps, 2_000L);
        mark(steps, "halves-fire-over");
        waitMark(steps, "halves-mate-burnt", 30_000L);
        waitMark(steps, "halves-enemy-burnt", 30_000L);
        step(steps, 200L, client -> {
            float mate = number(told("halves-mate-fire"));
            float enemy = number(told("halves-enemy-fire"));
            check("half-fire-hurts-a-mate-by-the-set-100-percent", Math.abs(mate - 8.0f) < 0.5f && Math.abs(enemy - 8.0f) < 0.5f,
                    "smallest step of the burning: mate " + mate + ", enemy " + enemy + ", at the 40% of the rules it would be 3");
        });
        console(steps, 300L, "kill " + ENEMY);

        // Round 3: C-345
        phase(steps, 3, "LIVE");
        pausedFor(steps, 2, "half-pause-follows-the-music-after-the-enemies-are-gone-9-s", 8_200L, 10_500L);
        waitMark(steps, "halves-mate-defuses", 60_000L);
        step(steps, 100L, client -> {
            Vec3 at = lies();
            if (at != null) tpNow(HOST, at.x - baseX, 0, at.z - baseZ + 1.2, 180, 55);
        });
        until(steps, "beside-the-c4", 10_000L, client -> lies() != null && client.player.position().distanceTo(lies()) < 1.6 && client.player.onGround(), client -> {
            if (lies() != null) aimAt(client, lies());
        });
        step(steps, 300L, client -> {
            check("half-nothing-about-a-mate-before-the-key", !actionBar(client).contains("队友正在拆除"), "'" + actionBar(client) + "'");
            client.options.keyInventory.setDown(true);
        });
        until(steps, "told-of-the-mate", 4_000L, client -> actionBar(client).contains("队友正在拆除 C4"), client -> {
            check("half-the-second-ct-reads-that-a-mate-is-defusing", actionBar(client).contains("队友正在拆除 C4") && !bars(client).contains("拆除"),
                    "line '" + actionBar(client) + "', own bars '" + bars(client) + "'");
            shot(client, "mate_is_defusing");
            client.options.keyInventory.setDown(false);
            TaczClientAccess.setScreen(client, null);
        });
        mark(steps, "halves-second-done");

        // Round 4: C-621, C-351, C-060
        phase(steps, 4, "LIVE");
        pausedFor(steps, 3, "half-pause-follows-the-music-after-a-defusal-6-s", 5_200L, 7_300L);
        when(steps, "c4-planted-4", client -> CsgoMatchHudState.bombPlanted() && lies() != null, 90_000L, client -> bombAt = lies());
        console(steps, 300L, "kill " + HOST);
        until(steps, "watching", 12_000L, client -> client.player.isSpectator() && client.getCameraEntity() != null
                && client.getCameraEntity().getScoreboardName().equals(MATE), client -> log("watching " + client.getCameraEntity().getScoreboardName()));
        step(steps, 100L, client -> tpNow(MATE, 2.5, 0, 0.5, -90, 0));
        until(steps, "watching-near", 10_000L, client -> near(client, MATE, 2.5, 0.5), client -> { });
        step(steps, 1_500L, client -> {
            hurtAt = newestHurt();
            own.clear();
            health = client.player.getHealth();
        });
        mark(steps, "halves-watching");
        float[] seen = {0.0f, 99.0f};
        until(steps, "c4-explodes", 40_000L, client -> {
            for (var entry : ((Map<?, ?>) secret(SoundPlayManager.class, null, "TRACKED_GUN_SOUNDS")).entrySet()) {
                Object key = entry.getKey();
                String id = String.valueOf(secret(key.getClass(), key, "soundId"));
                if ((int) secret(key.getClass(), key, "entityId") == client.player.getId() && (id.contains("flesh_hit") || id.contains("headshot") || id.contains("kevlar"))) own.add(id);
            }
            seen[0] = Math.max(seen[0], client.player.hurtTime);
            if (!cloud() && client.getCameraEntity() != null) seen[1] = (float) client.getCameraEntity().position().distanceTo(bombAt);
            return !told("halves-mate-blast").isEmpty() && cloud();
        }, client -> { });
        step(steps, 300L, client -> check("half-the-c4-beside-a-dead-watcher-gives-no-hit-or-side", "hurt".equals(told("halves-mate-blast")) && newestHurt() == hurtAt
                        && own.isEmpty() && seen[0] == 0.0f && seen[1] < 12.5f && client.player.isSpectator(),
                "the watched mate was " + told("halves-mate-blast") + " and told a side; watcher " + seen[1] + " blocks from the C4, told a side "
                        + (newestHurt() != hurtAt) + ", hit sounds " + own + ", hurt ticks " + seen[0]));

        // Round 5: overtime. C-469 (T part is checked by the bot), C-416, C-418
        phase(steps, 5, "FREEZE");
        pausedFor(steps, 4, "half-pause-follows-the-music-after-the-explosion-11-s", 10_200L, 12_800L);
        step(steps, 500L, client -> {
            List<String> now = glass(client);
            check("half-blast-leaves-glass-panes-ice-and-leaves", now.equals(blocks) && "hurt".equals(told("halves-mate-blast")),
                    "the blast hurt the mate 11 blocks away: " + told("halves-mate-blast") + "; blocks now " + now);
            int[] left = CsgoCalls.state().timeouts();
            check("half-overtime-gives-each-side-one-timeout", left[1] == 1, "T " + left[0] + " (may be used already), CT " + left[1] + ", 3 in regulation");
        });
        phase(steps, 5, "LIVE");
        put(steps, ENEMY, -12.5, -14.5, 180, 0);
        put(steps, HOST, 0.5, -10.0, 0, 0);
        put(steps, MATE, 4.5, -4.0, 90, 0);
        mark(steps, "halves-radar");
        arrow(steps, "right", 90);
        arrow(steps, "left", -90);
        arrow(steps, "down", 180);
        put(steps, MATE, 12.5, -4.0, -90, 0);
        mark(steps, "halves-mate-away");
        waitMark(steps, "halves-mate-turned", 15_000L);
        put(steps, ENEMY, 0.5, -2.0, 0, 0);
        question(steps);
        // A kill by a shot, so that the end page has a number of its own to show.
        put(steps, HOST, 0.5, -10.0, 0, 0);
        put(steps, ENEMY, 0.5, -5.0, 180, 0);
        int[] before = {0};
        step(steps, 500L, client -> { arenaSelect(client, 1); before[0] = kills; });
        long[] next = {0L};
        pause(steps, 1_200L);
        until(steps, "shot-dead", 25_000L, client -> {
            if (kills > before[0]) return true;
            Player bot = player(client, ENEMY);
            if (bot == null || System.currentTimeMillis() < next[0]) return false;
            next[0] = System.currentTimeMillis() + 350L;
            aimAt(client, ENEMY, 1.62);
            var gun = IClientPlayerGunOperator.fromLocalPlayer(client.player);
            if (heldRounds(client) == 0) gun.reload();
            else gun.shoot();
            return false;
        }, client -> {
            if (kills == before[0]) consoleNow("kill " + ENEMY);
        });

        // Round 6: C-469 CT, then the bot goes to the lobby and back (C-413)
        phase(steps, 6, "FREEZE");
        step(steps, 500L, client -> arenaAction("timeout", ""));
        mark(steps, "halves-timeout-asked");
        until(steps, "ct-timeout", 10_000L, client -> CsgoCalls.state().now() == CsgoCalls.Break.TIMEOUT && CsgoCalls.state().side() == 1, client ->
                check("half-first-ct-timeout-of-the-overtime-runs", CsgoCalls.state().now() == CsgoCalls.Break.TIMEOUT && CsgoCalls.state().side() == 1
                        && CsgoCalls.state().timeouts()[1] == 0, String.valueOf(CsgoCalls.state())));
        step(steps, 500L, client -> {
            heard.clear();
            arenaAction("timeout", "");
        });
        step(steps, 1_200L, client -> check("half-second-ct-timeout-of-the-overtime-is-refused", heard("你的队伍没有暂停次数了") && CsgoCalls.state().vote() == null
                && CsgoCalls.state().timeouts()[1] == 0, "told " + heard));
        phase(steps, 6, "LIVE");
        mark(steps, "halves-r6-live");

        // Rounds 7 and on: the bot is cut off once; then he dies until the match is won. C-452
        waitMark(steps, "halves-unplugged", 200_000L);
        long[] killedAt = {0L};
        steps.add(new Step(0L, client -> log("end page"), "end-page", client -> result() != null, 200_000L, client -> {
            if (matchActive() && "LIVE".equals(CsgoMatchHudState.phase()) && alive(CsgoMatchHudState.terrorists(), idOf(client, ENEMY))
                    && System.currentTimeMillis() - killedAt[0] > 8_000L) {
                killedAt[0] = System.currentTimeMillis();
                consoleNow("kill " + ENEMY);
            }
        }));
        step(steps, 2_000L, client -> {
            var result = result();
            var mine = result.own();
            check("half-end-page-totals-fit-the-kill-lines", mine != null && kills >= 1 && mine.kills() == kills && mine.deaths() == deaths
                            && mine.assists() == assists && mine.headshots() == headshots,
                    "page " + mine + "; lines: kills " + kills + ", deaths " + deaths + ", assists " + assists + ", headshots " + headshots);
            UUID mate = idOf(client, MATE);
            var theirs = result.honors().stream().filter(honor -> honor.player().id().equals(mate)).findFirst().orElse(null);
            var best = result.honors().stream().filter(honor -> honor.player().id().equals(client.player.getUUID())).findFirst().orElse(null);
            // Title 5 is "most rounds as the best", its number is the MVPs.
            check("half-end-page-mvps-fit-the-round-panels", theirs != null && theirs.title() == 5 && theirs.value() == mvps.getOrDefault(MATE, 0) && theirs.value() >= 1,
                    "mate " + theirs + "; panels named " + mvps);
            check("half-end-page-best-player-has-the-counted-kills", best != null && best.title() == 0 && best.value() == kills, best + ", counted " + kills);
            shot(client, "end_page");
        });
        left(steps, "main-over");
        command(steps, 2_000L, "csgo admin close " + ROOM);
        mark(steps, "halves-main-closed");
    }

    private static void kickRoom(List<Step> steps) {
        create(steps, KICK_ROOM, 13, 0, false);
        act(steps, 1_500L, "team_ct", "");
        openRules(steps);
        ruleClicks(steps, "热身时间", false, false, 3);
        ruleClicks(steps, "准备时间", true, true, 3);
        step(steps, 1_000L, client -> client.player.closeContainer());
        mark(steps, "halves-kick-room");
        for (String who : new String[]{"matehalves1", "bothalves"}) waitMark(steps, "halves-" + who + "-kick-ready", 90_000L);
        steps.add(waitPhase(1, "FREEZE", 90_000L));
        mark(steps, "halves-kick-runs");

        // C-606: the key for no
        until(steps, "vote-asked", 15_000L, client -> CsgoCalls.state().vote() != null, client -> {
            CsgoVoteKeys.NO_KEY.setKey(InputConstants.getKey("key.keyboard.n"));
            KeyMapping.resetMapping();
        });
        step(steps, 1_500L, client -> {
            String line = text(named("CsgoCallsHud"), null, "ANSWER");
            check("half-vote-hint-names-the-new-key-for-no", line.contains("N 反对") && !line.contains("F2"), "'" + line + "'");
            shot(client, "vote_key_n");
        });
        step(steps, 200L, client -> {
            boolean old = CsgoVoteKeys.takes(client, InputConstants.KEY_F2, InputConstants.PRESS);
            var vote = CsgoCalls.state().vote();
            check("half-vote-old-key-for-no-is-free", !old && vote != null && vote.own() == 0, "F2 taken " + old + ", " + vote);
            check("half-vote-new-key-for-no-is-taken", CsgoVoteKeys.takes(client, InputConstants.KEY_N, InputConstants.PRESS), String.valueOf(vote));
        });
        until(steps, "voted-no", 5_000L, client -> CsgoCalls.state().vote() != null && CsgoCalls.state().vote().own() == 2, client -> {
            check("half-vote-new-key-counts-as-no", CsgoCalls.state().vote() != null && CsgoCalls.state().vote().own() == 2, String.valueOf(CsgoCalls.state().vote()));
            CsgoVoteKeys.NO_KEY.setKey(CsgoVoteKeys.NO_KEY.getDefaultKey());
            KeyMapping.resetMapping();
        });
        mark(steps, "halves-said-no");
        until(steps, "vote-over", 10_000L, client -> CsgoCalls.state().vote() == null, client -> log("vote " + CsgoCalls.state().vote()));

        // C-580: the bot is voted out
        command(steps, 1_000L, "csgo votekick " + ENEMY);
        mark(steps, "halves-kick-asked");
        until(steps, "kicked", 15_000L, client -> heard("被队友投票请出比赛") && CsgoMatchHudState.counterTerrorists().size() == 2, client ->
                check("half-the-vote-puts-the-bot-out", CsgoMatchHudState.counterTerrorists().size() == 2, CsgoMatchHudState.counterTerrorists().size() + " on the side"));
        waitMark(steps, "halves-bot-watches", 40_000L);
        command(steps, 500L, "csgo admin close " + KICK_ROOM);
        left(steps, "kick-left");
        mark(steps, "halves-kick-closed");
    }

    private static void stakeRoom(List<Step> steps) {
        create(steps, STAKE_ROOM, 5, 100, false);
        act(steps, 1_500L, "team_t", "");
        openRules(steps);
        ruleClicks(steps, "热身时间", false, false, 3);
        step(steps, 1_000L, client -> client.player.closeContainer());
        mark(steps, "halves-stake-room");
        waitMark(steps, "halves-mate-stake-ready", 90_000L);
        act(steps, 500L, "stake_confirm", "");
        act(steps, 500L, "ready", "");
        steps.add(waitPhase(1, "LIVE", 90_000L));
        mark(steps, "halves-stake-runs");
        waitMark(steps, "halves-bot-watches-stake", 40_000L);
        console(steps, 500L, "kill " + MATE);
        phase(steps, 2, "FREEZE");
        pause(steps, 1_500L);
        buyStep(steps, HE);
        until(steps, "host-has-he", 5_000L, client -> slot(client, HE) >= 0, client ->
                check("half-stake-a-player-can-buy-at-this-moment", slot(client, HE) >= 0, CsgoBuyClientState.message()));
        mark(steps, "halves-shop-open");
        waitMark(steps, "halves-watcher-tried", 30_000L);
        command(steps, 500L, "csgo admin close " + STAKE_ROOM);
        left(steps, "stake-left");
        mark(steps, "halves-stake-closed");
    }

    // ── The mate ──

    static List<Step> mateSteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "halves-matehalves1-online");
        listen(steps);
        waitMark(steps, "halves-r1", 500_000L);
        sameBase(steps);

        // C-635: somebody outside the match, who may walk in as operator, plants beside the host.
        console(steps, 100L, "op " + MATE);
        console(steps, 500L, "gamemode creative " + MATE);
        step(steps, 1_500L, client -> tpNow(MATE, 0.5, 0, 9.5, 0, 0));
        when(steps, "outside-there", client -> near(client, MATE, 0.5, 9.5) && client.player.isCreative(), 20_000L, client -> { });
        step(steps, 1_500L, client -> {
            // Without the page open the client keeps our items to itself.
            TaczClientAccess.setScreen(client, new net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen(client.player, client.player.connection.enabledFeatures(), false));
            ItemStack bomb = ModItems.LRTACTICAL_THROWABLE.createStack(Identifier.parse(C4));
            client.player.getInventory().setItem(0, bomb.copy());
            client.gameMode.handleCreativeModeItemAdd(bomb, 36);
            TaczClientAccess.setScreen(client, null);
            arenaSelect(client, 0);
        });
        step(steps, 1_600L, client -> NetworkHandler.sendToServer(new ClientMessageBombPlant(0)));
        until(steps, "outside-plant", 10_000L, client -> bombs(true) == 1, client -> check("half-somebody-outside-has-planted", bombs(true) == 1, bombs(true) + " planted"));
        console(steps, 100L, "gamemode survival " + MATE);
        pause(steps, 500L);
        mark(steps, "halves-outside-planted");
        waitMark(steps, "halves-tried", 30_000L);
        // The control: who is outside can defuse the same C4.
        step(steps, 200L, client -> {
            client.player.setXRot(70.0f);
            client.options.keyInventory.setDown(true);
        });
        boolean[] bar = {false};
        until(steps, "outside-defused", 18_000L, client -> {
            bar[0] |= bars(client).contains("拆除");
            return bombs(true) == 0;
        }, client -> {
            client.options.keyInventory.setDown(false);
            check("half-the-same-c4-is-defused-from-outside", bombs(true) == 0 && bar[0] && !cloud(), "left " + bombs(true) + ", own bar seen " + bar[0] + ", cloud " + cloud());
        });
        command(steps, 100L, "clear");
        console(steps, 300L, "deop " + MATE);

        // C-425: joins in the middle of the round and waits
        step(steps, 1_500L, client -> {
            tpNow(ENEMY, -12.5, 0, -12.5, 0, 0);
            arenaAction("join_ct", ROOM);
        });
        mark(steps, "halves-mate-joined");
        when(steps, "waiting", client -> matchActive() && client.player.isSpectator(), 20_000L, client -> { });
        // What was seen from the spawns is forgotten after 5 s.
        pause(steps, 7_000L);
        until(steps, "bot-sees", 10_000L, client -> !told("halves-bot-radar").isEmpty(), client -> {
            var state = radar();
            UUID host = idOf(client, HOST);
            UUID bot = idOf(client, ENEMY);
            boolean ownSide = state != null && state.friends().stream().anyMatch(friend -> friend.id().equals(host))
                    && state.friends().stream().allMatch(friend -> friend.side() == 1 && !friend.id().equals(bot));
            check("half-waiter-gets-only-the-friends-of-his-side", ownSide && client.player.isSpectator() && "LIVE".equals(CsgoMatchHudState.phase()),
                    state == null ? "no radar" : state.friends().toString());
            check("half-waiter-gets-no-enemy-and-no-c4-that-his-side-does-not-see", state != null && state.enemies().isEmpty() && state.bomb() == null
                            && "1".equals(told("halves-bot-radar")),
                    state == null ? "no radar" : "enemies " + state.enemies() + ", c4 " + state.bomb() + "; meanwhile enemies on the radar of the bot: " + told("halves-bot-radar"));
        });
        mark(steps, "halves-waiter-checked");

        // Round 2
        phase(steps, 2, "FREEZE");
        step(steps, 1_500L, client -> arenaAction("ask_item", AWP));
        step(steps, 500L, client -> arenaAction("refresh", ""));
        step(steps, 800L, client -> money = CsgoBuyClientState.balance());
        mark(steps, "halves-asked");
        waitMark(steps, "halves-paid", 30_000L);
        step(steps, 100L, client -> arenaAction("refresh", ""));
        step(steps, 1_000L, client -> check("half-nobody-pays-and-the-mate-gets-nothing", CsgoBuyClientState.balance() == money && slot(client, AWP) < 0,
                "mate " + money + " -> " + CsgoBuyClientState.balance() + ", AWP in slot " + slot(client, AWP)));
        victim(steps, "mate");

        // Round 3: the first to defuse
        phase(steps, 3, "LIVE");
        stir(steps);
        when(steps, "c4-planted-3m", client -> CsgoMatchHudState.bombPlanted() && lies() != null, 60_000L, client -> { });
        step(steps, 100L, client -> tpNow(MATE, lies().x - baseX - 1.2, 0, lies().z - baseZ, -90, 55));
        until(steps, "mate-beside", 10_000L, client -> lies() != null && client.player.position().distanceTo(lies()) < 1.6 && client.player.onGround(), client -> {
            if (lies() != null) aimAt(client, lies());
        });
        step(steps, 300L, client -> {
            money = CsgoMatchHudState.ctScore();
            client.options.keyInventory.setDown(true);
        });
        until(steps, "mate-bar", 4_000L, client -> bars(client).contains("拆除"), client -> log("bars " + bars(client)));
        mark(steps, "halves-mate-defuses");
        until(steps, "mate-done", 20_000L, client -> lies() == null || CsgoMatchHudState.ctScore() > money, client -> {
            client.options.keyInventory.setDown(false);
            TaczClientAccess.setScreen(client, null);
        });
        step(steps, 1_000L, client -> check("half-the-first-ct-defuses-to-the-end", CsgoMatchHudState.ctScore() > money && !cloud(), "CT " + money + " -> " + CsgoMatchHudState.ctScore()));

        // Round 4: stands 11 blocks from the C4 while the dead host watches
        phase(steps, 4, "LIVE");
        stir(steps);
        waitMark(steps, "halves-watching", 90_000L);
        step(steps, 0L, client -> {
            hurtAt = newestHurt();
            health = client.player.getHealth();
        });
        until(steps, "mate-blast", 40_000L, client -> cloud() && client.player.getHealth() < health, client -> { });
        step(steps, 500L, client -> tell("halves-mate-blast", client.player.isAlive() && !client.player.isSpectator()
                && client.player.getHealth() < health && newestHurt() > hurtAt ? "hurt" : "not: " + health + " -> " + client.player.getHealth()));

        // Round 5: the radar of the host
        phase(steps, 5, "LIVE");
        waitMark(steps, "halves-radar", 60_000L);
        for (String[] turn : new String[][]{{"right", "90"}, {"left", "-90"}, {"down", "180"}}) {
            step(steps, 300L, client -> {
                client.player.setYRot(Float.parseFloat(turn[1]));
                client.player.setXRot(0.0f);
            });
            pause(steps, 700L);
            mark(steps, "halves-mate-looks-" + turn[0]);
            waitMark(steps, "halves-seen-" + turn[0], 30_000L);
        }
        waitMark(steps, "halves-mate-away", 30_000L);
        step(steps, 500L, client -> client.player.setYRot(-90.0f));
        pause(steps, 500L);
        mark(steps, "halves-mate-turned");

        // Round 6: agrees to the timeout
        waitMark(steps, "halves-timeout-asked", 120_000L);
        until(steps, "mate-asked", 8_000L, client -> CsgoCalls.state().vote() != null, client -> arenaAction("vote", "yes"));
        waitMark(steps, "halves-main-closed", 400_000L);
        left(steps, "mate-main-over");

        // The room with everybody on one side
        waitMark(steps, "halves-kick-room", 300_000L);
        join(steps, "join_ct", KICK_ROOM, false);
        mark(steps, "halves-matehalves1-kick-ready");
        waitMark(steps, "halves-kick-runs", 90_000L);
        step(steps, 1_000L, client -> arenaAction("timeout", ""));
        waitMark(steps, "halves-kick-asked", 60_000L);
        until(steps, "kick-vote", 8_000L, client -> CsgoCalls.state().vote() != null && CsgoCalls.state().vote().issue() == CsgoCalls.Issue.KICK,
                client -> arenaAction("vote", "yes"));
        waitMark(steps, "halves-kick-closed", 90_000L);

        // The stake match, against the host
        waitMark(steps, "halves-stake-room", 90_000L);
        join(steps, "join_ct", STAKE_ROOM, true);
        mark(steps, "halves-mate-stake-ready");
        waitMark(steps, "halves-stake-closed", 150_000L);
        left(steps, "mate-stake-over");
        mark(steps, "halves-matehalves1-done");
        waitMark(steps, "halves-all-over", 90_000L);
        return steps;
    }

    /** One knife swing of the host and then the fire of his incendiary; tells the host what was lost. */
    private static void victim(List<Step> steps, String who) {
        waitMark(steps, "halves-knife-" + who, 90_000L);
        step(steps, 300L, client -> {
            health = client.player.getHealth();
            client.player.setYRot(180.0f);
        });
        mark(steps, "halves-knife-ready-" + who);
        until(steps, "knifed-" + who, 12_000L, client -> client.player.getHealth() < health, client -> tell("halves-" + who + "-knife", String.valueOf(health - client.player.getHealth())));
        mark(steps, "halves-knifed-" + who);
        waitMark(steps, "halves-fire-set", 60_000L);
        step(steps, 0L, client -> {
            health = client.player.getHealth();
            smallest = 999.0f;
        });
        when(steps, "fire-over-" + who, client -> {
            float now = client.player.getHealth();
            if (now < health - 0.5f) smallest = Math.min(smallest, health - now);
            health = now;
            return java.nio.file.Files.exists(java.nio.file.Path.of("cs2sync", "halves-fire-over"));
        }, 60_000L, client -> tell("halves-" + who + "-fire", String.valueOf(smallest == 999.0f ? -1.0f : smallest)));
        mark(steps, "halves-" + who + "-burnt");
    }

    private static float number(String told) { return told.isEmpty() ? -1.0f : Float.parseFloat(told); }

    // ── The bot ──

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "halves-bothalves-online");
        listen(steps);
        waitMark(steps, "halves-room", 500_000L);
        sameBase(steps);
        join(steps, "join_t", ROOM, false);
        mark(steps, "halves-bot-ready");
        phase(steps, 1, "LIVE");
        stir(steps);
        // C-425: looks at the host, who looks away; so the bot's side has an enemy on the radar and the other has none.
        waitMark(steps, "halves-mate-joined", 90_000L);
        step(steps, 500L, client -> {
            client.player.setYRot(0.0f);
            client.player.setXRot(0.0f);
        });
        until(steps, "bot-radar", 12_000L, client -> radar() != null && radar().enemies().size() == 1 && radar().enemies().getFirst().age() == 0
                        && near(client, ENEMY, -12.5, -12.5),
                client -> tell("halves-bot-radar", String.valueOf(radar() == null ? -1 : radar().enemies().size())));

        victim(steps, "enemy");

        for (int number : new int[]{3, 4}) {
            phase(steps, number, "LIVE");
            stir(steps);
            plant(steps, number);
            put(steps, ENEMY, -12.5, -12.5, 0, 0);
        }

        // C-469, the T part
        phase(steps, 5, "FREEZE");
        step(steps, 1_000L, client -> {
            check("half-overtime-t-has-one-timeout", CsgoCalls.state().timeouts()[0] == 1, "left " + CsgoCalls.state().timeouts()[0]);
            arenaAction("timeout", "");
        });
        until(steps, "t-timeout", 8_000L, client -> CsgoCalls.state().now() == CsgoCalls.Break.TIMEOUT && CsgoCalls.state().side() == 0, client ->
                check("half-first-t-timeout-of-the-overtime-runs", CsgoCalls.state().now() == CsgoCalls.Break.TIMEOUT && CsgoCalls.state().side() == 0
                        && CsgoCalls.state().timeouts()[0] == 0, String.valueOf(CsgoCalls.state())));
        step(steps, 500L, client -> {
            heard.clear();
            arenaAction("timeout", "");
        });
        step(steps, 1_200L, client -> check("half-second-t-timeout-of-the-overtime-is-refused", heard("你的队伍没有暂停次数了") && CsgoCalls.state().timeouts()[0] == 0
                && CsgoCalls.state().next() == 2, "told " + heard));
        phase(steps, 5, "LIVE");
        stir(steps);

        // C-413: to the lobby and back with a kill line and a message on the screen
        waitMark(steps, "halves-r6-live", 120_000L);
        if (PROXY) {
            leftovers(steps, "switch", false);
            changeServerStep(steps, 0L, "lobby");
            step(steps, 1_000L, client -> {
                watch = null;
                // The message stays 2.98 s and is 0.2 s old here, a kill line stays 6 s
                check("half-after-a-change-of-server-no-hint-and-no-kill-line", goneFor >= 0L && goneFor < 2_750L && linesAfter == 0 && toastsAfter == 0,
                        "before " + linesBefore + " lines, " + toastsBefore + " messages; " + goneFor + " ms later in the lobby " + linesAfter + " and " + toastsAfter);
            });
            changeServerStep(steps, 500L, "arena");
            when(steps, "back-in-the-match", client -> matchActive(), 30_000L, client -> backAfter(60));
        }
        // And with the line cut
        steps.add(new Step(0L, client -> round = CsgoMatchHudState.roundNumber()));
        steps.add(new Step(0L, client -> log("a round to die in"), "next-live", client -> matchActive() && "LIVE".equals(CsgoMatchHudState.phase())
                && CsgoMatchHudState.roundNumber() > round && alive(CsgoMatchHudState.terrorists(), client.player.getUUID()), 90_000L, client -> arenaAction("refresh", "")));
        leftovers(steps, "cut", true);
        goOffline(steps, true, 5_000L);
        step(steps, 500L, client -> {
            watch = null;
            check("half-after-a-lost-line-no-hint-and-no-kill-line", goneFor >= 0L && goneFor < 2_000L && linesAfter == 0 && toastsAfter == 0,
                    "before " + linesBefore + " lines, " + toastsBefore + " messages; " + goneFor + " ms later, offline, " + linesAfter + " and " + toastsAfter);
        });
        mark(steps, "halves-unplugged");
        waitMark(steps, "halves-main-closed", 200_000L);
        left(steps, "bot-main-over");

        // C-580
        waitMark(steps, "halves-kick-room", 60_000L);
        step(steps, 0L, client -> heard.clear());
        join(steps, "join_ct", KICK_ROOM, false);
        mark(steps, "halves-bothalves-kick-ready");
        waitMark(steps, "halves-said-no", 90_000L);
        step(steps, 300L, client -> arenaAction("vote", "no"));
        until(steps, "bot-kicked", 40_000L, client -> heard("被队友投票请出比赛") && !matchActive(), client ->
                check("half-bot-is-voted-out", heard("被队友投票请出比赛") && !matchActive(), "match " + matchActive()));
        for (String side : new String[]{"join_ct", "join_t"}) {
            step(steps, 2_000L, client -> {
                heard.clear();
                arenaAction(side, KICK_ROOM);
            });
            step(steps, 3_000L, client -> check("half-voted-out-cannot-play-again-" + side.substring(5), heard("分钟后才能再加入") && !matchActive(),
                    "match " + matchActive() + ", told " + heard));
        }
        act(steps, 500L, "spectate", KICK_ROOM);
        until(steps, "bot-watches", 15_000L, client -> matchActive() && client.player.isSpectator(), client ->
                check("half-voted-out-may-watch", matchActive() && client.player.isSpectator(), "match " + matchActive() + ", spectator " + client.player.isSpectator()));
        mark(steps, "halves-bot-watches");
        waitMark(steps, "halves-kick-closed", 60_000L);
        left(steps, "bot-kick-over");

        // C-183: watches a stake match from the middle of it
        waitMark(steps, "halves-stake-runs", 120_000L);
        act(steps, 500L, "spectate", STAKE_ROOM);
        when(steps, "bot-watches-stake", client -> matchActive() && client.player.isSpectator(), 20_000L, client -> { });
        mark(steps, "halves-bot-watches-stake");
        waitMark(steps, "halves-shop-open", 60_000L);
        step(steps, 100L, client -> {
            CsgoBuyClientState.message("");
            arenaAction("buy_item", HE);
        });
        step(steps, 2_000L, client -> check("half-stake-watcher-cannot-buy", "FREEZE".equals(CsgoMatchHudState.phase()) && slot(client, HE) < 0
                        && (CsgoBuyClientState.message().contains("NOT_PARTICIPANT") || CsgoBuyClientState.message().contains("当前不能购买")),
                CsgoMatchHudState.phase() + ", told '" + CsgoBuyClientState.message() + "', HE in slot " + slot(client, HE)));
        console(steps, 100L, "maptest put " + ENEMY + " 0 STICK 1");
        until(steps, "bot-has-a-stick", 8_000L, client -> client.player.getInventory().getItem(0).is(Items.STICK), client -> {
            arenaSelect(client, 0);
            client.options.keyDrop.setDown(true);
            KeyMapping.click(net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.getBoundKeyOf(client.options.keyDrop));
        });
        step(steps, 300L, client -> {
            client.options.keyDrop.setDown(false);
            client.player.connection.send(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.DROP_ITEM, BlockPos.ZERO, Direction.DOWN));
        });
        step(steps, 2_000L, client -> {
            int lying = 0;
            for (var entity : client.level.entitiesForRendering()) if (entity instanceof ItemEntity item && item.getItem().is(Items.STICK)) lying++;
            client.player.connection.send(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ZERO, Direction.DOWN));
            check("half-stake-watcher-cannot-drop", client.player.isSpectator() && client.player.getInventory().getItem(0).is(Items.STICK) && lying == 0, "a stick was put into his hand by the console; still there "
                    + client.player.getInventory().getItem(0) + ", on the ground " + lying);
        });
        console(steps, 200L, "maptest put " + ENEMY + " 0 AIR 1");
        mark(steps, "halves-watcher-tried");
        waitMark(steps, "halves-stake-closed", 60_000L);
        left(steps, "bot-stake-over");
        mark(steps, "halves-bothalves-done");
        waitMark(steps, "halves-all-over", 90_000L);
        return steps;
    }

    /** Dies, so that there is a kill line, puts a message on the screen and begins to watch for the moment of leaving. */
    private static void leftovers(List<Step> steps, String name, boolean cut) {
        console(steps, 300L, "kill " + ENEMY);
        when(steps, name + "-kill-line", client -> lines() > 0 && client.player.isSpectator(), 15_000L, client ->
                CsgoToastOverlay.pushFromSnapshot("rgb:FFC247:FF8A3A:自检小提示 " + name));
        steps.add(new Step(200L, client -> {
            linesBefore = lines();
            toastsBefore = toasts();
            check("half-" + name + "-had-a-hint-and-a-kill-line", linesBefore > 0 && toastsBefore > 0, linesBefore + " lines, " + toastsBefore + " messages");
            linesAfter = toastsAfter = -1;
            goneFor = -1L;
            since = System.currentTimeMillis();
            LocalPlayer before = client.player;
            int[] ticks = {0};
            watch = minecraft -> {
                if (goneFor >= 0L) return;
                // A change of server has no tick to judge without a player: wait for the new one. A cut line: a few ticks offline.
                boolean there = cut ? minecraft.player == null && ++ticks[0] >= 6 : minecraft.player != null && minecraft.player != before;
                if (!there) return;
                goneFor = System.currentTimeMillis() - since;
                linesAfter = lines();
                toastsAfter = toasts();
            };
        }));
    }
}
