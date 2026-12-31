package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.event.common.GunFireEvent;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.client.bridge.BridgeBombClient;
import com.tacz.guns.client.bridge.C4ExplosionClient;
import com.tacz.guns.client.bridge.FireVisualStore;
import com.tacz.guns.client.bridge.SmokeVisualStore;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.client.event.Cs2ViewRecoil;
import com.tacz.guns.client.gui.overlay.GunHudOverlay;
import com.tacz.guns.client.input.AimKey;
import com.tacz.guns.client.input.ShootKey;
import com.tacz.guns.client.sound.GunSoundInstance;
import com.tacz.guns.compat.lrtactical.ClientMessageBombPlant;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoCalls;
import com.tacz.guns.csgo.client.CsgoKillFeed;
import com.tacz.guns.csgo.client.CsgoMatchEndScreen;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.csgo.client.MatchHud;
import com.tacz.guns.csgo.client.hud.HudStyle;
import com.tacz.guns.csgo.client.hud.Line;
import com.tacz.guns.csgo.client.hud.MatchHudLayout;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.sound.SoundManager;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * What was still missing about the match itself. Roles gapsmatch (operator), mategapsmatch1 and botgapsmatch. The server needs MapTest.
 * <ol>
 * <li>A match with a stake, host against bot, everybody runs at 150 %: the first gun, the speed with a rifle, the bar of the magazine,
 * the crosshair and the recoil, the burst of the FAMAS, the C4 below the map and in lava. The mate comes to watch in the middle of it.</li>
 * <li>Two against one: a shot from behind a wall, a decoy, the lamp of the planted C4 and smokes, the blast and two fires; then the host
 * is dead and looks over the shoulder of the mate.</li>
 * <li>With the rules as they are, so that the server pays: the page at the end against the payment and what everybody did.</li>
 * </ol>
 */
final class TaczDevGapsMatch {
    private static final String STAKE = "gapsstake";
    private static final String MAIN = "gapsmain";
    private static final String PAID = "gapspaid";
    private static final String HOST = "TaczSelfCheck";
    private static final String MATE = TaczDevSelfCheck.mate("mategapsmatch1");
    private static final String ENEMY = "TaczBot";
    private static final String FAMAS = "lradd:famas";
    private static final String AK = "cs2_wt:ak47";
    private static final String GLOCK = "cs2_wt:glock_18";
    private static final String C4 = "lrtactical:c4";
    private static final String HE = "lrtactical:m67";
    private static final String DECOY = "lrtactical:decoy_grenade";
    private static final String MOLOTOV = "lrtactical:molotov";
    private static final int C4_SLOT = 6;
    private static final int STAKED = 100;

    /** The corner behind the wall, where the bot shoots. */
    private static final double CELL = -12.5;
    /** The hole through the floor and the lava beside it, both in this row. */
    private static final int ROW = -13;
    private static final int HOLE = 12;
    /** Below the area of the map: it begins on the ground, eight blocks under the floor. */
    private static final int DEEP = 10;
    private static final int LAVA = 9;

    private static boolean listening;
    private static final Set<Object> seenLines = Collections.newSetFromMap(new IdentityHashMap<>());
    private static int kills;
    private static int deaths;
    private static int assists;
    private static int headshots;
    /** In all rooms of this part. */
    private static int died;

    // The first gun
    private static long matchAt;
    private static long gunAt;
    private static long liveAt;
    private static long heldAt;

    private record Sounded(String name, double x, double z, long at, boolean seen) {}
    private static final List<Sounded> sounds = new ArrayList<>();
    private static boolean hears;

    private static int fired;
    private static long firstFired;
    private static long lastFired;
    private static int rounds;
    private static int before;
    private static long nextShot;
    private static long mark;

    private static NativeImage picture;
    private static boolean asked;
    private static int wantedX;
    private static int wantedY;
    private static List<Object> crosshair;

    // The run
    private static int fromTick;
    private static int toTick;
    private static double fromX;
    private static double toX;

    // The carrier of the C4
    private static boolean walking;
    private static BlockPos lastBlock;
    private static Vec3 walked;
    private static double lowest;

    private static final List<BlockState> below = new ArrayList<>();

    // The lamp
    private static boolean lamp;
    private static float frameLight;
    private static final List<Integer> layers = new ArrayList<>();
    private static String trouble = "";
    private static int unlit;

    /** Every fire seen before the blast: x, z and when it would end by itself. */
    private static final Map<Object, double[]> fires = new IdentityHashMap<>();
    private static float health;
    private static boolean met;

    private TaczDevGapsMatch() {}

    // ── Small helpers ──

    private static void step(List<Step> steps, long delay, Consumer<Minecraft> what) { steps.add(new Step(delay, what)); }

    private static void pause(List<Step> steps, long millis) { step(steps, millis, client -> { }); }

    /** Goes on also when it does not come to be, so that one row does not take the others with it: {@code then} checks. */
    private static void until(List<Step> steps, String label, long most, Predicate<Minecraft> wanted, Consumer<Minecraft> then, Consumer<Minecraft> meanwhile) {
        long[] from = {0L};
        steps.add(new Step(0L, client -> {
            if (!met) log("gapsmatch " + label + " did not come within " + most + " ms");
            from[0] = 0L;
            then.accept(client);
        }, label, client -> {
            if (from[0] == 0L) from[0] = System.currentTimeMillis();
            met = wanted.test(client);
            return met || System.currentTimeMillis() - from[0] > most;
        }, most + 20_000L, meanwhile));
    }

    private static void until(List<Step> steps, String label, long most, Predicate<Minecraft> wanted, Consumer<Minecraft> then) {
        until(steps, label, most, wanted, then, null);
    }

    private static void told(List<Step> steps, String mark, long most) { waitMark(steps, "gapsmatch-" + mark, most); }

    private static void tellAll(List<Step> steps, String mark) { mark(steps, "gapsmatch-" + mark); }

    private static void phase(List<Step> steps, String room, int number, String phase) {
        steps.add(new Step(0L, client -> log("reached round " + number + " " + phase), room + "-r" + number + "-" + phase, client -> matchActive()
                && CsgoMatchHudState.roundNumber() == number && phase.equals(CsgoMatchHudState.phase()), 150_000L, client -> arenaAction("refresh", "")));
    }

    private static void tpNow(String who, double x, double z, int yaw, int pitch) {
        consoleNow(String.format(Locale.ROOT, "tp %s %.2f %d %.2f %d %d", who, baseX + x, baseY, baseZ + z, yaw, pitch));
    }

    private static Player player(Minecraft client, String name) {
        for (Player other : client.level.players()) if (other.getScoreboardName().equals(name)) return other;
        return null;
    }

    private static boolean near(Minecraft client, String who, double x, double z) {
        Player one = who.equals(client.player.getScoreboardName()) ? client.player : player(client, who);
        return one != null && Math.hypot(one.getX() - baseX - x, one.getZ() - baseZ - z) < 0.6;
    }

    /** Asks the console and waits until this client is there. */
    private static void go(List<Step> steps, String who, double x, double z, int yaw, int pitch) {
        step(steps, 250L, client -> tpNow(who, x, z, yaw, pitch));
        until(steps, "at-" + who + "-" + (int) x + "-" + (int) z, 12_000L, client -> near(client, who, x, z), client -> {
            client.player.setYRot(yaw);
            client.player.setXRot(pitch);
        });
    }

    private static int slot(Minecraft client, String id) {
        for (int i = 0; i < 9; i++) if (id.equals(gunIdAt(client, i)) || isThrowable(client.player.getInventory().getItem(i), id)) return i;
        return -1;
    }

    /** The gun in this slot, empty for anything else. */
    private static String gun(Minecraft client, int slot) {
        var stack = client.player.getInventory().getItem(slot);
        IGun gun = IGun.getIGunOrNull(stack);
        return gun == null ? "" : gun.getGunId(stack).toString();
    }

    private static boolean carries(Minecraft client) { return isThrowable(client.player.getInventory().getItem(C4_SLOT), C4); }

    private static void aimAt(Minecraft client, Vec3 place) {
        Vec3 way = place.subtract(client.player.getEyePosition());
        client.player.setYRot((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
        client.player.setXRot((float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance())));
    }

    /** Where the C4 lies, from the base of the map; null when this client is told of none. */
    private static Vec3 lies() {
        Vector3d out = new Vector3d();
        return BridgeBombClient.lying(out) ? new Vec3(out.x - baseX, out.y - baseY, out.z - baseZ) : null;
    }

    private static String place(Vec3 at) { return at == null ? "nowhere" : String.format(Locale.ROOT, "%.1f %.1f %.1f", at.x, at.y, at.z); }

    private static boolean cloud() { return !((List<?>) secret(C4ExplosionClient.class, null, "ACTIVE")).isEmpty(); }

    private static Class<?> type(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException error) {
            throw new IllegalStateException(error);
        }
    }

