package cn.sh1rocu.tacz.client;

import cn.sh1rocu.tacz.client.TaczDevSelfCheck.Step;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.client.bridge.BridgeBombClient;
import com.tacz.guns.client.bridge.C4ExplosionClient;
import com.tacz.guns.client.compat.TaczClientAccess;
import com.tacz.guns.client.sound.GunSoundInstance;
import com.tacz.guns.client.sound.SoundPlayManager;
import com.tacz.guns.compat.lrtactical.ClientMessageBombDefuse;
import com.tacz.guns.compat.lrtactical.ClientMessageBombPlant;
import com.tacz.guns.csgo.client.CsgoHurtFrom;
import com.tacz.guns.csgo.client.CsgoMatchHudState;
import com.tacz.guns.csgo.client.CsgoMatchMessages;
import com.tacz.guns.csgo.client.hud.Line;
import com.tacz.guns.init.ModItems;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ClientMessageCsgoUse;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static cn.sh1rocu.tacz.client.TaczDevSelfCheck.*;

/**
 * The C4 and the sounds of a match. First run, fuse 25 s: a C4 dropped in the freeze time, a CT on it, planting outside a site and in the
 * air, hits while planting and defusing, the kit of a dead mate, reload of a dead mate, the blast, a grenade beside a dead spectator, fire and
 * decoy, a defuse just in time and just too late (roles bomb, matebomb1, botbomb). Second run, fuse 40 s: the recorded track, two CT at one
 * bomb, what stops a defuse, a C4 planted outside the match (roles bomb2, matebomb2, matebombout, botbomb2).
 */
final class TaczDevBomb {
    private static final String ROOM = "bombroom";
    private static final String HOST = "TaczSelfCheck";
    private static final String MATE = TaczDevSelfCheck.mate("matebomb1");
    private static final String MATE2 = TaczDevSelfCheck.mate("matebomb2");
    private static final String OUTSIDER = TaczDevSelfCheck.mate("matebombout");
    private static final String ENEMY = "TaczBot";
    private static final String C4 = "lrtactical:c4";
    private static final String HE = "lrtactical:m67";
    private static final String MOLOTOV = "lrtactical:molotov";
    private static final String INCENDIARY = "lrtactical:incendiary_grenade";
    private static final String DECOY = "lrtactical:decoy_grenade";
    private static final int C4_SLOT = 6;
    private static final String PLANT = "tacz:csgo.c4_plant";
    private static final String FUSE = "tacz:csgo.c4_fuse";
    private static final String BEEP = "tacz:csgo.c4_beep";
    private static final String LAST = "tacz:csgo.c4_last";
    private static final String EXPLODE = "tacz:csgo.c4_explode";
    private static final String DEFUSE = "tacz:csgo.c4_defuse";
    private static final String T_WIN = "tacz:csgo.terrorists_win";

    /** One sound this client has started to play. */
    private record Heard(String id, long at, SoundInstance sound, boolean gun, Vec3 place) {}

    private static final List<Heard> SOUNDS = new CopyOnWriteArrayList<>();
    private static boolean listening;
    private static long from;
    private static long since;
    private static long until;
    private static long plantedAt;
    private static long news;
    private static int t;
    private static int ct;
    private static float health;
    private static float lowest;
    private static String bar = "";
    private static long hurtAt;
    private static boolean airborne;
    private static boolean flag;
    private static Vec3 place = Vec3.ZERO;
    private static List<Heard> control = List.of();
    private static long whole;
    private static final List<String> own = new ArrayList<>();
    private static List<String> map = List.of();

    private TaczDevBomb() {}

    // Helpers

    private static void when(List<Step> steps, String label, Predicate<Minecraft> gate, long most, Consumer<Minecraft> then) {
        steps.add(new Step(0L, then, label, gate, most, null));
    }

    /** Waits for something that is tested: goes on after so long, too. */
    private static void upTo(List<Step> steps, String label, Predicate<Minecraft> done, long most, Consumer<Minecraft> then) {
        steps.add(new Step(0L, client -> until = System.currentTimeMillis() + most));
        steps.add(new Step(0L, then, label, client -> done.test(client) || System.currentTimeMillis() > until, most + 10_000L, null));
    }

    private static void step(List<Step> steps, long delay, Consumer<Minecraft> action) { steps.add(new Step(delay, action)); }

    private static void listen(List<Step> steps) {
        step(steps, 0L, client -> {
            if (listening) return;
            listening = true;
            client.getSoundManager().addListener((sound, events, range) -> {
                boolean gun = sound instanceof GunSoundInstance;
                String id = String.valueOf(gun ? ((GunSoundInstance) sound).getRegistryName() : sound.getIdentifier());
                SOUNDS.add(new Heard(id, System.currentTimeMillis(), sound, gun, new Vec3(sound.getX(), sound.getY(), sound.getZ())));
            });
        });
    }

    private static List<Heard> all(String id, long after) { return SOUNDS.stream().filter(one -> one.at() >= after && one.id().equals(id)).toList(); }

    private static int count(String id, long after) { return all(id, after).size(); }

    private static void tp(String who, double x, double y, double z, int yaw, int pitch) {
        consoleNow(String.format(Locale.ROOT, "tp %s %.2f %.2f %.2f %d %d", who, x, y, z, yaw, pitch));
    }

    /** From the base of the map. */
    private static void put(List<Step> steps, String who, double x, double y, double z, int yaw, int pitch) {
        step(steps, 250L, client -> tp(who, baseX + x, baseY + y, baseZ + z, yaw, pitch));
    }

    /** Where the planted or dropped C4 of the match is. */
    private static Vector3d lies() {
        Vector3d at = new Vector3d();
        return BridgeBombClient.lying(at) ? at : null;
    }

    private static boolean planted() { return lies() != null && !BridgeBombClient.isDropped(); }

    private static void awaitPlanted(List<Step> steps, String label) {
        when(steps, label, client -> planted(), 60_000L, client -> plantedAt = System.currentTimeMillis());
    }

    /** Puts a player beside the planted C4. */
    private static void atBomb(List<Step> steps, String who, double dx, int yaw, int pitch) {
        step(steps, 250L, client -> {
            Vector3d at = lies();
            if (at != null) tp(who, at.x + dx, baseY, at.z, yaw, pitch);
        });
    }

    private static void press(Minecraft client, boolean down) { client.options.keyInventory.setDown(down); }

    private static boolean carries(Minecraft client) { return isThrowable(client.player.getInventory().getItem(C4_SLOT), C4); }

    private static boolean hasAnywhere(Minecraft client, String id) {
        for (int i = 0; i < 36; i++) if (isThrowable(client.player.getInventory().getItem(i), id)) return true;
        return false;
    }

    private static boolean shears(Minecraft client) {
        for (int i = 0; i < 36; i++) if (client.player.getInventory().getItem(i).is(Items.SHEARS)) return true;
        return false;
    }

    /** The C4 items in the world, not the one in somebody's inventory. */
    private static List<ItemEntity> c4Items(Minecraft client) {
        List<ItemEntity> found = new ArrayList<>();
        for (var entity : client.level.entitiesForRendering()) {
            if (entity instanceof ItemEntity item && isThrowable(com.tacz.guns.client.util.ProxyGunRebuilder.tryRebuild(item.getItem()), C4)) found.add(item);
        }
        return found;
    }

