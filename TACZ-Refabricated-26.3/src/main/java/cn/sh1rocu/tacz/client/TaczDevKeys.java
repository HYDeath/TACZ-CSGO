package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.mojang.blaze3d.platform.InputConstants;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.client.input.TaczKeys;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.csgo.client.CsgoBuyKey;
import com.tacz.guns.csgo.client.CsgoBuyScreen;
import com.tacz.guns.csgo.client.CsgoLobbyKey;
import com.tacz.guns.csgo.client.CsgoLobbyScreen;
import com.tacz.guns.csgo.client.CsgoRadio;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BiPredicate;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/** Other mods on our keys, and the maps of others in a match. One against one with their jars in run/mods. Roles keys and botkeys. */
final class TaczDevKeys {
    private static final String ROOM = "keysroom";
    private static String xaero;

    private TaczDevKeys() {}

    /** The key that is held together with another one; its bit is not the same in both versions of the game. */
    enum Held {
        SHIFT, CTRL, ALT;

        int bit() {
            for (int bit = 1; bit < 1 << 16; bit <<= 1) {
                var event = new net.minecraft.client.input.KeyEvent(0, 0, bit);
                if (this == SHIFT && event.hasShiftDown() || this == CTRL && event.hasControlDown() || this == ALT && event.hasAltDown()) return bit;
            }
            return 0;
        }
    }

    private static boolean has(String mod) { return FabricLoader.getInstance().isModLoaded(mod); }

    static String screen(Minecraft client) {
        var screen = TaczClientAccess.screen(client);
        return screen == null ? "none" : screen.getClass().getName();
    }

    /** Who else is on this key. */
    private static String others(Minecraft client, KeyMapping ours) {
        InputConstants.Key key = KeyMappingHelper.getBoundKeyOf(ours);
        return String.join(", ", Arrays.stream(client.options.keyMappings).filter(mapping -> mapping != ours && KeyMappingHelper.getBoundKeyOf(mapping).equals(key)).map(KeyMapping::getName).toList());
    }

    private static List<String> said = List.of();
    private static int pinged;

    private static com.tacz.guns.csgo.client.hud.RadialMenu wheel() { return (com.tacz.guns.csgo.client.hud.RadialMenu) secret(CsgoRadio.class, null, "MENU"); }

