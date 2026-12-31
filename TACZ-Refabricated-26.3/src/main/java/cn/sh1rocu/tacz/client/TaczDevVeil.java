package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.client.bridge.Cs2FlashOverlay;
import com.tacz.guns.client.bridge.FireVisualStore;
import com.tacz.guns.client.bridge.SmokeVisualStore;
import com.tacz.guns.config.client.RenderConfig;
import net.minecraft.client.GraphicsPreset;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ParticleStatus;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static cn.sh1rocu.tacz.client.TaczDevRounds.*;
import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * A smoke hides, whatever the player switches off: roles veil and botveil, first outside of a match, then in one. The
 * server needs MapTest, which starts smokes at a place. Behind each smoke stand a magenta wall and the other player.
 */
final class TaczDevVeil {
    private static final String MOLOTOV = "lrtactical:molotov";
    private static final String FLASH = "lrtactical:flash_grenade";
    private static final double X = -9.5;
    private static final double SEEN = -8.0;
    private static final double BEHIND = 5.5;
    /** What is switched off. */
    private static final String[] LOOKS = {"all", "decreased", "minimal", "nothing", "fabulous"};
    private static boolean blinded;

    private TaczDevVeil() {}

    private static void look(Minecraft client, String look) {
        var options = client.options;
        options.applyGraphicsPreset(look.equals("nothing") ? GraphicsPreset.FAST : look.equals("fabulous") ? GraphicsPreset.FABULOUS : GraphicsPreset.FANCY);
        options.renderDistance().set(look.equals("nothing") ? 2 : 8);
        options.particles().set(look.equals("all") || look.equals("fabulous") ? ParticleStatus.ALL : look.equals("decreased") ? ParticleStatus.DECREASED : ParticleStatus.MINIMAL);
        RenderConfig.CS2_EFFECTS_HIGH.set(!look.equals("nothing"));
        log("look " + look + ": particles " + options.particles().get() + ", graphics " + options.graphicsPreset().get() + ", clear glass " + options.improvedTransparency().get()
                + ", sees " + options.renderDistance().get() + " chunks, effects " + RenderConfig.CS2_EFFECTS_HIGH.get());
    }

    private static void smoke(List<Step> steps, double x, double z) {
        step(steps, 250L, client -> consoleNow(String.format(Locale.ROOT, "maptest smoke %d %d %d 1600", (int) Math.floor(baseX + x), baseY, (int) Math.floor(baseZ + z))));
    }

    private static boolean sees(Minecraft client) { return player(client, ENEMY) != null; }

    /** One round of all looks, from outside and from inside of the smoke. */
    private static void looks(List<Step> steps, String where) {
        step(steps, 0L, client -> look(client, "all"));
        put(steps, HOST, X, 0, SEEN, 0, 0);
        put(steps, ENEMY, X, 0, BEHIND, 180, 0);
        step(steps, 3_000L, client -> {
            check("veil-" + where + "-without-smoke-he-is-there", sees(client) && SmokeVisualStore.known() == 0, "there " + sees(client) + ", smokes " + SmokeVisualStore.known());
            shot(client, where + "_none_front");
        });
        smoke(steps, X, 0.0);
        step(steps, 3_000L, client -> { });
        for (String look : LOOKS) {
            step(steps, 200L, client -> look(client, look));
            step(steps, 3_500L, client -> {
                check("veil-" + where + "-" + look + "-the-server-hides-him", !sees(client) && SmokeVisualStore.known() == 1, "there " + sees(client) + ", smokes " + SmokeVisualStore.known());
                shot(client, where + "_" + look + "_front");
            });
            put(steps, HOST, X, 0, 0.0, 0, 0);
            step(steps, 1_500L, client -> {
                check("veil-" + where + "-" + look + "-inside", SmokeVisualStore.obscured() && !sees(client), "in the smoke " + SmokeVisualStore.obscured() + ", there " + sees(client));
                shot(client, where + "_" + look + "_inside");
            });
            put(steps, HOST, X, 0, SEEN, 0, 0);
        }
        step(steps, 200L, client -> look(client, "minimal"));
        // The thirteenth and more: the first one stays
        for (int i = 0; i < 12; i++) smoke(steps, 2.0 + 4.0 * (i % 4), -10.0 + 8.0 * (i / 4));
        step(steps, 2_500L, client -> {
            check("veil-" + where + "-thirteen-smokes", SmokeVisualStore.known() == 13 && !sees(client), SmokeVisualStore.known() + " smokes, there " + sees(client));
            shot(client, where + "_thirteen_front");
        });
        console(steps, 0L, "maptest smokes");
    }

    /** A pack in which the smoke is transparent. */
    private static void cheat(Minecraft client) {
        try {
            Path pack = client.gameDirectory.toPath().resolve("resourcepacks/cheat");
            Path picture = pack.resolve("assets/tacz/textures/misc/cs_smoke_puffs.png");
            Files.createDirectories(picture.getParent());
            Files.writeString(pack.resolve("pack.mcmeta"), "{\"pack\":{\"description\":\"cheat\",\"pack_format\":88,\"min_format\":1,\"max_format\":9999}}");
            javax.imageio.ImageIO.write(new BufferedImage(512, 256, BufferedImage.TYPE_INT_ARGB), "png", picture.toFile());
        } catch (java.io.IOException error) {
            check("veil-cheat-pack", false, String.valueOf(error));
        }
        var packs = client.getResourcePackRepository();
        packs.reload();
        boolean on = packs.addPack("file/cheat");
        loaded = false;
        client.reloadResourcePacks().thenRun(() -> loaded = true);
        check("veil-the-cheat-pack-is-on", on && packs.getSelectedIds().contains("file/cheat"), String.valueOf(packs.getSelectedIds()));
    }

