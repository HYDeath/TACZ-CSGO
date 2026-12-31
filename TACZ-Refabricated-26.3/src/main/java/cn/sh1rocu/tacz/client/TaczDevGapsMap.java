package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.api.network.PacketType;
import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.client.bridge.C4ExplosionClient;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.compat.lrtactical.ClientMessageBombPlant;
import com.tacz.guns.csgo.client.CsgoAdminScreen;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoBuyClientState.RoomEntry;
import com.tacz.guns.csgo.client.CsgoMapRadarScreen;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.csgo.client.CsgoPage;
import com.tacz.guns.csgo.client.CsgoRoomState;
import com.tacz.guns.csgo.client.hud.RadarPlan;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ServerMessageCsgoMatchDetails;
import com.tacz.guns.network.message.ServerMessageCsgoRoom;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * What was still missing about maps, drafts and the tools of an admin. Roles gapsmap (operator, terrorist) and botgapsmap.
 * Before the match: the points of a draft are read back from the published map, the radar page reads the blocks again,
 * ice and wheat under fast random ticks, site B by command, and the chests that a client without the pages of the match gets.
 * In the match: the C4 time of the draft, a plant at the new site B, the emerald of such a client.
 * Then the bot, who has a draft open, loses the line: the host goes on with the draft and gives the bot his things back.
 * <p>
 * Such a client is this one after it has told the server that it does not listen on the channels of the match any more:
 * that is all the server goes by. The bot marks himself as editing a map before he leaves, because only then does the
 * server not give him his things as soon as he is back, and there is something left for the admin to give.
 */
final class TaczDevGapsMap {
    private static final String ROOM = "gapsroom";
    private static final String MAP = "gapsmapa";
    /** The draft that goes from the bot to the host. It is never published. */
    private static final String SECOND = "gapsmapb";
    private static final String HOST = "TaczSelfCheck";
    private static final String ENEMY = "TaczBot";
    private static final int C4_SLOT = 6;
    private static final int KNIFE_SLOT = 2;
    private static final int SHOP_SLOT = 8;
    private static final int C4_SECONDS = 15;
    private static final int OWN = 7;

    /** One after the other in all three directions: so the small box moves from one to the next with two corners. */
    private static final double[] RESET = {-6.3, 0.6, -5.4};
    private static final double[] OLD_B = {12.3, 1.2, 11.6};
    private static final double[] WATCH = {14.4, 4.3, 13.7};
    private static final double[] SITE_A = {-12.4, 0.0, -9.7};
    /** As far from A as it has to be, and out of reach of the old one. */
    private static final double[] NEW_B = {12.5, 0.0, -12.5};
    /** Half the size of the box around a point. */
    private static final double NEAR = 0.05;
    private static final int[] WALL = {6, 4};
    private static final int[] INSIDE = {-14, 0, 4};
    private static final int[] OUTSIDE = {19, 3, 4};

    /** From the moment both are there. After that nothing is waited for any more, so that the world is still put in order. */
    private static final long MOST = 325_000L;
    private static final Path MARKS = Path.of("cs2sync");

    private static long started;
    private static final Map<String, Long> times = new HashMap<>();
    private static int version;
    private static int before;
    private static List<String> blocks = List.of();
    private static int archived = -1;
    private static int clicked;
    private static boolean had;
    private static final Map<PacketType<?>, ClientPlayNetworking.PlayPayloadHandler<?>> silent = new HashMap<>();

    private TaczDevGapsMap() {}

    // ── Helpers ──

    private static long now() { return System.currentTimeMillis(); }

    private static boolean late() { return started != 0L && now() - started > MOST; }

    private static void step(List<Step> steps, long delay, Consumer<Minecraft> what) { steps.add(new Step(delay, what)); }

    /** Goes on also when it does not come to be, so that one row does not take the others with it: {@code then} has to look itself. */
    private static void until(List<Step> steps, String label, long most, Predicate<Minecraft> wanted, Consumer<Minecraft> then) {
        long[] from = {0L};
        steps.add(new Step(0L, client -> {
            from[0] = 0L;
            then.accept(client);
        }, "gapsmap-" + label, client -> {
            if (from[0] == 0L) from[0] = now();
            return wanted.test(client) || now() - from[0] > (late() ? 1_500L : most);
        }, most + 30_000L, null));
    }

    /** Whether {@code pause} has gone by since this was last answered with yes; {@link #just} counts as such an answer. */
    private static boolean again(String what, long pause) {
        if (now() - times.getOrDefault(what, 0L) < pause) return false;
        times.put(what, now());
        return true;
    }

    private static void just(String what) { times.put(what, now()); }

    /** A mark of the other one. Without it the script goes on after this time. */
    private static void hear(List<Step> steps, String mark, long most) {
        until(steps, "mark-" + mark, most, client -> Files.exists(MARKS.resolve(mark)), client -> {
            if (!Files.exists(MARKS.resolve(mark))) log("gapsmap: " + mark + " has not come");
        });
    }

    private static java.util.Set<String> lines() { return heard; }

    /** The chat so far is not proof of anything that comes now. */
    private static void forget() { heard.clear(); }

    private static String chat() {
        String all = String.join(" | ", heard);
        return all.length() > 600 ? all.substring(0, 600) + " ..." : all;
    }

    /** One line with all of these parts has come since the last forget. */
    private static boolean line(String... parts) {
        return lines().stream().anyMatch(text -> {
            for (String part : parts) if (!text.contains(part)) return false;
            return true;
        });
    }

    private static void send(Minecraft client, String command) { client.player.connection.sendCommand(command); }

    /** Types a command and waits for a line with all the parts. Asks again after {@code pause} when that is not 0. */
    private static void type(List<Step> steps, String label, long pause, String command, Consumer<Minecraft> then, String... parts) {
        String key = "type " + label;
        step(steps, 200L, client -> {
            forget();
            just(key);
            send(client, command);
        });
        until(steps, label, 15_000L, client -> {
            if (line(parts)) return true;
            if (pause > 0L && again(key, pause)) send(client, command);
            return false;
        }, then);
    }