    /** Milliseconds until the planted C4 goes off, -1 without one. */
    private static long left() {
        try {
            for (Object bomb : ((Map<?, ?>) secret(BridgeBombClient.class, null, "ACTIVE")).values()) {
                if ((boolean) secret(bomb.getClass(), bomb, "dropped")) continue;
                Method millis = bomb.getClass().getDeclaredMethod("millisLeft");
                millis.setAccessible(true);
                return (long) millis.invoke(bomb);
            }
            return -1L;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    /** How bright the lamp of the planted C4 is now. */
    private static float light() {
        long left = left();
        if (left < 0L) return 0.0f;
        try {
            Method at = type("com.tacz.guns.client.bridge.C4Light").getDeclaredMethod("at", long.class);
            at.setAccessible(true);
            return (float) at.invoke(null, left);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    private static String text(Class<?> owner, Object from, String field) {
        Object line = secret(owner, from, field);
        if (line == null) return "";
        Object source = secret(Line.class, line, "source");
        return source instanceof net.minecraft.network.chat.Component component ? component.getString() : String.valueOf(source);
    }

    private static CsgoMatchEndScreen.Result result() { return (CsgoMatchEndScreen.Result) secret(CsgoMatchEndScreen.class, null, "last"); }

    private static String shotSound(String gun) {
        return TimelessAPI.getClientGunIndex(Identifier.parse(gun)).map(index -> index.getDefaultDisplay())
                .map(display -> String.valueOf(display.getSounds(SoundManager.SHOOT_3P_SOUND))).orElse("none");
    }

    private static void snapNow(Minecraft client) {
        if (picture != null) picture.close();
        picture = null;
        Screenshot.takeScreenshot(client.gameRenderer.mainRenderTarget(), image -> picture = image);
    }

    private static void snap(List<Step> steps, long delay) {
        step(steps, delay, TaczDevGapsMatch::snapNow);
        until(steps, "picture", 8_000L, client -> picture != null, client -> { });
    }

    private static void drop() {
        if (picture != null) picture.close();
        picture = null;
    }

    private static boolean close(int seen, int color, int by) {
        return Math.abs((seen >> 16 & 255) - (color >> 16 & 255)) <= by && Math.abs((seen >> 8 & 255) - (color >> 8 & 255)) <= by && Math.abs((seen & 255) - (color & 255)) <= by;
    }

    private static void listen(List<Step> steps) {
        step(steps, 0L, client -> {
            matchAt = gunAt = liveAt = heldAt = 0L;
            died = 0;
            if (listening) return;
            listening = true;
            ClientTickEvents.END_CLIENT_TICK.register(TaczDevGapsMatch::tick);
            GunFireEvent.CALLBACK.register(event -> {
                if (event.getShooter() != Minecraft.getInstance().player) return;
                if (fired++ == 0) firstFired = System.currentTimeMillis();
                lastFired = System.currentTimeMillis();
            });
            client.getSoundManager().addListener((sound, events, range) -> {
                if (!hears || !(sound instanceof GunSoundInstance gun) || gun.getRegistryName() == null) return;
                Minecraft minecraft = Minecraft.getInstance();
                sounds.add(new Sounded(gun.getRegistryName().toString(), sound.getX() - baseX, sound.getZ() - baseZ, System.currentTimeMillis(),
                        minecraft.level != null && player(minecraft, ENEMY) != null));
            });
            // Whatever is in the picture afterwards was drawn with this light.
            LevelRenderEvents.COLLECT_SUBMITS.register(context -> { if (lamp) frameLight = light(); });
        });
    }

    private static void tick(Minecraft client) {
        if (client.player == null || client.level == null) return;
        long now = System.currentTimeMillis();
        if (matchActive() && !client.player.isSpectator()) {
            if (matchAt == 0L) {
                matchAt = now;
                log("gapsmatch the match is there, phase " + CsgoMatchHudState.phase());
            }
            if (gunAt == 0L && !gun(client, 1).isEmpty()) {
                gunAt = now;
                log("gapsmatch the first gun: " + gun(client, 1) + ", phase " + CsgoMatchHudState.phase());
            }
            int hand = client.player.getInventory().getSelectedSlot();
            if (heldAt == 0L && hand < 2 && !gun(client, hand).isEmpty()) heldAt = now;
            if (liveAt == 0L && CsgoMatchHudState.roundNumber() == 1 && "LIVE".equals(CsgoMatchHudState.phase())) liveAt = now;
        }
        if (walking && client.player.onGround() && !client.player.blockPosition().equals(lastBlock)) {
            lastBlock = client.player.blockPosition();
            walked = client.player.position().subtract(baseX, baseY, baseZ);
        }
        String self = client.player.getScoreboardName();
        for (Object entry : (List<?>) secret(CsgoKillFeed.class, null, "LINES")) {
            if (!seenLines.add(entry)) continue;
            String killer = text(entry.getClass(), entry, "killer");
            boolean own = text(entry.getClass(), entry, "victim").equals(self);
            if (killer.equals(self) && !own) {
                kills++;
                if (((int) secret(entry.getClass(), entry, "flags") & 1) != 0) headshots++;
            }
            if (own) {
                deaths++;
                died++;
            }
            if (text(entry.getClass(), entry, "assister").equals("+ " + self)) assists++;
        }
    }

    /** What is counted for the page at the end begins anew. */
    private static void fresh(List<Step> steps) { step(steps, 0L, client -> kills = deaths = assists = headshots = 0); }

    private static void firstGun(List<Step> steps, String prefix) {
        until(steps, "first-gun", 15_000L, client -> gunAt != 0L, client -> {
            int part = (int) secret(TaczDevSelfCheck.class, null, "part");
            check(prefix + "first-gun-comes-within-8-s", matchAt != 0L && gunAt != 0L && gunAt - matchAt <= 8_000L && (liveAt == 0L || gunAt < liveAt),
                    (gunAt == 0L ? "no gun at all" : gun(client, 1) + " " + (gunAt - matchAt) + " ms after the match appeared, " + (liveAt == 0L ? "before" : (gunAt - liveAt) + " ms from")
                            + " the first shot being allowed") + (heldAt == 0L ? ", not in the hand yet" : ", in the hand after " + (heldAt - matchAt) + " ms")
                            + ", part " + (part + 1) + " of this start" + (part == 0 ? ": the first match after the start of the server" : ", not the first match"));
        });
    }

    private static void noDeathScreen(List<Step> steps, String prefix, int least) {
        step(steps, 0L, client -> check(prefix + "never-on-the-death-screen", deathPages == 0 && died >= least, "died " + died + " times, the death screen was open " + deathPages + " times"));
    }

    private static void create(List<Step> steps, String room, int stake) {
        act(steps, 1_500L, "create_room", room + "|" + room + "|DEFUSAL|2|10|2|" + stake + "|false|false|true|selftest");
        act(steps, 1_500L, "team_ct", "");
    }

    private static void join(List<Step> steps, String side, String room, boolean stake) {
        fresh(steps);
        act(steps, 1_000L, side, room);
        if (stake) act(steps, 4_000L, "stake_confirm", "");
        act(steps, stake ? 1_000L : 4_000L, "ready", "");
    }

    private static void left(List<Step> steps, String label) {
        steps.add(new Step(300L, client -> log(label), label, client -> !matchActive(), 60_000L, client -> arenaAction("refresh", "")));
    }

    /** Aims at the head and shoots until the kill is in the own kill lines; the console helps when that does not come. */
    private static void shootDead(List<Step> steps, String label, String name, int gun, long most) {
        step(steps, 200L, client -> {
            arenaSelect(client, gun);
            before = kills;
            nextShot = System.currentTimeMillis() + 1_600L;
        });
        until(steps, label, most, client -> {
            if (kills > before) return true;
            Player other = player(client, name);
            if (other == null || other.isSpectator() || System.currentTimeMillis() < nextShot) return false;
            nextShot = System.currentTimeMillis() + 700L;
            aimAt(client, other.position().add(0.0, 1.62, 0.0));
            var operator = IClientPlayerGunOperator.fromLocalPlayer(client.player);
            if (heldRounds(client) == 0) operator.reload();
            else operator.shoot();
            return false;
        }, client -> {
            log(label + ": " + (kills - before) + " kills");
            if (kills == before) consoleNow("kill " + name);
        });
    }

    /** The page at the end against the kill lines of this match, and what else {@code more} finds wrong. */
    private static void page(List<Step> steps, String name, String title, int winner, int viewer, int terrorists, int counterTerrorists, Function<CsgoMatchEndScreen.Result, String> more) {
        until(steps, name, 60_000L, client -> result() != null, client -> { }, client -> arenaAction("refresh", ""));
        until(steps, name + "-open", 6_000L, client -> TaczClientAccess.screen(client) instanceof CsgoMatchEndScreen, client -> { });
        step(steps, 900L, client -> {
            var page = result();
            if (page == null) {
                check(name, false, "no result came; match " + matchActive() + ", score T " + CsgoMatchHudState.tScore() + " CT " + CsgoMatchHudState.ctScore());
                return;
            }
            String shown = TaczClientAccess.screen(client) instanceof CsgoMatchEndScreen screen ? text(CsgoMatchEndScreen.class, screen, "title") : "(the page is not open)";
            StringBuilder wrong = new StringBuilder();
            if (!shown.endsWith(title)) wrong.append("title, ");
            if (page.winner() != winner || page.viewer() != viewer) wrong.append("winner or side, ");
            if (page.terrorists() != terrorists || page.counterTerrorists() != counterTerrorists) wrong.append("score, ");
            var own = page.own();
            if (own != null && (own.kills() != kills || own.deaths() != deaths || own.assists() != assists || own.headshots() != headshots)) wrong.append("own record, ");
            wrong.append(more.apply(page));
            StringBuilder row = new StringBuilder();
            for (var honor : page.honors()) row.append(honor.player().name()).append(" title ").append(honor.title()).append(" value ").append(honor.value()).append("; ");
            check(name, wrong.isEmpty(), "'" + shown + "', T " + page.terrorists() + " CT " + page.counterTerrorists() + ", " + own + ", row: " + row + "counted from the kill lines: kills "
                    + kills + ", deaths " + deaths + ", assists " + assists + ", headshots " + headshots + (wrong.isEmpty() ? "" : "; WRONG: " + wrong));
            shot(client, name.substring("gapsmatch-".length()).replace('-', '_'));
        });
    }

    /** The killer tells the others how many kills he has counted in this match. */
    private static void tellKills(List<Step> steps, String room) { step(steps, 1_000L, client -> tell("gapsmatch-" + room + "-kills", String.valueOf(kills))); }

    private static int killsOf(String room) {
        String told = TaczDevSelfCheck.told("gapsmatch-" + room + "-kills");
        return told.isEmpty() ? -1 : Integer.parseInt(told);
    }

    private static String honor(CsgoMatchEndScreen.Result page, String who, int title, int value) {
        boolean there = page.honors().stream().anyMatch(honor -> honor.player().name().equals(who) && honor.title() == title && Math.abs(honor.value() - value) <= (title == 1 ? 1 : 0));
        return there ? "" : who + " without title " + title + " and value " + value + ", ";
    }

    /** What the server says it has paid to this player, -1 when it said nothing. */
    private static long paid() {
        for (String line : heard) {
            Matcher found = Pattern.compile("官方奖励 *(?:§.)*(\\d+)").matcher(line);
            if (found.find()) return Long.parseLong(found.group(1));
        }
        return -1L;
    }

    // ── What the host measures with the FAMAS ──

    /** Fifteen blocks along the edge of the map. */
    private static void run(List<Step> steps) {
        go(steps, HOST, -12.5, 13.5, -90, 0);
        step(steps, 300L, client -> arenaSelect(client, 0));
        step(steps, 1_600L, client -> fromTick = toTick = 0);
        until(steps, "ran", 12_000L, client -> {
            client.player.setYRot(-90.0f);
            client.player.setXRot(0.0f);
            double x = client.player.getX() - baseX;
            if (fromTick == 0 && x > -8.5) {
                fromTick = client.player.tickCount;
                fromX = x;
            }
            if (toTick == 0 && x > 6.5) {
                toTick = client.player.tickCount;
                toX = x;
            }
            client.options.keyUp.setDown(toTick == 0);
            return toTick != 0;
        }, client -> {
            client.options.keyUp.setDown(false);
            double speed = toTick > fromTick ? (toX - fromX) / ((toTick - fromTick) / 20.0) : 0.0;
            // 220 units a second, 0.0254 blocks each, and half of it more
            check("gapsmatch-run-speed-150-percent-with-a-rifle", Math.abs(speed - 8.38) < 0.6 && FAMAS.equals(gunIdAt(client, client.player.getInventory().getSelectedSlot())),
                    String.format(Locale.ROOT, "%.2f blocks per second with %s, wanted 8.38; at 100%% it is 5.59, a knife at 150%% has 9.53", speed,
                            gunIdAt(client, client.player.getInventory().getSelectedSlot())));
        });
    }

    /** Which share of the bar under the ammo is filled. */
    private static double bar() {
        MatchHudLayout at = MatchHud.layout();
        int space = at.scale.px(12, 4);
        int width = Math.min(at.scale.px(78, 30), at.divider - space - at.ammo.x());
        int thick = at.scale.px(4, 2);
        int y = at.health.bottom() - thick + thick / 2;
        int filled = 0;
        for (int x = at.divider - space - width; x < at.divider - space; x++) {
            if (x < 0 || y < 0 || x >= picture.getWidth() || y >= picture.getHeight()) continue;
            int seen = picture.getPixel(x, y);
            if (close(seen, HudStyle.SIDE[1], 30) || close(seen, HudStyle.WARN, 30)) filled++;
        }
        return width <= 0 ? -1.0 : filled / (double) width;
    }

    private static void magazine(List<Step> steps, String name, boolean full) {
        int[] ammo = {0};
        step(steps, 0L, client -> ammo[0] = -1);
        step(steps, 700L, client -> {
            ammo[0] = GunHudOverlay.ammo();
            snapNow(client);
        });
        until(steps, name, 8_000L, client -> picture != null, client -> {
            if (picture == null) {
                check(name, false, "no picture");
                return;
            }
            double share = bar();
            check(name, (full ? ammo[0] >= 25 : ammo[0] >= 3 && ammo[0] <= 20) && Math.abs(share - Math.min(1.0, ammo[0] / 25.0)) <= 0.07,
                    String.format(Locale.ROOT, "%d of 25 rounds, that is %.2f; %.2f of the bar is filled", ammo[0], ammo[0] / 25.0, share));
            shot(client, full ? "magazine_full" : "magazine_used");
            drop();
        });
    }

    private static List<Object> look() {
        return List.of(RenderConfig.CS2_CROSSHAIR_LENGTH.get(), RenderConfig.CS2_CROSSHAIR_THICKNESS.get(), RenderConfig.CS2_CROSSHAIR_GAP.get(), RenderConfig.CS2_CROSSHAIR_OUTLINE.get(),
                RenderConfig.CS2_CROSSHAIR_COLOR.get(), RenderConfig.CS2_CROSSHAIR_ALPHA.get(), RenderConfig.CS2_CROSSHAIR_DOT.get(), RenderConfig.CS2_CROSSHAIR_TOP.get(),
                RenderConfig.CS2_CROSSHAIR_OPENS.get(), RenderConfig.CS2_CROSSHAIR_FOLLOWS_RECOIL.get());
    }

    private static void look(List<Object> now) {
        RenderConfig.CS2_CROSSHAIR_LENGTH.set((Double) now.get(0));
        RenderConfig.CS2_CROSSHAIR_THICKNESS.set((Double) now.get(1));
        RenderConfig.CS2_CROSSHAIR_GAP.set((Double) now.get(2));
        RenderConfig.CS2_CROSSHAIR_OUTLINE.set((Double) now.get(3));
        RenderConfig.CS2_CROSSHAIR_COLOR.set((String) now.get(4));
        RenderConfig.CS2_CROSSHAIR_ALPHA.set((Integer) now.get(5));
        RenderConfig.CS2_CROSSHAIR_DOT.set((Boolean) now.get(6));
        RenderConfig.CS2_CROSSHAIR_TOP.set((Boolean) now.get(7));
        RenderConfig.CS2_CROSSHAIR_OPENS.set((Boolean) now.get(8));
        RenderConfig.CS2_CROSSHAIR_FOLLOWS_RECOIL.set((Boolean) now.get(9));
    }

    /** Where the next bullet goes, in pixels from the middle of the window. */
    private static int off(String method, int height) {
        try {
            Method declared = Cs2ViewRecoil.class.getDeclaredMethod(method, int.class);
            declared.setAccessible(true);
            return (int) declared.invoke(null, height);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    /** Half a dozen shots at once with a crosshair that is only a point of one colour, and where that point is in the picture. */
    private static void spray(List<Step> steps, boolean follows) {
        String name = follows ? "gapsmatch-crosshair-goes-with-the-recoil-when-set" : "gapsmatch-crosshair-stays-in-the-middle-when-not-set";
        step(steps, 100L, client -> look(List.of(0.0, 3.0, 0.0, 0.0, "FF00FF", 100, true, false, false, follows)));
        step(steps, 1_300L, client -> {
            drop();
            asked = false;
            fired = 0;
            ShootKey.SHOOT_KEY.setDown(true);
        });
        until(steps, name, 6_000L, client -> {
            if (fired >= 6 && !asked) {
                asked = true;
                int height = client.getWindow().getHeight();
                wantedX = off("crosshairX", height);
                wantedY = off("crosshairY", height);
                snapNow(client);
                ShootKey.SHOOT_KEY.setDown(false);
            }
            return picture != null;
        }, client -> {
            ShootKey.SHOOT_KEY.setDown(false);
            if (picture == null) {
                check(name, false, "no picture, " + fired + " shots");
                return;
            }
            int middleX = picture.getWidth() / 2;
            int middleY = picture.getHeight() / 2;
            int reach = picture.getHeight() / 4;
            double sumX = 0.0;
            double sumY = 0.0;
            int found = 0;
            for (int x = Math.max(0, middleX - reach); x < Math.min(picture.getWidth(), middleX + reach); x++) {
                for (int y = middleY - reach; y < middleY + reach; y++) {
                    int seen = picture.getPixel(x, y);
                    if ((seen >> 16 & 255) < 200 || (seen >> 8 & 255) > 90 || (seen & 255) < 200) continue;
                    sumX += x + 0.5 - middleX;
                    sumY += y + 0.5 - middleY;
                    found++;
                }
            }
            double atX = found == 0 ? 999.0 : sumX / found;
            double atY = found == 0 ? 999.0 : sumY / found;
            boolean climbed = wantedY <= -5;
            boolean right = follows ? Math.abs(atX - wantedX) <= 3.0 && Math.abs(atY - wantedY) <= 3.0 : Math.abs(atX) <= 2.0 && Math.abs(atY) <= 2.0;
            check(name, found > 0 && climbed && right, String.format(Locale.ROOT, "after %d shots the point of the crosshair is at %.1f %.1f from the middle (%d pixels), the next bullet goes to %d %d",
                    fired, atX, atY, found, wantedX, wantedY));
            shot(client, follows ? "crosshair_follows" : "crosshair_stays");
            drop();
        });
    }

    private static void burst(List<Step> steps) {
        step(steps, 900L, client -> {
            FireMode mode = IGun.getMainHandFireMode(client.player);
            log("fire mode " + mode + (mode == FireMode.BURST ? "" : ", switched " + AimKey.onAimControllerPress(true)));
        });
        until(steps, "burst-mode", 5_000L, client -> IGun.getMainHandFireMode(client.player) == FireMode.BURST, client -> { });
        step(steps, 900L, client -> {
            fired = 0;
            rounds = heldRounds(client);
            ShootKey.SHOOT_KEY.setDown(true);
        });
        until(steps, "burst-begins", 2_000L, client -> fired >= 1, client -> ShootKey.SHOOT_KEY.setDown(false));
        step(steps, 1_800L, client -> {
            FireMode mode = IGun.getMainHandFireMode(client.player);
            check("gapsmatch-famas-fires-three-with-one-pull", mode == FireMode.BURST && fired == 3 && rounds - heldRounds(client) == 3 && FAMAS.equals(gunIdAt(client, 0)),
                    fired + " shots in " + (lastFired - firstFired) + " ms after one short pull, rounds " + rounds + " -> " + heldRounds(client) + ", mode " + mode);
            AimKey.onAimControllerPress(true);
        });
        until(steps, "auto-mode", 5_000L, client -> IGun.getMainHandFireMode(client.player) == FireMode.AUTO, client ->
                check("gapsmatch-famas-goes-back-to-automatic", IGun.getMainHandFireMode(client.player) == FireMode.AUTO, "mode " + IGun.getMainHandFireMode(client.player)));
    }

    // ── The lamp of the C4 ──

    private static <T> T fake(Class<T> type, BiFunction<Method, Object[], Object> answer) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, method, args) -> {
            Object said = answer.apply(method, args);
            return type == SubmitNodeCollector.class && method.getName().equals("order") ? self : said;
        }));
    }

    /** In which layer the light is handed to the game now: below {@code DRAWN} the smoke comes over it. */
    private static List<Integer> layersNow() {
        List<Integer> found = new ArrayList<>();
        Object kind = secret(BridgeBombClient.class, null, "LAMP");
        int[] layer = {0};
        SubmitNodeCollector collector = fake(SubmitNodeCollector.class, (method, args) -> {
            if (method.getName().equals("order")) layer[0] = (int) args[0];
            else if (method.getName().equals("submitCustomGeometry") && args[1] == kind) found.add(layer[0]);
            return null;
        });
        PoseStack pose = new PoseStack();
        BridgeBombClient.collectSubmits(fake(LevelRenderContext.class, (method, args) -> method.getName().equals("poseStack") ? pose
                : method.getName().equals("submitNodeCollector") ? collector : null));
        return found;
    }

    /** Red pixels around the C4, which is just below the middle of the picture. */
    private static int red() {
        int height = picture.getHeight();
        int middleX = picture.getWidth() / 2;
        int found = 0;
        for (int x = middleX - height / 10; x < middleX + height / 10; x++) {
            for (int y = height / 2 - height / 50; y < height / 2 + height / 8; y++) {
                int seen = picture.getPixel(x, y);
                int r = seen >> 16 & 255;
                if (r > 110 && r - (seen >> 8 & 255) > 45 && r - (seen & 255) > 45) found++;
            }
        }
        return found;
    }

    private static void atTheLamp(Minecraft client) {
        Vec3 at = lies();
        if (at == null) return;
        aimAt(client, at.add(baseX, baseY + 0.2, baseZ));
        client.player.setXRot(client.player.getXRot() - 2.5f);
    }

    /** The picture without the light, to know what else is red there. */
    private static void withoutLight(List<Step> steps) {
        step(steps, 300L, client -> {
            atTheLamp(client);
            lamp = true;
            asked = false;
            unlit = -1;
            drop();
        });
        pause(steps, 400L);
        until(steps, "c4-dark", 5_000L, client -> {
            if (!asked && frameLight == 0.0f && left() > 0L) {
                asked = true;
                snapNow(client);
            }
            return picture != null;
        }, client -> {
            if (picture != null) unlit = red();
            drop();
        });
    }

    private static void lamp(List<Step> steps, String name, String shot, int smokes, boolean seen) {
        step(steps, 0L, client -> {
            atTheLamp(client);
            layers.clear();
            trouble = "";
            asked = false;
            drop();
        });
        pause(steps, 300L);
        until(steps, name, 8_000L, client -> {
            if (light() > 0.1f) {
                try {
                    layers.addAll(layersNow());
                } catch (RuntimeException error) {
                    trouble = ", " + error;
                }
            }
            if (!asked && frameLight > 0.5f) {
                asked = true;
                shot(client, shot);
                snapNow(client);
            }
            return picture != null && !layers.isEmpty();
        }, client -> {
            int red = picture == null ? -1 : red();
            int drawn = (int) secret(SmokeVisualStore.class, null, "DRAWN");
            boolean layered = !layers.isEmpty() && layers.stream().allMatch(layer -> seen ? layer > drawn : layer < drawn);
            boolean looks = red >= 0 && unlit >= 0 && (seen ? red >= unlit + 12 : red <= Math.max(3, unlit));
            check(name, layered && looks && SmokeVisualStore.known() == smokes, "light handed over in the layers " + layers.stream().distinct().toList() + ", the smoke in " + drawn + "; "
                    + red + " red pixels while it is lit, " + unlit + " without light and smoke; " + SmokeVisualStore.known() + " smokes, " + left() + " ms left" + trouble);
            drop();
        });
    }

    /** @param z the middle of the smoke in the row of the C4 */
    private static void smoke(List<Step> steps, int x, int z, int then) {
        step(steps, 100L, client -> consoleNow("maptest smoke " + (baseX + x) + " " + baseY + " " + (baseZ + z) + " 1600"));
        until(steps, "smokes-" + then, 7_000L, client -> SmokeVisualStore.known() == then, client -> { });
    }

    private static void noSmoke(List<Step> steps) {
        console(steps, 100L, "maptest smokes end");
        until(steps, "no-smoke", 7_000L, client -> SmokeVisualStore.known() == 0, client -> { });
    }

    private static void scenes(List<Step> steps) {
        withoutLight(steps);
        lamp(steps, "gapsmatch-lamp-is-seen-without-smoke", "lamp_1_no_smoke", 0, true);
        smoke(steps, 13, 7, 1);
        pause(steps, 2_000L);
        lamp(steps, "gapsmatch-lamp-is-seen-before-a-smoke", "lamp_2_smoke_behind", 1, true);
        smoke(steps, 13, -6, 2);
        pause(steps, 2_000L);
        lamp(steps, "gapsmatch-lamp-is-hidden-by-the-near-of-two-smokes", "lamp_3_smoke_before_and_behind", 2, false);
        noSmoke(steps);
        smoke(steps, 13, -6, 1);
        pause(steps, 2_000L);
        lamp(steps, "gapsmatch-lamp-is-hidden-by-a-smoke", "lamp_4_smoke_before", 1, false);
        noSmoke(steps);
        step(steps, 0L, client -> lamp = false);
    }

    // ── The blast and the fires ──

    private static double seconds() { return System.nanoTime() * 1.0e-9; }

    private static void rememberFires() {
        for (Object shown : (List<?>) secret(FireVisualStore.class, null, "FIRES")) {
            Object fire = secret(shown.getClass(), shown, "fire");
            double[] born = (double[]) secret(fire.getClass(), fire, "born");
            for (int i = 0; i < born.length; i++) {
                if (Double.isNaN(born[i])) continue;
                double x = ((float[]) secret(fire.getClass(), fire, "x"))[i] - baseX;
                double z = ((float[]) secret(fire.getClass(), fire, "z"))[i] - baseZ;
                double ends = (double) secret(fire.getClass(), fire, "endsAt");
                fires.computeIfAbsent(fire, key -> new double[]{x, z, ends});
                fires.get(fire)[2] = Math.max(fires.get(fire)[2], ends);
                break;
            }
        }
    }

    private static void blast(List<Step> steps) {
        step(steps, 0L, client -> fires.clear());
        // It belongs to nobody of the match, so the blast has to leave it alone.
        until(steps, "nearly", 60_000L, client -> left() < 3_000L, client -> consoleNow("maptest fire " + baseX + " " + baseY + " " + (baseZ + 8)));
        until(steps, "blast", 20_000L, client -> {
            if (cloud()) return true;
            rememberFires();
            return false;
        }, client -> mark = System.currentTimeMillis());
        step(steps, 1_000L, client -> {
            double now = seconds();
            boolean blown = false;
            boolean burns = false;
            StringBuilder all = new StringBuilder();
            for (var entry : fires.entrySet()) {
                double[] seen = entry.getValue();
                double ends = (double) secret(entry.getKey().getClass(), entry.getKey(), "endsAt");
                boolean control = Math.abs(seen[0] - 0.5) < 3.5 && Math.abs(seen[1] - 8.5) < 3.5;
                all.append(String.format(Locale.ROOT, "%s at %.1f %.1f would have burnt %.1f s more, %s; ", control ? "fire of nobody" : "molotov of the bot", seen[0], seen[1], seen[2] - now,
                        now >= ends ? "is out" : "burns"));
                if (control) burns |= now < ends;
                else blown |= now >= ends && seen[2] - now > 0.2;
            }
            check("gapsmatch-c4-blows-out-a-fire-of-the-match", blown && burns, (System.currentTimeMillis() - mark) + " ms after the blast: " + (all.isEmpty() ? "no fire was seen before it" : all));
            shot(client, "blast_and_fires");
        });
    }

    // ── The host ──

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        long[] began = {0L};
        step(steps, 0L, client -> began[0] = System.currentTimeMillis());
        for (String room : new String[]{STAKE, MAIN, PAID}) command(steps, 150L, "csgo admin close " + room);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        listen(steps);
        console(steps, 0L, "maptest smokes end");
        command(steps, 200L, "time set noon");
        blocks(steps);
        for (String who : new String[]{"mate", "bot"}) told(steps, who + "-online", 400_000L);
        stakeMatch(steps);
        mainMatch(steps);
        paidMatch(steps);
        noDeathScreen(steps, "gapsmatch-", 2);
        for (String who : new String[]{"mate", "bot"}) told(steps, who + "-done", 90_000L);
        tellAll(steps, "all-over");
        step(steps, 0L, client -> log("gapsmatch took " + (System.currentTimeMillis() - began[0]) / 1_000L + " s"));
        return steps;
    }

    private static String at(int x, int y, int z) { return (baseX + x) + " " + (baseY + y) + " " + (baseZ + z); }

    private static BlockState block(Minecraft client, int x, int y, int z) { return client.level.getBlockState(new BlockPos(baseX + x, baseY + y, baseZ + z)); }

    private static void set(List<Step> steps, int x, int y, int z, String block) {
        step(steps, 120L, client -> client.player.connection.sendCommand("setblock " + at(x, y, z) + " " + block));
    }

    /** The wall around the corner, a hole that goes out of the map below, and one block of lava. */
    private static void blocks(List<Step> steps) {
        step(steps, 300L, client -> {
            below.clear();
            for (int y = 2; y <= DEEP; y++) below.add(block(client, HOLE, -y, ROW));
            client.player.connection.sendCommand("fill " + at(-16, 0, -9) + " " + at(-9, 4, -9) + " minecraft:stone");
            client.player.connection.sendCommand("fill " + at(-9, 0, -16) + " " + at(-9, 4, -9) + " minecraft:stone");
        });
        for (int y = 1; y <= DEEP; y++) set(steps, HOLE, -y, ROW, "minecraft:air");
        set(steps, LAVA, -1, ROW, "minecraft:lava");
        until(steps, "blocks", 10_000L, client -> walls(client) && hole(client) && lava(client), client ->
                check("gapsmatch-wall-hole-and-lava-are-there", walls(client) && hole(client) && lava(client), "wall " + walls(client) + ", hole " + hole(client) + ", lava " + lava(client)
                        + "; before there was " + below));
    }

    private static boolean walls(Minecraft client) {
        for (int i = -16; i <= -9; i++) if (!block(client, i, 1, -9).is(Blocks.STONE) || !block(client, -9, 1, i).is(Blocks.STONE)) return false;
        return true;
    }

    private static boolean hole(Minecraft client) {
        for (int y = 1; y <= DEEP; y++) if (!block(client, HOLE, -y, ROW).isAir()) return false;
        return true;
    }

    private static boolean lava(Minecraft client) { return block(client, LAVA, -1, ROW).is(Blocks.LAVA); }

    private static void floorBack(List<Step> steps) {
        for (int y = DEEP; y >= 2; y--) {
            int number = y - 2;
            int depth = -y;
            step(steps, 120L, client -> client.player.connection.sendCommand("setblock " + at(HOLE, depth, ROW) + " " + BlockStateParser.serialize(below.get(number))));
        }
        set(steps, HOLE, -1, ROW, "minecraft:stone");
        set(steps, LAVA, -1, ROW, "minecraft:stone");
    }

    private static void close(List<Step> steps, String room, String name) {
        for (String who : new String[]{"mate", "bot"}) told(steps, name + "-page-" + who, 120_000L);
        command(steps, 300L, "csgo admin close " + room);
        left(steps, name + "-left");
        tellAll(steps, name + "-closed");
    }

    private static void stakeMatch(List<Step> steps) {
        create(steps, STAKE, STAKED);
        TaczDevRooms.rules(steps, "gapsmatch-rules-stake", new Object[][]{{"warmup", 0}, {"freeze-time", 10}, {"round-time", 600}, {"buy-time", 300}, {"half-time", 0}, {"half-time-break", 0},
                {"round-end-time", 3}, {"start-money", 16000}, {"run-speed", 150}});
        tellAll(steps, "a-room");
        told(steps, "a-bot-ready", 90_000L);
        fresh(steps);
        act(steps, 500L, "stake_confirm", "");
        act(steps, 700L, "ready", "");
        steps.add(waitPhase(1, "FREEZE", 90_000L));
        firstGun(steps, "gapsmatch-");
        buyStep(steps, FAMAS);
        phase(steps, "a", 1, "LIVE");
        tellAll(steps, "a-live");
        until(steps, "famas", 5_000L, client -> FAMAS.equals(gunIdAt(client, 0)), client -> log("slot 1 has " + gunIdAt(client, 0) + ", " + CsgoBuyClientState.message()));
        run(steps);
        go(steps, HOST, 0.5, 13.5, 0, -5);
        magazine(steps, "gapsmatch-magazine-bar-is-full", true);
        step(steps, 0L, client -> crosshair = look());
        spray(steps, true);
        spray(steps, false);
        step(steps, 0L, client -> look(crosshair));
        magazine(steps, "gapsmatch-magazine-bar-shows-what-is-left", false);
        burst(steps);
        told(steps, "a-bot-there", 90_000L);
        told(steps, "a-mate-watches", 40_000L);
        go(steps, HOST, 0.5, 4.5, 180, 0);
        shootDead(steps, "a-kill-1", ENEMY, 0, 20_000L);

        phase(steps, "a", 2, "FREEZE");
        step(steps, 1_000L, client -> { if (!FAMAS.equals(gunIdAt(client, 0))) arenaAction("buy_item", FAMAS); });
        buyStep(steps, HE);
        until(steps, "host-has-he", 5_000L, client -> slot(client, HE) >= 0, client ->
                check("gapsmatch-a-player-can-buy-while-the-watcher-tries", slot(client, HE) >= 0, "HE in slot " + slot(client, HE) + ", told '" + CsgoBuyClientState.message() + "'"));
        tellAll(steps, "a-shop-open");
        phase(steps, "a", 2, "LIVE");
        told(steps, "a-watcher-tried", 60_000L);
        go(steps, HOST, 0.5, -1.5, 180, 0);
        shootDead(steps, "a-kill-2", ENEMY, 0, 20_000L);
        tellKills(steps, "a");
        page(steps, "gapsmatch-page-of-a-won-stake", "胜利", 1, 1, 0, 2, page -> honor(page, HOST, 0, kills)
                + (page.own() == null ? "no own record, " : (page.own().stake() == STAKED ? "" : "stake, ") + (page.own().reward() == 0L ? "" : "reward, ")
                // Two enemies with 100 health in two rounds, and nobody else shot at them
                + (Math.abs(page.own().damage() - 100) <= 1 && kills == 2 ? "" : "damage, ")) + (heard("押注已自动结算到账") ? "" : "nothing was said of the payment, "));
        close(steps, STAKE, "a");
        floorBack(steps);
    }

    private static void mainMatch(List<Step> steps) {
        create(steps, MAIN, 0);
        TaczDevRooms.rules(steps, "gapsmatch-rules-main", new Object[][]{{"warmup", 0}, {"freeze-time", 8}, {"round-time", 600}, {"buy-time", 300}, {"half-time", 0}, {"half-time-break", 0},
                {"round-end-time", 3}, {"start-money", 16000}, {"bomb-time", 45}, {"killer-view", 0}, {"team-damage-kick", 0}});
        tellAll(steps, "b-room");
        for (String who : new String[]{"mate", "bot"}) told(steps, "b-" + who + "-ready", 90_000L);
        fresh(steps);
        steps.add(waitPhase(1, "LIVE", 90_000L));

        go(steps, HOST, 0.5, 12.5, 180, 0);
        behindTheWall(steps, "gapsmatch-", "host");
        go(steps, HOST, 13.5, -12.5, 0, 10);
        step(steps, 100L, client -> arenaSelect(client, 1));
        tellAll(steps, "b-host-in-the-row");
        until(steps, "c4-planted", 60_000L, client -> left() > 0L && lies() != null, client -> { });
        told(steps, "b-bot-away", 60_000L);
        scenes(steps);
        blast(steps);

        phase(steps, "b", 2, "LIVE");
        go(steps, HOST, 4.5, 3.5, 180, 0);
        tellAll(steps, "b2-host-there");
        until(steps, "dead", 45_000L, client -> client.player.isSpectator() && client.getCameraEntity() != null && client.getCameraEntity().getScoreboardName().equals(MATE),
                client -> log("looks through " + (client.getCameraEntity() == null ? "nobody" : client.getCameraEntity().getScoreboardName())));
        until(steps, "dead-sees", 10_000L, client -> player(client, ENEMY) != null && near(client, MATE, 0.5, 12.5), client -> { });
        step(steps, 800L, client -> {
            check("gapsmatch-dead-sees-the-enemy-without-smoke", dead(client) && player(client, ENEMY) != null && SmokeVisualStore.known() == 0, eyes(client));
            shot(client, "dead_no_smoke");
        });
        smoke(steps, 0, 4, 1);
        until(steps, "dead-smoke", 8_000L, client -> player(client, ENEMY) == null, client -> { });
        step(steps, 800L, client -> {
            check("gapsmatch-dead-smoke-hides-the-enemy", dead(client) && player(client, ENEMY) == null && SmokeVisualStore.known() == 1, eyes(client));
            shot(client, "dead_smoke");
        });
        tryToBuy(steps, "gapsmatch-dead-cannot-buy", "NOT_ALIVE");
        tryToDrop(steps, "gapsmatch-dead-cannot-drop", HOST);
        noSmoke(steps);
        until(steps, "dead-sees-again", 8_000L, client -> player(client, ENEMY) != null, client ->
                check("gapsmatch-dead-sees-the-enemy-again", dead(client) && player(client, ENEMY) != null, eyes(client)));
        tellAll(steps, "b2-host-done");
        page(steps, "gapsmatch-page-of-a-lost-match", "失败", 0, 1, 2, 0, page -> honor(page, ENEMY, 0, killsOf("b")));
        close(steps, MAIN, "b");
        step(steps, 200L, client -> {
            client.player.connection.sendCommand("fill " + at(-16, 0, -9) + " " + at(-9, 4, -9) + " minecraft:air");
            client.player.connection.sendCommand("fill " + at(-9, 0, -16) + " " + at(-9, 4, -9) + " minecraft:air");
        });
        until(steps, "blocks-gone", 8_000L, client -> !hole(client) && !lava(client) && block(client, -9, 1, -12).isAir() && block(client, -12, 1, -9).isAir(), client ->
                check("gapsmatch-blocks-are-taken-away", !hole(client) && !lava(client) && block(client, -9, 1, -12).isAir() && block(client, -12, 1, -9).isAir(),
                        "hole " + hole(client) + ", lava " + lava(client) + ", wall " + block(client, -9, 1, -12)));
    }

    private static void paidMatch(List<Step> steps) {
        step(steps, 0L, client -> heard.clear());
        create(steps, PAID, 0);
        tellAll(steps, "c-room");
        for (String who : new String[]{"mate", "bot"}) told(steps, "c-" + who + "-ready", 90_000L);
        fresh(steps);
        hostStart(steps, "c-runs");
        until(steps, "c-warmup", 6_000L, client -> CsgoCalls.state().now() == CsgoCalls.Break.WARMUP, client -> arenaAction("warmup_end", ""));
        phase(steps, "c", 1, "FREEZE");
        phase(steps, "c", 1, "LIVE");
        go(steps, HOST, 0.5, -1.5, 180, 0);
        // The mate has to hurt him first, so that there is an assist and a second title.
        until(steps, "c-hurt", 40_000L, client -> !TaczDevSelfCheck.told("gapsmatch-c-loss").isEmpty(), client -> { });
        shootDead(steps, "c-kill", ENEMY, 1, 20_000L);
        tellKills(steps, "c");
        // The sides change after the first of two rounds.
        phase(steps, "c", 2, "LIVE");
        console(steps, 500L, "kill " + ENEMY);
        page(steps, "gapsmatch-page-of-a-paid-match", "胜利", 0, 0, 2, 0, page -> honor(page, HOST, 0, killsOf("c")) + honor(page, MATE, 1, Math.round(loss() / 2.0f))
                + pay(page, 140) + (page.own() != null && Math.abs(page.own().damage() - (100.0f - loss()) / 2.0f) <= 1.0f ? "" : "damage, "));
        close(steps, PAID, "c");
    }

    /** What the mate took from the bot, as the bot felt it. */
    private static float loss() {
        String told = TaczDevSelfCheck.told("gapsmatch-c-loss");
        return told.isEmpty() ? -1.0f : Float.parseFloat(told);
    }

    /** Two rounds of 200 each, 70 percent for the winners. */
    private static String pay(CsgoMatchEndScreen.Result page, long wanted) {
        long paid = paid();
        return page.own() != null && page.own().reward() == wanted && paid == wanted && page.own().stake() == 0L ? "" : "reward (wanted " + wanted + ", the server says it paid " + paid + "), ";
    }

    private static boolean dead(Minecraft client) {
        return client.player.isSpectator() && client.getCameraEntity() != null && client.getCameraEntity().getScoreboardName().equals(MATE) && "LIVE".equals(CsgoMatchHudState.phase());
    }

    private static String eyes(Minecraft client) {
        return "dead " + client.player.isSpectator() + ", looks through " + (client.getCameraEntity() == null ? "nobody" : client.getCameraEntity().getScoreboardName()) + ", the enemy is an entity here "
                + (player(client, ENEMY) != null) + ", smokes " + SmokeVisualStore.known() + ", phase " + CsgoMatchHudState.phase();
    }

    private static void tryToBuy(List<Step> steps, String name, String refusal) {
        int[] money = {0};
        step(steps, 100L, client -> {
            money[0] = CsgoBuyClientState.balance();
            CsgoBuyClientState.message("");
            arenaAction("buy_item", HE);
        });
        until(steps, name, 5_000L, client -> !CsgoBuyClientState.message().isEmpty(), client -> { });
        step(steps, 500L, client -> check(name, client.player.isSpectator() && matchActive() && slot(client, HE) < 0 && CsgoBuyClientState.message().contains(refusal) && CsgoBuyClientState.balance() == money[0],
                "told '" + CsgoBuyClientState.message() + "', HE in slot " + slot(client, HE) + ", money " + money[0] + " -> " + CsgoBuyClientState.balance() + ", spectator " + client.player.isSpectator()
                        + ", phase " + CsgoMatchHudState.phase()));
    }

    private static int sticks(Minecraft client) {
        int lying = 0;
        for (var entity : client.level.entitiesForRendering()) if (entity instanceof ItemEntity item && item.getItem().is(Items.STICK)) lying++;
        return lying;
    }

    /** Whoever does not play has nothing in his hands: the console gives him a stick, which he tries to throw away with the key and with the packet. */
    private static void tryToDrop(List<Step> steps, String name, String who) {
        console(steps, 100L, "maptest put " + who + " 0 STICK 1");
        boolean[] had = {false};
        until(steps, name, 8_000L, client -> client.player.getInventory().getItem(0).is(Items.STICK), client -> {
            had[0] = client.player.getInventory().getItem(0).is(Items.STICK);
            arenaSelect(client, 0);
            client.options.keyDrop.setDown(true);
            KeyMapping.click(KeyMappingHelper.getBoundKeyOf(client.options.keyDrop));
        });
        step(steps, 300L, client -> {
            client.options.keyDrop.setDown(false);
            client.player.connection.send(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.DROP_ITEM, BlockPos.ZERO, Direction.DOWN));
        });
        step(steps, 1_500L, client -> check(name, had[0] && client.player.isSpectator() && matchActive() && sticks(client) == 0, "a stick was in his hand " + had[0] + ", now there is "
                + client.player.getInventory().getItem(0) + ", on the ground " + sticks(client) + ", spectator " + client.player.isSpectator()));
        console(steps, 100L, "maptest put " + who + " 0 AIR 1");
    }

