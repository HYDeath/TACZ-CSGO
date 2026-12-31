package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.mojang.blaze3d.platform.InputConstants;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.entity.ShootResult;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.client.bridge.Cs2FlashOverlay;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.client.event.Cs2Spread;
import com.tacz.guns.client.event.RenderCrosshairEvent;
import com.tacz.guns.client.input.AimKey;
import com.tacz.guns.client.sound.GunSoundInstance;
import com.tacz.guns.client.sound.HitSounds;
import com.tacz.guns.client.sound.SoundPlayManager;
import com.tacz.guns.compat.lrtactical.ThrowableCompatClient;
import com.tacz.guns.csgo.client.CsgoBuyClientState;
import com.tacz.guns.csgo.client.CsgoBuyScreen;
import com.tacz.guns.csgo.client.CsgoHurtFrom;
import com.tacz.guns.csgo.client.CsgoMatchDetails;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.csgo.client.CsgoMatchMessages;
import com.tacz.guns.csgo.client.CsgoMates;
import com.tacz.guns.csgo.client.CsgoPage;
import com.tacz.guns.csgo.client.CsgoRadar;
import com.tacz.guns.csgo.client.CsgoSilencer;
import com.tacz.guns.csgo.client.CsgoWatchHud;
import com.tacz.guns.csgo.client.CsgoWeaponKeys;
import com.tacz.guns.csgo.client.hud.Line;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/** Two against one: the silencer, asking for a gun, the health of the mates, the view of the killer. Roles more, matemore1 and botmore. */
final class TaczDevMore {
    private static final String ROOM = "moreroom";
    private static final String HOST = "TaczSelfCheck";
    private static final String MATE = TaczDevSelfCheck.mate("matemore1");
    private static final String ENEMY = "TaczBot";
    private static final String[] OTHERS = {"matemore1", "botmore"};
    private static final String DEAGLE = "cs2_wt:deagle";
    private static final String HE = "lrtactical:m67";
    private static final String FLASH = "lrtactical:flash_grenade";

    private static long since;
    private static long marked;
    private static Vec3 place;
    private static double closed;
    private static int trails;
    private static int before;

    private TaczDevMore() {}

    private static Player player(Minecraft client, String name) {
        for (Player other : client.level.players()) if (other.getScoreboardName().equals(name)) return other;
        return null;
    }

    private static Vec3 way(Minecraft client, String name, double height) {
        Player other = player(client, name);
        return other == null ? null : other.position().add(0.0, height, 0.0).subtract(client.player.getEyePosition());
    }