    private static void ask(List<Step> steps, String name, long pause, String command, String... parts) {
        type(steps, name, pause, command, client -> check(name, line(parts), command + " -> " + chat()), parts);
    }

    /** The same without a check of its own: the checks after it say whether it has worked. */
    private static void tell(List<Step> steps, String command, String... parts) {
        type(steps, "answer-" + steps.size(), 0L, command, client -> { if (!line(parts)) log("gapsmap: " + command + " -> " + chat()); }, parts);
    }

    private static double off(Minecraft client, double x, double y, double z) {
        return Math.max(Math.abs(client.player.getX() - baseX - x), Math.max(Math.abs(client.player.getY() - baseY - y), Math.abs(client.player.getZ() - baseZ - z)));
    }

    private static String where(Minecraft client) {
        return String.format(Locale.ROOT, "at %.3f %.3f %.3f from the base", client.player.getX() - baseX, client.player.getY() - baseY, client.player.getZ() - baseZ);
    }

    private static void fly(Minecraft client) {
        var able = client.player.getAbilities();
        if (!able.mayfly || able.flying || client.player.onGround()) return;
        able.flying = true;
        client.player.onUpdateAbilities();
    }

    /** The admin flies there. The server saves where he stands, so the next step comes when he is there, to a hundredth of a block if it is in the air. */
    private static void go(List<Step> steps, double x, double y, double z, double within) {
        String key = "go " + steps.size();
        String command = "tp @s %.3f %.3f %.3f 0 0";
        Consumer<Minecraft> move = client -> {
            just(key);
            send(client, String.format(Locale.ROOT, command, baseX + x, baseY + y, baseZ + z));
        };
        step(steps, 150L, move);
        until(steps, "at-" + steps.size(), 12_000L, client -> {
            fly(client);
            if (off(client, x, y, z) < within) return true;
            // The first time he comes from the ground, where nobody flies, and falls a little.
            if (now() - times.getOrDefault(key, 0L) > (off(client, x, y, z) < 1.5 ? 500L : 5_000L)) move.accept(client);
            return false;
        }, client -> { if (off(client, x, y, z) >= within) log("gapsmap: not there, " + where(client)); });
        step(steps, 200L, client -> { });
    }

    private static void go(List<Step> steps, double[] to, double within) { go(steps, to[0], to[1], to[2], within); }

    private static Player player(Minecraft client, String name) {
        for (Player other : client.level.players()) if (other.getScoreboardName().equals(name)) return other;
        return null;
    }

    private static boolean online(Minecraft client, String name) {
        return client.player.connection.getOnlinePlayers().stream().anyMatch(info -> info.getProfile().name().equals(name));
    }