    /** The bot shoots in the corner behind the wall; who hears it does not see him. */
    private static void behindTheWall(List<Step> steps, String prefix, String who) {
        step(steps, 0L, client -> {
            sounds.clear();
            hears = true;
        });
        tellAll(steps, "b-" + who + "-listens");
        told(steps, "b-bot-has-shot", 60_000L);
        step(steps, 900L, client -> {
            String rifle = shotSound(AK);
            var shots = sounds.stream().filter(sound -> sound.name().equals(rifle)).toList();
            double off = shots.stream().mapToDouble(sound -> Math.hypot(sound.x() - CELL, sound.z() - CELL)).max().orElse(99.0);
            check(prefix + "shot-behind-a-wall-is-heard-where-it-is", walls(client) && shots.size() >= 2 && off < 1.5, String.format(Locale.ROOT,
                    "%d shots heard, the farthest %.1f blocks from the bot, who was an entity here in %d of them; wall %s; from %.0f blocks away", shots.size(), off,
                    shots.stream().filter(Sounded::seen).count(), walls(client), Math.hypot(client.player.getX() - baseX - CELL, client.player.getZ() - baseZ - CELL)));
        });
        tellAll(steps, "b-" + who + "-heard");
    }

    // ── The mate ──

    static List<Step> mateSteps() {
        List<Step> steps = new ArrayList<>();
        tellAll(steps, "mate-online");
        listen(steps);

        // Watches the stake match from the middle of it
        told(steps, "a-live", 600_000L);
        sameBase(steps);
        act(steps, 300L, "spectate", STAKE);
        until(steps, "mate-watches", 25_000L, client -> matchActive() && client.player.isSpectator(), client -> { });
        tellAll(steps, "a-mate-watches");
        told(steps, "a-shop-open", 150_000L);
        tryToBuy(steps, "gapsmatch-mate-watcher-of-a-stake-cannot-buy", "NOT_PARTICIPANT");
        tryToDrop(steps, "gapsmatch-mate-watcher-of-a-stake-cannot-drop", MATE);
        tellAll(steps, "a-watcher-tried");
        page(steps, "gapsmatch-mate-page-of-a-watcher", "获胜", 1, 2, 0, 2, page -> (page.own() == null ? "" : "a record of his own, ") + honor(page, HOST, 0, killsOf("a")));
        tellAll(steps, "a-page-mate");
        told(steps, "a-closed", 60_000L);
        left(steps, "mate-a-left");

        told(steps, "b-room", 90_000L);
        join(steps, "join_ct", MAIN, false);
        tellAll(steps, "b-mate-ready");
        phase(steps, "b", 1, "LIVE");
        go(steps, MATE, 3.5, 12.5, 180, 0);
        behindTheWall(steps, "gapsmatch-mate-", "mate");
        step(steps, 0L, client -> sounds.clear());
        tellAll(steps, "b-mate-hears-the-decoy");
        told(steps, "b-decoy", 60_000L);
        String[] names = {"", ""};
        step(steps, 0L, client -> {
            names[0] = shotSound(AK);
            names[1] = shotSound(GLOCK);
        });
        until(steps, "decoy", 14_000L, client -> sounds.stream().filter(sound -> sound.name().equals(names[0])).count() >= 5, client -> { });
        step(steps, 200L, client -> {
            hears = false;
            var rifle = sounds.stream().filter(sound -> sound.name().equals(names[0])).toList();
            long pistol = sounds.stream().filter(sound -> sound.name().equals(names[1]) || sound.name().contains("glock")).count();
            Sounded first = rifle.isEmpty() ? null : rifle.getFirst();
            boolean still = first != null && rifle.stream().allMatch(sound -> Math.hypot(sound.x() - first.x(), sound.z() - first.z()) < 0.5);
            double nobody = 99.0;
            if (first != null) {
                for (Player other : client.level.players()) nobody = Math.min(nobody, Math.hypot(other.getX() - baseX - first.x(), other.getZ() - baseZ - first.z()));
            }
            check("gapsmatch-mate-decoy-sounds-like-the-rifle-of-its-thrower", rifle.size() >= 3 && pistol == 0 && still && nobody > 1.5 && !names[0].equals(names[1]),
                    rifle.size() + " shots of " + names[0] + ", " + pistol + " of a Glock, all from " + (first == null ? "nowhere" : String.format(Locale.ROOT, "%.1f %.1f", first.x(), first.z()))
                            + " " + still + ", the nearest player " + String.format(Locale.ROOT, "%.1f", nobody) + " blocks from there; heard "
                            + sounds.stream().map(Sounded::name).distinct().toList());
        });

        phase(steps, "b", 2, "LIVE");
        go(steps, MATE, 0.5, 12.5, 180, 0);
        tellAll(steps, "b2-mate-there");
        page(steps, "gapsmatch-mate-page-of-a-lost-match", "失败", 0, 1, 2, 0, page -> honor(page, ENEMY, 0, killsOf("b")));
        tellAll(steps, "b-page-mate");
        told(steps, "b-closed", 60_000L);
        left(steps, "mate-b-left");

        step(steps, 0L, client -> heard.clear());
        told(steps, "c-room", 90_000L);
        join(steps, "join_ct", PAID, false);
        tellAll(steps, "c-mate-ready");
        phase(steps, "c", 1, "FREEZE");
        phase(steps, "c", 1, "LIVE");
        go(steps, MATE, 3.5, -1.5, 180, 0);
        step(steps, 200L, client -> {
            arenaSelect(client, 1);
            nextShot = System.currentTimeMillis() + 1_700L;
        });
        until(steps, "one-hit", 30_000L, client -> {
            if (!TaczDevSelfCheck.told("gapsmatch-c-loss").isEmpty()) return true;
            Player bot = player(client, ENEMY);
            if (bot == null || System.currentTimeMillis() < nextShot) return false;
            nextShot = System.currentTimeMillis() + 2_500L;
            aimAt(client, bot.position().add(0.0, 1.05, 0.0));
            if (heldRounds(client) == 0) IClientPlayerGunOperator.fromLocalPlayer(client.player).reload();
            else IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot();
            return false;
        }, client -> { });
        page(steps, "gapsmatch-mate-page-of-a-paid-match", "胜利", 0, 0, 2, 0, page -> honor(page, HOST, 0, killsOf("c")) + honor(page, MATE, 1, Math.round(loss() / 2.0f)) + pay(page, 140)
                + (assists == 1 ? "" : "no assist was seen, ") + (page.own() != null && Math.abs(page.own().damage() - loss() / 2.0f) <= 1.0f ? "" : "damage, "));
        tellAll(steps, "c-page-mate");
        told(steps, "c-closed", 60_000L);
        left(steps, "mate-c-left");
        noDeathScreen(steps, "gapsmatch-mate-", 2);
        tellAll(steps, "mate-done");
        told(steps, "all-over", 120_000L);
        return steps;
    }