    private static Player player(Minecraft client, String name) {
        for (Player other : client.level.players()) if (other.getScoreboardName().equals(name)) return other;
        return null;
    }

    private static void aimAt(Minecraft client, String name, double height) {
        Player other = player(client, name);
        if (other == null) return;
        Vec3 way = other.position().add(0.0, height, 0.0).subtract(client.player.getEyePosition());
        client.player.setYRot((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
        client.player.setXRot((float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance())));
    }

    private static void shoot(Minecraft client) { log("shoot -> " + IClientPlayerGunOperator.fromLocalPlayer(client.player).shoot()); }

    private static void sendPlant() { NetworkHandler.sendToServer(new ClientMessageBombPlant(0)); }

    private static void selectC4(List<Step> steps, long delay) {
        step(steps, delay, client -> { if (carries(client)) arenaSelect(client, C4_SLOT); });
    }

    /** At site A, and again if it did not work. */
    private static void plantAtA(List<Step> steps, String label) {
        put(steps, ENEMY, 13.5, 0, 0.5, 90, 0);
        selectC4(steps, 500L);
        step(steps, 1_600L, client -> sendPlant());
        steps.add(new Step(0L, client -> plantedAt = System.currentTimeMillis(), label, client -> planted(), 30_000L, client -> {
            if (carries(client)) {
                arenaSelect(client, C4_SLOT);
                sendPlant();
            }
        }));
    }

    private static void score(List<Step> steps) {
        step(steps, 0L, client -> { t = CsgoMatchHudState.tScore(); ct = CsgoMatchHudState.ctScore(); });
    }

    private static boolean over() { return CsgoMatchHudState.tScore() + CsgoMatchHudState.ctScore() > t + ct; }

    private static String scores() { return t + " : " + ct + " -> " + CsgoMatchHudState.tScore() + " : " + CsgoMatchHudState.ctScore(); }

    private static long newsAt() { return (long) secret(CsgoMatchMessages.class, null, "plantedAt"); }

    private static String at(Vector3d v) { return v == null ? "nowhere" : String.format(Locale.ROOT, "%.1f %.1f %.1f", v.x - baseX, v.y - baseY, v.z - baseZ); }

    /** The bombs this client draws; those outside a match have a round of their own name. */
    private static int bombs(boolean standalone) {
        int found = 0;
        for (Object bomb : ((Map<?, ?>) secret(BridgeBombClient.class, null, "ACTIVE")).values()) {
            if (((String) secret(bomb.getClass(), bomb, "roundId")).startsWith("standalone-") == standalone) found++;
        }
        return found;
    }

    private static boolean cloud() { return !((List<?>) secret(C4ExplosionClient.class, null, "ACTIVE")).isEmpty(); }

    /** Gun sounds that come from a place where nobody stands. */
    private static List<Heard> fromNobody(Minecraft client, long after) {
        return SOUNDS.stream().filter(one -> one.gun() && one.at() >= after && !one.id().contains("mag_drop") && client.level.players().stream()
                .noneMatch(who -> !who.isSpectator() && who.getEyePosition().distanceTo(one.place()) < 2.5)).toList();
    }

    private static void join(List<Step> steps, String role, String side) {
        listen(steps);
        mark(steps, "bomb-" + role + "-online");
        waitMark(steps, "bomb-room", 400_000L);
        sameBase(steps);
        act(steps, 1_000L, side, ROOM);
        act(steps, 4_000L, "ready", "");
        mark(steps, "bomb-" + role + "-ready");
    }

    private static void leaveAtTheEnd(List<Step> steps, String role) {
        steps.add(new Step(0L, client -> press(client, false), "bomb-over", client -> !matchActive(), 200_000L, client -> arenaAction("refresh", "")));
        mark(steps, "bomb-" + role + "-done");
    }

    // First run: host and mate are CT, the bot is the only T, the fuse is 25 s

    static List<Step> hostSteps() {
        List<Step> steps = new ArrayList<>();
        listen(steps);
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        for (String who : new String[]{"matebomb1", "botbomb"}) waitMark(steps, "bomb-" + who + "-online", 400_000L);
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|13|0|false|true|true|selftest");
        act(steps, 1_500L, "team_ct", "");
        openRules(steps);
        ruleClicks(steps, "C4 爆炸倒计时", false, false, 3);
        ruleClicks(steps, "回合时间", true, true, 5);
        step(steps, 1_700L, client -> check("bomb-rules-fuse-25", "25 秒".equals(ruleText("C4 爆炸倒计时")), ruleText("C4 爆炸倒计时") + ", round " + ruleText("回合时间")));
        step(steps, 300L, client -> client.player.closeContainer());
        mark(steps, "bomb-room");
        for (String who : new String[]{"matebomb1", "botbomb"}) waitMark(steps, "bomb-" + who + "-ready", 90_000L);

        // R1: what the match lets through of the sounds of the game
        steps.add(waitPhase(1, "FREEZE", 90_000L));
        step(steps, 1_000L, client -> {
            SoundEngine.PlayResult stepSound = play(client, SoundEvents.STONE_STEP);
            SoundEngine.PlayResult fall = play(client, SoundEvents.PLAYER_SMALL_FALL);
            SoundEngine.PlayResult music = play(client, SoundEvents.MUSIC_MENU.value());
            SoundEngine.PlayResult ours = play(client, SoundEvent.createVariableRangeEvent(Identifier.parse(BEEP)));
            check("bomb-match-mutes-steps-and-falls", stepSound == SoundEngine.PlayResult.NOT_STARTED && fall == SoundEngine.PlayResult.NOT_STARTED, "step " + stepSound + ", fall " + fall);
            check("bomb-match-keeps-music-and-its-own", music != SoundEngine.PlayResult.NOT_STARTED && ours != SoundEngine.PlayResult.NOT_STARTED, "music " + music + ", tacz " + ours);
        });
        steps.add(waitPhase(1, "LIVE", 60_000L));
        put(steps, HOST, -8.0, 0, -4.0, 0, 0);

        // The C4 the T has dropped: a CT does not get it, by walking over it or by the use key
        when(steps, "bomb-told-where", client -> !told("bomb-c4-lies").isEmpty(), 60_000L, client -> news = newsAt());
        step(steps, 100L, client -> {
            String[] xyz = told("bomb-c4-lies").split(" ");
            if (xyz.length < 3) {
                check("bomb-the-host-learns-where-the-c4-lies", false, "nothing lies anywhere");
                return;
            }
            place = new Vec3(Double.parseDouble(xyz[0]), Double.parseDouble(xyz[1]), Double.parseDouble(xyz[2]));
            tp(HOST, place.x, place.y, place.z, 0, 60);
        });
        step(steps, 3_000L, client -> {
            List<ItemEntity> items = c4Items(client);
            check("bomb-ct-walks-over-the-c4-and-leaves-it", client.player.position().distanceTo(place) < 1.5 && !hasAnywhere(client, C4) && items.size() == 1,
                    "on it " + client.player.position().distanceTo(place) + ", items " + items.size());
            if (!items.isEmpty()) NetworkHandler.sendToServer(new ClientMessageCsgoUse(items.getFirst().getId()));
        });
        step(steps, 1_500L, client -> check("bomb-ct-cannot-take-the-c4-with-the-use-key", !hasAnywhere(client, C4) && c4Items(client).size() == 1, "items " + c4Items(client).size()));
        put(steps, HOST, -8.0, 0, -4.0, 0, 0);
        mark(steps, "bomb-ct-tried");

        // A shot while he plants
        waitMark(steps, "bomb-aim", 90_000L);
        put(steps, HOST, 9.5, 0, 0.5, -90, 10);
        step(steps, 500L, client -> arenaSelect(client, 1));
        step(steps, 1_500L, client -> aimAt(client, ENEMY, 0.5));
        mark(steps, "bomb-host-aims");
        waitMark(steps, "bomb-planting", 30_000L);
        step(steps, 800L, client -> { aimAt(client, ENEMY, 0.5); shoot(client); });
        waitMark(steps, "bomb-planted-1", 40_000L);
        step(steps, 300L, client -> news("r1"));
        step(steps, 0L, client -> {
            Object title = secret(Line.class, secret(CsgoMatchMessages.class, null, "PLANTED"), "source");
            Line fuse = (Line) secret(CsgoMatchMessages.class, null, "FUSE");
            String text = title + " " + secret(Line.class, fuse, "front") + secret(Line.class, fuse, "number") + secret(Line.class, fuse, "back");
            check("bomb-the-news-names-no-site", text.contains("C4 已安放") && !text.contains("A") && !text.contains("B") && !text.contains("点"), text);
        });

        // Defusing: not in the air, straight down, and a hit does not stop it
        waitMark(steps, "bomb-shooter-there", 20_000L);
        score(steps);
        atBomb(steps, HOST, 0.0, 0, 90);
        step(steps, 500L, client -> arenaSelect(client, 1));
        step(steps, 700L, client -> client.options.keyJump.setDown(true));
        step(steps, 250L, client -> {
            airborne = !client.player.onGround();
            from = System.currentTimeMillis();
            NetworkHandler.sendToServer(new ClientMessageBombDefuse());
            client.options.keyJump.setDown(false);
        });
        step(steps, 1_200L, client -> check("bomb-no-defuse-in-the-air", airborne && count(DEFUSE, from) == 0 && planted(), "airborne " + airborne + ", defuse sounds " + count(DEFUSE, from)));
        step(steps, 100L, client -> {
            client.player.setXRot(90.0f);
            health = client.player.getHealth();
            lowest = health;
            from = System.currentTimeMillis();
            since = from;
            press(client, true);
        });
        mark(steps, "bomb-defusing");
        upTo(steps, "bomb-defused-r1", client -> { lowest = Math.min(lowest, client.player.getHealth()); return lies() == null; }, 16_000L, client -> {
            long took = System.currentTimeMillis() - since;
            press(client, false);
            check("bomb-defuse-without-a-kit-takes-10-s", lies() == null && took > 9_600L && took < 11_200L, took + " ms");
            check("bomb-a-hit-does-not-stop-the-defuse", lowest < health && count(DEFUSE, from) == 1 && lies() == null && took < 11_200L,
                    "health " + health + " -> " + lowest + ", defuse sounds " + count(DEFUSE, from));
            check("bomb-who-defuses-hears-it", count(DEFUSE, from) >= 1, count(DEFUSE, from) + " sounds");
            check("bomb-defuse-looking-straight-down", client.player.getXRot() > 89.0f && lies() == null, "pitch " + client.player.getXRot());
        });
        step(steps, 1_500L, client -> check("bomb-the-defuse-wins", CsgoMatchHudState.ctScore() == ct + 1 && CsgoMatchHudState.tScore() == t, scores()));

        // R2: the reload of a mate who dies, his kit, and the blast
        steps.add(waitPhase(2, "FREEZE", 60_000L));
        step(steps, 1_000L, client -> arenaAction("buy_item", "KEVLAR"));
        step(steps, 700L, client -> arenaAction("buy_item", "KEVLAR_HELMET"));
        steps.add(waitPhase(2, "LIVE", 60_000L));
        score(steps);
        step(steps, 500L, client -> map = blocks(client));
        put(steps, HOST, -8.0, 0, -12.0, -90, 0);
        put(steps, MATE, -5.0, 0, -12.0, -90, 0);
        mark(steps, "bomb-stand");
        waitMark(steps, "bomb-reload-1", 30_000L);
        step(steps, 0L, client -> from = System.currentTimeMillis());
        upTo(steps, "bomb-first-reload", client -> !nearMate(client, from).isEmpty(), 3_000L, client -> { });
        // How long it lasts when nothing happens to him.
        upTo(steps, "bomb-first-reload-over", client -> nearMate(client, from).stream().noneMatch(one -> client.getSoundManager().isActive(one.sound())), 5_000L, client -> {
            control = nearMate(client, from);
            whole = control.isEmpty() ? 0L : System.currentTimeMillis() - control.getFirst().at();
            check("bomb-reload-of-a-mate-is-heard", !control.isEmpty(), control.stream().map(Heard::id).toList() + " for " + whole + " ms");
        });
        step(steps, 500L, client -> { });
        mark(steps, "bomb-reload-heard");
        waitMark(steps, "bomb-reload-2", 30_000L);
        step(steps, 0L, client -> from = System.currentTimeMillis());
        upTo(steps, "bomb-second-reload", client -> !nearMate(client, from).isEmpty(), 4_000L, client -> consoleNow("kill " + MATE));
        upTo(steps, "bomb-mate-is-dead", client -> client.level.players().stream().noneMatch(one -> one.getScoreboardName().equals(MATE) && one.isAlive() && !one.isSpectator()), 3_000L, client -> since = System.currentTimeMillis());
        // The engine calls every sound active for its first second, a stopped one too
        upTo(steps, "bomb-second-reload-is-older-than-a-second", client -> SOUNDS.stream().filter(one -> one.at() >= from && one.gun() && control.stream().anyMatch(first -> first.id().equals(one.id())))
                .findFirst().map(one -> System.currentTimeMillis() - one.at() > 1_200L).orElse(false), 2_000L, client -> { });
        step(steps, 100L, client -> {
            List<String> ids = control.stream().map(Heard::id).toList();
            List<Heard> second = SOUNDS.stream().filter(one -> one.at() >= from && one.gun() && ids.contains(one.id())).toList();
            long late = second.stream().filter(one -> one.at() > since + 200L).count();
            long playing = second.stream().filter(one -> client.getSoundManager().isActive(one.sound())
                    && !(one.sound() instanceof net.minecraft.client.resources.sounds.TickableSoundInstance ticks && ticks.isStopped())).count();
            long age = second.isEmpty() ? 0L : System.currentTimeMillis() - second.getFirst().at();
            // Only while it would still be heard the silence proves something.
            check("bomb-the-reload-of-a-dead-mate-falls-silent", age > 0L && age < whole - 150L && late == 0 && playing == 0,
                    "it lasts " + whole + " ms, now it would be at " + age + " ms: later " + late + ", still playing " + playing);
        });
        step(steps, 300L, client -> flag = shears(client));
        put(steps, HOST, -5.0, 0, -12.0, 0, 60);
        step(steps, 3_000L, client -> {
            if (shears(client)) return;
            for (var entity : client.level.entitiesForRendering()) {
                if (entity instanceof ItemEntity item && item.getItem().is(Items.SHEARS)) tp(HOST, item.getX(), item.getY(), item.getZ(), 0, 60);
            }
        });
        step(steps, 2_500L, client -> check("bomb-the-kit-of-a-dead-mate-is-picked-up", !flag && shears(client), "had one before " + flag + ", has one " + shears(client)));
        step(steps, 100L, client -> news = newsAt());
        mark(steps, "bomb-mate-dead");
        awaitPlanted(steps, "bomb-planted-2");
        atBomb(steps, HOST, -3.0, -90, 0);
        step(steps, 2_000L, client -> {
            Vector3d at = lies();
            health = client.player.getHealth();
            flag = client.player.isAlive() && !client.player.isSpectator() && health == client.player.getMaxHealth()
                    && !client.player.getItemBySlot(EquipmentSlot.CHEST).isEmpty() && !client.player.getItemBySlot(EquipmentSlot.HEAD).isEmpty()
                    && at != null && Math.hypot(client.player.getX() - at.x, client.player.getZ() - at.z) < 3.5;
            hurtAt = java.util.Arrays.stream((long[]) secret(CsgoHurtFrom.class, null, "AT")).max().orElse(0L);
            news("r2");
            log("beside the C4: health " + health + ", armor and place ok " + flag);
        });
        upTo(steps, "bomb-blast-2", client -> over(), 40_000L, client -> log("blast, " + scores()));
        step(steps, 1_000L, client -> {
            check("bomb-the-blast-kills-close-by-with-full-armor", flag && over() && (client.player.isSpectator() || client.player.isDeadOrDying()),
                    "before: health " + health + ", ready " + flag + "; after: spectator " + client.player.isSpectator());
            long now = java.util.Arrays.stream((long[]) secret(CsgoHurtFrom.class, null, "AT")).max().orElse(0L);
            log("the dead host was told a side of the blast: " + (now > hurtAt));
        });
        step(steps, 3_000L, client -> {
            List<String> now = blocks(client);
            int changed = 0;
            for (int i = 0; i < now.size(); i++) if (!now.get(i).equals(map.get(i))) changed++;
            check("bomb-the-blast-leaves-the-map-as-it-was", over() && changed == 0 && now.stream().anyMatch(block -> block.contains("stone")), changed + " of " + now.size() + " blocks changed");
        });

        // R3: a grenade beside a dead spectator, then fire and decoy
        steps.add(waitPhase(3, "FREEZE", 90_000L));
        step(steps, 1_000L, client -> arenaAction("buy_item", INCENDIARY));
        steps.add(waitPhase(3, "LIVE", 60_000L));
        put(steps, HOST, 0.5, 0, -11.5, -90, 0);
        put(steps, ENEMY, 4.5, 0, -11.5, 90, 0);
        console(steps, 700L, "kill " + MATE);
        step(steps, 2_500L, client -> {
            health = client.player.getHealth();
            hurtAt = java.util.Arrays.stream((long[]) secret(CsgoHurtFrom.class, null, "AT")).max().orElse(0L);
        });
        mark(steps, "bomb-he-ready");
        // Not the point it takes when it hits somebody before it goes off
        upTo(steps, "bomb-he-hits", client -> client.player.getHealth() < health - 5.0f, 15_000L, client -> {
            long now = java.util.Arrays.stream((long[]) secret(CsgoHurtFrom.class, null, "AT")).max().orElse(0L);
            check("bomb-the-he-hurts-the-living-one", client.player.getHealth() < health && now > hurtAt, "health " + health + " -> " + client.player.getHealth());
        });
        step(steps, 1_500L, client -> tell("bomb-he-done", "1"));
        // Both live through the fires, or the round ends before the decoy
        console(steps, 100L, "maptest heal " + HOST);
        console(steps, 100L, "maptest heal " + ENEMY);
        step(steps, 500L, client -> arenaSelect(client, throwableSlot(client, INCENDIARY)));
        step(steps, 1_000L, client -> { client.player.setYRot(90.0f); client.player.setXRot(30.0f); from = System.currentTimeMillis(); });
        mark(steps, "bomb-fire");
        step(steps, 700L, client -> check("bomb-fire-thrown-ct", throwHeld(client), client.player.getMainHandItem().toString()));
        // Out of the own fire: it would kill him and end the round before the decoy is thrown.
        put(steps, HOST, 8.5, 0, -2.5, 180, 0);
        step(steps, 1_300L, client -> { });
        put(steps, ENEMY, 0.5, 0, -2.5, 0, 0);
        console(steps, 100L, "maptest heal " + ENEMY);
        step(steps, 3_700L, client -> fireHeard("bomb-fire-sounds-on-the-host"));
        waitMark(steps, "bomb-decoy", 30_000L);
        // The thrower marks right after the throw: the decoy has not landed yet.
        step(steps, 0L, client -> from = System.currentTimeMillis() + 500L);
        step(steps, 7_000L, client -> {
            List<Heard> shots = fromNobody(client, from);
            check("bomb-decoy-shots-are-heard-by-the-host", shots.size() >= 2, shots.size() + " gun sounds from where nobody stands: " + shots.stream().limit(3).map(Heard::id).toList());
        });
        console(steps, 200L, "kill " + ENEMY);

        // R4: the defuse ends just before the fuse does
        steps.add(waitPhase(4, "FREEZE", 90_000L));
        step(steps, 1_000L, client -> arenaAction("buy_item", "DEFUSE_KIT"));
        lateDefuse(steps, 4, 19_500L);
        step(steps, 1_500L, client -> check("bomb-a-defuse-just-in-time-wins", CsgoMatchHudState.ctScore() == ct + 1 && CsgoMatchHudState.tScore() == t && !cloud(), scores()));

        // R5: and just after it
        steps.add(waitPhase(5, "FREEZE", 90_000L));
        lateDefuse(steps, 5, 20_400L);
        step(steps, 1_500L, client -> check("bomb-a-defuse-just-too-late-loses", count(DEFUSE, from) >= 1 && CsgoMatchHudState.tScore() == t + 1 && CsgoMatchHudState.ctScore() == ct,
                "started " + count(DEFUSE, from) + ", " + scores()));

        command(steps, 2_000L, "csgo admin close " + ROOM);
        when(steps, "bomb-closed", client -> !matchActive(), 30_000L, client -> { });
        step(steps, 3_000L, client -> {
            SoundEngine.PlayResult stepSound = play(client, SoundEvents.STONE_STEP);
            check("bomb-steps-are-back-after-the-match", stepSound != SoundEngine.PlayResult.NOT_STARTED, String.valueOf(stepSound));
        });
        for (String who : new String[]{"matebomb1", "botbomb"}) waitMark(steps, "bomb-" + who + "-done", 60_000L);
        return steps;
    }

    /** The floor and what stands on it, around the site and over the whole map. */
    private static List<String> blocks(Minecraft client) {
        List<String> all = new ArrayList<>();
        for (int x = -16; x <= 16; x++) {
            for (int y = -1; y <= 8; y++) {
                for (int z = -16; z <= 16; z++) all.add(client.level.getBlockState(new net.minecraft.core.BlockPos(baseX + x, baseY + y, baseZ + z)).toString());
            }
        }
        return all;
    }

    private static SoundEngine.PlayResult play(Minecraft client, SoundEvent sound) {
        return client.getSoundManager().play(SimpleSoundInstance.forUI(sound, 1.0f));
    }

    private static void news(String round) {
        check("bomb-the-news-of-the-c4-" + round, newsAt() != news && newsAt() != 0L, "told anew " + (newsAt() != news));
    }

    /** Starts a kit defuse so long after the plant was seen, and waits for the end of the round. */
    private static void lateDefuse(List<Step> steps, int round, long after) {
        steps.add(waitPhase(round, "LIVE", 60_000L));
        score(steps);
        put(steps, HOST, 8.0, 0, -4.0, 0, 0);
        step(steps, 100L, client -> news = newsAt());
        awaitPlanted(steps, "bomb-planted-" + round);
        atBomb(steps, HOST, 0.0, 0, 90);
        step(steps, 500L, client -> { arenaSelect(client, 1); news("r" + round); });
        when(steps, "bomb-moment-" + round, client -> System.currentTimeMillis() - plantedAt >= after, 30_000L, client -> {
            client.player.setXRot(90.0f);
            from = System.currentTimeMillis();
            log("defuse " + (from - plantedAt) + " ms after the plant was seen, kit " + shears(client));
            press(client, true);
        });
        upTo(steps, "bomb-end-" + round, client -> over(), 20_000L, client -> press(client, false));
    }

    /** The gun sounds that come from where the mate stands. */
    private static List<Heard> nearMate(Minecraft client, long after) {
        Player mate = player(client, MATE);
        if (mate == null) return List.of();
        return SOUNDS.stream().filter(one -> one.gun() && one.at() >= after && one.place().distanceTo(mate.getEyePosition()) < 1.5).toList();
    }

    private static void fireHeard(String name) {
        int glass = count("minecraft:block.glass.break", from);
        int charge = count("minecraft:item.firecharge.use", from);
        int crackle = count("minecraft:block.fire.ambient", from);
        check(name, glass >= 1 && charge >= 1 && crackle >= 2, "bottle " + glass + ", incendiary " + charge + ", crackle " + crackle);
    }

    static List<Step> mateSteps() {
        List<Step> steps = new ArrayList<>();
        join(steps, "matebomb1", "join_ct");
        steps.add(waitPhase(1, "LIVE", 90_000L));
        step(steps, 100L, client -> from = System.currentTimeMillis());
        put(steps, MATE, -12.5, 0, 12.5, 0, 0);

        steps.add(waitPhase(2, "FREEZE", 150_000L));
        step(steps, 0L, client -> check("bomb-plant-and-defuse-are-not-heard-far-away", count(PLANT, from) == 0 && count(DEFUSE, from) == 0,
                "26 blocks and more: plant " + count(PLANT, from) + ", defuse " + count(DEFUSE, from)));
        step(steps, 1_000L, client -> arenaAction("buy_item", "DEFUSE_KIT"));
        step(steps, 1_500L, client -> check("bomb-mate-has-a-kit", shears(client), ""));
        waitMark(steps, "bomb-stand", 60_000L);
        step(steps, 500L, client -> arenaSelect(client, 1));
        step(steps, 1_500L, client -> { client.player.setYRot(-90.0f); client.player.setXRot(-60.0f); shoot(client); });
        step(steps, 800L, client -> { });
        mark(steps, "bomb-reload-1");
        step(steps, 300L, client -> IClientPlayerGunOperator.fromLocalPlayer(client.player).reload());
        waitMark(steps, "bomb-reload-heard", 30_000L);
        step(steps, 500L, client -> shoot(client));
        step(steps, 800L, client -> { });
        mark(steps, "bomb-reload-2");
        step(steps, 300L, client -> IClientPlayerGunOperator.fromLocalPlayer(client.player).reload());

        steps.add(waitPhase(3, "LIVE", 200_000L));
        waitMark(steps, "bomb-he-ready", 60_000L);
        step(steps, 500L, client -> {
            hurtAt = java.util.Arrays.stream((long[]) secret(CsgoHurtFrom.class, null, "AT")).max().orElse(0L);
            own.clear();
            flag = client.player.isSpectator() && client.getCameraEntity() == player(client, HOST);
        });
        mark(steps, "bomb-watching");
        when(steps, "bomb-he-over", client -> {
            for (var entry : ((Map<?, ?>) secret(SoundPlayManager.class, null, "TRACKED_GUN_SOUNDS")).entrySet()) {
                Object key = entry.getKey();
                String id = String.valueOf(secret(key.getClass(), key, "soundId"));
                if ((int) secret(key.getClass(), key, "entityId") == client.player.getId() && (id.contains("flesh_hit") || id.contains("headshot") || id.contains("kevlar"))) own.add(id);
            }
            return !told("bomb-he-done").isEmpty();
        }, 40_000L, client -> {
            long now = java.util.Arrays.stream((long[]) secret(CsgoHurtFrom.class, null, "AT")).max().orElse(0L);
            check("bomb-the-dead-beside-a-grenade-gets-no-hit", flag && client.player.isSpectator() && now == hurtAt && own.isEmpty(),
                    "watching the host " + flag + ", told a side " + (now != hurtAt) + ", own hit sounds " + own);
        });
        leaveAtTheEnd(steps, "matebomb1");
        return steps;
    }

    static List<Step> enemySteps() {
        List<Step> steps = new ArrayList<>();
        join(steps, "botbomb", "join_t");

        // R1: the C4 dropped in the freeze time
        steps.add(waitPhase(1, "FREEZE", 90_000L));
        step(steps, 1_500L, client -> { arenaSelect(client, C4_SLOT); client.player.setYRot(0.0f); client.player.setXRot(0.0f); });
        step(steps, 1_300L, client -> {
            flag = carries(client);
            // The key itself: it empties the slot here, too.
            net.minecraft.client.KeyMapping.click(net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper.getBoundKeyOf(client.options.keyDrop));
        });
        step(steps, 4_000L, client -> check("bomb-c4-dropped-in-freeze-time-is-not-given-again",
                flag && !hasAnywhere(client, C4) && BridgeBombClient.isDropped() && c4Items(client).size() == 1 && "FREEZE".equals(CsgoMatchHudState.phase()),
                "had it " + flag + ", has " + hasAnywhere(client, C4) + ", dropped " + BridgeBombClient.isDropped() + ", items " + c4Items(client).size() + ", " + CsgoMatchHudState.phase()));
        steps.add(waitPhase(1, "LIVE", 60_000L));
        step(steps, 2_000L, client -> {
            Vector3d at = lies();
            check("bomb-nor-when-the-round-goes-live", !hasAnywhere(client, C4) && BridgeBombClient.isDropped() && c4Items(client).size() == 1, at(at) + ", items " + c4Items(client).size());
            tell("bomb-c4-lies", at == null ? "none" : at.x + " " + (double) baseY + " " + at.z);
        });
        waitMark(steps, "bomb-ct-tried", 40_000L);
        awake(steps);
        step(steps, 100L, client -> {
            check("bomb-the-c4-still-lies-there-after-the-ct", BridgeBombClient.isDropped() && c4Items(client).size() == 1, at(lies()));
            Vector3d at = lies();
            if (at != null) tp(ENEMY, at.x, baseY, at.z, 0, 0);
        });
        steps.add(new Step(0L, client -> { }, "bomb-took-it", TaczDevBomb::carries, 20_000L, client -> {
            Vector3d at = lies();
            if (at != null) tp(ENEMY, at.x, baseY, at.z, 0, 0);
        }));

        // Outside a site
        put(steps, ENEMY, 0.5, 0, -10.0, 0, 0);
        selectC4(steps, 500L);
        step(steps, 1_600L, client -> { from = System.currentTimeMillis(); sendPlant(); });
        step(steps, 4_500L, client -> check("bomb-no-plant-outside-a-site", count(PLANT, from) == 0 && !CsgoMatchHudState.bombPlanted() && !planted() && carries(client),
                "plant sounds " + count(PLANT, from) + ", planted " + CsgoMatchHudState.bombPlanted()));

        // In the air
        put(steps, ENEMY, 13.5, 0, 0.5, 90, 0);
        selectC4(steps, 500L);
        step(steps, 1_600L, client -> client.options.keyJump.setDown(true));
        step(steps, 250L, client -> {
            airborne = !client.player.onGround();
            from = System.currentTimeMillis();
            sendPlant();
            client.options.keyJump.setDown(false);
        });
        step(steps, 4_500L, client -> check("bomb-no-plant-in-the-air", airborne && count(PLANT, from) == 0 && !CsgoMatchHudState.bombPlanted() && !planted() && carries(client),
                "airborne " + airborne + ", plant sounds " + count(PLANT, from)));
        mark(steps, "bomb-aim");

        // Shot while planting
        waitMark(steps, "bomb-host-aims", 30_000L);
        step(steps, 100L, client -> {
            health = client.player.getHealth();
            lowest = health;
            from = System.currentTimeMillis();
            sendPlant();
        });
        mark(steps, "bomb-planting");
        step(steps, 0L, client -> bar = "");
        upTo(steps, "bomb-hit-while-planting", client -> {
            String now = TaczDevHalves.bars(client);
            if (bar.isEmpty() && now.contains("正在安放 C4") && System.currentTimeMillis() - from > 900L) {
                bar = now;
                shot(client, "bomb_planting");
            }
            lowest = Math.min(lowest, client.player.getHealth());
            return false;
        }, 4_500L, client -> {
            check("bomb-who-plants-hears-it", count(PLANT, from) >= 1, count(PLANT, from) + " sounds");
            check("bomb-who-plants-sees-the-bar", bar.contains("正在安放 C4"), "bars: " + bar);
            check("bomb-a-hit-does-not-stop-the-plant", lowest < health && planted() && count(PLANT, from) == 1,
                    "health " + health + " -> " + lowest + ", planted " + planted() + ", plant sounds " + count(PLANT, from));
        });
        steps.add(new Step(0L, client -> { }, "bomb-planted-bot", client -> planted(), 20_000L, client -> {
            if (carries(client)) sendPlant();
        }));
        mark(steps, "bomb-planted-1");

        // Shoots the CT who defuses
        put(steps, ENEMY, 9.5, 0, 0.5, -90, 10);
        step(steps, 300L, client -> arenaSelect(client, 1));
        mark(steps, "bomb-shooter-there");
        step(steps, 0L, client -> from = System.currentTimeMillis());
        waitMark(steps, "bomb-defusing", 30_000L);
        step(steps, 1_500L, client -> aimAt(client, HOST, 0.5));
        step(steps, 200L, client -> shoot(client));
        step(steps, 1_000L, client -> check("bomb-who-stands-at-the-bomb-hears-the-defuse", count(DEFUSE, from) >= 1, count(DEFUSE, from) + " sounds"));

        // R2: the blast of a 25 s fuse
        steps.add(waitPhase(2, "LIVE", 90_000L));
        awake(steps);
        score(steps);
        waitMark(steps, "bomb-mate-dead", 90_000L);
        step(steps, 0L, client -> from = System.currentTimeMillis());
        plantAtA(steps, "bomb-bot-plants-2");
        put(steps, ENEMY, -12.5, 0, 12.5, -135, 0);
        upTo(steps, "bomb-blast-bot", client -> cloud() || over(), 40_000L, client -> since = System.currentTimeMillis());
        step(steps, 200L, client -> { flag = cloud(); shot(client, "bomb_blast_02"); });
        step(steps, 800L, client -> { check("bomb-the-cloud-of-the-blast-is-drawn", flag && cloud(), "0.2 s " + flag + ", 1 s " + cloud()); shot(client, "bomb_blast_1"); });
        step(steps, 2_000L, client -> shot(client, "bomb_blast_3"));
        step(steps, 500L, client -> {
            List<Heard> beeps = all(BEEP, from);
            List<Heard> last = all(LAST, from);
            List<Heard> boom = all(EXPLODE, from);
            long first = beeps.size() > 2 ? beeps.get(1).at() - beeps.getFirst().at() : 0L;
            long final_ = beeps.size() > 2 ? beeps.getLast().at() - beeps.get(beeps.size() - 2).at() : 0L;
            check("bomb-short-fuse-beeps-faster-and-faster", beeps.size() >= 20 && first > 2 * final_ && count(FUSE, from) == 0,
                    beeps.size() + " beeps, gap " + first + " -> " + final_ + " ms, track " + count(FUSE, from));
            long took = boom.isEmpty() ? -1L : boom.getFirst().at() - plantedAt;
            check("bomb-short-fuse-blast-sound-once-at-the-end", boom.size() == 1 && took > 23_500L && took < 26_000L, boom.size() + " times, " + took + " ms after the plant");
            long before = last.isEmpty() || boom.isEmpty() ? -1L : boom.getFirst().at() - last.getFirst().at();
            check("bomb-one-tone-at-the-last-second", last.size() == 1 && before > 700L && before < 1_400L, last.size() + " times, " + before + " ms before the blast");
            check("bomb-t-win-voice-after-the-blast", count(T_WIN, from) == 1 && CsgoMatchHudState.tScore() == t + 1, count(T_WIN, from) + " times, " + scores());
        });

        // R3: a HE at the host, then a bottle and a decoy
        steps.add(waitPhase(3, "FREEZE", 90_000L));
        step(steps, 1_000L, client -> arenaAction("buy_item", HE));
        step(steps, 700L, client -> arenaAction("buy_item", MOLOTOV));
        step(steps, 700L, client -> arenaAction("buy_item", DECOY));
        waitMark(steps, "bomb-watching", 90_000L);
        step(steps, 300L, client -> arenaSelect(client, throwableSlot(client, HE)));
        step(steps, 1_400L, client -> { aimAt(client, HOST, 0.0); check("bomb-he-thrown", throwHeld(client), client.player.getMainHandItem().toString()); });
        waitMark(steps, "bomb-fire", 40_000L);
        step(steps, 0L, client -> { from = System.currentTimeMillis(); arenaSelect(client, throwableSlot(client, MOLOTOV)); client.player.setYRot(-90.0f); client.player.setXRot(30.0f); });
        step(steps, 1_300L, client -> check("bomb-fire-thrown-t", throwHeld(client), client.player.getMainHandItem().toString()));
        step(steps, 4_500L, client -> fireHeard("bomb-fire-sounds-on-the-guest"));
        step(steps, 200L, client -> { arenaSelect(client, throwableSlot(client, DECOY)); client.player.setYRot(0.0f); client.player.setXRot(0.0f); });
        step(steps, 1_300L, client -> { from = System.currentTimeMillis() + 500L; check("bomb-decoy-thrown", throwHeld(client), client.player.getMainHandItem().toString()); });
        step(steps, 0L, client -> arenaSelect(client, 2));
        mark(steps, "bomb-decoy");
        step(steps, 6_500L, client -> {
            List<Heard> shots = fromNobody(client, from);
            check("bomb-decoy-shots-are-heard-by-the-thrower", shots.size() >= 2, shots.size() + " gun sounds from where nobody stands");
        });

        for (int round = 4; round <= 5; round++) {
            steps.add(waitPhase(round, "LIVE", 120_000L));
            step(steps, 1_000L, client -> { });
            plantAtA(steps, "bomb-bot-plants-" + round);
            put(steps, ENEMY, -12.5, 0, 12.5, -135, 0);
        }
        leaveAtTheEnd(steps, "botbomb");
        return steps;
    }

    // Second run: the fuse of 40 s, two CT, and somebody outside the match

    static List<Step> secondHostSteps() {
        List<Step> steps = new ArrayList<>();
        listen(steps);
        command(steps, 100L, "csgo admin close " + ROOM);
        command(steps, 300L, "csgo leave");
        mapSteps(steps);
        for (String who : new String[]{"matebomb2", "botbomb2", "matebombout"}) waitMark(steps, "bomb-" + who + "-online", 400_000L);
        act(steps, 1_500L, "create_room", ROOM + "|" + ROOM + "|DEFUSAL|2|10|13|0|false|true|true|selftest");
        act(steps, 1_500L, "team_ct", "");
        openRules(steps);
        ruleClicks(steps, "回合时间", true, true, 5);
        step(steps, 1_700L, client -> check("bomb-rules-fuse-40", "40 秒".equals(ruleText("C4 爆炸倒计时")), ruleText("C4 爆炸倒计时")));
        step(steps, 300L, client -> client.player.closeContainer());
        mark(steps, "bomb-room");
        for (String who : new String[]{"matebomb2", "botbomb2"}) waitMark(steps, "bomb-" + who + "-ready", 90_000L);

        // R1: the recorded track of 40 s, to the end
        steps.add(waitPhase(1, "LIVE", 120_000L));
        put(steps, HOST, -12.5, 0, 12.5, -135, 0);
        track(steps, "host");

        // R2: two CT hold the key, one defuses
        steps.add(waitPhase(2, "LIVE", 90_000L));
        score(steps);
        put(steps, HOST, 8.0, 0, -4.0, 0, 0);
        put(steps, MATE2, 6.0, 0, -4.0, 0, 0);
        awaitPlanted(steps, "bomb2-planted-2");
        atBomb(steps, HOST, -0.8, -90, 65);
        atBomb(steps, MATE2, 0.8, 90, 65);
        step(steps, 1_000L, client -> { since = System.currentTimeMillis(); press(client, true); });
        mark(steps, "bomb-first-defuses");
        step(steps, 7_500L, client -> {
            check("bomb-only-one-ct-defuses", planted() && !shears(client), "7.5 s: the mate with a kit holds the key since 6.5 s, still planted " + planted());
            since = System.currentTimeMillis();
            press(client, false);
        });
        upTo(steps, "bomb-mate-defuses", client -> lies() == null, 12_000L, client -> {
            long took = System.currentTimeMillis() - since;
            check("bomb-the-second-ct-starts-when-the-first-lets-go", lies() == null && took > 4_500L && took < 6_800L, took + " ms after, with a kit 5000");
        });
        mark(steps, "bomb-second-done");
        step(steps, 1_500L, client -> check("bomb-the-second-ct-wins", CsgoMatchHudState.ctScore() == ct + 1, scores()));

        // R3: what stops a defuse
        steps.add(waitPhase(3, "FREEZE", 60_000L));
        step(steps, 1_000L, client -> arenaAction("buy_item", "DEFUSE_KIT"));
        steps.add(waitPhase(3, "LIVE", 60_000L));
        score(steps);
        put(steps, HOST, 8.0, 0, -4.0, 0, 0);
        put(steps, MATE2, -12.5, 0, 12.5, 0, 0);
        awaitPlanted(steps, "bomb2-planted-3");
        atBomb(steps, HOST, -1.0, -90, 58);
        step(steps, 700L, client -> { from = System.currentTimeMillis(); press(client, true); });
        step(steps, 2_000L, client -> { flag = shears(client) && count(DEFUSE, from) == 1; press(client, false); });
        step(steps, 4_500L, client -> check("bomb-letting-go-stops-the-defuse", flag && planted(), "started " + flag + ", 6.5 s after the start still planted " + planted()));
        step(steps, 100L, client -> { from = System.currentTimeMillis(); press(client, true); });
        step(steps, 2_000L, client -> { flag = count(DEFUSE, from) == 1; client.player.setYRot(90.0f); client.player.setXRot(0.0f); });
        step(steps, 4_500L, client -> {
            check("bomb-turning-away-stops-the-defuse", flag && planted() && count(DEFUSE, from) == 1, "started " + flag + ", still planted " + planted() + ", sounds " + count(DEFUSE, from));
            press(client, false);
        });
        step(steps, 300L, client -> { client.player.setYRot(-90.0f); client.player.setXRot(58.0f); from = System.currentTimeMillis(); press(client, true); });
        step(steps, 2_000L, client -> { flag = count(DEFUSE, from) == 1; place = client.player.position(); client.options.keyUp.setDown(true); });
        step(steps, 800L, client -> client.options.keyUp.setDown(false));
        step(steps, 500L, client -> {
            check("bomb-who-defuses-cannot-walk", flag && client.player.position().distanceTo(place) < 0.6, "moved " + client.player.position().distanceTo(place));
            tp(HOST, place.x - 4.0, baseY, place.z, -90, 30);
        });
        step(steps, 4_000L, client -> {
            check("bomb-being-four-blocks-away-stops-the-defuse", flag && planted(), "started " + flag + ", 7 s after the start still planted " + planted());
            press(client, false);
        });
        atBomb(steps, HOST, -1.0, -90, 58);
        step(steps, 700L, client -> { since = System.currentTimeMillis(); press(client, true); });
        upTo(steps, "bomb-defused-3", client -> lies() == null, 9_000L, client -> {
            long took = System.currentTimeMillis() - since;
            press(client, false);
            check("bomb-after-a-break-the-defuse-takes-its-whole-time", lies() == null && took > 4_600L && took < 6_500L, took + " ms, with a kit 5000");
        });
        step(steps, 1_500L, client -> check("bomb-and-still-wins", CsgoMatchHudState.ctScore() == ct + 1, scores()));

        // R4: somebody outside the match plants one beside it
        steps.add(waitPhase(4, "LIVE", 90_000L));
        put(steps, HOST, 0.5, 0, -11.5, 0, 0);
        put(steps, MATE2, 2.5, 0, -11.5, 0, 0);
        step(steps, 1_000L, client -> { health = client.player.getHealth(); lowest = health; news = newsAt(); });
        mark(steps, "bomb-outside-go");
        waitMark(steps, "bomb-outside-planted", 40_000L);
        step(steps, 500L, client -> check("bomb-a-c4-outside-is-no-c4-of-the-match", bombs(true) == 1 && !CsgoMatchHudState.bombPlanted() && lies() == null && newsAt() == news,
                "drawn " + bombs(true) + ", match planted " + CsgoMatchHudState.bombPlanted() + ", marker " + (lies() != null) + ", news " + (newsAt() != news)));
        step(steps, 18_000L, client -> tell("bomb-match-plants", "1"));
        outsideBoom(steps, "bomb-a-c4-outside-does-not-hurt-the-host");
        command(steps, 500L, "csgo admin close " + ROOM);
        for (String who : new String[]{"matebomb2", "botbomb2", "matebombout"}) waitMark(steps, "bomb-" + who + "-done", 90_000L);
        return steps;
    }

    private static void outsideBoom(List<Step> steps, String name) {
        when(steps, "bomb-outside-boom", client -> {
            lowest = Math.min(lowest, client.player.getHealth());
            return !told("bomb-outside-exploded").isEmpty();
        }, 90_000L, client -> { });
        step(steps, 1_500L, client -> {
            float now = Math.min(lowest, client.player.getHealth());
            check(name, "hurt".equals(told("bomb-outside-exploded")) && now >= health && !client.player.isSpectator(), "health " + health + " lowest " + now + ", the outsider " + told("bomb-outside-exploded"));
        });
    }

    /** The first round of the second run, as the host and the bot hear it. */
    private static void track(List<Step> steps, String who) {
        score(steps);
        step(steps, 0L, client -> from = System.currentTimeMillis());
        awaitPlanted(steps, "bomb2-planted-1-" + who);
        when(steps, "bomb-late-" + who, client -> System.currentTimeMillis() - plantedAt >= 38_500L, 50_000L, client -> {
            List<Heard> track = all(FUSE, from);
            check("bomb-40s-fuse-is-one-track-on-the-" + who, track.size() == 1 && client.getSoundManager().isActive(track.getFirst().sound()) && count(BEEP, from) == 0,
                    "tracks " + track.size() + ", still playing at 38.5 s " + (!track.isEmpty() && client.getSoundManager().isActive(track.getFirst().sound())) + ", beeps " + count(BEEP, from));
        });
        upTo(steps, "bomb-exploded-" + who, client -> over(), 15_000L, client -> { });
        step(steps, 1_500L, client -> check("bomb-40s-t-win-voice-on-the-" + who, over() && count(T_WIN, from) == 1, count(T_WIN, from) + " times, " + scores()));
        steps.add(waitPhase(2, "FREEZE", 60_000L));
        // It is 51 s long: the bang at 40 s dies away until a moment into the next round.
        step(steps, 3_000L, client -> {
            List<Heard> track = all(FUSE, from);
            check("bomb-the-track-is-over-in-the-next-round-on-the-" + who, track.size() == 1 && !client.getSoundManager().isActive(track.getFirst().sound()),
                    "tracks " + track.size() + ", still playing " + (!track.isEmpty() && client.getSoundManager().isActive(track.getFirst().sound())));
        });
    }

    static List<Step> secondMateSteps() {
        List<Step> steps = new ArrayList<>();
        join(steps, "matebomb2", "join_ct");
        steps.add(waitPhase(2, "FREEZE", 250_000L));
        step(steps, 1_000L, client -> arenaAction("buy_item", "DEFUSE_KIT"));
        waitMark(steps, "bomb-first-defuses", 90_000L);
        step(steps, 1_000L, client -> { check("bomb-second-ct-has-a-kit", shears(client) && lies() != null, ""); press(client, true); });
        waitMark(steps, "bomb-second-done", 40_000L);
        step(steps, 0L, client -> press(client, false));
        steps.add(waitPhase(4, "LIVE", 200_000L));
        step(steps, 1_500L, client -> { health = client.player.getHealth(); lowest = health; });
        outsideBoom(steps, "bomb-a-c4-outside-does-not-hurt-the-mate");
        leaveAtTheEnd(steps, "matebomb2");
        return steps;
    }

    static List<Step> secondEnemySteps() {
        List<Step> steps = new ArrayList<>();
        join(steps, "botbomb2", "join_t");
        steps.add(waitPhase(1, "LIVE", 90_000L));
        step(steps, 1_000L, client -> { });
        put(steps, ENEMY, 13.5, 0, 0.5, 90, 0);
        selectC4(steps, 500L);
        step(steps, 1_600L, client -> sendPlant());
        track(steps, "planter");
        for (int round = 2; round <= 3; round++) {
            steps.add(waitPhase(round, "LIVE", 120_000L));
            step(steps, 2_000L, client -> { });
            plantAtA(steps, "bomb2-bot-plants-" + round);
            put(steps, ENEMY, -12.5, 0, -12.0, -45, 0);
        }
        steps.add(waitPhase(4, "LIVE", 120_000L));
        awake(steps);
        step(steps, 1_100L, client -> { health = client.player.getHealth(); lowest = health; });
        // Late enough that its own blast comes after the one outside.
        when(steps, "bomb-match-plants", client -> !told("bomb-match-plants").isEmpty(), 60_000L, client -> { });
        plantAtA(steps, "bomb2-bot-plants-4");
        put(steps, ENEMY, 0.5, 0, -8.0, 0, 0);
        mark(steps, "bomb-match-planted");
        step(steps, 500L, client -> { health = client.player.getHealth(); lowest = health; });
        outsideBoom(steps, "bomb-a-c4-outside-does-not-hurt-the-enemy");
        leaveAtTheEnd(steps, "botbomb2");
        return steps;
    }

    /** Never joins: plants a C4 of the survival world beside the match. */
    static List<Step> outsiderSteps() {
        List<Step> steps = new ArrayList<>();
        command(steps, 100L, "csgo leave");
        mark(steps, "bomb-matebombout-online");
        waitMark(steps, "bomb-room", 400_000L);
        sameBase(steps);
        waitMark(steps, "bomb-outside-go", 420_000L);
        // Anybody else who comes into the map of a match is made a watcher.
        console(steps, 100L, "op " + OUTSIDER);
        console(steps, 500L, "gamemode creative " + OUTSIDER);
        step(steps, 1_000L, client -> tp(OUTSIDER, baseX + 0.5, baseY, baseZ + 9.5, 0, 0));
        step(steps, 1_500L, client -> {
            // Without the page open the client keeps our items to itself.
            TaczClientAccess.setScreen(client, new net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen(client.player, client.player.connection.enabledFeatures(), false));
            ItemStack bomb = ModItems.LRTACTICAL_THROWABLE.createStack(Identifier.parse(C4));
            client.player.getInventory().setItem(0, bomb.copy());
            client.gameMode.handleCreativeModeItemAdd(bomb, 36);
            TaczClientAccess.setScreen(client, null);
            arenaSelect(client, 0);
        });
        step(steps, 1_600L, client -> sendPlant());
        upTo(steps, "bomb-outside-plant", client -> bombs(true) == 1, 10_000L, client -> check("bomb-somebody-outside-can-plant", bombs(true) == 1, bombs(true) + " planted"));
        console(steps, 100L, "gamemode survival " + OUTSIDER);
        step(steps, 1_500L, client -> { health = client.player.getHealth(); lowest = health; });
        mark(steps, "bomb-outside-planted");
        waitMark(steps, "bomb-match-planted", 60_000L);
        step(steps, 2_000L, client -> check("bomb-outside-sees-nothing-of-the-c4-of-the-match", bombs(false) == 0 && bombs(true) == 1, "of the match " + bombs(false) + ", own " + bombs(true)));
        upTo(steps, "bomb-outside-over", client -> {
            lowest = Math.min(lowest, client.player.getHealth());
            return bombs(true) == 0;
        }, 60_000L, client -> { });
        upTo(steps, "bomb-outside-hurt", client -> {
            lowest = Math.min(lowest, client.player.getHealth());
            return lowest < health;
        }, 2_000L, client -> {
            check("bomb-the-c4-outside-hurts-who-is-outside", bombs(true) == 0 && lowest < health, "health " + health + " -> " + lowest);
            tell("bomb-outside-exploded", lowest < health ? "hurt" : "not hurt");
        });
        console(steps, 100L, "deop " + OUTSIDER);
        mark(steps, "bomb-matebombout-done");
        return steps;
    }
}