    /** In the match nobody may use tp: the console does it. */
    private static void put(List<Step> steps, String who, double x, double z) {
        step(steps, 250L, client -> consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f 0 0", who, baseX + x, (double) baseY, baseZ + z)));
        until(steps, "put-" + steps.size(), 12_000L, client -> {
            Player one = who.equals(client.player.getScoreboardName()) ? client.player : player(client, who);
            return one != null && Math.hypot(one.getX() - baseX - x, one.getZ() - baseZ - z) < 0.6;
        }, client -> { });
    }

    private static RoomEntry entry(String id, boolean template) {
        return CsgoBuyClientState.rooms().stream().filter(room -> room.id().equalsIgnoreCase(id) && room.isTemplate() == template).findFirst().orElse(null);
    }

    private static boolean published(String id) {
        RoomEntry map = entry(id, true);
        return map != null && "MAP_TEMPLATE".equals(map.state());
    }

    private static boolean member() { return entry(ROOM, false) != null && entry(ROOM, false).member(); }

    private static String listed() { return String.valueOf(CsgoBuyClientState.rooms().stream().map(room -> room.id() + " " + room.state()).toList()); }

    private static boolean at(int number, String phase) {
        return matchActive() && CsgoMatchHudState.roundNumber() == number && phase.equals(CsgoMatchHudState.phase());
    }

    private static String state() { return "match " + matchActive() + ", round " + CsgoMatchHudState.roundNumber() + " " + CsgoMatchHudState.phase() + ", " + CsgoMatchHudState.tScore() + " to " + CsgoMatchHudState.ctScore(); }

    private static void refresh() { if (again("refresh", 2_000L)) arenaAction("refresh", ""); }

    private static void phase(List<Step> steps, int number, String phase, long most) {
        until(steps, "r" + number + "-" + phase, most, client -> {
            if (at(number, phase)) return true;
            refresh();
            return false;
        }, client -> log("gapsmap: " + state()));
    }

    /** Asks for a seat until there is one. */
    private static void join(List<Step> steps, String side) {
        step(steps, 200L, client -> { just("join"); arenaAction(side, ROOM); });
        until(steps, side, 20_000L, client -> {
            if (member()) return true;
            if (again("join", 5_000L)) arenaAction(side, ROOM);
            refresh();
            return false;
        }, client -> log("gapsmap: in the room " + member() + ", " + listed()));
    }

    // ── Blocks ──

    private static BlockState block(Minecraft client, int x, int y, int z) { return client.level.getBlockState(new BlockPos(baseX + x, baseY + y, baseZ + z)); }

    private static String kind(Minecraft client, int x, int y, int z) { return BuiltInRegistries.BLOCK.getKey(block(client, x, y, z).getBlock()).getPath(); }

    private static void fill(Minecraft client, int x1, int y1, int z1, int x2, int y2, int z2, String what) {
        send(client, String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:%s", baseX + x1, baseY + y1, baseZ + z1, baseX + x2, baseY + y2, baseZ + z2, what));
    }

    /** Ice on a lamp in a bowl of glass, and nine plants of wheat beside it. */
    private static void plants(Minecraft client, int[] at) {
        fill(client, at[0], at[1], at[2], at[0] + 2, at[1] + 1, at[2] + 2, "glass");
        fill(client, at[0] + 1, at[1], at[2] + 1, at[0] + 1, at[1], at[2] + 1, "glowstone");
        fill(client, at[0] + 1, at[1] + 1, at[2] + 1, at[0] + 1, at[1] + 1, at[2] + 1, "ice");
        fill(client, at[0] + 4, at[1], at[2], at[0] + 6, at[1], at[2] + 2, "farmland[moisture=7]");
        fill(client, at[0] + 4, at[1] + 1, at[2], at[0] + 6, at[1] + 1, at[2] + 2, "wheat[age=0]");
    }

    private static void clear(Minecraft client, int[] at) { fill(client, at[0], at[1], at[2], at[0] + 6, at[1] + 1, at[2] + 2, "air"); }

    private static boolean empty(Minecraft client, int[] at) {
        for (int x = 0; x <= 6; x++) for (int y = 0; y <= 1; y++) for (int z = 0; z <= 2; z++) if (!block(client, at[0] + x, at[1] + y, at[2] + z).isAir()) return false;
        return true;
    }

    private static String ice(Minecraft client, int[] at) { return kind(client, at[0] + 1, at[1] + 1, at[2] + 1); }

    /** How far the nine have grown together, -1 when one of them is missing. */
    private static int grown(Minecraft client, int[] at) {
        int all = 0;
        for (int x = 4; x <= 6; x++) {
            for (int z = 0; z <= 2; z++) {
                BlockState one = block(client, at[0] + x, at[1] + 1, at[2] + z);
                if (!one.hasProperty(BlockStateProperties.AGE_7)) return -1;
                all += one.getValue(BlockStateProperties.AGE_7);
            }
        }
        return all;
    }

    private static List<String> around(Minecraft client) {
        List<String> all = new ArrayList<>();
        for (int[] at : new int[][]{INSIDE, OUTSIDE}) {
            for (int x = -1; x <= 7; x++) for (int y = -1; y <= 2; y++) for (int z = -1; z <= 3; z++) all.add(block(client, at[0] + x, at[1] + y, at[2] + z).toString());
        }
        return all;
    }

    // ── The page of a map ──

    private static CsgoMapRadarScreen page(Minecraft client) { return TaczClientAccess.screen(client) instanceof CsgoMapRadarScreen page ? page : null; }

    private static Object of(Object record, String field) { return secret(record.getClass(), record, field); }

    private static Object news(Minecraft client) { return page(client) == null ? null : secret(CsgoMapRadarScreen.class, page(client), "news"); }

    /** The blocks have been read and the picture on the page is the one of that, not an older one from the file. */
    private static boolean read(Minecraft client) {
        Object news = news(client);
        if (news == null || (boolean) of(news, "reading") || plan(client) == null) return false;
        CsgoMapRadarScreen.Known known = ((CsgoMapRadarScreen.News) news).known();
        return known != null && known.version() == version(client);
    }

    private static Object painted(Minecraft client) { return page(client) == null ? null : secret(CsgoMapRadarScreen.class, page(client), "painted"); }

    private static RadarPlan plan(Minecraft client) { return painted(client) == null ? null : (RadarPlan) of(painted(client), "plan"); }

    private static int version(Minecraft client) { return painted(client) == null ? 0 : (int) of(painted(client), "version"); }

    /** What the picture has there on the lowest floor: 0 nothing, 1 something that stands in the way, more is a floor. */
    private static int cell(Minecraft client, int x, int z) {
        RadarPlan plan = plan(client);
        if (plan == null) return -1;
        return plan.layers.get(plan.layerAt(baseY)).cells()[(baseZ + z - plan.z) * plan.wide + baseX + x - plan.x] & 255;
    }

    private static RadarPlan.Site site(Minecraft client, String name) {
        RadarPlan plan = plan(client);
        return plan == null ? null : plan.sites.stream().filter(site -> site.name().equals(name)).findFirst().orElse(null);
    }

    private static boolean lies(RadarPlan.Site site, double[] at) {
        return site != null && Math.abs(site.x() - baseX - at[0]) < 0.02 && Math.abs(site.y() - baseY - at[1]) < 0.02 && Math.abs(site.z() - baseZ - at[2]) < 0.02;
    }

    private static String text(RadarPlan.Site site) {
        return site == null ? "no such site" : String.format(Locale.ROOT, "%s at %.3f %.3f %.3f from the base, radius %.1f", site.name(), site.x() - baseX, site.y() - baseY, site.z() - baseZ, site.radius());
    }

    private static boolean press(Minecraft client, String button) { return TaczClientAccess.screen(client) instanceof CsgoPage page && page.press(button, false); }

    /** From the list of the maps, as an admin comes there. */
    private static void openPage(List<Step> steps) {
        step(steps, 300L, client -> TaczClientAccess.setScreen(client, new CsgoAdminScreen()));
        until(steps, "map-page-" + steps.size(), 10_000L, client -> page(client) != null || press(client, MAP + " 雷达") && page(client) != null, client -> {
            if (page(client) != null) return;
            log("gapsmap: no button for the radar of the map, " + listed());
            try {
                var made = CsgoMapRadarScreen.class.getDeclaredConstructor(String.class);
                made.setAccessible(true);
                TaczClientAccess.setScreen(client, made.newInstance(MAP));
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException(error);
            }
        });
    }

    private static void closePage(List<Step> steps) { step(steps, 200L, client -> TaczClientAccess.setScreen(client, null)); }

    // ── The host ──

    /** Moves the borders of the draft around one of its points: the server names every point that is outside, so this one is just there and the others are not. */
    private static void box(List<Step> steps, String name, double[] at, String own, String... others) {
        go(steps, at[0] + NEAR, at[1] + NEAR, at[2] + NEAR, 0.01);
        tell(steps, "csgo admin draft bounds max", "已记录边界", "max");
        go(steps, at[0] - NEAR, at[1] - NEAR, at[2] - NEAR, 0.01);
        tell(steps, "csgo admin draft bounds min", "已记录边界", "min");
        tell(steps, "csgo admin draft status", "校验");
        step(steps, 500L, client -> {
            boolean apart = true;
            for (String other : others) apart &= line(other + " 位于地图边界之外");
            check(name, line("草稿 " + MAP, "校验") && !line(own + " 位于") && apart, own + " alone within " + NEAR + " blocks of " + at[0] + " " + at[1] + " " + at[2] + ": " + chat());
        });
    }

    private static boolean ticks(int speed) { return lines().stream().anyMatch(text -> text.matches("(?s).*random_tick_speed.*\\b" + speed + "\\b.*")); }

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        for (String old : new String[]{ROOM, MAP, SECOND}) command(steps, 700L, "csgo admin delete " + old);
        waitMark(steps, "gapsmap-bot-online", 400_000L);
        step(steps, 0L, client -> started = now());
        console(steps, 100L, "op " + ENEMY);
        put(steps, ENEMY, -5.5, 12.5);
        console(steps, 200L, "gamemode survival " + ENEMY);
        console(steps, 200L, "clear " + ENEMY);
        console(steps, 200L, "give " + ENEMY + " minecraft:diamond " + OWN);
        mark(steps, "gapsmap-op");

        // The map
        tell(steps, "csgo admin draft begin " + MAP, "草稿", MAP, "已创建");
        go(steps, -16, -2, -16, 0.6);
        tell(steps, "csgo admin draft bounds min", "已记录边界", "min");
        go(steps, 16, 30, 16, 0.6);
        tell(steps, "csgo admin draft bounds max", "已记录边界", "max");
        go(steps, 0.5, 0, -10.0, 0.3);
        tell(steps, "csgo admin draft spawn T", "T 出生点 +1");
        go(steps, 0.5, 0, 10.5, 0.3);
        tell(steps, "csgo admin draft spawn CT", "CT 出生点 +1");
        go(steps, SITE_A, 0.3);
        tell(steps, "csgo admin draft point A", "已记录", "A");
        go(steps, OLD_B, 0.01);
        tell(steps, "csgo admin draft point B", "已记录", "B");
        go(steps, RESET, 0.01);
        tell(steps, "csgo admin draft point BOMB_RESET", "已记录", "BOMB_RESET");
        go(steps, WATCH, 0.01);
        tell(steps, "csgo admin draft point SPECTATOR", "已记录", "SPECTATOR");
        tell(steps, "csgo admin draft timings 12 90 " + C4_SECONDS, "时间参数已记录");
        tell(steps, "csgo admin draft limits 2 10 5", "人数/目标已记录");
        ask(steps, "gapsmap-the-map-is-published", 0L, "csgo admin draft publish", "已完整发布");
        until(steps, "map-listed", 10_000L, client -> {
            if (published(MAP)) return true;
            refresh();
            return false;
        }, client -> log("gapsmap: " + listed()));

        // C-077: site B on the page of the map. C-089: its button
        openPage(steps);
        until(steps, "map-read", 25_000L, TaczDevGapsMap::read, client -> {
            version = version(client);
            before = cell(client, WALL[0] + 1, WALL[1] + 1);
            check("gapsmap-site-b-lies-where-the-draft-had-it", lies(site(client, "B"), OLD_B), text(site(client, "B")) + ", wanted " + OLD_B[0] + " " + OLD_B[1] + " " + OLD_B[2]);
        });
        step(steps, 100L, client -> fill(client, WALL[0], 0, WALL[1], WALL[0] + 2, 2, WALL[1] + 2, "stone_bricks"));
        until(steps, "wall-stands", 8_000L, client -> kind(client, WALL[0] + 1, 1, WALL[1] + 1).equals("stone_bricks"), client -> { });
        // The open page asks every two and a half seconds
        step(steps, 3_500L, client -> check("gapsmap-the-page-keeps-its-picture-until-it-is-told-to-read",
                before >= 2 && version(client) == version && cell(client, WALL[0] + 1, WALL[1] + 1) == before,
                "there " + kind(client, WALL[0] + 1, 1, WALL[1] + 1) + ", on the picture " + before + " -> " + cell(client, WALL[0] + 1, WALL[1] + 1) + ", version " + version + " -> " + version(client)));
        step(steps, 100L, client -> check("gapsmap-read-again-button", press(client, "重新读取方块"), "news " + news(client)));
        until(steps, "map-read-again", 20_000L, client -> read(client) && version(client) != version, client -> {
            int now = cell(client, WALL[0] + 1, WALL[1] + 1);
            int ago = news(client) == null ? -99 : (int) of(news(client), "seconds");
            check("gapsmap-read-again-shows-the-new-wall", before >= 2 && now >= 0 && now < 2 && version(client) != version && ago >= 0 && ago <= 25,
                    "on the picture " + before + " -> " + now + ", version " + version + " -> " + version(client) + ", read " + ago + " s ago");
            shot(client, "map_read_again");
        });
        closePage(steps);

        // C-098: while the ticks run the points are read back
        step(steps, 300L, client -> {
            fill(client, WALL[0], 0, WALL[1], WALL[0] + 2, 2, WALL[1] + 2, "air");
            clear(client, INSIDE);
            clear(client, OUTSIDE);
        });
        until(steps, "places-are-empty", 8_000L, client -> !kind(client, WALL[0] + 1, 1, WALL[1] + 1).equals("stone_bricks") && empty(client, INSIDE) && empty(client, OUTSIDE), client -> { });
        step(steps, 200L, client -> {
            blocks = around(client);
            plants(client, INSIDE);
            plants(client, OUTSIDE);
        });
        until(steps, "plants-stand", 10_000L, client -> grown(client, INSIDE) == 0 && grown(client, OUTSIDE) == 0 && ice(client, INSIDE).equals("ice") && ice(client, OUTSIDE).equals("ice"),
                client -> log("gapsmap: ice " + ice(client, INSIDE) + " and " + ice(client, OUTSIDE) + ", wheat " + grown(client, INSIDE) + " and " + grown(client, OUTSIDE)));
        console(steps, 100L, "gamerule random_tick_speed 300");
        type(steps, "ticks-are-fast", 3_000L, "gamerule random_tick_speed", client -> log("gapsmap: " + chat()), "random_tick_speed", "300");

        // C-077: a new draft of the map takes its points from what was saved
        tell(steps, "csgo admin draft begin " + MAP, "草稿", MAP, "已创建");
        box(steps, "gapsmap-the-c4-reset-point-is-where-it-was-set", RESET, "炸弹重置点", "SPECTATOR", "A 包点", "B 包点");
        box(steps, "gapsmap-site-b-is-where-it-was-set", OLD_B, "B 包点", "SPECTATOR", "A 包点", "炸弹重置点");
        box(steps, "gapsmap-the-watch-point-is-where-it-was-set", WATCH, "SPECTATOR", "A 包点", "B 包点", "炸弹重置点");
        tell(steps, "csgo admin draft discard", "草稿已丢弃");

        until(steps, "plants-grow", 40_000L, client -> !ice(client, OUTSIDE).equals("ice") && grown(client, OUTSIDE) >= 3, client -> { });
        step(steps, 1_500L, client -> {
            boolean melts = ice(client, OUTSIDE).equals("water") || ice(client, OUTSIDE).equals("air");
            check("gapsmap-ice-stays-on-the-map-and-melts-beside-it", melts && ice(client, INSIDE).equals("ice"), "on the map " + ice(client, INSIDE) + ", beside it " + ice(client, OUTSIDE));
            check("gapsmap-crops-stay-on-the-map-and-grow-beside-it", grown(client, OUTSIDE) >= 3 && grown(client, INSIDE) == 0,
                    "nine plants of wheat, on the map " + grown(client, INSIDE) + " steps, beside it " + grown(client, OUTSIDE));
            shot(client, "ice_and_wheat");
        });
        console(steps, 100L, "gamerule random_tick_speed 3");
        step(steps, 100L, client -> { clear(client, INSIDE); clear(client, OUTSIDE); });
        until(steps, "blocks-are-gone", 10_000L, client -> around(client).equals(blocks), client -> check("gapsmap-the-blocks-of-the-test-are-gone", empty(client, INSIDE) && empty(client, OUTSIDE) && around(client).equals(blocks), "ice " + ice(client, INSIDE) + " and " + ice(client, OUTSIDE)));

        // C-514: site B by command, read back from the page
        ask(steps, "gapsmap-create-makes-a-room", 3_000L, "csgo admin create " + ROOM + " " + MAP + " 2 10", "房间已创建");
        mark(steps, "gapsmap-room1");
        go(steps, NEW_B, 0.05);
        ask(steps, "gapsmap-setsite-b-answers", 0L, "csgo admin setsite " + ROOM + " B", "已保存 B 包点", "半径 12");
        openPage(steps);
        until(steps, "site-b-moved", 25_000L, client -> read(client) && lies(site(client, "B"), NEW_B), client -> check("gapsmap-setsite-moves-b-and-leaves-a",
                lies(site(client, "B"), NEW_B) && Math.abs(site(client, "B").radius() - 12.0f) < 0.01f && lies(site(client, "A"), SITE_A),
                text(site(client, "A")) + "; " + text(site(client, "B")) + ", wanted " + NEW_B[0] + " " + NEW_B[1] + " " + NEW_B[2]));
        closePage(steps);

        // C-020: the bot looks at the rules in a chest while the room is closed
        hear(steps, "gapsmap-bot-rules-open", 60_000L);
        ask(steps, "gapsmap-close-answers", 0L, "csgo admin close " + ROOM, "房间已强制关闭");
        mark(steps, "gapsmap-closed");

        // C-631: as long as he is there it is his draft
        hear(steps, "gapsmap-bot-drafted", 30_000L);
        ask(steps, "gapsmap-nobody-else-gets-the-draft-while-its-editor-is-there", 0L, "csgo admin draft begin " + SECOND, "正被", ENEMY, "编辑");
        hear(steps, "gapsmap-bot-read", 40_000L);

        // The match
        go(steps, 0.5, 0, -2.0, 0.6);
        type(steps, "second-room", 3_000L, "csgo admin create " + ROOM + " " + MAP + " 2 10", client -> log("gapsmap: " + chat()), "房间已创建");
        mark(steps, "gapsmap-room2");
        // What is known of a room of an earlier part is not an answer
        step(steps, 100L, client -> CsgoRoomState.set(null));
        join(steps, "join_t");
        until(steps, "rules-of-the-room", 15_000L, client -> {
            if (!ruleText("C4 爆炸倒计时").equals("missing")) return true;
            if (again("lobby", 3_000L)) arenaAction("lobby", "");
            return false;
        }, client -> check("gapsmap-the-room-has-the-c4-time-of-the-draft",
                ruleText("C4 爆炸倒计时").startsWith(C4_SECONDS + " "), "C4 爆炸倒计时: " + ruleText("C4 爆炸倒计时") + ", in the draft " + C4_SECONDS));
        act(steps, 300L, "ready", "");
        hear(steps, "gapsmap-bot-ready", 40_000L);
        step(steps, 500L, client -> { just("start"); send(client, "csgo admin start " + ROOM); });
        until(steps, "match-runs", 45_000L, client -> {
            if (matchActive()) return true;
            refresh();
            if (again("start", 6_000L)) {
                arenaAction("ready", "");
                send(client, "csgo admin start " + ROOM);
            }
            return false;
        }, client -> check("gapsmap-the-match-starts", matchActive(), state() + ", " + chat()));

        // C-514 and C-079: the only terrorist has the C4
        until(steps, "r1-LIVE", 70_000L, client -> {
            if (at(1, "LIVE")) return true;
            // Nobody owns a room of the command, so nobody else ends the warm-up
            if (matchActive() && CsgoMatchHudState.roundNumber() == 0 && again("warm-up", 3_000L)) arenaAction("warmup_end", "");
            refresh();
            return false;
        }, client -> log("gapsmap: " + state()));
        awake(steps);
        put(steps, HOST, OLD_B[0], OLD_B[2]);
        step(steps, 500L, client -> arenaSelect(client, C4_SLOT));
        step(steps, 1_600L, client -> {
            had = isThrowable(client.player.getInventory().getItem(C4_SLOT), "lrtactical:c4");
            NetworkHandler.sendToServer(new ClientMessageBombPlant(0));
        });
        step(steps, 4_800L, client -> check("gapsmap-no-plant-where-b-was-before", had && live(1) && !CsgoMatchHudState.bombPlanted(),
                "C4 in hand " + had + ", planted " + CsgoMatchHudState.bombPlanted() + ", " + where(client) + ", " + state()));
        put(steps, HOST, NEW_B[0], NEW_B[2]);
        step(steps, 500L, client -> arenaSelect(client, C4_SLOT));
        step(steps, 1_600L, client -> { just("plant"); NetworkHandler.sendToServer(new ClientMessageBombPlant(0)); });
        until(steps, "planted", 22_000L, client -> {
            if (CsgoMatchHudState.bombPlanted()) return true;
            // It takes a little more than three seconds
            if (again("plant", 6_000L)) {
                arenaSelect(client, C4_SLOT);
                NetworkHandler.sendToServer(new ClientMessageBombPlant(0));
            }
            return false;
        }, client -> {
            just("planted");
            int left = CsgoMatchHudState.secondsLeft();
            boolean planted = CsgoMatchHudState.bombPlanted();
            check("gapsmap-plant-at-the-b-of-the-command", planted, "planted " + planted + ", " + where(client) + ", " + state());
            check("gapsmap-the-clock-shows-the-c4-time-of-the-draft", planted && left <= C4_SECONDS && left >= C4_SECONDS - 2, "seconds left " + left + ", in the draft " + C4_SECONDS);
            if (!planted) times.remove("planted");
        });
        until(steps, "explodes", 30_000L, client -> !times.containsKey("planted") || CsgoMatchHudState.tScore() + CsgoMatchHudState.ctScore() > 0 || cloud(), client -> {
            long took = times.containsKey("planted") ? now() - times.get("planted") : -1L;
            check("gapsmap-the-c4-explodes-after-the-time-of-the-draft", took > C4_SECONDS * 1_000L - 1_500L && took < C4_SECONDS * 1_000L + 2_500L,
                    "after " + took + " ms, in the draft " + C4_SECONDS + " s, " + state());
        });

        // C-021 is up to the bot. C-631: he is gone, the draft is not
        hear(steps, "gapsmap-bot-leaves", 100_000L);
        until(steps, "bot-gone", 20_000L, client -> !online(client, ENEMY), client -> log("gapsmap: the bot is here " + online(client, ENEMY)));
        ask(steps, "gapsmap-the-draft-goes-to-another-admin-when-its-editor-is-gone", 3_000L, "csgo admin draft begin " + SECOND, "草稿 " + SECOND, "已创建");
        tell(steps, "csgo admin draft status", "校验");
        step(steps, 500L, client -> check("gapsmap-the-points-of-the-first-editor-are-in-it", line("草稿 " + SECOND, "校验") && !line("缺少 T 出生点") && !line("缺少 A 包点")
                && line("缺少 CT 出生点") && line("缺少 B 包点"), chat()));
        ask(steps, "gapsmap-the-second-editor-goes-on-with-it", 0L, "csgo admin draft spawn T", "T 出生点 +1（共 3");
        command(steps, 200L, "csgo admin close " + ROOM);
        until(steps, "match-over", 25_000L, client -> {
            if (!matchActive()) return true;
            refresh();
            return false;
        }, client -> log("gapsmap: " + state()));

        // C-087: he is back, without his things, and the record waits
        hear(steps, "gapsmap-bot-back", 90_000L);
        ask(steps, "gapsmap-scan-shows-the-record-that-waits", 0L, "csgo admin backup scan " + ENEMY, "待恢复", "RESTORE_PENDING");
        step(steps, 500L, client -> {
            archived = archived();
            check("gapsmap-scan-shows-everything", line(ENEMY, "备份扫描") && archived >= 0 && line("PDC owner") && line("内存 owner") && line("寄存") && !line("玩家离线") && !line("离线/未知"), chat());
        });
        ask(steps, "gapsmap-restore-gives-the-record-to-somebody-online", 0L, "csgo admin restore " + ENEMY, "已强制恢复", ENEMY);
        mark(steps, "gapsmap-restored");
        tell(steps, "csgo admin backup scan " + ENEMY, "历史份数");
        step(steps, 500L, client -> check("gapsmap-scan-counts-the-restored-record", line("待恢复: 无") && archived >= 0 && archived() == Math.min(10, archived + 1),
                "history " + archived + " -> " + archived() + ", " + chat()));
        hear(steps, "gapsmap-bot-done", 60_000L);

        // As it was
        command(steps, 200L, "csgo admin draft discard");
        command(steps, 500L, "csgo admin close " + ROOM);
        // The map first: the room of the command is kept beside it, and would be opened again
        command(steps, 1_000L, "csgo admin delete " + MAP);
        command(steps, 500L, "csgo admin delete " + SECOND);
        console(steps, 100L, "gamerule random_tick_speed 3");
        step(steps, 100L, client -> { clear(client, INSIDE); clear(client, OUTSIDE); });
        console(steps, 100L, "deop " + ENEMY);
        step(steps, 200L, client -> { forget(); times.remove("ticks"); });
        until(steps, "ticks-are-slow", 12_000L, client -> {
            if (ticks(3)) return true;
            if (again("ticks", 3_000L)) {
                forget();
                send(client, "gamerule random_tick_speed");
            }
            return false;
        }, client -> check("gapsmap-random-ticks-are-at-three-again", ticks(3), "gamerule random_tick_speed -> " + chat()));
        until(steps, "nothing-left", 10_000L, client -> {
            if (entry(MAP, true) == null && entry(ROOM, true) == null && entry(ROOM, false) == null && entry(SECOND, true) == null && published("selftest")) return true;
            refresh();
            return false;
        }, client -> check("gapsmap-no-map-draft-or-room-is-left", entry(MAP, true) == null && entry(ROOM, true) == null && entry(ROOM, false) == null && entry(SECOND, true) == null, listed()));
        mark(steps, "gapsmap-over");
        step(steps, 500L, client -> log("gapsmap took " + (now() - started) / 1_000L + " s"));
        return steps;
    }

    private static int archived() {
        for (String text : lines()) {
            Matcher found = Pattern.compile("历史份数: (\\d+)").matcher(text);
            if (found.find()) return Integer.parseInt(found.group(1));
        }
        return -1;
    }

    private static boolean cloud() { return !((List<?>) secret(C4ExplosionClient.class, null, "ACTIVE")).isEmpty(); }

    // ── The bot ──

    /** The server gives chests and the emerald to a client that does not listen on these channels. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void listens(boolean on, PacketType<?>... types) {
        for (PacketType<?> type : types) {
            if (on) {
                var handler = silent.remove(type);
                if (handler != null) ClientPlayNetworking.registerReceiver((CustomPacketPayload.Type) type.payloadType(), (ClientPlayNetworking.PlayPayloadHandler) handler);
            } else {
                var handler = ClientPlayNetworking.unregisterReceiver(type.getId());
                if (handler != null) silent.put(type, handler);
            }
            log((on ? "listens on " : "does not listen on ") + type.getId());
        }
    }

    private static String chest(Minecraft client) { return TaczClientAccess.screen(client) instanceof AbstractContainerScreen<?> chest ? chest.getTitle().getString() : ""; }

    private static String shown(Minecraft client) {
        Screen screen = TaczClientAccess.screen(client);
        return screen == null ? "no screen" : screen.getClass().getSimpleName() + " '" + screen.getTitle().getString() + "'";
    }

    private static ItemStack in(Minecraft client, int slot) {
        var menu = client.player.containerMenu;
        return slot < menu.slots.size() ? menu.getSlot(slot).getItem() : ItemStack.EMPTY;
    }

    private static void click(Minecraft client, int slot) {
        client.gameMode.handleContainerInput(client.player.containerMenu.containerId, slot, 0, ContainerInput.PICKUP, client.player);
    }

    private static int diamonds(Minecraft client) {
        int count = 0;
        for (int i = 0; i < client.player.getInventory().getContainerSize(); i++) {
            ItemStack stack = client.player.getInventory().getItem(i);
            if (stack.is(Items.DIAMOND)) count += stack.getCount();
        }
        return count;
    }

    private static boolean emerald(Minecraft client) { return client.player.getInventory().getItem(SHOP_SLOT).is(Items.EMERALD); }

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "gapsmap-bot-online");
        waitMark(steps, "gapsmap-op", 500_000L);
        sameBase(steps);
        step(steps, 0L, client -> started = now());
        // C-631: two spawns and a site
        // One that a broken run has left behind would have spawns already
        tell(steps, "csgo admin draft begin " + SECOND, "草稿", SECOND, "已创建");
        tell(steps, "csgo admin draft discard", "草稿已丢弃");
        ask(steps, "gapsmap-bot-begins-a-draft", 3_000L, "csgo admin draft begin " + SECOND, "草稿", SECOND, "已创建");
        tell(steps, "csgo admin draft spawn T", "T 出生点 +1（共 1");
        tell(steps, "csgo admin draft spawn T", "T 出生点 +1（共 2");
        tell(steps, "csgo admin draft point A", "已记录", "A");
        mark(steps, "gapsmap-bot-drafted");

        // C-020: no page of the match, so a chest
        hear(steps, "gapsmap-room1", 150_000L);
        join(steps, "join_ct");
        step(steps, 200L, client -> listens(false, ServerMessageCsgoMatchDetails.TYPE, ServerMessageCsgoRoom.TYPE));
        step(steps, 1_200L, client -> { just("rules"); send(client, "csgo rules"); });
        until(steps, "rules-chest", 15_000L, client -> {
            if (chest(client).contains("房间规则") && !in(client, 45).isEmpty()) return true;
            if (again("rules", 5_000L)) send(client, "csgo rules");
            return false;
        }, client -> check("gapsmap-bot-gets-the-rules-in-a-chest", chest(client).contains("房间规则") && in(client, 45).is(Items.ARROW), shown(client) + ", slot 45 " + in(client, 45)));
        mark(steps, "gapsmap-bot-rules-open");
        hear(steps, "gapsmap-closed", 30_000L);
        until(steps, "room1-gone", 10_000L, client -> {
            if (entry(ROOM, false) == null) return true;
            refresh();
            return false;
        }, client -> { });
        step(steps, 1_000L, client -> click(client, 45));
        until(steps, "hall-chest", 10_000L, client -> chest(client).contains("竞技大厅") && !in(client, 22).isEmpty(), client -> {
            check("gapsmap-bot-the-chest-of-the-hall-has-the-tutorial", chest(client).contains("竞技大厅") && in(client, 22).is(Items.KNOWLEDGE_BOOK) && in(client, 22).getHoverName().getString().contains("教程"),
                    shown(client) + ", slot 22 " + in(client, 22).getHoverName().getString());
            shot(client, "hall_chest");
        });
        step(steps, 500L, client -> { forget(); if (in(client, 22).is(Items.KNOWLEDGE_BOOK)) click(client, 22); });
        until(steps, "tutorial", 10_000L, client -> line("竞技大厅与基础操作") && line("下一页") && chest(client).isEmpty(), client -> check("gapsmap-bot-the-book-opens-the-first-page",
                lines().stream().anyMatch(text -> text.matches("(?s).*竞技大厅与基础操作.*\\[1/\\d+].*")) && line("打开竞技大厅，浏览房间") && line("/csgo leave") && line("下一页") && chest(client).isEmpty(),
                shown(client) + ", " + chat()));
        // The page names this command for the next one
        step(steps, 500L, client -> { forget(); send(client, "csgo help 2"); });
        step(steps, 2_000L, client -> {
            log("gapsmap: /csgo help 2 -> " + chat());
            if (!chest(client).isEmpty()) client.player.closeContainer();
            listens(true, ServerMessageCsgoMatchDetails.TYPE, ServerMessageCsgoRoom.TYPE);
        });
        mark(steps, "gapsmap-bot-read");

        // C-021: in the match his client falls silent, and with the next round he is one who has nothing to press
        hear(steps, "gapsmap-room2", 60_000L);
        join(steps, "join_ct");
        act(steps, 1_000L, "ready", "");
        mark(steps, "gapsmap-bot-ready");
        step(steps, 0L, client -> had = false);
        until(steps, "bot-r1", 110_000L, client -> {
            had |= matchActive() && emerald(client);
            if (at(1, "LIVE")) return true;
            if (!matchActive() && again("ready", 6_000L)) arenaAction("ready", "");
            refresh();
            return false;
        }, client -> log("gapsmap: an emerald in warm-up and freeze time " + had + ", " + state()));
        step(steps, 200L, client -> listens(false, ServerMessageCsgoMatchDetails.TYPE));
        phase(steps, 2, "FREEZE", 110_000L);
        until(steps, "emerald", 10_000L, TaczDevGapsMap::emerald, client -> {
            check("gapsmap-bot-gets-the-emerald-without-the-pages-of-the-match", !had && emerald(client), "slot 9: with the pages " + (had ? "an emerald" : "none") + ", without them "
                    + client.player.getInventory().getItem(SHOP_SLOT).getHoverName().getString() + ", " + state());
            forget();
            arenaSelect(client, SHOP_SLOT);
            times.remove("use");
        });
        step(steps, 500L, client -> { });
        until(steps, "shop-chest", 10_000L, client -> {
            if (chest(client).contains("[购买]")) return true;
            if (emerald(client) && again("use", 3_000L)) client.gameMode.useItem(client.player, InteractionHand.MAIN_HAND);
            return false;
        }, client -> {
            check("gapsmap-bot-the-emerald-opens-the-shop", chest(client).contains("[购买]") && !in(client, 9).isEmpty(), shown(client) + ", " + state() + ", " + chat());
            shot(client, "shop_chest");
            clicked = 9;
            forget();
        });
        // The pistols: one of them he can pay and does not have
        until(steps, "bought", 12_000L, client -> {
            if (line("[商店] 已购买")) return true;
            if (chest(client).contains("[购买]") && clicked < 18 && again("buy", 1_000L)) click(client, clicked++);
            return false;
        }, client -> {
            check("gapsmap-bot-buys-in-the-chest", line("[商店] 已购买"), "slots 9 to " + (clicked - 1) + ", " + chat());
            if (!chest(client).isEmpty()) client.player.closeContainer();
            listens(true, ServerMessageCsgoMatchDetails.TYPE);
        });

        // C-087 and C-631: he loses the line
        ask(steps, "gapsmap-bot-edits-a-map", 0L, "csgo admin edit " + SECOND, "已锁定地图", SECOND);
        mark(steps, "gapsmap-bot-leaves");
        step(steps, 300L, client -> backAfter(60));
        goOffline(steps, true, 30_000L);
        step(steps, 1_000L, client -> {
            silent.clear();
            check("gapsmap-bot-comes-back-without-his-things", !matchActive() && diamonds(client) == 0, "diamonds " + diamonds(client) + ", " + state());
        });
        mark(steps, "gapsmap-bot-back");
        hear(steps, "gapsmap-restored", 60_000L);
        until(steps, "things", 10_000L, client -> diamonds(client) == OWN, client -> { });
        step(steps, 1_000L, client -> check("gapsmap-bot-has-his-things-after-the-restore", diamonds(client) == OWN && client.player.getInventory().getItem(KNIFE_SLOT).isEmpty() && !client.player.isSpectator(),
                "diamonds " + diamonds(client) + ", slot 3 " + client.player.getInventory().getItem(KNIFE_SLOT) + ", spectator " + client.player.isSpectator()));
        ask(steps, "gapsmap-bot-has-no-draft-any-more", 0L, "csgo admin draft spawn T", "你没有进行中的草稿");
        ask(steps, "gapsmap-bot-does-not-get-it-back-while-the-other-one-is-there", 0L, "csgo admin draft begin " + SECOND, "正被", HOST, "编辑");
        // Else the server would not look after him the next time he comes back
        tell(steps, "csgo admin edit confirm", "地图编辑已确认保存");
        mark(steps, "gapsmap-bot-done");
        hear(steps, "gapsmap-over", 60_000L);
        console(steps, 100L, "clear " + ENEMY);
        console(steps, 100L, "gamerule random_tick_speed 3");
        console(steps, 100L, "deop " + ENEMY);
        return steps;
    }
}