    // ── The bot ──

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        tellAll(steps, "bot-online");
        listen(steps);

        told(steps, "a-room", 600_000L);
        sameBase(steps);
        join(steps, "join_t", STAKE, true);
        tellAll(steps, "a-bot-ready");
        phase(steps, "a", 1, "FREEZE");
        firstGun(steps, "gapsmatch-bot-");
        phase(steps, "a", 1, "LIVE");
        awake(steps);
        go(steps, ENEMY, 1.5, ROW + 0.5, -90, 0);
        walk(steps);
        letGo(steps, HOLE, "gapsmatch-bot-c4-comes-back-from-below-the-map", "hole", at -> lowest < -8.1);
        takeBack(steps, "hole");
        letGo(steps, LAVA, "gapsmatch-bot-c4-comes-back-out-of-the-lava", "lava", at -> true);
        takeBack(steps, "lava");
        go(steps, ENEMY, 0.5, -5.5, 0, 0);
        tellAll(steps, "a-bot-there");
        page(steps, "gapsmatch-bot-page-of-a-lost-stake", "失败", 1, 0, 0, 2, page -> honor(page, HOST, 0, killsOf("a"))
                + (page.own() == null ? "no own record, " : (page.own().stake() == -STAKED ? "" : "stake, ") + (page.own().reward() == 0L ? "" : "reward, ")
                + (deaths == 2 && page.own().damage() == 0 ? "" : "deaths or damage, ")));
        tellAll(steps, "a-page-bot");
        told(steps, "a-closed", 60_000L);
        left(steps, "bot-a-left");