    private static volatile boolean loaded;

    private static boolean transparent(Minecraft client) {
        try (var in = client.getResourceManager().open(net.minecraft.resources.Identifier.fromNamespaceAndPath("tacz", "textures/misc/cs_smoke_puffs.png"))) {
            return (javax.imageio.ImageIO.read(in).getRGB(64, 64) >>> 24) == 0;
        } catch (java.io.IOException error) {
            return false;
        }
    }

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        prepare(steps, "veil", new String[]{"botveil"}, new String[]{ENEMY}, new double[][]{{X, 0, BEHIND}});
        step(steps, 300L, client -> client.player.connection.sendCommand("fill " + (baseX - 14) + " " + baseY + " " + (baseZ + 8) + " " + (baseX - 5) + " " + (baseY + 3) + " " + (baseZ + 8) + " minecraft:magenta_concrete"));
        step(steps, 300L, client -> client.player.connection.sendCommand("time set noon"));
        looks(steps, "outside");
        // The match begins without them
        console(steps, 200L, "maptest smokes end");
        create(steps, "DEFUSAL", 13, 0);
        TaczDevRooms.rules(steps, "veil-rules", new Object[][]{{"warmup", 0}, {"round-time", 1800}, {"start-money", 16000}});
        mark(steps, "veil-room");
        waitMark(steps, "veil-ready", 90_000L);
        hostStart(steps, "veil-runs");
        phase(steps, 1, "FREEZE");
        act(steps, 1_500L, "buy_item", MOLOTOV);
        act(steps, 700L, "buy_item", FLASH);
        phase(steps, 1, "LIVE");
        looks(steps, "match");

        // Fire and flash with nothing of the particles, seen from the same place
        console(steps, 300L, "maptest smokes end");
        put(steps, HOST, X, 0, SEEN, 0, 0);
        put(steps, ENEMY, 12.5, 0, 12.5, 180, 0);
        step(steps, 500L, client -> { look(client, "nothing"); arenaSelect(client, throwableSlot(client, MOLOTOV)); client.player.setYRot(0.0f); client.player.setXRot(25.0f); });
        step(steps, 1_600L, client -> { client.player.setYRot(0.0f); client.player.setXRot(25.0f); check("veil-molotov-thrown", throwHeld(client), "slot " + client.player.getInventory().getSelectedSlot()); });
        when(steps, "veil-it-burns", client -> FireVisualStore.fires() > 0, 10_000L, client -> client.player.setXRot(8.0f));
        put(steps, HOST, X, 0, SEEN - 5.0, 0, 8); // it burns him, too
        step(steps, 1_500L, client -> { check("veil-the-fire-is-seen", FireVisualStore.flames() >= 5, FireVisualStore.flames() + " flames"); shot(client, "match_nothing_fire"); });
        step(steps, 9_000L, client -> { arenaSelect(client, throwableSlot(client, FLASH)); client.player.setXRot(30.0f); });
        step(steps, 1_600L, client -> { client.player.setXRot(30.0f); check("veil-flash-thrown", throwHeld(client), "slot " + client.player.getInventory().getSelectedSlot()); blinded = false; });
        steps.add(new Step(0L, client -> { check("veil-the-flash-blinds", blinded, "blinded " + blinded); shot(client, "match_nothing_flash"); }, "veil-flash", client -> { client.player.setXRot(20.0f); return blinded = Cs2FlashOverlay.blocking(); }, 6_000L, null));

        // Somebody who cheats
        smoke(steps, X, 0.0);
        put(steps, HOST, X, 0, SEEN, 0, 0);
        put(steps, ENEMY, X, 0, BEHIND, 180, 0);
        step(steps, 6_000L, client -> { look(client, "all"); cheat(client); });
        when(steps, "veil-packs-loaded", client -> loaded, 90_000L, client -> { });
        step(steps, 3_000L, client -> {
            check("veil-the-cheat-pack-has-the-transparent-one", transparent(client), "");
            check("veil-cheat-the-server-hides-him", !sees(client) && SmokeVisualStore.known() == 1, "there " + sees(client) + ", smokes " + SmokeVisualStore.known());
            shot(client, "match_cheat_front");
        });
        step(steps, 1_000L, client -> client.getResourcePackRepository().removePack("file/cheat"));

        // So many that a place is full: both sides end the same ones
        for (int i = 0; i < 44; i++) smoke(steps, -14.0 + 4.0 * (i % 8), -14.0 + 5.0 * (i / 8));
        step(steps, 2_000L, client -> check("veil-forty-side-by-side", SmokeVisualStore.known() == 40, SmokeVisualStore.known() + " smokes"));
        console(steps, 0L, "maptest smokes");
        step(steps, 1_000L, client -> look(client, "all"));
        command(steps, 500L, "csgo admin close " + ROOM);
        mark(steps, "veil-over");
        when(steps, "veil-host-out", client -> !matchActive(), 40_000L, client -> { });
        step(steps, 2_000L, client -> check("veil-no-smoke-of-the-match-is-left", SmokeVisualStore.known() == 0, SmokeVisualStore.known() + " smokes"));
        return steps;
    }

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        arrive(steps, "botveil", "veil");
        waitMark(steps, "veil-room", 400_000L);
        sit(steps, "join_ct");
        mark(steps, "veil-ready");
        waitMark(steps, "veil-over", 700_000L);
        return steps;
    }
}