    private static void aimAt(Minecraft client, String name, double height) {
        Vec3 way = way(client, name, height);
        if (way == null) return;
        client.player.setYRot((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
        client.player.setXRot((float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance())));
    }

    private static void put(List<Step> steps, String who, double x, double y, double z, int yaw, int pitch) {
        steps.add(new Step(200L, client -> consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f %d %d", who, baseX + x, baseY + y, baseZ + z, yaw, pitch))));
    }

    private static void when(List<Step> steps, String label, Predicate<Minecraft> gate, long most, Consumer<Minecraft> then) {
        steps.add(new Step(0L, then, label, gate, most, null));
    }

    private static void click(KeyMapping key) { KeyMapping.click(net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.getBoundKeyOf(key)); }

    private static ShootResult shoot(Minecraft client) { return IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot(); }

    @SuppressWarnings("unchecked")
    private static Map<UUID, CsgoMates.Mate> mates() { return (Map<UUID, CsgoMates.Mate>) secret(CsgoMates.class, null, "mates"); }

    private static CsgoMates.Mate mate(Minecraft client, String name) {
        Player other = player(client, name);
        return other == null ? null : mates().get(other.getUUID());
    }

    /** What sounds of guns this client plays or has played a moment ago. */
    private static List<String> sounds() {
        List<String> names = new ArrayList<>();
        for (Object all : ((Map<?, ?>) secret(SoundPlayManager.class, null, "TRACKED_GUN_SOUNDS")).values()) {
            for (Object sound : (Iterable<?>) all) {
                for (var part : sound.getClass().getDeclaredFields()) {
                    part.setAccessible(true);
                    try {
                        if (part.get(sound) instanceof GunSoundInstance instance) names.add(instance.getRegistryName() + " at " + String.format(Locale.ROOT, "%.3f", ((Number) secret(net.minecraft.client.resources.sounds.AbstractSoundInstance.class, instance, "volume")).floatValue()));
                    } catch (IllegalAccessException error) {
                        throw new IllegalStateException(error);
                    }
                }
            }
        }
        return names;
    }

    /** In the language of this client. */
    private static boolean asked() { return heard("谁给我一把") || heard("Can somebody drop me a"); }

    private static boolean silencerOff(Minecraft client) { return CsgoSilencer.off(client.player.getMainHandItem()); }

    private static void rightButton(List<Step> steps, long delay) {
        steps.add(new Step(delay, client -> { since = System.currentTimeMillis(); AimKey.onAimControllerPress(true); }));
        steps.add(new Step(60L, client -> AimKey.onAimControllerPress(false)));
    }

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        for (String who : OTHERS) waitMark(steps, who + "-online", 400_000L);
        console(steps, 200L, "time set noon");
        // The own bed: a match must not touch it, and nobody goes there when they die in one
        command(steps, 300L, "spawnpoint @s " + BED);
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|5|0|false|true|true|selftest");
        act(steps, 1_500L, "team_ct", "");
        openRules(steps);
        ruleClicks(steps, "回合时间", true, true, 6);
        steps.add(new Step(1_700L, client -> {
            check("more-rules", ruleText("准星上的命中标记").equals("关") && ruleText("阵亡后看着击杀者").startsWith("2"), ruleText("准星上的命中标记") + ", " + ruleText("阵亡后看着击杀者"));
            client.player.closeContainer();
        }));
        mark(steps, "more-room");
        for (String who : OTHERS) waitMark(steps, who + "-ready", 90_000L);

        // Round 1: what the mates have, and a gun for one of them
        steps.add(waitPhase(1, "FREEZE", 90_000L));
        steps.add(new Step(2_000L, client -> {
            CsgoMates.Mate mate = mate(client, MATE);
            Player enemy = player(client, ENEMY);
            check("more-the-own-side-is-known", mates().size() == 2 && mate != null && mate.money() == 800 && mate.health() == 100 && !mate.things().isEmpty() && (enemy == null || mates().get(enemy.getUUID()) == null), String.valueOf(mates().values()));
        }));
        mark(steps, "more-ask");
        when(steps, "more-asked", client -> mate(client, MATE) != null && mate(client, MATE).wish().equals(DEAGLE), 20_000L, client -> TaczClientAccess.setScreen(client, new CsgoBuyScreen()));
        steps.add(new Step(1_500L, client -> { check("more-the-side-reads-it", asked(), "chat"); shot(client, "shop_mates"); }));
        steps.add(new Step(300L, client -> check("more-the-shop-has-a-button-for-it", TaczClientAccess.screen(client) instanceof CsgoPage page && page.press("give " + MATE, false), "")));
        steps.add(new Step(1_800L, client -> {
            CsgoMates.Mate mate = mate(client, MATE);
            check("more-one-pays-for-the-other", CsgoBuyClientState.balance() == 100 && mate.money() == 800 && mate.things().stream().anyMatch(thing -> thing.id().equals(DEAGLE) && thing.reserve() == 21) && mate.wish().isEmpty(), "own $" + CsgoBuyClientState.balance() + ", " + mate);
            shot(client, "shop_after");
            TaczClientAccess.setScreen(client, null);
        }));
        mark(steps, "more-paid");

        // The keys: look at the weapon, and back to the last one
        steps.add(new Step(200L, client -> arenaSelect(client, 1)));
        steps.add(new Step(1_500L, client -> { SoundPlayManager.stopPlayGunSound(); click(client.options.keySwapOffhand); }));
        steps.add(new Step(350L, client -> { log("sounds while looking at it: " + sounds()); shot(client, "inspect"); }));
        steps.add(new Step(300L, client -> check("more-nothing-goes-to-the-off-hand", client.player.getOffhandItem().isEmpty() && !client.player.getMainHandItem().isEmpty(), client.player.getMainHandItem() + " / " + client.player.getOffhandItem())));
        steps.add(new Step(200L, client -> arenaSelect(client, 2)));
        steps.add(new Step(300L, client -> {
            CsgoWeaponKeys.LAST_KEY.setKey(InputConstants.getKey("key.keyboard.j"));
            KeyMapping.resetMapping();
            click(CsgoWeaponKeys.LAST_KEY);
        }));
        steps.add(new Step(200L, client -> { check("more-back-to-the-last-weapon", client.player.getInventory().getSelectedSlot() == 1, "slot " + client.player.getInventory().getSelectedSlot()); click(CsgoWeaponKeys.LAST_KEY); }));
        steps.add(new Step(200L, client -> {
            check("more-and-back-again", client.player.getInventory().getSelectedSlot() == 2, "slot " + client.player.getInventory().getSelectedSlot());
            CsgoWeaponKeys.LAST_KEY.setKey(InputConstants.UNKNOWN);
            KeyMapping.resetMapping();
            arenaSelect(client, 1);
        }));

        // The silencer, 41 blocks from the enemy
        steps.add(waitPhase(1, "LIVE", 60_000L));
        put(steps, HOST, 14.5, 0, 14.5, 0, 0);
        put(steps, MATE, 12.5, 0, 14.5, -36, 25);
        put(steps, ENEMY, -14.5, 0, -14.5, 0, 0);
        steps.add(new Step(1_800L, client -> {
            IGun gun = IGun.getIGunOrNull(client.player.getMainHandItem());
            check("more-the-usp-comes-with-its-silencer", gun != null && !silencerOff(client) && CsgoSilencer.canSwitch(client.player.getMainHandItem()), gun == null ? "no gun" : gun.getGunId(client.player.getMainHandItem()) + " " + gun.getAttachmentId(client.player.getMainHandItem(), AttachmentType.MUZZLE));
            shot(client, "silencer_on");
            aimAt(client, MATE, 1.2);
        }));
        steps.add(new Step(400L, client -> {
            shot(client, "mate_with_a_knife");
            // At the floor: the holes are for the mate to see
            client.player.setYRot(0.0f);
            client.player.setXRot(30.0f);
        }));
        mark(steps, "more-silent-shot");
        steps.add(new Step(600L, client -> { SoundPlayManager.stopPlayGunSound(); check("more-a-silent-shot", shoot(client) == ShootResult.SUCCESS, ""); }));
        steps.add(new Step(100L, client -> log("own sound with the silencer: " + sounds())));
        waitMark(steps, "more-not-heard", 15_000L);
        rightButton(steps, 300L);
        steps.add(new Step(500L, client -> { check("more-the-gun-is-down-meanwhile", CsgoSilencer.busy() && CsgoSilencer.lowered() > 0.9f && shoot(client) != ShootResult.SUCCESS, "busy " + CsgoSilencer.busy() + ", down " + CsgoSilencer.lowered()); shot(client, "silencer_between"); }));
        when(steps, "more-off", TaczDevMore::silencerOff, 4_000L, client -> check("more-the-silencer-is-off", System.currentTimeMillis() - since > 1_300L, (System.currentTimeMillis() - since) + " ms"));
        steps.add(new Step(700L, client -> shot(client, "silencer_off")));
        steps.add(new Step(0L, client -> { client.player.setYRot(4.0f); client.player.setXRot(30.0f); }));
        mark(steps, "more-loud-shot");
        steps.add(new Step(600L, client -> { SoundPlayManager.stopPlayGunSound(); check("more-a-loud-shot", shoot(client) == ShootResult.SUCCESS, ""); }));
        steps.add(new Step(40L, client -> shot(client, "loud_flash")));
        steps.add(new Step(60L, client -> log("own sound without it: " + sounds())));
        waitMark(steps, "more-heard", 15_000L);
        rightButton(steps, 300L);
        when(steps, "more-on", client -> !silencerOff(client), 4_000L, client -> check("more-the-silencer-is-on-again", System.currentTimeMillis() - since > 1_300L, (System.currentTimeMillis() - since) + " ms"));

        // No mark for a hit; the health of a mate; the killer
        put(steps, HOST, 0.5, 0, -11.5, 0, 0);
        put(steps, MATE, 4.5, 0, -11.5, 0, 0);
        put(steps, ENEMY, 0.5, 0, -5.5, 180, 0);
        steps.add(new Step(1_200L, client -> { marked = (long) secret(RenderCrosshairEvent.class, null, "hitTimestamp"); aimAt(client, ENEMY, 1.0); log("shoot -> " + shoot(client)); }));
        waitMark(steps, "more-is-hit", 10_000L);
        steps.add(new Step(150L, client -> { check("more-no-mark-for-a-hit", !CsgoMatchDetails.hitMarker() && marked != (long) secret(RenderCrosshairEvent.class, null, "hitTimestamp"), "rule " + CsgoMatchDetails.hitMarker() + ", the picture must show no mark"); shot(client, "hit"); }));
        mark(steps, "more-shoot-the-mate");
        when(steps, "more-mate-hurt", client -> mate(client, MATE) != null && mate(client, MATE).health() < 100 && mate(client, MATE).health() > 0, 15_000L, client -> check("more-the-health-of-a-mate", true, String.valueOf(mate(client, MATE))));
        steps.add(new Step(300L, client -> shot(client, "health")));
        mark(steps, "more-kill-the-host");
        killed(steps, 1);
        steps.add(new Step(500L, client -> {
            Vec3 way = way(client, ENEMY, 1.5);
            double off = way == null ? 180.0 : Math.toDegrees(Math.acos(Math.clamp(way.normalize().dot(client.player.getViewVector(1.0f)), -1.0, 1.0)));
            check("more-the-view-is-on-the-killer", client.getCameraEntity() == client.player && off < 8.0, String.format(Locale.ROOT, "%.1f degrees off", off));
            shot(client, "killer");
            client.options.keyUp.setDown(true);
        }));
        steps.add(new Step(500L, client -> { client.options.keyUp.setDown(false); check("more-one-stays-there", client.player.position().distanceTo(place) < 0.3, "moved " + client.player.position().distanceTo(place)); }));
        when(steps, "more-then-the-mate", client -> client.getCameraEntity() != client.player, 5_000L, client -> {
            long took = System.currentTimeMillis() - since;
            check("more-two-seconds-on-the-killer", took > 1_500L && took < 3_000L && client.getCameraEntity().getScoreboardName().equals(MATE), took + " ms, then " + client.getCameraEntity().getScoreboardName());
        });
        console(steps, 1_000L, "kill " + ENEMY);

        // Round 2: the key for the next mate ends it at once
        steps.add(waitPhase(2, "LIVE", 90_000L));
        put(steps, HOST, 0.5, 0, -11.5, 0, 0);
        put(steps, MATE, 4.5, 0, -11.5, 0, 0);
        put(steps, ENEMY, 0.5, 0, -5.5, 180, 0);
        mark(steps, "more-kill-again");
        killed(steps, 2);
        steps.add(new Step(300L, client -> click(client.options.keyAttack)));
        when(steps, "more-skipped", client -> client.getCameraEntity() != client.player, 4_000L, client -> check("more-a-key-ends-the-view", System.currentTimeMillis() - since < 1_200L, (System.currentTimeMillis() - since) + " ms"));
        steps.add(new Step(1_200L, client -> {
            String told = line("AMMO") + " " + line("RESERVE") + " " + line("MONEY");
            check("more-what-the-watched-one-has", told.matches("\\d+ / \\d+ \\$\\d+"), told);
            shot(client, "watching");
        }));
        mark(steps, "more-flash");
        when(steps, "more-the-mate-is-blind", client -> ((Map<?, ?>) secret(Cs2FlashOverlay.class, null, "SEEN")).containsKey(player(client, MATE).getUUID()), 12_000L, client -> check("more-the-flash-of-the-watched-one", client.getCameraEntity() == player(client, MATE), ""));
        steps.add(new Step(100L, client -> shot(client, "watching_blind")));
        console(steps, 1_000L, "kill " + ENEMY);
        roundThree(steps);
        mark(steps, "more-end");
        for (String who : OTHERS) waitMark(steps, who + "-done", 30_000L);
        command(steps, 500L, "csgo admin close " + ROOM);
        // Folia knows no /data: whoever dies outside of a match shows where the bed is
        TaczDevBed.sleepsThere(steps, "more");
        return steps;
    }

    private static final String BED = TaczDevBed.BED;

    /** The lines for a throw, a bounce, a gun that reloads by itself, and the news of a planted C4. */
    private static void roundThree(List<Step> steps) {
        steps.add(waitPhase(3, "FREEZE", 90_000L));
        steps.add(new Step(1_000L, client -> arenaAction("buy_item", HE)));
        steps.add(new Step(700L, client -> arenaAction("buy_item", "cs2_wt:awp")));
        steps.add(new Step(700L, client -> arenaSelect(client, 0)));
        steps.add(new Step(2_000L, client -> { SoundPlayManager.stopPlayGunSound(); AimKey.onAimControllerPress(true); }));
        steps.add(new Step(150L, client -> check("more-the-own-scope-is-heard", sounds().toString().contains("zoom"), client.player.getMainHandItem() + " " + sounds())));
        steps.add(new Step(100L, client -> AimKey.onAimControllerPress(false)));
        steps.add(new Step(1_000L, client -> { arenaSelect(client, throwableSlot(client, HE)); client.player.setXRot(0.0f); }));
        steps.add(new Step(1_300L, client -> client.options.keyAttack.setDown(true)));
        steps.add(new Step(1_200L, client -> { check("more-no-lines-at-once", ThrowableCompatClient.held() > 10 && ThrowableCompatClient.held() < 40, ThrowableCompatClient.held() + " ticks"); shot(client, "sight_early"); }));
        steps.add(new Step(1_500L, client -> { check("more-the-lines-for-a-throw", ThrowableCompatClient.held() > 45, ThrowableCompatClient.held() + " ticks"); shot(client, "sight"); }));
        steps.add(new Step(200L, client -> arenaSelect(client, 1)));
        steps.add(new Step(150L, client -> client.options.keyAttack.setDown(false)));

        steps.add(waitPhase(3, "LIVE", 60_000L));
        put(steps, HOST, 0.5, 0, 8.5, 0, 0);
        put(steps, MATE, -10.5, 0, 12.5, 0, 0);
        put(steps, ENEMY, 13.5, 0, 0.5, 180, 0);
        mark(steps, "more-on-the-site");
        steps.add(new Step(600L, client -> { arenaSelect(client, throwableSlot(client, HE)); client.player.setXRot(20.0f); }));
        steps.add(new Step(1_300L, client -> client.options.keyUse.setDown(true)));
        steps.add(new Step(400L, client -> { SoundPlayManager.stopPlayGunSound(); client.options.keyUse.setDown(false); }));
        when(steps, "more-bounces", client -> sounds().toString().contains("mag_drop_pi_metal_dirt"), 3_000L, client -> check("more-a-bounce-is-heard", true, sounds().toString()));

        // Running: the crosshair opens and the view keeps still
        steps.add(new Step(1_500L, client -> {
            arenaSelect(client, 1);
            client.player.setXRot(0.0f);
            client.player.setYRot(-90.0f);
        }));
        steps.add(new Step(1_400L, client -> { closed = Cs2Spread.wider(client.player, 1080); client.options.keyUp.setDown(true); }));
        steps.add(new Step(700L, client -> {
            double open = Cs2Spread.wider(client.player, 1080);
            check("more-the-crosshair-opens-on-the-run", open > closed + 3.0, String.format(Locale.ROOT, "%.1f pixels wider standing, %.1f running", closed, open));
            check("more-the-view-does-not-bob", bob(client).equals(new org.joml.Matrix4f()), bob(client).toString());
            shot(client, "running");
            client.options.keyUp.setDown(false);
        }));
        steps.add(new Step(900L, client -> check("more-and-closes", Cs2Spread.wider(client.player, 1080) < closed + 1.0, String.format(Locale.ROOT, "%.1f", Cs2Spread.wider(client.player, 1080)))));

        // 12 rounds and 24 in reserve, without the key for a reload
        for (int i = 0; i < 110; i++) steps.add(new Step(170L, client -> { if (client.player.getInventory().getSelectedSlot() == 1) shoot(client); }));
        steps.add(new Step(0L, client -> {
            var gun = client.player.getInventory().getItem(1);
            IGun type = IGun.getIGunOrNull(gun);
            check("more-an-empty-gun-reloads-by-itself-and-stays", client.player.getInventory().getSelectedSlot() == 1 && type != null && type.getCurrentAmmoCount(gun) == 0 && type.getDummyAmmoAmount(gun) == 0,
                    "slot " + client.player.getInventory().getSelectedSlot() + ", rounds " + (type == null ? "-" : type.getCurrentAmmoCount(gun) + " / " + type.getDummyAmmoAmount(gun)));
        }));

        put(steps, HOST, 9.5, 0, 0.5, -90, 12);
        steps.add(new Step(500L, client -> marked = (long) secret(CsgoMatchMessages.class, null, "plantedAt")));
        mark(steps, "more-plant");
        when(steps, "more-planted", client -> (long) secret(CsgoMatchMessages.class, null, "plantedAt") != marked, 20_000L, client -> check("more-the-news-of-the-c4", true, ""));
        for (int i = 0; i < 6; i++) {
            int number = i;
            steps.add(new Step(350L, client -> shot(client, "planted" + number)));
        }
    }

    /** What the game does to the picture of the world with every step. */
    private static org.joml.Matrix4f bob(Minecraft client) {
        try {
            var pose = new com.mojang.blaze3d.vertex.PoseStack();
            for (var method : net.minecraft.client.renderer.GameRenderer.class.getDeclaredMethods()) {
                if (!method.getName().equals("bobView")) continue;
                method.setAccessible(true);
                method.invoke(client.gameRenderer, client.gameRenderer.gameRenderState().levelRenderState.cameraRenderState, pose);
                return pose.last().pose();
            }
            throw new IllegalStateException("no bobView");
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    /** The text of a line on the panel of who is watched. */
    private static String line(String name) { return String.valueOf(secret(Line.class, secret(CsgoWatchHud.class, null, name), "source")); }

    private static void killed(List<Step> steps, int round) {
        when(steps, "more-dead-" + round, client -> client.player.isSpectator(), 25_000L, client -> {
            since = System.currentTimeMillis();
            place = client.player.position();
            Vec3 fell = new Vec3(baseX + 0.5, baseY, baseZ - 11.5);
            check("more-he-stands-up-where-he-fell-" + round, place.distanceTo(fell) < 1.5, place + ", fell at " + fell);
        });
    }

    private static void join(List<Step> steps, String role, String side) {
        mark(steps, role + "-online");
        waitMark(steps, "more-room", 400_000L);
        act(steps, 1_000L, side, ROOM);
        act(steps, 4_000L, "ready", "");
        mark(steps, role + "-ready");
    }

    /** The mate looks at the floor the host shoots at: the tracer, and the hole, which has the colour of the gun of the host. */
    private static void watches(List<Step> steps, String which, java.util.function.IntPredicate wanted) {
        waitMark(steps, "more-" + which + "-shot", 120_000L);
        steps.add(new Step(0L, client -> { arenaSelect(client, 3); since = System.currentTimeMillis(); trails = 0; before = holes(client).size(); }));
        when(steps, "more-" + which + "-hole", client -> {
            int now = ((java.util.Collection<?>) secret(com.tacz.guns.client.bridge.BridgeBallisticTrailClient.class, null, "TRAILS")).size();
            if (now > 0 && trails == 0) shot(client, "tracer_" + which);
            trails = Math.max(trails, now);
            return System.currentTimeMillis() - since > 1_600L;
        }, 6_000L, client -> {
            List<String> holes = holes(client);
            check("more-a-" + which + "-shot-of-a-mate-" + (wanted.test(0) ? "has-no-tracer" : "has-a-tracer"), wanted.test(trails), trails + " trails");
            check("more-a-" + which + "-shot-of-a-mate-leaves-a-hole-in-its-colour", holes.size() == before + 1 && holes.stream().allMatch("ffb373"::equals), before + " before, now " + holes + ", a USP has that of its .45 ACP, ffb373; in the own hand " + client.player.getMainHandItem());
            shot(client, "hole_" + which);
        });
    }

    /** The colours of the bullet holes this client knows. */
    private static List<String> holes(Minecraft client) {
        List<String> found = new ArrayList<>();
        for (Object group : ((Map<?, ?>) secret(net.minecraft.client.particle.ParticleEngine.class, client.particleEngine, "particles")).values()) {
            for (Object particle : (Iterable<?>) secret(net.minecraft.client.particle.ParticleGroup.class, group, "particles")) {
                if (!(particle instanceof com.tacz.guns.client.particle.BulletHoleParticle)) continue;
                StringBuilder color = new StringBuilder();
                for (String part : List.of("rCol", "gCol", "bCol")) color.append(String.format(Locale.ROOT, "%02x", Math.round((float) secret(net.minecraft.client.particle.SingleQuadParticle.class, particle, part) * 255.0f)));
                found.add(color.toString());
            }
        }
        return found;
    }

    static List<Step> mateSteps() {
        List<Step> steps = new ArrayList<>();
        join(steps, "matemore1", "join_ct");
        waitMark(steps, "more-ask", 200_000L);
        steps.add(new Step(300L, client -> TaczClientAccess.setScreen(client, new CsgoBuyScreen())));
        // Until the card shows the skin that is asked for
        for (int i = 0; i < 4; i++) steps.add(new Step(i == 0 ? 900L : 150L, client -> { if (TaczClientAccess.screen(client) instanceof CsgoPage page) page.press("cs2guns:deagle", true); }));
        steps.add(new Step(300L, client -> check("more-the-wheel-asks", TaczClientAccess.screen(client) instanceof CsgoPage page && page.pressWheel(DEAGLE), "")));
        steps.add(new Step(700L, client -> shot(client, "shop_asked")));
        waitMark(steps, "more-paid", 60_000L);
        steps.add(new Step(300L, client -> {
            check("more-a-present-cannot-be-sold", client.player.getInventory().contains(stack -> IGun.getIGunOrNull(stack) instanceof IGun gun && gun.getGunId(stack).toString().equals(DEAGLE)) && CsgoBuyClientState.refund(DEAGLE) == 0,
                    "refund " + CsgoBuyClientState.refund(DEAGLE));
            TaczClientAccess.setScreen(client, null);
        }));
        steps.add(new Step(300L, client -> arenaSelect(client, 2)));
        watches(steps, "silent", trails -> trails == 0);
        watches(steps, "loud", trails -> trails > 0);
        when(steps, "more-the-mate-hears-the-hit", client -> sounds().toString().contains("flesh_hit"), 120_000L, client -> check("more-who-stands-near-hears-a-hit", true, distance(client) + " " + sounds()));
        waitMark(steps, "more-on-the-site", 400_000L);
        when(steps, "more-the-mate-hears-hands", client -> sounds().stream().anyMatch(name -> name.matches(".*(reload|mag|clip|slide|bolt).*") && !name.contains("mag_drop_sound")), 60_000L,
                client -> check("more-the-reload-of-a-mate-is-heard", true, distance(client) + " " + sounds()));
        waitMark(steps, "more-end", 400_000L);
        mark(steps, "matemore1-done");
        return steps;
    }

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        join(steps, "botmore", "join_t");
        waitMark(steps, "more-paid", 300_000L);
        steps.add(new Step(100L, client -> check("more-the-enemy-reads-nothing-of-it", !asked() && mates().size() == 1, mates().size() + " known")));
        waitMark(steps, "more-silent-shot", 60_000L);
        steps.add(new Step(0L, client -> SoundPlayManager.stopPlayGunSound()));
        steps.add(new Step(1_500L, client -> check("more-a-silent-shot-is-not-heard-over-there", sounds().isEmpty(), distance(client) + " " + sounds())));
        mark(steps, "more-not-heard");
        waitMark(steps, "more-loud-shot", 60_000L);
        when(steps, "more-hears-it", client -> !sounds().isEmpty(), 5_000L, client -> check("more-a-loud-shot-is-heard-over-there", sounds().toString().contains("unsilenced") || sounds().toString().contains("m4a1s_shoot"), distance(client) + " " + sounds()));
        mark(steps, "more-heard");
        when(steps, "more-hit", client -> client.player.getHealth() < 100.0f, 60_000L, client -> {
            float[] sides = (float[]) secret(CsgoHurtFrom.class, null, "YAW");
            long[] times = (long[]) secret(CsgoHurtFrom.class, null, "AT");
            int last = 0;
            for (int i = 1; i < times.length; i++) if (times[i] > times[last]) last = i;
            Vec3 way = way(client, HOST, 1.0);
            double off = way == null ? 180.0 : Math.abs(net.minecraft.util.Mth.wrapDegrees(sides[last] - Math.toDegrees(Math.atan2(-way.x, way.z))));
            check("more-the-victim-knows-the-side", times[last] > 0L && off < 5.0, String.format(Locale.ROOT, "%.1f degrees off", off));
            check("more-a-hit-is-heard", sounds().toString().contains("flesh_hit"), sounds().toString());
            check("more-instead-of-the-sound-of-the-game", HitSounds.replaces(net.minecraft.sounds.SoundEvents.PLAYER_HURT.location(), client.player.getX(), client.player.getEyeY(), client.player.getZ()), "");
            shot(client, "hurt");
        });
        mark(steps, "more-is-hit");
        waitMark(steps, "more-shoot-the-mate", 30_000L);
        steps.add(new Step(200L, client -> arenaSelect(client, 1)));
        steps.add(new Step(1_400L, client -> { aimAt(client, MATE, 0.9); log("shoot -> " + shoot(client)); }));
        waitMark(steps, "more-kill-the-host", 30_000L);
        kill(steps);
        steps.add(waitPhase(2, "FREEZE", 60_000L));
        steps.add(new Step(1_000L, client -> arenaAction("buy_item", FLASH)));
        waitMark(steps, "more-kill-again", 120_000L);
        steps.add(new Step(200L, client -> arenaSelect(client, 1)));
        steps.add(new Step(1_300L, client -> { }));
        kill(steps);
        waitMark(steps, "more-flash", 60_000L);
        steps.add(new Step(100L, client -> arenaSelect(client, throwableSlot(client, FLASH))));
        steps.add(new Step(1_300L, client -> { aimAt(client, MATE, 0.6); client.options.keyUse.setDown(true); }));
        steps.add(new Step(400L, client -> { aimAt(client, MATE, 0.6); client.options.keyUse.setDown(false); }));
        waitMark(steps, "more-on-the-site", 200_000L);
        // The console may need some seconds
        steps.add(new Step(0L, client -> { }, "more-in-the-site", client -> CsgoRadar.inSite(client.player), 15_000L, client -> arenaAction("refresh", "")));
        awake(steps);
        steps.add(new Step(1_200L, client -> {
            check("more-the-c4-can-be-planted-here", CsgoRadar.inSite(client.player) && throwableSlot(client, "lrtactical:c4") != client.player.getInventory().getSelectedSlot(), "in the site " + CsgoRadar.inSite(client.player));
            shot(client, "site");
        }));
        waitMark(steps, "more-plant", 60_000L);
        steps.add(new Step(200L, client -> arenaSelect(client, throwableSlot(client, "lrtactical:c4"))));
        steps.add(new Step(1_500L, client -> com.tacz.guns.network.NetworkHandler.sendToServer(new com.tacz.guns.compat.lrtactical.ClientMessageBombPlant(0))));
        when(steps, "more-own-news", client -> CsgoMatchHudState.bombPlanted(), 12_000L, client -> shot(client, "planted"));
        waitMark(steps, "more-end", 300_000L);
        mark(steps, "botmore-done");
        return steps;
    }

    private static void kill(List<Step> steps) {
        for (int i = 0; i < 12; i++) steps.add(new Step(250L, client -> { Player host = player(client, HOST); if (host != null && !host.isSpectator()) { aimAt(client, HOST, 1.65); shoot(client); } }));
    }

    private static String distance(Minecraft client) {
        Player host = player(client, HOST);
        return host == null ? "not seen," : String.format(Locale.ROOT, "%.0f blocks away,", client.player.distanceTo(host));
    }
}