        told(steps, "b-room", 90_000L);
        join(steps, "join_t", MAIN, false);
        tellAll(steps, "b-bot-ready");
        phase(steps, "b", 1, "FREEZE");
        pause(steps, 1_000L);
        buyStep(steps, AK);
        buyStep(steps, DECOY);
        buyStep(steps, MOLOTOV);
        until(steps, "bot-has-all", 5_000L, client -> slot(client, AK) == 0 && slot(client, DECOY) >= 0 && slot(client, MOLOTOV) >= 0, client ->
                check("gapsmatch-bot-has-rifle-pistol-decoy-and-molotov", slot(client, AK) == 0 && !gun(client, 1).isEmpty() && slot(client, DECOY) >= 0 && slot(client, MOLOTOV) >= 0,
                        gunIdAt(client, 0) + ", " + gunIdAt(client, 1) + ", decoy in " + slot(client, DECOY) + ", molotov in " + slot(client, MOLOTOV) + ", told '" + CsgoBuyClientState.message() + "'"));
        phase(steps, "b", 1, "LIVE");
        awake(steps);
        go(steps, ENEMY, CELL, CELL, 135, 0);
        step(steps, 200L, client -> arenaSelect(client, 0));
        for (String who : new String[]{"host", "mate"}) told(steps, "b-" + who + "-listens", 60_000L);
        pause(steps, 1_500L);
        for (int i = 0; i < 4; i++) step(steps, 700L, client -> log("shot in the corner: " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot()));
        pause(steps, 400L);
        tellAll(steps, "b-bot-has-shot");
        for (String who : new String[]{"host", "mate"}) told(steps, "b-" + who + "-heard", 60_000L);
        told(steps, "b-mate-hears-the-decoy", 30_000L);
        go(steps, ENEMY, 8.5, CELL, 90, 20);
        step(steps, 200L, client -> { if (slot(client, DECOY) >= 0) arenaSelect(client, slot(client, DECOY)); });
        step(steps, 1_700L, client -> {
            client.player.setYRot(90.0f);
            client.player.setXRot(20.0f);
            check("gapsmatch-bot-decoy-is-thrown", throwHeld(client), "slot " + client.player.getInventory().getSelectedSlot());
        });
        tellAll(steps, "b-decoy");
        pause(steps, 500L);
        told(steps, "b-host-in-the-row", 60_000L);
        go(steps, ENEMY, 13.5, 0.5, 90, 0);
        step(steps, 400L, client -> { if (carries(client)) arenaSelect(client, C4_SLOT); });
        step(steps, 1_600L, client -> NetworkHandler.sendToServer(new ClientMessageBombPlant(0)));
        until(steps, "bot-plants", 20_000L, client -> CsgoMatchHudState.bombPlanted(), client -> check("gapsmatch-bot-c4-is-planted", CsgoMatchHudState.bombPlanted(), "planted "
                + CsgoMatchHudState.bombPlanted() + ", still carried " + carries(client)), client -> {
            if (!carries(client)) return;
            arenaSelect(client, C4_SLOT);
            NetworkHandler.sendToServer(new ClientMessageBombPlant(0));
        });
        go(steps, ENEMY, -14.5, 13.5, -90, 15);
        tellAll(steps, "b-bot-away");
        step(steps, 200L, client -> { if (slot(client, MOLOTOV) >= 0) arenaSelect(client, slot(client, MOLOTOV)); });
        until(steps, "bot-waits-for-the-blast", 60_000L, client -> left() < 4_500L, client -> {
            client.player.setYRot(-90.0f);
            client.player.setXRot(15.0f);
            log("molotov thrown " + throwHeld(client) + ", " + left() + " ms before the blast");
        });