    private static List<String> radioLines() {
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < 16; i++) lines.add(net.minecraft.locale.Language.getInstance().getOrDefault("tacz.csgo.radio." + i));
        return lines;
    }

    private static void press(Minecraft client, InputConstants.Key key, int modifiers) {
        TaczDevFire.system(client, key.getValue(), TaczKeys.PRESS, modifiers);
        TaczDevFire.system(client, key.getValue(), TaczKeys.RELEASE, modifiers);
    }

    /** Presses it, and looks a moment later and once more after another second: pages of others come late. */
    private static void press(List<Step> steps, String name, java.util.function.Function<Minecraft, InputConstants.Key> key, int modifiers, BiPredicate<Minecraft, String> right) {
        String[] first = {""};
        steps.add(new Step(400L, client -> press(client, key.apply(client), modifiers)));
        steps.add(new Step(700L, client -> first[0] = screen(client)));
        steps.add(new Step(1_000L, client -> {
            String now = screen(client);
            check("keys-" + name, right.test(client, first[0]) && right.test(client, now), first[0] + ", a second later " + now);
        }));
    }

    private static void press(List<Step> steps, String name, KeyMapping mapping, int modifiers, BiPredicate<Minecraft, String> right) {
        press(steps, name, client -> KeyMappingHelper.getBoundKeyOf(mapping), modifiers, right);
    }

    private static void close(List<Step> steps) { steps.add(new Step(100L, client -> TaczClientAccess.setScreen(client, null))); }

    /** Outside of a match: B is nothing of ours and the server hears nothing of it, M only when nobody else has it. */
    private static void outside(List<Step> steps, String when) {
        steps.add(new Step(0L, client -> secretMessage("")));
        press(steps, "b-" + when + "-is-theirs", CsgoBuyKey.BUY_KEY, 0, (client, screen) -> !screen.startsWith("com.tacz.") && (!has("nekovideomod") && !has("xaerominimap") || !none(screen)));
        steps.add(new Step(0L, client -> {
            shot(client, "b_" + when);
            check("keys-b-" + when + "-sends-nothing", com.tacz.guns.csgo.client.CsgoBuyClientState.message().isEmpty(), com.tacz.guns.csgo.client.CsgoBuyClientState.message());
        }));
        close(steps);
        press(steps, "m-" + when, CsgoLobbyKey.OPEN_KEY, 0, (client, screen) -> {
            boolean shared = Arrays.stream(others(client, CsgoLobbyKey.OPEN_KEY).split(", ")).anyMatch(name -> !name.isEmpty() && !name.startsWith("key.nekovideo."));
            // JourneyMap has its small map go and come with it, without a page
            return shared ? !screen.startsWith("com.tacz.") && (has("journeymap") || !none(screen)) : screen.equals(CsgoLobbyScreen.class.getName());
        });
        steps.add(new Step(0L, client -> shot(client, "m_" + when)));
        close(steps);
    }

    private static void secretMessage(String text) {
        try {
            var field = com.tacz.guns.csgo.client.CsgoBuyClientState.class.getDeclaredField("message");
            field.setAccessible(true);
            field.set(null, text);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    private static boolean none(String screen) { return screen.equals("none"); }

    // ── The maps of others ──

    private static Object call(String type, Object on, String method) {
        try {
            var found = Class.forName(type).getMethod(method);
            return found.invoke(on);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(type + "." + method, error);
        }
    }

    /** What the other maps may do now: V for VoxelMap, J for JourneyMap, m for the map, p for players. */
    private static String may() {
        String may = "";
        if (has("voxelmap")) {
            Object voxelMap = call("com.mamiyaotaru.voxelmap.VoxelConstants", null, "getVoxelMapInstance");
            Object map = call("com.mamiyaotaru.voxelmap.VoxelMap", voxelMap, "getMapOptions");
            Object radar = call("com.mamiyaotaru.voxelmap.VoxelMap", voxelMap, "getRadarOptions");
            may += "V" + ((boolean) secret(map.getClass(), map, "minimapAllowed") ? "m" : "") + ((boolean) secret(radar.getClass(), radar, "radarPlayersAllowed") ? "p" : "");
        }
        if (has("journeymap")) {
            Object states = call("journeymap.client.JourneymapClient", call("journeymap.client.JourneymapClient", null, "getInstance"), "getStateHandler");
            may += "J" + ((boolean) secret(states.getClass(), states, "minimapEnabled") ? "m" : "") + (players() ? "p" : "");
        }
        return may;
    }

    private static boolean players() {
        try {
            Class<?> feature = Class.forName("journeymap.client.feature.Feature");
            Object manager = call("journeymap.client.feature.FeatureManager", null, "getInstance");
            return (boolean) manager.getClass().getMethod("isAllowed", feature).invoke(manager, feature.getField("RadarPlayers").get(null));
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    private static void maps(List<Step> steps, long delay, String name, boolean map, boolean players) {
        steps.add(new Step(delay, client -> {
            String right = (has("voxelmap") ? "V" + (map ? "m" : "") + (players ? "p" : "") : "") + (has("journeymap") ? "J" + (map ? "m" : "") + (players ? "p" : "") : "");
            check("keys-maps-" + name, may().equals(right), may() + ", wanted " + right);
            shot(client, "maps_" + name);
        }));
    }

    private static String files() {
        StringBuilder all = new StringBuilder();
        for (String folder : new String[]{"config/xaero", "xaero/minimap", "config/xaerominimap.txt"}) {
            Path path = Path.of(folder);
            if (!Files.exists(path)) continue;
            try (var tree = Files.walk(path)) {
                for (Path file : tree.filter(Files::isRegularFile).filter(file -> !file.toString().endsWith(".zip")).sorted().toList())
                    all.append(file).append(' ').append(Arrays.hashCode(Files.readAllBytes(file))).append("; ");
            } catch (IOException error) {
                throw new IllegalStateException(error);
            }
        }
        return all.toString();
    }

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        waitMark(steps, "botkeys-online", 400_000L);
        steps.add(new Step(200L, client -> {
            log("on B: " + others(client, CsgoBuyKey.BUY_KEY) + "; on M: " + others(client, CsgoLobbyKey.OPEN_KEY));
            TaczClientAccess.setScreen(client, null);
        }));
        maps(steps, 500L, "before", true, true);
        outside(steps, "before");
        steps.add(new Step(100L, client -> client.player.connection.sendCommand("csgo gui")));
        steps.add(new Step(1_500L, client -> check("keys-csgo-gui-opens-the-lobby", screen(client).equals(CsgoLobbyScreen.class.getName()), screen(client))));
        close(steps);

        // A room that waits: the server says so to the client, and also when it is left by a command.
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|4|0|false|true|true|selftest");
        steps.add(new Step(1_500L, client -> TaczClientAccess.setScreen(client, null)));
        press(steps, "m-in-a-room-is-its-page", CsgoLobbyKey.OPEN_KEY, 0, (client, screen) -> screen.equals(CsgoLobbyScreen.class.getName()));
        close(steps);
        command(steps, 300L, "csgo leave");
        steps.add(new Step(2_500L, client -> TaczClientAccess.setScreen(client, null)));
        outside(steps, "after-leaving-a-room");
        command(steps, 100L, "csgo admin close " + ROOM);

        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|4|0|false|true|true|selftest");
        act(steps, 1_500L, "team_t", "");
        openRules(steps);
        ruleClicks(steps, "准备时间", true, true, 6);
        ruleClicks(steps, "回合时间", true, true, 5);
        steps.add(new Step(1_700L, client -> client.player.closeContainer()));
        mark(steps, "keys-room");
        waitMark(steps, "botkeys-ready", 90_000L);
        steps.add(waitPhase(1, "FREEZE", 90_000L));
        steps.add(new Step(1_500L, client -> { TaczClientAccess.setScreen(client, null); xaero = files(); log("files of Xaero: " + xaero); }));
        maps(steps, 1_000L, "in-the-match", false, false);

        String buy = CsgoBuyScreen.class.getName();
        String page = CsgoLobbyScreen.class.getName();
        press(steps, "b-is-the-buy-menu", CsgoBuyKey.BUY_KEY, 0, (client, screen) -> screen.equals(buy));
        steps.add(new Step(0L, client -> shot(client, "b_in_the_match")));
        press(steps, "b-closes-it", CsgoBuyKey.BUY_KEY, 0, (client, screen) -> none(screen));
        press(steps, "b-again", CsgoBuyKey.BUY_KEY, 0, (client, screen) -> screen.equals(buy));
        // Closes it and opens it once more, within one tick.
        steps.add(new Step(300L, client -> { for (int i = 0; i < 2; i++) press(client, KeyMappingHelper.getBoundKeyOf(CsgoBuyKey.BUY_KEY), 0); }));
        steps.add(new Step(900L, client -> check("keys-b-b-closes-and-opens", screen(client).equals(buy), screen(client))));
        close(steps);
        // Held for a while: the menu opens once and stays.
        steps.add(new Step(400L, client -> {
            int key = KeyMappingHelper.getBoundKeyOf(CsgoBuyKey.BUY_KEY).getValue();
            TaczDevFire.system(client, key, TaczKeys.PRESS, 0);
            for (int i = 0; i < 8; i++) TaczDevFire.system(client, key, -1, 0);
        }));
        steps.add(new Step(600L, client -> {
            int key = KeyMappingHelper.getBoundKeyOf(CsgoBuyKey.BUY_KEY).getValue();
            for (int i = 0; i < 8; i++) TaczDevFire.system(client, key, -1, 0);
            TaczDevFire.system(client, key, TaczKeys.RELEASE, 0);
        }));
        steps.add(new Step(600L, client -> check("keys-b-held", screen(client).equals(buy), screen(client))));
        close(steps);
        for (Held held : new Held[]{Held.SHIFT, Held.CTRL}) {
            press(steps, held + "-b-is-the-buy-menu", CsgoBuyKey.BUY_KEY, held.bit(), (client, screen) -> screen.equals(buy));
            close(steps);
        }
        press(steps, "alt-b-is-not-ours", CsgoBuyKey.BUY_KEY, Held.ALT.bit(), (client, screen) -> !screen.equals(buy));
        close(steps);
        press(steps, "m-is-the-match-page", CsgoLobbyKey.OPEN_KEY, 0, (client, screen) -> screen.equals(page));
        steps.add(new Step(0L, client -> shot(client, "m_in_the_match")));
        close(steps);
        for (Held held : new Held[]{Held.SHIFT, Held.CTRL}) {
            press(steps, held + "-m-is-the-match-page", CsgoLobbyKey.OPEN_KEY, held.bit(), (client, screen) -> screen.equals(page));
            close(steps);
        }
        press(steps, "alt-m-is-not-ours", CsgoLobbyKey.OPEN_KEY, Held.ALT.bit(), (client, screen) -> !screen.equals(page));
        // The big map of the other mod, open in the match: the enemy may not be on it.
        steps.add(new Step(1_500L, client -> {
            for (var other : client.level.players()) {
                if (other != client.player) com.tacz.guns.GunMod.LOGGER.info("[SELF-CHECK] on the big map: {} is {} east and {} south of me", other.getName().getString(), Math.round(other.getX() - client.player.getX()), Math.round(other.getZ() - client.player.getZ()));
            }
            shot(client, "map_of_theirs_in_the_match");
        }));
        close(steps);
        press(steps, "e-opens-nothing", client -> KeyMappingHelper.getBoundKeyOf(client.options.keyInventory), 0, (client, screen) -> none(screen));
        press(steps, "q-opens-nothing", client -> KeyMappingHelper.getBoundKeyOf(client.options.keyDrop), 0, (client, screen) -> none(screen));
        for (int i = 0; i < 9; i++) {
            int slot = i;
            press(steps, (i + 1) + "-opens-nothing", client -> KeyMappingHelper.getBoundKeyOf(client.options.keyHotbarSlots[slot]), 0, (client, screen) -> none(screen));
        }
        press(steps, "0-opens-nothing", com.tacz.guns.csgo.client.CsgoWeaponKeys.FIRE_KEY, 0, (client, screen) -> none(screen));
        // The radio: held, the mouse to the right, let go; then a short press. The key goes the way of a real one, the mouse does not.
        steps.add(new Step(300L, client -> {
            said = radioLines().stream().filter(TaczDevSelfCheck::heard).toList();
            TaczDevFire.system(client, KeyMappingHelper.getBoundKeyOf(CsgoRadio.KEY).getValue(), TaczKeys.PRESS, 0);
        }));
        steps.add(new Step(400L, client -> {
            CsgoRadio.steers(200.0, 0.0);
            check("keys-z-opens-the-radio", wheel().isOpen() && wheel().chosen() >= 0 && none(screen(client)), "open " + wheel().isOpen() + ", field " + wheel().chosen() + ", page " + screen(client));
            shot(client, "z_radio");
        }));
        steps.add(new Step(300L, client -> TaczDevFire.system(client, KeyMappingHelper.getBoundKeyOf(CsgoRadio.KEY).getValue(), TaczKeys.RELEASE, 0)));
        // Nothing can be marked in the sky
        steps.add(new Step(0L, client -> client.player.setXRot(40.0f)));
        steps.add(new Step(1_200L, client -> {
            List<String> now = radioLines().stream().filter(line -> heard(line) && !said.contains(line)).toList();
            check("keys-z-let-go-says-the-line", now.size() == 1 && !wheel().isOpen(), now + ", open " + wheel().isOpen());
            pinged = ((java.util.Map<?, ?>) secret(com.tacz.guns.csgo.client.CsgoPings.class, null, "PINGS")).size();
            press(client, KeyMappingHelper.getBoundKeyOf(CsgoRadio.KEY), 0);
        }));
        steps.add(new Step(1_000L, client -> {
            int now = ((java.util.Map<?, ?>) secret(com.tacz.guns.csgo.client.CsgoPings.class, null, "PINGS")).size();
            check("keys-z-tapped-pings", now > pinged && !wheel().isOpen(), pinged + " -> " + now);
        }));
        // Within one tick and in this order: the pistol comes up, falls down, and the knife stays in the hand.
        steps.add(new Step(300L, client -> {
            for (int slot : new int[]{2, 1}) press(client, KeyMappingHelper.getBoundKeyOf(client.options.keyHotbarSlots[slot]), 0);
            press(client, KeyMappingHelper.getBoundKeyOf(client.options.keyDrop), 0);
            press(client, KeyMappingHelper.getBoundKeyOf(client.options.keyHotbarSlots[2]), 0);
        }));
        steps.add(new Step(1_200L, client -> {
            var inventory = client.player.getInventory();
            check("keys-2-q-3-drops-the-pistol", inventory.getItem(1).isEmpty() && !inventory.getItem(2).isEmpty() && inventory.getSelectedSlot() == 2,
                    "pistol " + inventory.getItem(1).getHoverName().getString() + ", knife " + inventory.getItem(2).getHoverName().getString() + ", in the hand " + (inventory.getSelectedSlot() + 1));
        }));
        // A key that is not ours is not taken away.
        steps.add(new Step(200L, client -> {
            KeyMapping free = Arrays.stream(client.options.keyMappings).filter(mapping -> mapping.getName().contains("xaero") && !KeyMappingHelper.getBoundKeyOf(mapping).equals(InputConstants.UNKNOWN)
                    && Arrays.stream(client.options.keyMappings).filter(other -> KeyMappingHelper.getBoundKeyOf(other).equals(KeyMappingHelper.getBoundKeyOf(mapping))).count() == 1).findFirst().orElse(null);
            if (free == null) return;
            TaczDevFire.system(client, KeyMappingHelper.getBoundKeyOf(free).getValue(), TaczKeys.PRESS, 0);
            check("keys-others-are-still-heard", free.isDown(), free.getName() + " on " + KeyMappingHelper.getBoundKeyOf(free).getName());
            TaczDevFire.system(client, KeyMappingHelper.getBoundKeyOf(free).getValue(), TaczKeys.RELEASE, 0);
            check("keys-others-hear-the-release", !free.isDown(), free.getName());
        }));
        close(steps);

        steps.add(new Step(300L, client -> { TaczClientAccess.setScreen(client, null); RenderConfig.CS2_RADAR.set(RenderConfig.Cs2Radar.OWN_MINIMAP); }));
        maps(steps, 1_500L, "own-minimap", true, false);
        steps.add(new Step(100L, client -> RenderConfig.CS2_RADAR.set(RenderConfig.Cs2Radar.CS2)));
        maps(steps, 1_500L, "our-radar-again", false, false);
        steps.add(new Step(0L, client -> backAfter(60)));
        goOffline(steps, true, 1_000L);
        steps.add(new Step(2_500L, client -> { }, "keys-back-in-the-match", client -> matchActive(), 20_000L, null));
        maps(steps, 2_000L, "after-a-reconnect", false, false);
        command(steps, 200L, "csgo leave");
        mark(steps, "keys-end");
        console(steps, 1_000L, "csgo admin close " + ROOM);
        steps.add(new Step(0L, client -> { }, "keys-match-is-over", client -> !matchActive(), 20_000L, null));
        maps(steps, 1_500L, "after", true, true);
        steps.add(new Step(100L, client -> { String now = files(); check("keys-files-of-xaero-are-the-same", now.equals(xaero), now); }));
        // The end page is away like for a player, with Esc.
        steps.add(new Step(100L, client -> { if (TaczClientAccess.screen(client) instanceof com.tacz.guns.csgo.client.CsgoMatchEndScreen end) end.onClose(); }));
        outside(steps, "after");
        return steps;
    }

    static List<Step> guestSteps() {
        List<Step> steps = new ArrayList<>();
        mark(steps, "botkeys-online");
        waitMark(steps, "keys-room", 400_000L);
        act(steps, 1_000L, "join_ct", ROOM);
        act(steps, 2_000L, "ready", "");
        mark(steps, "botkeys-ready");
        waitMark(steps, "keys-end", 300_000L);
        return steps;
    }
}