        phase(steps, "b", 2, "FREEZE");
        step(steps, 1_500L, client -> { if (slot(client, AK) < 0) arenaAction("buy_item", AK); });
        phase(steps, "b", 2, "LIVE");
        awake(steps);
        go(steps, ENEMY, 0.5, -3.5, 0, 0);
        for (String who : new String[]{"host", "mate"}) told(steps, "b2-" + who + "-there", 60_000L);
        shootDead(steps, "b-kills-host", HOST, 0, 20_000L);
        told(steps, "b2-host-done", 120_000L);
        shootDead(steps, "b-kills-mate", MATE, 0, 25_000L);
        tellKills(steps, "b");
        page(steps, "gapsmatch-bot-page-of-a-won-match", "胜利", 0, 0, 2, 0, page -> honor(page, ENEMY, 0, kills) + (kills >= 2 ? "" : "fewer than two kills, "));
        tellAll(steps, "b-page-bot");
        told(steps, "b-closed", 60_000L);
        left(steps, "bot-b-left");

        step(steps, 0L, client -> heard.clear());
        told(steps, "c-room", 90_000L);
        join(steps, "join_t", PAID, false);
        tellAll(steps, "c-bot-ready");
        phase(steps, "c", 1, "FREEZE");
        phase(steps, "c", 1, "LIVE");
        step(steps, 0L, client -> health = client.player.getHealth());
        until(steps, "bot-is-hit", 40_000L, client -> client.player.getHealth() < health - 0.5f, client -> { });
        step(steps, 300L, client -> tell("gapsmatch-c-loss", String.valueOf(health - client.player.getHealth())));
        page(steps, "gapsmatch-bot-page-of-a-paid-loser", "失败", 0, 1, 2, 0, page -> pay(page, 120) + (deaths == 2 ? "" : "died " + deaths + " times, "));
        tellAll(steps, "c-page-bot");
        told(steps, "c-closed", 60_000L);
        left(steps, "bot-c-left");
        noDeathScreen(steps, "gapsmatch-bot-", 4);
        tellAll(steps, "bot-done");
        told(steps, "all-over", 120_000L);
        return steps;
    }

    /** The server remembers where the carrier walked, not where the console put him. */
    private static void walk(List<Step> steps) {
        double[] from = {0.0};
        step(steps, 300L, client -> {
            walked = null;
            lastBlock = client.player.blockPosition();
            from[0] = client.player.getX();
            walking = true;
            client.player.setYRot(-90.0f);
            client.options.keyUp.setDown(true);
        });
        until(steps, "walked", 2_500L, client -> client.player.getX() - from[0] > 1.6, client -> client.options.keyUp.setDown(false));
        step(steps, 700L, client -> {
            walking = false;
            log("walked last at " + place(walked));
        });
    }

    /** Stands with one foot over the block and lets the C4 fall straight down. */
    private static void letGo(List<Step> steps, int over, String name, String what, Predicate<Vec3> was) {
        go(steps, ENEMY, over + 0.2, ROW + 0.5, 0, 90);
        step(steps, 200L, client -> {
            if (carries(client)) arenaSelect(client, C4_SLOT);
            client.player.setXRot(90.0f);
        });
        boolean[] had = {false};
        boolean[] dropped = {false};
        boolean[] there = {false};
        step(steps, 1_300L, client -> {
            client.player.setXRot(90.0f);
            lowest = 99.0;
            dropped[0] = false;
            there[0] = what.equals("lava") ? lava(client) : hole(client);
            had[0] = carries(client) && near(client, ENEMY, over + 0.2, ROW + 0.5);
            if (!had[0]) return;
            client.player.connection.send(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS, BlockPos.ZERO, Direction.DOWN));
            // As the key does it: the server takes for granted that the client has already emptied the slot
            client.player.getInventory().setItem(C4_SLOT, net.minecraft.world.item.ItemStack.EMPTY);
        });
        until(steps, name, 12_000L, client -> {
            Vec3 at = lies();
            if (at == null || !BridgeBombClient.isDropped()) return false;
            dropped[0] = true;
            lowest = Math.min(lowest, at.y);
            return home(at) && was.test(at);
        }, client -> { });
        // And it stays there
        step(steps, 700L, client -> {
            Vec3 at = lies();
            check(name, had[0] && dropped[0] && there[0] && home(at) && was.test(at), "the " + what + " was there " + there[0] + ", carried to it " + had[0] + ", dropped " + dropped[0] + " at " + (over + 0.2) + " " + (ROW + 0.5)
                    + ", its lowest place " + String.format(Locale.ROOT, "%.1f", lowest) + ", now at " + place(at) + ", he had walked last at " + place(walked) + ", items there: " + items(client));
        });
    }

    /** Where the client sees items of the sort of the C4 lie, whatever it was told of the C4. */
    private static String items(net.minecraft.client.Minecraft client) {
        StringBuilder all = new StringBuilder();
        for (var item : client.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, client.player.getBoundingBox().inflate(24.0))) {
            if (TaczDevSelfCheck.isThrowable(item.getItem(), "lrtactical:c4")) all.append(place(item.position().subtract(baseX, baseY, baseZ))).append("; ");
        }
        return all.isEmpty() ? "none" : all.toString();
    }

    private static boolean home(Vec3 at) { return at != null && walked != null && Math.hypot(at.x - walked.x, at.z - walked.z) < 1.6 && at.y > -0.5 && at.y < 2.0; }

    private static void takeBack(List<Step> steps, String label) {
        step(steps, 200L, client -> {
            Vec3 at = lies();
            if (at != null && !carries(client)) tpNow(ENEMY, at.x, at.z, 0, 0);
        });
        until(steps, "c4-taken-" + label, 9_000L, TaczDevGapsMatch::carries, client -> { });
    }
}
